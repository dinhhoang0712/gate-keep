#!/usr/bin/env node
// BATCH-14 fault injection, ONLY against the isolated perf stack: buy tickets while Kafka is down (FI-KAFKA), then kill the
// ticketing process (SIGKILL) while payment events are still in flight (FI-CRASH). Passes when every paid reservation ends
// up with its ticket issued exactly once.   node scripts/perf/fault-injection.mjs <base.json>
import fs from 'node:fs';
import { execFileSync } from 'node:child_process';

const IDENTITY = 'http://localhost:18087', TICKETING = 'http://localhost:18091';
const base = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
const docker = (...a) => execFileSync('docker', a, { encoding: 'utf8' }).trim();
const sql = (q) => docker('exec', 'b14-postgres', 'psql', '-U', 'postgres', '-d', 'ticketing_platform', '-At', '-c', q);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function http(url, { method = 'GET', token, body } = {}) {
  const started = Date.now();
  const r = await fetch(url, { method, headers: { ...(token && { Authorization: `Bearer ${token}` }), 'Content-Type': 'application/json' }, body: body && JSON.stringify(body), signal: AbortSignal.timeout(60000) });
  return { status: r.status, ms: Date.now() - started, json: await r.json().catch(() => null) };
}
const login = async (email, password) => (await http(`${IDENTITY}/api/user/login`, { method: 'POST', body: { email, password } })).json.accessToken;
const admin = await login('admin@ticketing.local', 'Admin@12345'); // public demo seed of the perf stack
const buyers = [];
for (const b of base.buyers.slice(100, 140)) buyers.push(await login(b.email, b.password));
const day = 86400000, iso = (d) => new Date(Date.now() + d).toISOString();

async function newType() {
  const e = (await http(`${TICKETING}/api/event`, { method: 'POST', token: admin, body: { name: `Fault ${Date.now()}`, startsAt: iso(day), endsAt: iso(2 * day) } })).json;
  return (await http(`${TICKETING}/api/event/${e.eventId}/ticket-types`, { method: 'POST', token: admin, body: { name: 'GA', priceCents: 1000000, quota: 500, validFrom: iso(-3600000), validUntil: iso(3 * day) } })).json.ticketTypeId;
}
async function buy(typeId, token) {
  const r = await http(`${TICKETING}/api/ticket-types/${typeId}/reservations`, { method: 'POST', token, body: { quantity: 1, holderName: 'Fault', holderEmail: 'holder@perf.invalid' } });
  if (r.status !== 201) return { ok: false, status: r.status, ms: r.ms };
  const p = await http(`${TICKETING}/api/payment/requests`, { method: 'POST', token, body: { reservationId: r.json.reservationId, forceOutcome: 'COMPLETED' } });
  return { ok: p.status === 201, status: p.status, ms: Math.max(r.ms, p.ms), reservationId: r.json.reservationId };
}
const unissued = (ids) => Number(sql(`SELECT count(*) FROM tickets WHERE reservation_id IN (${ids.map((i) => `'${i}'`)}) AND status <> 'ISSUED'`));
async function waitIssued(ids, seconds) {
  const started = Date.now();
  while (unissued(ids) > 0 && Date.now() - started < seconds * 1000) await sleep(2000);
  return { seconds: Math.round((Date.now() - started) / 1000), stillUnissued: unissued(ids) };
}
const duplicates = (ids) => Number(sql(`SELECT count(*) FROM (SELECT reservation_id FROM tickets WHERE reservation_id IN (${ids.map((i) => `'${i}'`)}) AND status='ISSUED' GROUP BY reservation_id HAVING count(*) > 1) x`));
const ready = async () => { for (let i = 0; i < 90; i++) { try { if ((await http(`${TICKETING}/api/event?page=0&size=1`)).status === 200) return; } catch { /* starting */ } await sleep(2000); } throw new Error('ticketing did not come back'); };
let failed = 0;
const report = (name, data) => { const ok = data.stillUnissued === 0 && data.duplicateIssues === 0; if (!ok) failed++; console.log(`${ok ? 'PASS' : 'FAIL'} ${name} ${JSON.stringify(data)}`); };

// FI-KAFKA
let typeId = await newType();
docker('stop', 'b14-broker');
const during = [];
for (const t of buyers) during.push(await buy(typeId, t));
const pendingWhileDown = Number(sql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL'));
await sleep(20000);
docker('start', 'b14-broker');
let ids = during.filter((r) => r.ok).map((r) => r.reservationId);
report('FI-KAFKA broker stopped during purchases', { purchases: ids.length, of: buyers.length, slowestApiMs: Math.max(...during.map((r) => r.ms)), pendingWhileDown, ...(await waitIssued(ids, 240)), duplicateIssues: duplicates(ids) });

// FI-CRASH
typeId = await newType();
const burst = await Promise.all(buyers.flatMap((t) => [buy(typeId, t), buy(typeId, t), buy(typeId, t)]));
ids = burst.filter((r) => r.ok).map((r) => r.reservationId);
const unissuedAtKill = unissued(ids);
docker('kill', '-s', 'KILL', 'b14-ticketing-platform');
docker('start', 'b14-ticketing-platform');
await ready();
report('FI-CRASH ticketing killed with events in flight', { purchases: ids.length, unissuedAtKill, ...(await waitIssued(ids, 240)), duplicateIssues: duplicates(ids) });
process.exitCode = failed ? 1 : 0;
