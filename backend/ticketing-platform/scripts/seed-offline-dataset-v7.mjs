#!/usr/bin/env node
// BATCH-08 Offline Dataset v7.0 (additive, offline-specific). Fixtures are created ONLY through the public application APIs of an ISOLATED stack:
// events, ticket types, guest tickets, devices, offline designations/snapshots, real online scans, real synchronisation requests, manual void,
// device revocation, expiry and the administrator recovery import. It never writes SQL, never fabricates ACCEPTED rows or audit history: every
// outcome in the data was decided by the server's own rules, and the audit history is whatever the real services recorded for those calls.
//
//   node backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs dry-run  --web http://localhost:56173 --env <stack.env>
//   node backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs apply    --web http://localhost:56173 --env <stack.env>
//   node backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs validate --web http://localhost:56173 --env <stack.env>
//
// SAFETY: it refuses a Development target (ports 5173, 8087, 8091, 5436, 5437) and applies nothing unless the target web port is >= 56000
// (the qa-b08-live stack, scripts/qa-b08-live.ps1). Device keys are written ONLY to .local/runtime/dataset-v7-demo-devices.private.json
// (git-ignored); the committed manifest holds ids and counts, never keys, tokens or QR payloads.
//
// "Pending observations" live on a scanner, not on the server: they are produced in a browser queue by the Offline Scanner Lab
// (scripts/scanner-lab/offline-lab.mjs pending). The server-side states (synchronised, conflicting, recovered-for-review, after-authority) are seeded here.
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const argv = process.argv.slice(2);
const mode = argv[0] || 'dry-run';
if (!['dry-run', 'apply', 'validate'].includes(mode)) throw new Error('mode must be dry-run | apply | validate');
const opt = (n, d) => { const i = argv.indexOf(`--${n}`); return i >= 0 && argv[i + 1] ? argv[i + 1] : d; };
// Development target (BATCH-08 Owner authorization): explicit `--target dev --owner-authorized`; the web port must be exactly 5173. Everything is created
// through the public APIs; nothing existing is read for modification, overwritten or deleted. The isolated QA stack keeps the original guard.
const DEV = opt('target', 'isolated') === 'dev';
if (DEV && (mode === 'apply') && !argv.includes('--owner-authorized')) throw new Error('--target dev apply needs --owner-authorized (Project Owner authorization for BATCH-08 Dev deployment)');
const WEB = opt('web', DEV ? 'http://localhost:5173' : 'http://localhost:56173').replace(/\/$/, '');
const port = Number(new URL(WEB).port || 80);
if (DEV ? port !== 5173 : ([5173, 5174, 8087, 8091, 5436, 5437].includes(port) || port < 56000)) throw new Error(`refusing ${WEB}: ${DEV ? 'the Dev target must be http://localhost:5173' : 'not an isolated qa-b08-live stack (port must be >= 56000)'}`);
const envFile = opt('env', path.join(process.env.TEMP || '/tmp', 'qa-b08', 'stack.env'));
const envText = DEV ? '' : fs.readFileSync(envFile, 'utf8');
const setting = (n) => envText.match(new RegExp(`^${n}=(.*)$`, 'm'))?.[1].trim() || '';
const manifestPath = path.join(root, 'docs', 'qa', 'batch-08', 'evidence', 'dataset', DEV ? 'seed-manifest-v7-dev.json' : 'seed-manifest-v7.json');
const privatePath = path.join(root, '.local', 'runtime', DEV ? 'dataset-v7-dev-devices.private.json' : 'dataset-v7-demo-devices.private.json');
const TAG = 'DATASET-V7';

async function http(route, { method = 'GET', token, key, body } = {}) {
  for (let attempt = 0; attempt < 8; attempt++) {
    const headers = {}; if (token) headers.Authorization = `Bearer ${token}`; if (key) headers['X-Device-Key'] = key; if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(`${WEB}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
    if (r.status === 429) { await new Promise((res) => setTimeout(res, 400 * (attempt + 1))); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
    return { status: r.status, json };
  }
  throw new Error('rate limited');
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 200)}`); return r.json; };
const pg = () => DEV ? 'postgres' : execFileSync('docker', ['ps', '--filter', 'label=com.docker.compose.project=qa-b08-live', '--filter', 'label=com.docker.compose.service=postgres', '--format', '{{.Names}}']).toString().trim();
const sql = (q) => execFileSync('docker', ['exec', '-e', `PGPASSWORD=${setting('POSTGRES_ADMIN_PASSWORD') || setting('IDENTITY_DB_PASSWORD')}`, pg(), 'psql', '-U', 'postgres', '-d', 'ticketing_platform', '-tA', '-F', '|', '-c', q]).toString().trim();

// Demo-quality presentation for Dev (names are labels only; every business rule is still decided by the server).
const SHOW = { A: ['Đêm nhạc Sài Gòn 2027 - Cổng A (offline)', 'Nhà hát Hòa Bình, TP.HCM', 'Cổng soát vé hoạt động offline: thiết bị đang giữ quyền soát vé offline còn hiệu lực.'],
  B: ['Hội thảo Công nghệ Đà Nẵng - Cổng B (hết hạn offline)', 'Trung tâm Hội nghị Ariyana, Đà Nẵng', 'Quyền soát vé offline đã hết hạn; dữ liệu gửi muộn được đối soát theo mốc thời gian.'],
  C: ['Lễ hội Ẩm thực Hà Nội - Cổng C (chỉ online)', 'Công viên Thống Nhất, Hà Nội', 'Cổng chỉ soát vé trực tuyến, không dùng quyền offline.'],
  D: ['Giải chạy Hồ Tây - Cổng D (thiết bị bị thu hồi)', 'Hồ Tây, Hà Nội', 'Thiết bị đã bị thu hồi; hàng đợi offline được quản trị viên khôi phục để xem xét.'],
  E: ['Triển lãm Nghệ thuật Huế - Cổng E (chuyển nhượng)', 'Đại Nội Huế, Thừa Thiên Huế', 'Có vé đã chuyển nhượng, vé đã vô hiệu trước khi đăng ký thiết bị, và vé đã vào cổng online.'] };
const GUESTS = ['Nguyễn Minh Anh', 'Trần Quốc Bảo', 'Lê Thu Hà', 'Phạm Gia Huy', 'Võ Thanh Mai', 'Đặng Hoàng Long'];
const PLAN = [
  { code: 'A', name: 'Offline gate A (active authority)', devices: ['offline-active'], tickets: 6, voidTicket: 5, note: 'ACTIVE authority, synchronised + conflicting + after-authority observations' },
  { code: 'B', name: 'Offline gate B (expired authority)', devices: ['offline-expired'], tickets: 3, note: 'authority EXPIRED; late delivery before/after the boundary' },
  { code: 'C', name: 'Online-only gate C', devices: ['online-only'], tickets: 3, note: 'no offline authority; a previously admitted ticket and a wrong-event ticket' },
  { code: 'D', name: 'Revoked device gate D', devices: ['offline-revoked'], tickets: 3, note: 'device revoked; queue recovered for review, closed by cessation (E2)' },
  { code: 'E', name: 'Transfer and previously-admitted gate E', devices: ['offline-active', 'online-peer'], tickets: 3, purchased: 1, voidTicket: 0, note: 'ticket transferred and ticket voided BEFORE device registration (D-15); a ticket admitted online is then claimed offline' },
];
if (mode === 'dry-run') { console.log(JSON.stringify({ web: WEB, plan: PLAN, note: 'dry-run: nothing was sent' }, null, 2)); process.exit(0); }

const admin = must(await http('/api/user/login', { method: 'POST', body: { email: 'admin@ticketing.local', password: 'Admin@12345' } }), 'admin login').accessToken;
const holderEmail = `${TAG.toLowerCase()}-holder-${Date.now()}@example.test`;

if (mode === 'validate') {
  const m = JSON.parse(fs.readFileSync(manifestPath, 'utf8')); const problems = [];
  const one = (q) => sql(q);
  for (const e of m.events) {
    if (one(`SELECT count(*) FROM offline_designations WHERE event_id='${e.eventId}' AND state<>'CLOSED'`) > '1') problems.push(`${e.code}: more than one open authority`);
    if (one(`SELECT count(*) FROM (SELECT ticket_id FROM checkin_records WHERE event_id='${e.eventId}' AND outcome='ACCEPTED' GROUP BY ticket_id HAVING count(*) > 1) x`) !== '0') problems.push(`${e.code}: ticket admitted beyond maxEntries`);
    if (one(`SELECT count(*) FROM offline_observations o JOIN checkin_records c ON c.id=o.checkin_record_id WHERE o.event_id='${e.eventId}' AND (c.device_id<>o.device_id OR c.event_id<>o.event_id OR c.idempotency_key<>o.idempotency_key)`) !== '0') problems.push(`${e.code}: observation linked to a foreign record`);
    if (one(`SELECT count(*) FROM offline_observations WHERE event_id='${e.eventId}' AND reconciliation_status IN ('AFTER_AUTHORITY','RECOVERED_FOR_REVIEW') AND checkin_record_id IS NOT NULL`) !== '0') problems.push(`${e.code}: an unauthorised/recovered claim became an admission`);
    if (one(`SELECT count(*) FROM offline_designations WHERE event_id='${e.eventId}' AND state='CLOSED' AND resolution NOT IN ('RECONCILED','CESSATION')`) !== '0') problems.push(`${e.code}: closed without resolution`);
  }
  for (const e of m.events.filter((x) => x.transferredOldTicketId)) {
    if (one(`SELECT status FROM tickets WHERE ticket_id='${e.transferredOldTicketId}'`) !== 'TRANSFERRED') problems.push(`${e.code}: old ticket is not TRANSFERRED`);
    if (one(`SELECT count(*) FROM offline_snapshot_denied d JOIN offline_snapshots s USING (snapshot_id) JOIN offline_designations x USING (designation_id) WHERE x.event_id='${e.eventId}' AND d.ticket_id='${e.transferredOldTicketId}'`) === '0') problems.push(`${e.code}: transferred ticket missing from the snapshot deny list`);
    if (one(`SELECT count(*) FROM tickets WHERE source='TRANSFER' AND ticket_id='${e.transferredNewTicketId}' AND status='ISSUED'`) !== '1') problems.push(`${e.code}: receiver ticket is not an ISSUED transfer ticket`);
  }
  for (const e of m.events.filter((x) => x.voidedTicketId)) {
    if (one(`SELECT count(*) FROM checkin_records WHERE ticket_id='${e.voidedTicketId}' AND outcome='ACCEPTED'`) !== '0') problems.push(`${e.code}: a voided ticket was admitted`);
    if (one(`SELECT count(*) FROM voided_tickets WHERE ticket_id='${e.voidedTicketId}'`) === '0') problems.push(`${e.code}: voided ticket not in voided_tickets`);
  }
  // every claim has its centralised-audit source fact in the real ledger (written by the services, never by this script)
  for (const e of m.events.filter((x) => x.designationId)) {
    const claims = Number(one(`SELECT count(*) FROM offline_observations WHERE designation_id='${e.designationId}' AND reconciliation_status <> 'RECOVERED_FOR_REVIEW'`));
    const facts = Number(one(`SELECT count(*) FROM audit_source_event WHERE envelope->>'action'='LOCAL_PROVISIONAL_ADMISSION_OBSERVED' AND envelope->'metadata'->>'designation_id'='${e.designationId}'`));
    if (claims !== facts) problems.push(`${e.code}: ${claims} synchronised claims but ${facts} OBSERVED audit facts`);
  }
  const counts = { observations: Number(one(`SELECT count(*) FROM offline_observations WHERE event_id IN (${m.events.map((e) => `'${e.eventId}'`).join(',')})`)), records: Number(one(`SELECT count(*) FROM checkin_records WHERE event_id IN (${m.events.map((e) => `'${e.eventId}'`).join(',')})`)) };
  if (counts.observations !== m.expected.observations || counts.records !== m.expected.records) problems.push(`counts differ from the manifest: ${JSON.stringify(counts)} vs ${JSON.stringify(m.expected)}`);
  console.log(JSON.stringify({ result: problems.length ? 'FAIL' : 'PASS', problems, counts }, null, 2)); process.exit(problems.length ? 1 : 0);
}

// ------------------------------------------------------------------ apply
if (fs.existsSync(manifestPath) && JSON.parse(fs.readFileSync(manifestPath, 'utf8')).web === WEB) throw new Error('dataset v7 already applied to this stack (manifest exists); validate it, or recreate the isolated stack');
if (DEV) { const names = Object.values(SHOW).map((v) => `'${v[0]}'`).join(','); if (sql(`SELECT count(*) FROM events WHERE name IN (${names})`) !== '0') throw new Error('Dev already holds Dataset v7 events (same names): refusing to duplicate; run validate'); }
const holderPassword = 'Qa!V7-' + randomUUID().slice(0, 12);
await http('/api/user/register', { method: 'POST', body: { email: holderEmail, password: holderPassword, fullName: `${TAG} holder` } });
const holder = must(await http('/api/user/login', { method: 'POST', body: { email: holderEmail, password: holderPassword } }), 'holder login').accessToken;
const receiverEmail = `${TAG.toLowerCase()}-receiver-${Date.now()}@example.test`;
await http('/api/user/register', { method: 'POST', body: { email: receiverEmail, password: holderPassword, fullName: `${TAG} receiver` } });
const receiver = must(await http('/api/user/login', { method: 'POST', body: { email: receiverEmail, password: holderPassword } }), 'receiver login').accessToken;
const stamp = Date.now(); const privateDevices = []; const events = []; const iso = (ms) => new Date(Date.now() + ms).toISOString();

async function makeEvent(p) {
  const event = must(await http('/api/event', { method: 'POST', token: admin, body: { name: DEV ? SHOW[p.code][0] : `${TAG} ${p.name} ${stamp}`, venue: DEV ? SHOW[p.code][1] : 'Offline dataset v7', description: DEV ? SHOW[p.code][2] : 'Disposable offline fixture.', startsAt: iso(864e5), endsAt: iso(2 * 864e5), status: 'PUBLISHED' } }), 'event');
  const type = must(await http(`/api/event/${event.eventId}/ticket-types`, { method: 'POST', token: admin, body: { name: DEV ? `Vé mời - Cổng ${p.code}` : `${TAG} ${p.code} T`, priceCents: 0, quota: 40, validFrom: iso(-6e5), validUntil: iso(2 * 864e5), maxEntries: 1, bundleSize: 1 } }), 'type');
  const tickets = [];
  for (let i = 0; i < p.tickets; i++) {
    const [g] = must(await http(`/api/manage/events/${event.eventId}/guests`, { method: 'POST', token: admin, body: { ticketTypeId: type.ticketTypeId, guests: [{ name: DEV ? GUESTS[i % GUESTS.length] : `${TAG} ${p.code}${i}`, email: holderEmail }] } }), 'invite');
    tickets.push({ id: g.ticketId, qr: must(await http(`/api/ticket/${g.ticketId}`, { token: holder }), 'ticket').qrPayload });
  }
  let transferred = null;
  if (p.purchased) {
    // a FREE (MOCK) purchase by holder A, transferred to holder B, both through the public API and BEFORE any device exists (D-15 blocks transfer afterwards)
    // a reservation needs a VERIFIED e-mail: on Dev the buyer is the (verified) administrator account, the receiver is a freshly registered account
    const buyer = DEV ? admin : holder; const buyerEmail = DEV ? 'admin@ticketing.local' : holderEmail;
    const r = must(await http(`/api/ticket-types/${type.ticketTypeId}/reservations`, { method: 'POST', token: buyer, body: { quantity: 1, holderName: DEV ? 'Quản trị viên (người mua)' : `${TAG} buyer`, holderEmail: buyerEmail } }), 'reserve');
    must(await http('/api/payment/requests', { method: 'POST', token: buyer, body: { reservationId: r.reservationId } }), 'pay');
    for (let i = 0; i < 30; i++) { const t = (await http(`/api/ticket/${r.tickets[0].ticketId}`, { token: buyer })).json; if (t?.status === 'ISSUED') break; await new Promise((res) => setTimeout(res, 1000)); } // issuance is asynchronous (Kafka)
    const tr = must(await http(`/api/ticket/${r.tickets[0].ticketId}/transfer`, { method: 'POST', token: buyer, body: { toEmail: receiverEmail, holderName: DEV ? 'Hoàng Anh Tuấn (người nhận)' : `${TAG} receiver` } }), 'transfer');
    let newTicket = null;
    for (let i = 0; i < 20 && !newTicket; i++) { const t = (await http(`/api/ticket/${tr.newTicketId}`, { token: receiver })).json; if (t?.qrPayload) newTicket = { id: tr.newTicketId, qr: t.qrPayload }; else await new Promise((res) => setTimeout(res, 1000)); }
    if (!newTicket) throw new Error('transferred ticket was not issued');
    transferred = { oldId: tr.oldTicketId, ticket: newTicket };
  }
  // D-15: once any gate device exists for the event, a void cannot establish usage (USAGE_UNCERTAIN), so the manual void precedes device registration
  if (p.voidTicket !== undefined) must(await http(`/api/ticket/${tickets[p.voidTicket].id}/status`, { method: 'PATCH', token: admin, body: { status: 'VOID', reason: `${TAG} voided before the device exists` } }), 'void');
  const devices = [];
  for (const kind of p.devices) {
    const device = must(await http('/api/checkin/devices', { method: 'POST', token: admin, body: { eventId: event.eventId, label: `${TAG} ${p.code} ${kind}` } }), 'device');
    privateDevices.push({ code: p.code, kind, deviceId: device.deviceId, key: device.apiKey });
    devices.push({ id: device.deviceId, key: device.apiKey, kind });
  }
  return { p, eventId: event.eventId, tickets, transferred, device: devices[0], peer: devices[1] ?? null };
}
const designate = async (e) => { const d = must(await http('/api/checkin/offline/designations', { method: 'POST', token: admin, body: { eventId: e.eventId, deviceId: e.device.id } }), 'designate'); e.designationId = d.designationId; e.epoch = d.epoch; return d; };
const activate = async (e) => must(await http(`/api/checkin/offline/designations/${e.designationId}/activate`, { method: 'POST', token: admin }), 'activate');
const item = (t, seq, decision, kind, at, key = randomUUID()) => ({ idempotencyKey: key, seq, kind, localDecision: decision, localReason: 'DATASET_V7', qrPayload: t.qr, clientCheckinAt: at.toISOString() });
const sync = (e, items, closing = false) => http('/api/checkin/offline/sync', { method: 'POST', key: e.device.key, body: { batchId: randomUUID(), designationId: e.designationId, authorityEpoch: e.epoch, closing, items } });
const scanOnline = (e, t) => http('/api/checkin', { method: 'POST', key: e.device.key, body: { qrPayload: t.qr, idempotencyKey: randomUUID(), clientCheckinAt: new Date().toISOString() } });
const ago = (s) => new Date(Date.now() - s * 1000);

const [A, B, C, D] = [];
for (const p of PLAN) events.push(await makeEvent(p));
const [eA, eB, eC, eD, eE] = events;

// A: ACTIVE authority. synchronised admission + deny + an identity conflict; a ticket voided before the snapshot (denied locally).
await designate(eA); await activate(eA);
const rA = must(await sync(eA, [item(eA.tickets[0], 1, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(300)), item(eA.tickets[1], 2, 'PROVISIONAL_DENY', 'OBSERVATION', ago(290)), item(eA.tickets[5], 3, 'PROVISIONAL_DENY', 'OBSERVATION', ago(280))]), 'sync A');
// one ACCEPTED; the deny observations (incl. the pre-snapshot void) are claims only
const conflictKey = rA.items[0].idempotencyKey;
const conflict = await sync(eA, [{ ...item(eA.tickets[2], 4, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(270)), idempotencyKey: conflictKey }]); // same key, different ticket: identity conflict, stores nothing
// B: expired authority; one claim before the boundary (reconciled), one after (NOT_AUTHORIZED, AFTER_AUTHORITY)
await designate(eB); await activate(eB);
must(await http(`/api/checkin/offline/designations/${eB.designationId}/expire`, { method: 'POST', token: admin }), 'expire');
const rB = must(await sync(eB, [item(eB.tickets[0], 1, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(120)), item(eB.tickets[1], 2, 'PROVISIONAL_ADMIT', 'ADMISSION', new Date(Date.now() + 90000))]), 'sync B');

// C: online-only: a previously admitted ticket (real online scan) and a genuine ticket of another event presented at this gate
await scanOnline(eC, eC.tickets[0]); await scanOnline(eC, eC.tickets[0]); await scanOnline(eC, eA.tickets[3]);
// D: revoked device; its queue is recovered by an administrator for review (never an admission) and closed by cessation
await designate(eD); await activate(eD);
const queue = [item(eD.tickets[0], 1, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(200)), item(eD.tickets[1], 2, 'PROVISIONAL_DENY', 'OBSERVATION', ago(190))];
must(await http(`/api/checkin/devices/${eD.device.id}/revoke`, { method: 'PATCH', token: admin }), 'revoke device');
const refused = await sync(eD, queue);
must(await http(`/api/checkin/offline/designations/${eD.designationId}/recovery-import`, { method: 'POST', token: admin, body: { items: queue } }), 'recovery');
must(await http(`/api/checkin/offline/designations/${eD.designationId}/revoke`, { method: 'POST', token: admin }), 'revoke authority');
must(await http(`/api/checkin/offline/designations/${eD.designationId}/close`, { method: 'POST', token: admin, body: { evidenceKind: 'E2', evidenceRef: `${TAG} recovered queue reviewed` } }), 'close');

// E: ticket transferred and ticket voided before the device existed. The offline device (snapshot cut after both) denies the dead tickets locally; a stale
// device that nevertheless claims the TRANSFERRED ticket gets the server's own TICKET_VOIDED decision; a ticket already admitted ONLINE by the peer gate is
// claimed again offline and the engine refuses the second entry. Nothing here is written by SQL.
const online = await scanOnline({ device: eE.peer }, eE.tickets[1]);                                      // admitted online by the peer gate (a real engine record)
await designate(eE); await activate(eE);
const rE = must(await sync(eE, [
  item(eE.transferred.ticket, 1, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(150)),                               // the receiver's valid ticket -> ACCEPTED
  item(eE.tickets[0], 2, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(140)),                                        // voided before the snapshot, stale claim -> server decides
  item(eE.tickets[1], 3, 'PROVISIONAL_ADMIT', 'ADMISSION', ago(130)),                                        // already admitted online -> the engine refuses the second entry
]), 'sync E');
fs.mkdirSync(path.dirname(manifestPath), { recursive: true }); fs.mkdirSync(path.dirname(privatePath), { recursive: true });
fs.writeFileSync(privatePath, JSON.stringify({ web: WEB, devices: privateDevices, holder: { email: holderEmail } }, null, 2));
fs.writeFileSync(manifestPath, JSON.stringify({ dataset: 'offline-v7.0', web: WEB, generatedFor: DEV ? 'Development (Owner-authorized BATCH-08 deployment)' : 'isolated qa-b08-live stack only', createdAt: new Date().toISOString(),
  events: events.map((e) => ({ code: e.p.code, name: e.p.name, eventId: e.eventId, deviceId: e.device.id, transferredOldTicketId: e.transferred?.oldId ?? null, transferredNewTicketId: e.transferred?.ticket.id ?? null, voidedTicketId: e.p.voidTicket === undefined ? null : e.tickets[e.p.voidTicket].id, designationId: e.designationId ?? null, tickets: e.tickets.length, note: e.p.note })),
  results: { syncA: rA.items.map((i) => `${i.status}/${i.outcome ?? i.error}`), identityConflictHttp: conflict.status, identityConflictItem: conflict.json?.items?.[0]?.error ?? null, syncB: rB.items.map((i) => `${i.status}/${i.outcome ?? i.error}`), syncE: rE.items.map((i) => `${i.status}/${i.outcome ?? i.error}`), onlineE: online.status, revokedBatchHttp: refused.status },
  expected: { observations: Number(sql(`SELECT count(*) FROM offline_observations WHERE event_id IN (${events.map((e) => `'${e.eventId}'`).join(',')})`)), records: Number(sql(`SELECT count(*) FROM checkin_records WHERE event_id IN (${events.map((e) => `'${e.eventId}'`).join(',')})`)) },
  limitations: ['pending observations exist only in a scanner browser queue (offline-lab pending)', 'financial restrictions: manual void before the snapshot; a void during an ACTIVE authority is refused by design; refunds/transfers are not seeded here', 'device keys are in the git-ignored private file only'] }, null, 2));
console.log(`Dataset v7 applied to ${WEB}: ${events.length} events, ${privateDevices.length} devices; manifest ${path.relative(root, manifestPath)}`);
