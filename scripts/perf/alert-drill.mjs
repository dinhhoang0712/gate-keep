#!/usr/bin/env node
// BATCH-14 alert + REL-01 drill on the ISOLATED stack (project eh-b14) with the Prometheus overlay running on :9095.
//   node scripts/perf/alert-drill.mjs <base.json> <round.json> <out.json>
// A: stop audit-service  -> ServiceDown must reach `firing`, then `inactive` after restart.
// B: stop the Kafka broker while 60 concurrent buyers reserve and pay -> checks that purchases keep working, how many pool connections the
//    outbox relay holds (REL-01), that OutboxBacklog fires, and that every pending event drains after the broker is back.
// No alert is delivered anywhere: Prometheus has no Alertmanager.
import { execSync } from 'node:child_process';
import fs from 'node:fs';

const TAG = process.env.STACK_TAG || 'b14';
const PROM = 'http://localhost:9095', IDENTITY = 'http://localhost:18087', TICKETING = 'http://localhost:18091';
for (const u of [IDENTITY, TICKETING]) if (/:(8087|8091|5173)\b/.test(u)) throw new Error('refusing to run against the development stack');
const [basePath, roundPath, outPath] = process.argv.slice(2);
const base = JSON.parse(fs.readFileSync(basePath, 'utf8')), round = JSON.parse(fs.readFileSync(roundPath, 'utf8'));
const sh = (c) => execSync(c, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const log = []; const t0 = Date.now();
const note = (m, extra = {}) => { const e = { t: Math.round((Date.now() - t0) / 1000), m, ...extra }; log.push(e); console.log(`[${String(e.t).padStart(4)}s] ${m}`, Object.keys(extra).length ? JSON.stringify(extra) : ''); };

async function alerts() {
  const r = await (await fetch(`${PROM}/api/v1/alerts`)).json();
  return Object.fromEntries(['ServiceDown', 'OutboxBacklog', 'DatabasePoolSaturated'].map((n) => [n, r.data.alerts.filter((a) => a.labels.alertname === n).map((a) => a.state).join(',') || 'inactive']));
}
async function waitAlert(name, want, timeoutS) {
  const end = Date.now() + timeoutS * 1000;
  while (Date.now() < end) { const s = (await alerts())[name]; if (want === 'inactive' ? s === 'inactive' : s.includes(want)) return s; await sleep(5000); }
  return `TIMEOUT (last: ${(await alerts())[name]})`;
}
const prom = async (q) => Number((await (await fetch(`${PROM}/api/v1/query?query=${encodeURIComponent(q)}`)).json()).data.result[0]?.value[1] ?? NaN);
const psql = (q) => sh(`docker exec ${TAG}-postgres psql -U postgres -d ticketing_platform -At -c "${q}"`);

// ---------------- A. ServiceDown
note('A: alerts before', await alerts());
sh(`docker stop ${TAG}-audit-service`);
note('A: audit-service stopped');
note('A: ServiceDown ->', { state: await waitAlert('ServiceDown', 'firing', 240) });
sh(`docker start ${TAG}-audit-service`);
note('A: audit-service started');
note('A: ServiceDown ->', { state: await waitAlert('ServiceDown', 'inactive', 240) });

// ---------------- B. broker outage under purchase load
const http = async (url, { method = 'GET', token, body } = {}) => {
  const r = await fetch(url, { method, headers: { ...(token && { Authorization: `Bearer ${token}` }), ...(body && { 'Content-Type': 'application/json' }) }, body: body && JSON.stringify(body), signal: AbortSignal.timeout(30000) });
  return { status: r.status, json: await r.json().catch(() => null) };
};
const tokens = [];
for (const b of base.buyers.slice(0, 60)) tokens.push((await http(`${IDENTITY}/api/user/login`, { method: 'POST', body: { email: b.email, password: b.password } })).json.accessToken);
const pendingBefore = Number(psql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL'));
sh(`docker stop ${TAG}-broker`);
note('B: broker stopped', { outboxPendingBefore: pendingBefore });
const samples = []; let sampling = true;
const sampler = (async () => {
  while (sampling) {
    const s = { t: Math.round((Date.now() - t0) / 1000), hikariActive: await prom('hikaricp_connections_active{service="ticketing-platform"}'), hikariPending: await prom('hikaricp_connections_pending{service="ticketing-platform"}'),
      outboxAge: await prom('outbox_pending_oldest_age_seconds{service="ticketing-platform"}'), pending: Number(psql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL')) };
    samples.push(s); await sleep(10000);
  }
})();
const lat = [], codes = {};
let next = 0; const total = 180;
await Promise.all(tokens.map(async (token) => {
  while (next < total) {
    const n = next++;
    const t = Date.now();
    const res = await http(`${TICKETING}/api/ticket-types/${round.reserveTypes[n % round.reserveTypes.length]}/reservations`, { method: 'POST', token, body: { quantity: 1, holderName: 'Drill', holderEmail: 'drill@perf.invalid' } });
    codes[`reserve ${res.status}`] = (codes[`reserve ${res.status}`] ?? 0) + 1; lat.push(Date.now() - t);
    if (res.status !== 201) continue;
    const t2 = Date.now();
    const pay = await http(`${TICKETING}/api/payment/requests`, { method: 'POST', token, body: { reservationId: res.json.reservationId, forceOutcome: 'COMPLETED' } });
    codes[`pay ${pay.status}`] = (codes[`pay ${pay.status}`] ?? 0) + 1; lat.push(Date.now() - t2);
  }
}));
lat.sort((a, b) => a - b);
note('B: purchases during the outage', { responses: lat.length, p50ms: lat[Math.floor(lat.length * 0.5)], p95ms: lat[Math.floor(lat.length * 0.95)], maxMs: lat.at(-1), codes });
note('B: outbox backlog grows while broker is down', { pending: Number(psql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL')) });
note('B: OutboxBacklog ->', { state: await waitAlert('OutboxBacklog', 'firing', 420) });
note('B: alerts at peak', await alerts());
sh(`docker start ${TAG}-broker`);
note('B: broker started');
const drainStart = Date.now();
while (Number(psql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL')) > 0 && Date.now() - drainStart < 300000) await sleep(5000);
note('B: outbox drained', { seconds: Math.round((Date.now() - drainStart) / 1000), pending: Number(psql('SELECT count(*) FROM outbox_events WHERE published_at IS NULL')) });
note('B: OutboxBacklog ->', { state: await waitAlert('OutboxBacklog', 'inactive', 240) });
sampling = false; await sampler;
const issuedGap = psql("SELECT count(*) FROM payment_requests p WHERE p.status='COMPLETED' AND NOT EXISTS (SELECT 1 FROM tickets t WHERE t.reservation_id=p.reservation_id AND t.status='ISSUED')");
note('B: completed payments still without an issued ticket', { count: Number(issuedGap) });
fs.writeFileSync(outPath, JSON.stringify({ log, samples, maxHikariActive: Math.max(...samples.map((s) => s.hikariActive).filter(Number.isFinite)), maxHikariPending: Math.max(...samples.map((s) => s.hikariPending).filter(Number.isFinite)) }, null, 1));
