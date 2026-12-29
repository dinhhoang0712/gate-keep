#!/usr/bin/env node
// Mobile hardware test data (MV-00..MV-20). ADDITIVE and labelled "MV-<date>"; created only through the public application APIs
// (no SQL, no mocks). Default mode is dry-run: it prints the plan and touches nothing.
//
//   node scripts/mobile/mobile-prepare.mjs                       # dry-run (plan only)
//   node scripts/mobile/mobile-prepare.mjs apply --owner-authorized --event <eventId>   # EXISTING Dev event: creates ONLY devices + offline authority (no event/ticket/user)
//   node scripts/mobile/mobile-prepare.mjs apply --owner-authorized [--suffix b]   # --suffix: a NEW label when an earlier set exists
//   node scripts/mobile/mobile-prepare.mjs validate              # read-only check of the prepared set against the server
//   node scripts/mobile/mobile-prepare.mjs sheet                 # rebuild the private QR sheet from the private data file (no server call)
//   node scripts/mobile/mobile-prepare.mjs admin <action> <deviceName>   # Owner controls during MV tests (see actions below)
//   node scripts/mobile/mobile-prepare.mjs cleanup --owner-authorized    # NON-destructive: revoke MV devices + authorities. Deletes nothing.
//   node scripts/mobile/mobile-prepare.mjs status
// Prefer scripts/mobile/mobile-prepare.ps1: it asks for the ADMIN password with a hidden prompt (never in chat, history or files).
//
// Credentials: an ADMIN account from the environment (MV_ADMIN_EMAIL / MV_ADMIN_PASSWORD); nothing is hard-coded and nothing is printed.
// No new user is registered: the admin is also the ticket holder, so its token reads the QR payloads.
// Private output (git-ignored, contains device keys and QR payloads - never share, never commit):
//   .local/runtime/mobile/mobile-test-data.private.json   and   .local/runtime/mobile/mobile-sheet.private.html
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';

// Errors go to STDOUT (PowerShell 5.1 hides a native command's stderr in some hosts). Messages never contain credentials.
for (const ev of ['uncaughtException', 'unhandledRejection']) process.on(ev, (e) => { console.log(`ERROR: ${e?.message || e}`); process.exit(1); });
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const argv = process.argv.slice(2);
const mode = ['apply', 'admin', 'status', 'validate', 'sheet', 'cleanup'].includes(argv[0]) ? argv[0] : 'dry-run';
const opt = (n, d) => { const i = argv.indexOf(`--${n}`); return i >= 0 && argv[i + 1] ? argv[i + 1] : d; };
const WEB = opt('web', 'http://localhost:5173').replace(/\/$/, '');
// 2 shared tickets (MV-14, two phones) + one 60-ticket block per environment, so one environment's scans never turn another's into DUPLICATE.
const BLOCK = Number(opt('block', 60)), SHARED = 2;
const EXISTING = opt('event', ''); // existing-event mode: real Dev tickets; their QR is shown only to their holder (owner account), never exposed by the admin API
const DAY = new Date().toISOString().slice(0, 10);
const TAG = `MV-${DAY}${opt('suffix', '')}`;
const outDir = path.join(root, '.local', 'runtime', 'mobile');
const dataFile = path.join(outDir, 'mobile-test-data.private.json');
// RULE (server): an event allows ONE non-closed offline authority. Only the first device gets it at apply time; hand it over with
//   admin revoke-authority <old> -> admin close <old> -> admin designate <new> -> admin activate <new>
const DEVICES = [
  ['iphone-safari', 'iPhone · Safari (tab)', true], ['iphone-safari-pwa', 'iPhone · Safari (Home Screen app)', false],
  ['iphone-chrome', 'iPhone · Chrome', false], ['desktop', 'Desktop browser', false], ['android-chrome', 'Android · Chrome (DEFERRED_HARDWARE)', false],
];

console.log(`[${mode}] target ${WEB}  label ${TAG}`);
if (mode === 'dry-run') {
  if (EXISTING) console.log(`EXISTING-EVENT mode for ${EXISTING}: would create ONLY ${DEVICES.length} devices labelled ${TAG} (+ offline authority for ${DEVICES.filter((d) => d[2]).length}); no event, ticket or user is created. NOTE: scanning real tickets records permanent ACCEPTED check-ins (entries are consumed; maxEntries applies) - that is the point of the test and cannot be undone by this script.`);
else console.log(`Would create (additive, through public APIs only):\n - 2 events: "${TAG} Mobile check-in" (PUBLISHED) and "${TAG} Other event" (for WRONG_EVENT)\n - ${SHARED + BLOCK * DEVICES.length} free guest tickets (2 shared + ${BLOCK} per environment) + 1 voided on the first event, and 3 on the other, held by the admin account\n - ${DEVICES.length} check-in devices: ${DEVICES.map((d) => d[0]).join(', ')}\n - offline authority (ONE per event) + snapshot + pinned key for: ${DEVICES.filter((d) => d[2]).map((d) => d[0]).join(', ')}; others can receive it later via admin hand-over\n - private files under .local/runtime/mobile/ (keys, QR sheet)\nNo user registration, no SQL, no deletion, no payment. Idempotence: refuses if the private data file exists OR the server already holds events labelled ${TAG}.\nRun: apply --owner-authorized`);
  process.exit(0);
}

async function http(route, { method = 'GET', token, key, body } = {}) {
  for (let attempt = 0; attempt < 8; attempt++) {
    const headers = {}; if (token) headers.Authorization = `Bearer ${token}`; if (key) headers['X-Device-Key'] = key; if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(`${WEB}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
    if (r.status === 429) { await new Promise((res) => setTimeout(res, 500 * (attempt + 1))); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
    return { status: r.status, json };
  }
  throw new Error('rate limited');
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 160)}`); return r.json; };
async function login() {
  const email = process.env.MV_ADMIN_EMAIL, password = process.env.MV_ADMIN_PASSWORD;
  if (!email || !password) throw new Error('Set MV_ADMIN_EMAIL and MV_ADMIN_PASSWORD (an ADMIN account of the target stack) in the environment.');
  const r = await http('/api/user/login', { method: 'POST', body: { email, password } });
  if (r.status !== 200 || !r.json?.accessToken) throw new Error(`admin login failed: HTTP ${r.status}`);
  return { token: r.json.accessToken, email };
}
const readData = () => JSON.parse(fs.readFileSync(dataFile, 'utf8'));

if (mode === 'status') {
  const d = readData(); console.log(`event ${d.event.eventId}  tickets ${d.tickets.length}  devices: ${d.devices.map((x) => `${x.name}${x.designationId ? '(authority)' : ''}`).join(', ')}`);
  const { token } = await login();
  const l = must(await http(`/api/checkin/offline/designations?eventId=${d.event.eventId}&size=50`, { token }), 'designations');
  for (const x of l.items || l.content || l) console.log(`  designation ${String(x.designationId).slice(0, 8)} device ${String(x.deviceId).slice(0, 8)} epoch ${x.epoch} ${x.state}`);
  process.exit(0);
}

if (mode === 'admin') {
  // Owner-run controls during the tests: designate | activate | snapshot | expire | revoke-authority | revoke-device
  const [, action, name] = argv; const d = readData(); const dev = d.devices.find((x) => x.name === name);
  if (!dev) throw new Error(`device must be one of: ${d.devices.map((x) => x.name).join(', ')}`);
  const { token } = await login();
  const A = '/api/checkin/offline/designations';
  if (action === 'designate') { const r = must(await http(A, { method: 'POST', token, body: { eventId: d.event.eventId, deviceId: dev.deviceId } }), 'designate'); dev.designationId = r.designationId; dev.epoch = r.epoch; }
  else if (action === 'activate') console.log('snapshot version', must(await http(`${A}/${dev.designationId}/activate`, { method: 'POST', token }), 'activate').snapshot?.version);
  else if (action === 'snapshot') console.log('snapshot version', must(await http(`${A}/${dev.designationId}/snapshot`, { method: 'POST', token }), 'snapshot').version);
  else if (action === 'expire') must(await http(`${A}/${dev.designationId}/expire`, { method: 'POST', token }), 'expire');
  else if (action === 'close') must(await http(`${A}/${dev.designationId}/close`, { method: 'POST', token, body: { evidenceKind: 'E2', evidenceRef: `${d.label} operator hand-over of the single offline authority` } }), 'close');
  else if (action === 'revoke-authority') must(await http(`${A}/${dev.designationId}/revoke`, { method: 'POST', token }), 'revoke authority');
  else if (action === 'revoke-device') must(await http(`/api/checkin/devices/${dev.deviceId}/revoke`, { method: 'PATCH', token }), 'revoke device');
  else throw new Error('actions: designate | activate | snapshot | expire | revoke-authority | close | revoke-device');
  fs.writeFileSync(dataFile, JSON.stringify(d, null, 1)); console.log(`${action} ${name}: done`); process.exit(0);
}

// ------------------------------------------------------------------ sheet (pure: private data file -> private HTML)
const SCENARIOS = [ // local index within an environment's block -> MV tests
  ['MV-02 · QR validity (valid / voided / forged / other event)', [1], ['voided', 'forged', 'other']],
  ['MV-03/04 · online accept, then duplicate (rescan the first one; second phone for the cross-device duplicate)', [2, 3, 4], []],
  ['MV-07/08/09/10 · OFFLINE provisional admissions, persistent queue, close/reload, background', [5, 6, 7, 8, 9], []],
  ['MV-11/12 · connectivity lost during sync, recovery, retry', [10, 11, 12, 13, 14], []],
  ['MV-13 · lost response / idempotency (retry the same scan)', [15], []],
  ['MV-15 · authority expired / revoked (use after `admin expire|revoke-authority`)', [16, 17], []],
  ['MV-16 · clock skew (phone clock moved)', [18, 19], []],
  ['spare', [20], []],
  ['MV-18 · soak: scan continuously, mixed online/offline', Array.from({ length: 40 }, (_, i) => 21 + i), []],
];
async function buildSheet(data) {
  const QR = createRequire(path.join(root, 'frontend', 'package.json'))('qrcode');
  const img = async (text, w = 200) => `<img width="${w}" height="${w}" src="${await QR.toDataURL(text, { margin: 1, width: w * 2, errorCorrectionLevel: 'M' })}" alt="">`;
  const cell = async (title, text, note = '') => `<div class="c"><b>${title}</b>${await img(text)}<small>${note}</small></div>`;
  const BLK = data.block || BLOCK;
  const pad = (n) => String(n).padStart(3, '0');
  let html = `<!doctype html><meta charset="utf-8"><title>${data.label} private sheet</title><style>body{font:14px system-ui;margin:12px}.g{display:flex;flex-wrap:wrap;gap:8px}.c{border:1px solid #999;padding:6px;width:220px}.c small{display:block;word-break:break-all;font:11px monospace}h2{margin:22px 0 6px}summary{font-size:18px;font-weight:700;cursor:pointer;margin:10px 0}.w{background:#ffe9a8;padding:8px}</style>
<h1>${data.label} — PRIVATE</h1><p class="w">Contains device keys and valid ticket QR codes. Show only on the PC screen. Never share, screenshot, upload or commit. Event: ${data.event.name}.</p>
<h2>0 · Pre-flight (MV-00) and offline pinning (MV-05)</h2><p>Scan with the phone's <b>Camera app → copy text → paste</b> into the field. The pinned key and its fingerprint are two separate QR codes (the app asks for both).</p><div class="g">`;
  for (const p of data.pins) { html += await cell(`JWK kid ${p.kid}`, JSON.stringify(p.jwk), 'field: “Khóa xác minh gói tin cậy”'); html += await cell('Fingerprint SHA-256', p.fingerprint, 'field: “Vân tay khóa”'); }
  if (!data.tickets.length) html += `</div><div class="w"><b>Existing-event mode.</b> Tickets are the real tickets of <i>${data.event.name}</i>. A ticket's QR is visible only to its holder: log in to the web app on the PC as the ticket owner, open the ticket page and scan that QR with the phone (one ticket per MV test; each ticket admits once). Use a second ticket of the same holder for the voided/wrong-event style checks only if such tickets exist.</div>`;
  else html += `</div><h2>1 · Shared tickets for MV-14 (two phones scan the SAME ticket, both offline)</h2><div class="g">`;
  if (data.tickets.length) for (const t of data.shared) html += await cell(`SHARED ${pad(t.no)}`, t.qr, 'same QR on both phones');
  if (data.tickets.length) html += `</div>`;
  for (const [i, d] of data.devices.entries()) {
    const block = data.tickets.slice(SHARED + i * BLK, SHARED + (i + 1) * BLK);
    html += `<details${i === 0 ? ' open' : ''}><summary>Environment ${d.name} — ${d.label}${d.designationId ? '' : ' (NO authority: run admin designate/activate first)'}</summary><div class="g">${await cell('DEVICE KEY', d.key, 'field: “khóa thiết bị”')}</div>`;
    for (const [title, idx, extras] of (data.tickets.length ? SCENARIOS : [])) {
      html += `<h2>${title}</h2><div class="g">`;
      for (const n of idx) { const t = block[n - 1]; if (t) html += await cell(`${pad(n)} (${d.name})`, t.qr); }
      if (extras.includes('voided')) html += await cell('VOIDED', data.voidedTicket.qr, 'expect TICKET_VOIDED');
      if (extras.includes('forged')) html += await cell('FORGED signature', data.forgedQr.qr, 'expect INVALID_SIGNATURE');
      if (extras.includes('other')) for (const t of data.otherEventTickets) html += await cell(`OTHER EVENT ${t.no}`, t.qr, 'expect WRONG_EVENT');
      html += '</div>';
    }
    html += '</details>';
  }
  fs.writeFileSync(path.join(outDir, 'mobile-sheet.private.html'), html);
}
if (mode === 'sheet') { await buildSheet(readData()); console.log('sheet rebuilt: .local/runtime/mobile/mobile-sheet.private.html'); process.exit(0); }

// ------------------------------------------------------------------ validate (read-only)
const checks = []; const chk = (n, ok, d = '') => { checks.push(ok); console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? ' — ' + d : ''}`); };
if (mode === 'validate') {
  const d = readData(); const { token } = await login();
  const ev = must(await http(`/api/manage/events?q=${encodeURIComponent(d.label)}&size=50`, { token }), 'events'); const list = ev.items || ev.content || ev;
  if (d.existing) { const e = await http(`/api/event/${d.event.eventId}`); chk('existing event still visible', e.status === 200, d.event.name); }
  else chk('exactly one main event and one other event with this label on the server', list.filter((e) => e.name === d.event.name).length === 1 && list.filter((e) => e.name === d.otherEvent.name).length === 1, `${list.length} labelled`);
  if (!d.existing) chk('ticket counts match the private file', d.tickets.length === SHARED + (d.block || BLOCK) * d.devices.length && d.shared.length === SHARED && new Set(d.tickets.map((t) => t.id)).size === d.tickets.length, `${d.tickets.length} tickets`);
  const ds = must(await http(`/api/checkin/devices?eventId=${d.event.eventId}`, { token }), 'devices'); const dl = ds.items || ds.content || ds;
  chk('no duplicate devices on the server', dl.filter((x) => String(x.label).startsWith(d.label)).length === d.devices.length, `${dl.filter((x) => String(x.label).startsWith(d.label)).length}/${d.devices.length}`);
  const des = must(await http(`/api/checkin/offline/designations?eventId=${d.event.eventId}&size=100`, { token }), 'designations'); const dsl = des.items || des.content || des;
  for (const dev of d.devices) {
    const s = await http('/api/checkin/device/session', { key: dev.key });
    chk(`${dev.name}: key authenticates, session ${s.json?.status}`, s.status === 200 && ['ACTIVE', 'REVOKED'].includes(s.json?.status) && !JSON.stringify(s.json).includes(dev.key));
    if (dev.designationId) { const x = dsl.find((y) => y.designationId === dev.designationId); chk(`${dev.name}: authority ${x?.state} epoch ${x?.epoch}`, !!x && ['ACTIVE', 'GRANTED'].includes(x.state)); }
    else chk(`${dev.name}: no authority (by design)`, !dsl.some((y) => y.deviceId === dev.deviceId));
  }
  chk('one designation per device (no duplicate authority)', new Set(dsl.map((y) => y.deviceId)).size === dsl.length);
  if (!d.existing) { const q = await http(`/api/ticket/${d.tickets[0].id}`, { token }); chk('QR payload of ticket #1 still readable and unchanged', q.status === 200 && q.json?.qrPayload === d.tickets[0].qr); }
  console.log(`\n${checks.filter(Boolean).length}/${checks.length} passed`); process.exit(checks.every(Boolean) ? 0 : 1);
}

// ------------------------------------------------------------------ cleanup (NON-destructive)
if (mode === 'cleanup') {
  if (!argv.includes('--owner-authorized')) throw new Error('cleanup needs --owner-authorized');
  const d = readData(); const { token } = await login(); const A = '/api/checkin/offline/designations';
  for (const dev of d.devices) {
    if (dev.designationId) { const r = await http(`${A}/${dev.designationId}/revoke`, { method: 'POST', token }); console.log(`${dev.name}: authority revoke → HTTP ${r.status}`); const c = await http(`${A}/${dev.designationId}/close`, { method: 'POST', token, body: { evidenceKind: 'E2', evidenceRef: `${d.label} cleanup: test authority released` } }); console.log(`${dev.name}: authority close (E2) → HTTP ${c.status}`); }
    const r = await http(`/api/checkin/devices/${dev.deviceId}/revoke`, { method: 'PATCH', token }); console.log(`${dev.name}: device revoke → HTTP ${r.status}`);
  }
  console.log(`Nothing was deleted. Event ${d.event.eventId}${d.otherEvent?.eventId ? ' and ' + d.otherEvent.eventId : ''} (label ${d.label}) and their tickets remain for the Owner to cancel/remove by their own decision. Delete the private files in .local/runtime/mobile/ when done.`);
  process.exit(0);
}

// ------------------------------------------------------------------ apply
if (!argv.includes('--owner-authorized')) throw new Error('apply needs --owner-authorized (the Owner approved MV test data on this stack)');
// The QR sheet needs the frontend's `qrcode` package: check BEFORE anything is created (a fresh clone has no node_modules).
try { createRequire(path.join(root, 'frontend', 'package.json'))('qrcode'); } catch { throw new Error('the QR sheet needs the frontend dependencies: run  cd frontend && npm ci  (Node 22), then run apply again. Nothing was created.'); }
if (fs.existsSync(dataFile)) throw new Error(`${dataFile} already exists${JSON.parse(fs.readFileSync(dataFile, 'utf8')).partial ? ' (PARTIAL earlier run: run cleanup --owner-authorized first)' : ''}: nothing created. Use "validate" or "status"; for a fresh set run "cleanup" first and apply with --suffix b.`);
const { token: admin, email: holderEmail } = await login();
if (!EXISTING) { const ex = must(await http(`/api/manage/events?q=${encodeURIComponent(TAG)}&size=50`, { token: admin }), 'existing events'); const l = ex.items || ex.content || ex;
  if (l.some((e) => String(e.name).startsWith(TAG))) throw new Error(`the server already holds events labelled ${TAG} but the private file is missing: nothing created (keys are shown only once). Use --suffix b for a new set.`); }
const iso = (ms) => new Date(Date.now() + ms).toISOString();
async function makeEvent(name, venue, count) {
  const event = must(await http('/api/event', { method: 'POST', token: admin, body: { name, venue, description: `${TAG} disposable mobile hardware test fixture`, startsAt: iso(864e5), endsAt: iso(2 * 864e5), status: 'PUBLISHED' } }), 'event');
  const type = must(await http(`/api/event/${event.eventId}/ticket-types`, { method: 'POST', token: admin, body: { name: `${TAG} free guest`, priceCents: 0, quota: count + 5, validFrom: iso(-6e5), validUntil: iso(2 * 864e5), maxEntries: 1, bundleSize: 1 } }), 'ticket type');
  const tickets = [];
  for (let i = 0; i < count; i++) {
    const [g] = must(await http(`/api/manage/events/${event.eventId}/guests`, { method: 'POST', token: admin, body: { ticketTypeId: type.ticketTypeId, guests: [{ name: `${TAG} guest ${String(i + 1).padStart(3, '0')}`, email: holderEmail }] } }), 'invite');
    tickets.push({ no: i + 1, id: g.ticketId, qr: must(await http(`/api/ticket/${g.ticketId}`, { token: admin }), 'ticket').qrPayload });
  }
  return { eventId: event.eventId, name, tickets };
}
const total = SHARED + BLOCK * DEVICES.length;
let main, other, voided, forged;
if (EXISTING) {
  const e = must(await http(`/api/event/${EXISTING}`), 'existing event (must be PUBLISHED and visible)');
  const dl = must(await http(`/api/checkin/devices?eventId=${EXISTING}`, { token: admin }), 'devices of the event'); const dll = dl.items || dl.content || dl;
  if (dll.some((x) => String(x.label).startsWith(TAG))) throw new Error(`devices labelled ${TAG} already exist on this event: nothing created. Use --suffix b.`);
  main = { eventId: EXISTING, name: e.name, tickets: [] }; other = { eventId: '', name: '', tickets: [] }; voided = { qr: '' }; forged = { qr: '' };
} else {
main = await makeEvent(`${TAG} Mobile check-in`, 'Mobile hardware test', total + 1);
other = await makeEvent(`${TAG} Other event`, 'Mobile hardware test (other)', 3);
voided = main.tickets.pop();
must(await http(`/api/ticket/${voided.id}/status`, { method: 'PATCH', token: admin, body: { status: 'VOID', reason: `${TAG} voided fixture for MV-02` } }), 'void ticket');
forged = { id: 'forged', qr: voided.qr.slice(0, -4) + (voided.qr.slice(-4) === 'AAAA' ? 'BBBB' : 'AAAA') };
}
const devices = [];
fs.mkdirSync(outDir, { recursive: true });
const partial = () => fs.writeFileSync(dataFile, JSON.stringify({ label: TAG, partial: true, existing: !!EXISTING, web: WEB, event: { eventId: main.eventId, name: main.name }, devices }, null, 1)); // keys are shown only once: save each immediately
for (const [name, label, authority] of DEVICES) {
  const dv = must(await http('/api/checkin/devices', { method: 'POST', token: admin, body: { eventId: main.eventId, label: `${TAG} ${label}` } }), 'device');
  const rec = { name, label, deviceId: dv.deviceId, key: dv.apiKey };
  devices.push(rec); partial();
  if (authority) {
    const des = must(await http('/api/checkin/offline/designations', { method: 'POST', token: admin, body: { eventId: main.eventId, deviceId: dv.deviceId } }), 'designate');
    rec.designationId = des.designationId; rec.epoch = des.epoch;
    must(await http(`/api/checkin/offline/designations/${des.designationId}/activate`, { method: 'POST', token: admin }), 'activate'); partial();
  }
}
const pins = must(await http('/api/checkin/offline/designations/bundle-keys', { token: admin }), 'bundle keys');
fs.mkdirSync(outDir, { recursive: true });
const data = { label: TAG, block: BLOCK, existing: !!EXISTING, web: WEB, createdAt: new Date().toISOString(), event: { eventId: main.eventId, name: main.name }, otherEvent: { eventId: other.eventId, name: other.name }, devices, pins,
  shared: EXISTING ? [] : main.tickets.slice(0, SHARED), tickets: main.tickets, voidedTicket: voided, otherEventTickets: other.tickets, forgedQr: forged };
fs.writeFileSync(dataFile, JSON.stringify(data, null, 1));
await buildSheet(data);
console.log(`Created: event ${main.eventId}, ${main.tickets.length} valid + 1 void + ${other.tickets.length} other-event tickets, ${devices.length} devices (${devices.filter((d) => d.designationId).length} with active offline authority).`);
console.log('Private files: .local/runtime/mobile/mobile-test-data.private.json and mobile-sheet.private.html (git-ignored). Next: node scripts/mobile/mobile-prepare.mjs validate');
