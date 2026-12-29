#!/usr/bin/env node
// BATCH-07 Standard Dataset v6.0 (additive over v5.0): online check-in / device fixtures, created ONLY through the public
// application APIs (event, ticket types, guest invitation, device registration, real scans, event cancellation). It never writes
// SQL, never fabricates ACCEPTED rows, payments or refunds, never edits or deletes a baseline row.
//
//   node backend/ticketing-platform/scripts/seed-standard-checkin-dataset-v6.mjs dry-run    # read-only: plan + live baseline counts
//   node backend/ticketing-platform/scripts/seed-standard-checkin-dataset-v6.mjs apply      # creates the fixtures; writes the manifest
//   node backend/ticketing-platform/scripts/seed-standard-checkin-dataset-v6.mjs validate   # read-only: manifest vs live state
//
// Secrets: account passwords come from the git-ignored .env; the two demo device keys are written ONLY to
// .local/runtime/dataset-v6-demo-devices.private.json (git-ignored). The committed manifest holds ids and counts, no keys/QR.
// Needs: identity :8087, ticketing :8091 (new BATCH-07 build), docker container postgres-ticketing-platform for read-only counts.
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const mode = process.argv[2] || 'dry-run';
if (!['dry-run', 'apply', 'validate'].includes(mode)) throw new Error('mode must be dry-run | apply | validate');
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087', TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const evidence = path.join(root, 'docs', 'qa', 'batch-07', 'evidence', 'dataset');
const manifestPath = path.join(evidence, 'seed-manifest-v6.json');
const privatePath = path.join(root, '.local', 'runtime', 'dataset-v6-demo-devices.private.json');
const PROTECTED_PAYMENT = 'd6344a95-3f9e-476f-8191-be5268d0a915';

const setting = (name) => {
  if (process.env[name]) return process.env[name];
  const file = path.join(root, '.env');
  const m = fs.existsSync(file) ? fs.readFileSync(file, 'utf8').match(new RegExp(`^${name}=(.*)$`, 'm')) : null;
  return m ? m[1].trim() : '';
};
const roster = JSON.parse(fs.readFileSync(path.join(root, 'backend', 'identity-service', 'scripts', 'standard-dataset-roster.json'), 'utf8'));
const accounts = (f) => roster.filter((a) => a.status === 'ACTIVE' && a.emailVerified && f(a)).map((a) => a.email).sort();
const organizerEmail = accounts((a) => a.roles.join() === 'ORGANIZER')[0], adminEmail = accounts((a) => a.roles.includes('ADMIN'))[0];
const holders = accounts((a) => a.roles.join() === 'USER').slice(-4);

function psql(sql) {
  // The DB password is handed over through the environment only; failures are re-thrown WITHOUT the command line (it holds the password).
  try {
    return execFileSync('docker', ['exec', '-i', '-e', 'PGPASSWORD', 'postgres-ticketing-platform', 'psql', '-U', 'ticketing_app', '-d', 'ticketing_platform', '-v', 'ON_ERROR_STOP=1', '-tA', '-F', '|'],
      { input: sql, encoding: 'utf8', stdio: ['pipe', 'pipe', 'pipe'], env: { ...process.env, PGPASSWORD: setting('TICKETING_DB_PASSWORD') } }).trim();
  } catch (error) {
    throw new Error(`psql failed: ${String(error.stderr || 'unknown error').split('\n').find((l) => l.trim()) || 'unknown error'}`);
  }
}
const counts = () => Object.fromEntries(psql(`SELECT 'events', count(*) FROM events UNION ALL SELECT 'ticket_types', count(*) FROM ticket_types UNION ALL SELECT 'tickets', count(*) FROM tickets UNION ALL SELECT 'payments', count(*) FROM payment_requests
  UNION ALL SELECT 'reservations', count(distinct reservation_id) FROM tickets UNION ALL SELECT 'voided_tickets', count(*) FROM voided_tickets UNION ALL SELECT 'checkin_devices', count(*) FROM checkin_devices
  UNION ALL SELECT 'checkin_records', count(*) FROM checkin_records UNION ALL SELECT 'checkin_accepted', count(*) FROM checkin_records WHERE outcome='ACCEPTED'
  UNION ALL SELECT 'financial_cases', count(*) FROM payment_financial_cases;`).split('\n').map((l) => { const [k, v] = l.split('|'); return [k, Number(v)]; }));
const protectedState = () => psql(`SELECT concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state,(SELECT string_agg(status,',') FROM tickets t WHERE t.reservation_id=p.reservation_id)) FROM payment_requests p WHERE payment_request_id='${PROTECTED_PAYMENT}';`);

async function http(base, route, { method = 'GET', token, key, body } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (key) headers['X-Device-Key'] = key;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const r = await fetch(`${base}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
  const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
  return { status: r.status, json };
}
const must = async (p, what) => { const r = await p; if (r.status >= 300) throw new Error(`${what}: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 140)}`); return r.json; };
const login = async (email, name) => (await must(http(IDENTITY, '/api/user/login', { method: 'POST', body: { email, password: setting(name) } }), 'login')).accessToken;

const PLAN = {
  version: '6.0', generatedFor: 'BATCH-07', provider: 'none (complimentary guest tickets; no payments, no refunds)',
  accounts: { organizer: organizerEmail, admin: adminEmail, holders },
  events: ['DS6-EVT-A live gate (PUBLISHED)', 'DS6-EVT-B second gate (PUBLISHED)', 'DS6-EVT-C cancelled after one admission'],
  devices: ['DS6-DEV-1 event-scoped to A (ACTIVE, demo key in private file)', 'DS6-DEV-2 global (ACTIVE, demo key in private file)', 'DS6-DEV-3 event-scoped to A (REVOKED after use)', 'DS6-DEV-4 event-scoped to B (ACTIVE)'],
  scenarios: {
    'DS6-01': 'A: single-entry ticket admitted once (ACCEPTED entry 1)',
    'DS6-02': 'A: two-entry ticket, first entry used (ACCEPTED 1/2), one entry left for the demo',
    'DS6-03': 'A: single-entry ticket admitted, then re-scanned at the global gate (DUPLICATE)',
    'DS6-04': 'A: four unused single-entry tickets, ready for live demos A/B/E',
    'DS6-05': 'A: DEV-3 admits one ticket, is revoked, then a scan is refused (DEVICE_REVOKED); accepted history kept',
    'DS6-06': 'B ticket scanned at A-scoped DEV-1 (WRONG_EVENT)',
    'DS6-07': 'C: one admission, event cancelled, re-scan of that ticket and a fresh ticket (EVENT_CANCELLED)',
    'DS6-08': 'invalid QR at DEV-1 (INVALID_SIGNATURE)',
    'DS6-09': 'replay of the DS6-01 scan with the same identifier (same result, no extra row)',
  },
  expectedDeltas: { events: 3, ticket_types: 6, tickets: 11, checkin_devices: 4, checkin_records: 11, checkin_accepted: 5, payments: 0, reservations: 0, voided_tickets: 0, financial_cases: 0 },
};

if (mode === 'dry-run') {
  console.log(JSON.stringify({ mode, plan: PLAN, liveBaseline: counts(), protectedPayment: protectedState() }, null, 2));
  process.exit(0);
}

if (mode === 'validate') {
  const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  const organizer = await login(organizerEmail, 'SEED_ORGANIZER_PASSWORD');
  const results = [];
  const eq = (name, actual, expected) => { const ok = JSON.stringify(actual) === JSON.stringify(expected); results.push({ name, ok, actual, expected }); console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${ok ? '' : `  actual=${JSON.stringify(actual)} expected=${JSON.stringify(expected)}`}`); };
  const hist = async (eventId, outcome) => (await must(http(TICKETING, `/api/checkin/events/${eventId}/records?size=1${outcome ? `&outcome=${outcome}` : ''}`, { token: organizer }), 'history')).total;
  const [a, b, c] = manifest.events;
  eq('EVT-A ACCEPTED', await hist(a, 'ACCEPTED'), 4); eq('EVT-A DUPLICATE', await hist(a, 'DUPLICATE'), 1);
  eq('EVT-A DEVICE_REVOKED', await hist(a, 'DEVICE_REVOKED'), 1);
  eq('EVT-B WRONG_EVENT (recorded under the ticket event)', await hist(b, 'WRONG_EVENT'), 1); eq('EVT-B ACCEPTED', await hist(b, 'ACCEPTED'), 0); eq('EVT-C ACCEPTED', await hist(c, 'ACCEPTED'), 1); eq('EVT-C EVENT_CANCELLED', await hist(c, 'EVENT_CANCELLED'), 2);
  const now = counts();
  // Dataset v6.0 itself creates no payment or reservation. Orders placed later by the BATCH-07 closure purchase spec
  // (tests/batch07-purchase.live.spec.mjs: real FREE/MOCK checkout on disposable LIVE-B07-BUY-* events) are attributed to that fixture
  // by event name and subtracted, so any OTHER payment/reservation change is still caught.
  const buy = psql(`SELECT (SELECT count(*) FROM payment_requests p WHERE p.reservation_id IN (SELECT t.reservation_id FROM tickets t JOIN events e ON e.event_id=t.event_id WHERE e.name LIKE 'LIVE-B07-BUY-%')),
    (SELECT count(DISTINCT t.reservation_id) FROM tickets t JOIN events e ON e.event_id=t.event_id WHERE e.name LIKE 'LIVE-B07-BUY-%' AND t.reservation_id IS NOT NULL);`).split('|').map(Number);
  console.log(`info  closure purchase fixture (LIVE-B07-BUY-*): payments=${buy[0]} reservations=${buy[1]} (attributed, not dataset v6)`);
  const attributed = { payments: buy[0], reservations: buy[1], voided_tickets: 0, financial_cases: 0 };
  for (const k of ['payments', 'reservations', 'voided_tickets', 'financial_cases']) eq(`delta ${k} since baseline (excluding LIVE-B07-BUY-* fixtures)`, now[k] - manifest.baseline[k] - attributed[k], 0);
  eq('protected payment unchanged', protectedState(), manifest.protectedPayment);
  const ok = results.every((r) => r.ok);
  console.log(`\nvalidate: ${results.filter((r) => r.ok).length}/${results.length} passed`);
  process.exit(ok ? 0 : 1);
}

// ----------------------------------------------------------------------------------------------------- apply
if (fs.existsSync(manifestPath) && process.argv[3] !== '--another-copy') throw new Error('seed-manifest-v6.json exists: Dataset v6.0 was already applied (pass --another-copy to create an additional, separately named copy)');
const baseline = counts(), protectedBefore = protectedState();
const organizer = await login(organizerEmail, 'SEED_ORGANIZER_PASSWORD'), admin = await login(adminEmail, 'SEED_ADMIN_PASSWORD');
const holderTokens = new Map();
const holderToken = async (email) => { if (!holderTokens.has(email)) holderTokens.set(email, await login(email, 'SEED_USER_PASSWORD')); return holderTokens.get(email); };
const day = 86400000, tag = `DS6 ${new Date().toISOString().slice(0, 10)}`;
const created = { events: [], ticketTypes: [], tickets: [], devices: [] };

async function event(label) {
  const e = await must(http(TICKETING, '/api/event', { method: 'POST', token: organizer, body: { name: `[${tag}] ${label}`, venue: 'Dataset v6.0 gate', description: 'Standard Dataset v6.0 check-in fixture.', startsAt: new Date(Date.now() + 2 * day).toISOString(), endsAt: new Date(Date.now() + 3 * day).toISOString(), status: 'PUBLISHED' } }), 'event');
  created.events.push(e.eventId);
  const type = async (name, maxEntries) => { const t = await must(http(TICKETING, `/api/event/${e.eventId}/ticket-types`, { method: 'POST', token: organizer, body: { name, priceCents: 0, quota: 50, validFrom: new Date(Date.now() - 600000).toISOString(), validUntil: new Date(Date.now() + 3 * day).toISOString(), maxEntries, bundleSize: 1 } }), 'type'); created.ticketTypes.push(t.ticketTypeId); return t.ticketTypeId; };
  return { id: e.eventId, single: await type('DS6 Single entry', 1), double: await type('DS6 Two entries', 2) };
}
async function issue(ev, typeId, count) {
  const out = [];
  for (let i = 0; i < count; i++) {
    const holder = holders[i % holders.length];
    const [g] = await must(http(TICKETING, `/api/manage/events/${ev.id}/guests`, { method: 'POST', token: organizer, body: { ticketTypeId: typeId, guests: [{ name: `DS6 guest ${created.tickets.length + 1}`, email: holder }] } }), 'invite');
    const full = await must(http(TICKETING, `/api/ticket/${g.ticketId}`, { token: await holderToken(holder) }), 'ticket');
    if (!full.qrPayload) throw new Error('holder QR not disclosed');
    created.tickets.push(g.ticketId); out.push({ id: g.ticketId, qr: full.qrPayload });
  }
  return out;
}
const device = async (label, eventId) => { const d = await must(http(TICKETING, '/api/checkin/devices', { method: 'POST', token: eventId ? organizer : admin, body: { label: `[${tag}] ${label}`, eventId } }), 'device'); created.devices.push(d.deviceId); return { id: d.deviceId, key: d.apiKey, label }; };
const scan = (dev, qr, id = randomUUID(), at = new Date().toISOString()) => http(TICKETING, '/api/checkin', { method: 'POST', key: dev.key, body: { qrPayload: qr, idempotencyKey: id, clientCheckinAt: at } });
const expect = (what, r, outcome) => { if (r.status !== 200 || r.json.outcome !== outcome) throw new Error(`${what}: expected ${outcome}, got HTTP ${r.status} ${r.json?.outcome}`); console.log(`ok  ${what} -> ${outcome}`); };

const A = await event('DS6-EVT-A live gate'), B = await event('DS6-EVT-B second gate'), C = await event('DS6-EVT-C cancelled');
const dev1 = await device('DS6-DEV-1', A.id), dev2 = await device('DS6-DEV-2 global', null), dev3 = await device('DS6-DEV-3', A.id), dev4 = await device('DS6-DEV-4', B.id);
const singles = await issue(A, A.single, 7), doubles = await issue(A, A.double, 1), foreign = await issue(B, B.single, 1), doomed = await issue(C, C.single, 2);

const t01 = singles.shift(); const id01 = randomUUID(), at01 = new Date().toISOString();
expect('DS6-01', await scan(dev1, t01.qr, id01, at01), 'ACCEPTED');
expect('DS6-02', await scan(dev1, doubles[0].qr), 'ACCEPTED');
const t03 = singles.shift(); expect('DS6-03 admit', await scan(dev1, t03.qr), 'ACCEPTED'); expect('DS6-03 re-scan', await scan(dev2, t03.qr), 'DUPLICATE');
const t05 = singles.shift(); expect('DS6-05 admit at DEV-3', await scan(dev3, t05.qr), 'ACCEPTED');
await must(http(TICKETING, `/api/checkin/devices/${dev3.id}/revoke`, { method: 'PATCH', token: organizer, body: {} }), 'revoke');
expect('DS6-05 revoked', await scan(dev3, singles[0].qr), 'DEVICE_REVOKED');
expect('DS6-06', await scan(dev1, foreign[0].qr), 'WRONG_EVENT');
expect('DS6-08', await scan(dev1, `${singles[0].qr}tampered`), 'INVALID_SIGNATURE');
expect('DS6-09 replay', await scan(dev1, t01.qr, id01, at01), 'ACCEPTED');
expect('DS6-07 admit', await scan(dev2, doomed[0].qr), 'ACCEPTED');
await must(http(TICKETING, `/api/event/${C.id}`, { method: 'PATCH', token: organizer, body: { status: 'CANCELLED', cancelReason: 'Dataset v6.0 fixture: cancelled-event scenario' } }), 'cancel');
expect('DS6-07 re-scan', await scan(dev2, doomed[0].qr), 'EVENT_CANCELLED'); expect('DS6-07 fresh', await scan(dev2, doomed[1].qr), 'EVENT_CANCELLED');
// DS6-04: the remaining unused single-entry tickets stay untouched (four, in A).
const after = counts(), protectedAfter = protectedState();
const delta = Object.fromEntries(Object.keys(after).map((k) => [k, after[k] - baseline[k]]));
fs.mkdirSync(evidence, { recursive: true }); fs.mkdirSync(path.dirname(privatePath), { recursive: true });
fs.writeFileSync(privatePath, JSON.stringify({ note: 'LOCAL ONLY - git-ignored. Demo device credentials for Dataset v6.0.', devices: { 'DS6-DEV-1 (event A)': dev1.key, 'DS6-DEV-2 (global)': dev2.key, 'DS6-DEV-4 (event B)': dev4.key } }, null, 2));
const manifest = { version: '6.0', appliedAt: new Date().toISOString(), plan: PLAN, events: [A.id, B.id, C.id], ticketTypes: created.ticketTypes, tickets: created.tickets, devices: created.devices,
  unusedTicketsEventA: singles.map((t) => t.id), baseline, after, delta, protectedPayment: protectedBefore, protectedPaymentAfter: protectedAfter };
fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2));
console.log('\nDB delta:', JSON.stringify(delta), '\nprotected payment unchanged:', protectedBefore === protectedAfter);
console.log(`manifest: ${path.relative(root, manifestPath)} (no keys, no QR) | demo keys: ${path.relative(root, privatePath)} (ignored)`);
