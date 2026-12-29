#!/usr/bin/env node
// BATCH-07 Virtual Scanner Lab: a Dev/QA tool that drives the REAL authenticated HTTP API with several separately
// registered virtual devices (no simulation endpoint exists or is added to the product). Node >= 20, no dependencies.
//
//   node scripts/scanner-lab/scanner-lab.mjs                 -> dry-run: prints the plan and bounds, sends nothing
//   node scripts/scanner-lab/scanner-lab.mjs --apply         -> creates dedicated LAB-B07 events/devices/guest tickets and runs
//   options: --devices 10 (2..50)  --tickets 40 (4..200)  --concurrency 20 (1..50)  --scenarios all|a,b,c  --out <file>
//   scenarios: single, multi-device, multi-entry, replay, conflict, different, revoked, invalid, wrong-event, cancelled
//
// Credentials: ORGANIZER/ADMIN accounts come from the git-ignored .env (SEED_ORGANIZER_PASSWORD / SEED_ADMIN_PASSWORD, roster in
// backend/identity-service/scripts). Nothing secret is printed or written: device keys live in memory only, the report holds
// aggregates, short ticket suffixes and outcome counts - never keys, tokens or QR payloads.
import fs from 'node:fs';
import path from 'node:path';
import { performance } from 'node:perf_hooks';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const args = process.argv.slice(2);
const flag = (name) => args.includes(`--${name}`);
const opt = (name, fallback) => { const i = args.indexOf(`--${name}`); return i >= 0 && args[i + 1] ? args[i + 1] : fallback; };
const clamp = (value, min, max, label) => { const n = Number(value); if (!Number.isInteger(n) || n < min || n > max) throw new Error(`--${label} must be an integer in [${min}, ${max}]`); return n; };

const cfg = {
  identity: opt('identity', 'http://localhost:8087'), ticketing: opt('ticketing', 'http://localhost:8091'),
  devices: clamp(opt('devices', '10'), 2, 50, 'devices'), tickets: clamp(opt('tickets', '40'), 4, 200, 'tickets'),
  concurrency: clamp(opt('concurrency', '20'), 1, 50, 'concurrency'), apply: flag('apply'),
  scenarios: opt('scenarios', 'all'), out: opt('out', path.join(root, 'docs', 'qa', 'batch-07', 'evidence', 'scanner-lab-report.json')),
};
const ALL = ['single', 'multi-device', 'multi-entry', 'replay', 'conflict', 'different', 'revoked', 'invalid', 'wrong-event', 'cancelled'];
const selected = cfg.scenarios === 'all' ? ALL : cfg.scenarios.split(',').map((s) => s.trim());
for (const s of selected) if (!ALL.includes(s)) throw new Error(`unknown scenario ${s}`);

function setting(name) {
  if (process.env[name]) return process.env[name];
  const file = path.join(root, '.env');
  if (fs.existsSync(file)) { const m = fs.readFileSync(file, 'utf8').match(new RegExp(`^${name}=(.*)$`, 'm')); if (m) return m[1].trim(); }
  return '';
}
const roster = JSON.parse(fs.readFileSync(path.join(root, 'backend', 'identity-service', 'scripts', 'standard-dataset-roster.json'), 'utf8'));
const pick = (role) => roster.filter((a) => a.status === 'ACTIVE' && a.emailVerified && (role === 'ADMIN' ? a.roles.includes('ADMIN') : a.roles.join() === role)).map((a) => a.email).sort()[0];

const stats = { requests: 0, httpStatus: {}, outcomes: {}, latencies: [], errors5xx: 0 };
async function http(base, route, { method = 'GET', token, key, body, track = false } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (key) headers['X-Device-Key'] = key;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const started = performance.now();
  const response = await fetch(`${base}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
  const elapsed = performance.now() - started;
  const text = await response.text();
  let json; try { json = JSON.parse(text); } catch { json = null; }
  if (track) {
    stats.requests += 1; stats.latencies.push(elapsed);
    stats.httpStatus[response.status] = (stats.httpStatus[response.status] || 0) + 1;
    if (response.status >= 500) stats.errors5xx += 1;
    const label = response.status === 200 ? json?.outcome : `HTTP_${response.status}`;
    stats.outcomes[label] = (stats.outcomes[label] || 0) + 1;
  }
  return { status: response.status, json };
}
const must = async (promise, what) => { const r = await promise; if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 160)}`); return r.json; };

async function pool(items, limit, worker) {
  const results = new Array(items.length); let next = 0;
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => { for (;;) { const i = next++; if (i >= items.length) return; results[i] = await worker(items[i], i); } }));
  return results;
}
const percentile = (sorted, p) => sorted.length ? sorted[Math.min(sorted.length - 1, Math.ceil(p / 100 * sorted.length) - 1)] : null;

const plan = { devices: cfg.devices, tickets: cfg.tickets, concurrency: cfg.concurrency, scenarios: selected, targets: { identity: cfg.identity, ticketing: cfg.ticketing }, bounds: { devices: '2..50', tickets: '4..200', concurrency: '1..50' } };
if (!cfg.apply) { console.log('DRY-RUN (nothing sent). Add --apply to execute.\n' + JSON.stringify(plan, null, 2)); process.exit(0); }

const checks = [];
const check = (scenario, name, ok, detail = '') => { checks.push({ scenario, name, ok: Boolean(ok), detail }); console.log(`${ok ? 'PASS' : 'FAIL'}  [${scenario}] ${name}${ok ? '' : `  ${detail}`}`); };
const scan = (device, qr, idempotencyKey = randomUUID(), clientCheckinAt = new Date().toISOString()) =>
  http(cfg.ticketing, '/api/checkin', { method: 'POST', key: device.key, body: { qrPayload: qr, idempotencyKey, clientCheckinAt }, track: true });

const stamp = new Date().toISOString().replace(/\D/g, '').slice(0, 14);
const prefix = `LAB-B07-${stamp}`;
const login = async (email, passwordName) => {
  const password = setting(passwordName); if (!email || !password) throw new Error(`missing account or ${passwordName}`);
  return (await must(http(cfg.identity, '/api/user/login', { method: 'POST', body: { email, password } }), 'login')).accessToken;
};
const organizer = await login(pick('ORGANIZER'), 'SEED_ORGANIZER_PASSWORD'), admin = await login(pick('ADMIN'), 'SEED_ADMIN_PASSWORD');
// A QR is only ever disclosed to the ticket's own holder, so the lab invites a few seeded verified USER accounts as guests and
// fetches each QR as that holder (exactly what a real attendee's app does). Their passwords come from the ignored .env.
const holderEmails = roster.filter((a) => a.status === 'ACTIVE' && a.emailVerified && a.roles.join() === 'USER').map((a) => a.email).sort().slice(-4);
const holderTokens = new Map();
const holderToken = async (email) => { if (!holderTokens.has(email)) holderTokens.set(email, await login(email, 'SEED_USER_PASSWORD')); return holderTokens.get(email); };
const day = 86400000;
async function createEvent(label) {
  const event = await must(http(cfg.ticketing, '/api/event', { method: 'POST', token: organizer, body: { name: `${prefix} ${label}`, venue: 'Virtual Scanner Lab', description: 'Dev/QA scanner lab fixture; safe to cancel.', startsAt: new Date(Date.now() + day).toISOString(), endsAt: new Date(Date.now() + 2 * day).toISOString(), status: 'PUBLISHED' } }), 'create event');
  const type = (maxEntries) => must(http(cfg.ticketing, `/api/event/${event.eventId}/ticket-types`, { method: 'POST', token: organizer, body: { name: `${label} x${maxEntries}`, priceCents: 0, quota: 250, validFrom: new Date(Date.now() - 600000).toISOString(), validUntil: new Date(Date.now() + 2 * day).toISOString(), maxEntries, bundleSize: 1 } }), 'create type');
  return { event, single: await type(1), double: await type(2) };
}
async function tickets(fixture, typeId, count, tag) {
  const out = [];
  for (let offset = 0; offset < count; offset += holderEmails.length) {
    const guests = Array.from({ length: Math.min(holderEmails.length, count - offset) }, (_, i) => ({ name: `${tag} ${offset + i}`, email: holderEmails[(offset + i) % holderEmails.length] }));
    const issued = await must(http(cfg.ticketing, `/api/manage/events/${fixture.event.eventId}/guests`, { method: 'POST', token: organizer, body: { ticketTypeId: typeId, guests } }), 'invite guests');
    for (const t of issued) { const full = await must(http(cfg.ticketing, `/api/ticket/${t.ticketId}`, { token: await holderToken(t.ownerEmail) }), 'fetch ticket');
      if (!full.qrPayload) throw new Error(`ticket QR not disclosed (reason: ${full.unavailableReasonCode || 'unknown'}); the lab needs holders that can display a QR`);
      out.push({ id: t.ticketId, qr: full.qrPayload }); }
  }
  return out;
}
const registerDevice = async (label, eventId) => { const d = await must(http(cfg.ticketing, '/api/checkin/devices', { method: 'POST', token: eventId ? organizer : admin, body: { label, eventId } }), 'register device'); return { id: d.deviceId, key: d.apiKey, label }; };
const acceptedFor = async (eventId, outcome = 'ACCEPTED') => (await must(http(cfg.ticketing, `/api/checkin/events/${eventId}/records?outcome=${outcome}&size=1`, { token: organizer }), 'history')).total;

console.log(`Setting up fixtures (${prefix}) ...`);
const main = await createEvent('main'), other = await createEvent('other'), doomed = await createEvent('cancelled');
const gate = Array.from({ length: cfg.devices }, (_, i) => i);
const devices = await pool(gate, 5, (i) => registerDevice(`${prefix} gate ${i + 1}`, main.event.eventId));
const spare = await registerDevice(`${prefix} to-revoke`, main.event.eventId);
const lonely = await registerDevice(`${prefix} other gate`, other.event.eventId);
const pools = {
  singles: await tickets(main, main.single.ticketTypeId, cfg.tickets + 10, 's'),
  doubles: await tickets(main, main.double.ticketTypeId, 2, 'd'),
  foreign: await tickets(other, other.single.ticketTypeId, 2, 'f'),
  doomed: await tickets(doomed, doomed.single.ticketTypeId, 2, 'c'),
};
const take = (name) => pools[name].shift();
console.log('fixtures ready', new Date().toISOString());
const wall = performance.now();
const run = (name) => selected.includes(name);

if (run('single')) {
  const t = take('singles'); const r = await scan(devices[0], t.qr);
  check('single', 'one device, one ticket -> ACCEPTED entry 1', r.status === 200 && r.json.outcome === 'ACCEPTED' && r.json.entryNo === 1, JSON.stringify(r.json?.outcome));
}
if (run('multi-device')) {
  const t = take('singles'); const rs = await Promise.all(devices.map((d) => scan(d, t.qr)));
  const accepted = rs.filter((r) => r.json?.outcome === 'ACCEPTED').length, dup = rs.filter((r) => r.json?.outcome === 'DUPLICATE').length;
  check('multi-device', `${devices.length} devices x 1 ticket (N=1) -> exactly 1 ACCEPTED`, accepted === 1 && dup === devices.length - 1, `accepted=${accepted} duplicate=${dup}`);
}
if (run('multi-entry')) {
  const t = take('doubles'); const rs = await Promise.all(devices.map((d) => scan(d, t.qr)));
  const accepted = rs.filter((r) => r.json?.outcome === 'ACCEPTED'), dup = rs.filter((r) => r.json?.outcome === 'DUPLICATE').length;
  check('multi-entry', `${devices.length} devices x 1 ticket (N=2) -> exactly 2 ACCEPTED (entries 1 and 2)`, accepted.length === 2 && dup === devices.length - 2 && new Set(accepted.map((r) => r.json.entryNo)).size === 2, `accepted=${accepted.length} duplicate=${dup}`);
}
if (run('replay')) {
  const t = take('singles'); const k = randomUUID(), at = new Date().toISOString();
  const first = await scan(devices[1], t.qr, k, at), again = await scan(devices[1], t.qr, k, at);
  check('replay', 'same device, same key and payload -> same result, not a second admission', first.json?.outcome === 'ACCEPTED' && again.status === 200 && again.json?.outcome === 'ACCEPTED' && again.json?.entryNo === 1, `${first.json?.outcome}/${again.json?.outcome}`);
  const burst = await Promise.all(Array.from({ length: 12 }, () => scan(devices[1], t.qr, k, at)));
  check('replay', '12 parallel retries -> no 5xx, all identical', burst.every((r) => r.status === 200 && r.json.outcome === 'ACCEPTED'), JSON.stringify(burst.map((r) => r.status)));
}
if (run('conflict')) {
  const t = take('singles'), t2 = take('singles'); const k = randomUUID(), at = new Date().toISOString();
  await scan(devices[2], t.qr, k, at);
  const otherDevice = await scan(devices[3], t.qr, k, at), changed = await scan(devices[2], t2.qr, k, at);
  check('conflict', 'same identifier from another device -> 409', otherDevice.status === 409, `HTTP ${otherDevice.status}`);
  check('conflict', 'same identifier with a changed payload -> 409', changed.status === 409, `HTTP ${changed.status}`);
}
if (run('different')) {
  const batch = Array.from({ length: cfg.tickets }, () => take('singles'));
  const rs = await pool(batch, cfg.concurrency, (t, i) => scan(devices[i % devices.length], t.qr));
  const ok = rs.filter((r) => r.json?.outcome === 'ACCEPTED').length;
  check('different', `${cfg.tickets} different tickets across ${devices.length} devices -> all ACCEPTED`, ok === cfg.tickets && stats.errors5xx === 0, `accepted=${ok}`);
}
if (run('revoked')) {
  await must(http(cfg.ticketing, `/api/checkin/devices/${spare.id}/revoke`, { method: 'PATCH', token: organizer, body: {} }), 'revoke');
  const t = take('singles'); const rs = await Promise.all(Array.from({ length: 5 }, () => scan(spare, t.qr)));
  check('revoked', 'revoked device -> DEVICE_REVOKED, never ACCEPTED', rs.every((r) => r.json?.outcome === 'DEVICE_REVOKED'), JSON.stringify(rs.map((r) => r.json?.outcome)));
  const still = await scan(devices[4], t.qr); check('revoked', 'the ticket is still admissible at an active device', still.json?.outcome === 'ACCEPTED', still.json?.outcome);
}
if (run('invalid')) {
  const rs = await Promise.all(['garbage', 'a.b.c', `${take('singles').qr}x`].map((qr) => scan(devices[5 % devices.length], qr)));
  const huge = await scan(devices[0], 'x'.repeat(5000)); check('invalid', 'oversized payload (5000 chars) -> 400 validation', huge.status === 400, `HTTP ${huge.status}`);
  const blank = await scan(devices[0], ''); check('invalid', 'blank payload -> 400 validation (not 5xx)', blank.status === 400, `HTTP ${blank.status}`);
  check('invalid', 'invalid QR variants -> INVALID_SIGNATURE (no 5xx)', rs.every((r) => r.status === 200 && r.json.outcome === 'INVALID_SIGNATURE'), JSON.stringify(rs.map((r) => r.json?.outcome ?? r.status)));
}
if (run('wrong-event')) {
  const f = pools.foreign[0]; const r = await scan(devices[0], f.qr);
  check('wrong-event', 'ticket of another event at an event-scoped device -> WRONG_EVENT', r.json?.outcome === 'WRONG_EVENT', r.json?.outcome);
  const ok = await scan(lonely, f.qr); check('wrong-event', 'the same ticket at its own event gate -> ACCEPTED', ok.json?.outcome === 'ACCEPTED', ok.json?.outcome);
}
if (run('cancelled')) {
  const admitted = pools.doomed[0], later = pools.doomed[1]; const global = await registerDevice(`${prefix} global`, null);
  const before = await scan(global, admitted.qr);
  await must(http(cfg.ticketing, `/api/event/${doomed.event.eventId}`, { method: 'PATCH', token: organizer, body: { status: 'CANCELLED', cancelReason: 'Scanner lab: cancelled-event scenario' } }), 'cancel event');
  const after = await scan(global, later.qr), history = await scan(global, admitted.qr);
  check('cancelled', 'admission before cancellation was recorded', before.json?.outcome === 'ACCEPTED', before.json?.outcome);
  check('cancelled', 'scan after cancellation -> EVENT_CANCELLED', after.json?.outcome === 'EVENT_CANCELLED', after.json?.outcome);
  check('cancelled', 'accepted history is kept and a re-scan is refused', history.json?.outcome === 'EVENT_CANCELLED' && (await acceptedFor(doomed.event.eventId)) === 1, history.json?.outcome);
}

const seconds = (performance.now() - wall) / 1000, sorted = [...stats.latencies].sort((a, b) => a - b);
check('summary', 'no 5xx responses across the whole run', stats.errors5xx === 0, `5xx=${stats.errors5xx}`);
const expectedAccepted = await acceptedFor(main.event.eventId);
const report = {
  tool: 'scanner-lab', generatedAt: new Date().toISOString(), plan, prefix,
  fixtures: { events: [main, other, doomed].map((f) => ({ eventId: f.event.eventId, name: f.event.name })), devices: devices.length + 3 },
  metrics: { requests: stats.requests, seconds: Number(seconds.toFixed(2)), throughputPerSecond: Number((stats.requests / seconds).toFixed(1)),
    latencyMs: { p50: percentile(sorted, 50)?.toFixed(1), p95: percentile(sorted, 95)?.toFixed(1), p99: percentile(sorted, 99)?.toFixed(1), max: sorted.at(-1)?.toFixed(1) },
    httpStatus: stats.httpStatus, outcomeMix: stats.outcomes, errors5xx: stats.errors5xx },
  verification: { acceptedRecordsForMainEvent: expectedAccepted },
  checks, passed: checks.filter((c) => c.ok).length, failed: checks.filter((c) => !c.ok).length,
};
fs.mkdirSync(path.dirname(cfg.out), { recursive: true });
fs.writeFileSync(cfg.out, JSON.stringify(report, null, 2));
console.log(`\n${report.passed} passed, ${report.failed} failed; ${stats.requests} scan requests in ${seconds.toFixed(1)}s (${report.metrics.throughputPerSecond}/s); p95 ${report.metrics.latencyMs.p95} ms; report: ${path.relative(root, cfg.out)}`);
process.exit(report.failed ? 1 : 0);
