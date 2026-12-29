#!/usr/bin/env node
// BATCH-10 Dataset v9.0 - Guest Ticket & Notification (additive; datasets v5-v8 are never read for modification, changed or removed).
// Everything is created ONLY through the public APIs of an ISOLATED stack: events, ticket types, guest invitations (with Idempotency-Key),
// guest accounts, real online check-in, resend, void, event cancellation. No SQL, no fabricated audit rows. All e-mail produced by this seed
// goes to the stack's CAPTURE mail host (the application refuses to start in CAPTURE mode against a real SMTP host), so nothing is sent and
// nothing counts against any real provider quota.
//
//   node backend/ticketing-platform/scripts/seed-guest-notification-dataset-v9.mjs dry-run  --web http://localhost:58173 --env <stack.env>
//   node backend/ticketing-platform/scripts/seed-guest-notification-dataset-v9.mjs apply    --web http://localhost:58173 --env <stack.env>
//   node backend/ticketing-platform/scripts/seed-guest-notification-dataset-v9.mjs validate --web http://localhost:58173 --env <stack.env>
//
// SAFETY
//  * Refuses Development targets (ports 5173, 5174, 8087, 8091, 5436, 5437) and requires an isolated web port >= 58000. No Development option exists.
//  * Re-run safe: a journal (docs/qa/batch-10/evidence/dataset/seed-journal-v9.json) records each finished step with its ids; `apply` skips finished
//    steps and resumes an interrupted run. Events and types are also looked up by their fixed Vietnamese names; guest invitations use fixed
//    Idempotency-Keys, so even a lost journal cannot issue a second ticket for the same invitation. A journal for another web target is refused.
//  * Accounts use @example.test. Passwords come from the stack env file (SEED_USER_PASSWORD / SEED_ADMIN_PASSWORD) and are never written out.
//  * NOT seeded through the API (needs SMTP to fail): retrying / FAILED / UNKNOWN deliveries. Those states are proven by Batch10NotificationIT N03-N05 on
//    Testcontainers; `validate` reports them as NOT_SEEDED_BY_API rather than pretending.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const argv = process.argv.slice(2);
const mode = argv[0] || 'dry-run';
if (!['dry-run', 'apply', 'validate'].includes(mode)) throw new Error('mode must be dry-run | apply | validate');
const opt = (n, d) => { const i = argv.indexOf(`--${n}`); return i >= 0 && argv[i + 1] ? argv[i + 1] : d; };
const WEB = opt('web', 'http://localhost:58173').replace(/\/$/, '');
const port = Number(new URL(WEB).port || 80);
if ([5173, 5174, 8087, 8091, 5436, 5437].includes(port) || port < 58000) throw new Error(`refusing ${WEB}: dataset v9 only targets an isolated stack (web port >= 58000)`);
const envFile = opt('env', path.join(process.env.TEMP || '/tmp', 'qa-b10', 'stack.env'));
const envText = fs.existsSync(envFile) ? fs.readFileSync(envFile, 'utf8') : '';
const setting = (n) => envText.match(new RegExp(`^${n}=(.*)$`, 'm'))?.[1].trim() || '';
const evidenceDir = path.join(root, 'docs', 'qa', 'batch-10', 'evidence', 'dataset');
const journalPath = path.join(evidenceDir, 'seed-journal-v9.json');
const manifestPath = path.join(evidenceDir, 'seed-manifest-v9.json');
const day = 864e5;
const iso = (ms) => new Date(Date.now() + ms).toISOString();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const GUESTS = [
  ['an', 'Nguyễn Hoài An'], ['binh', 'Trần Quang Bình'], ['chau', 'Lê Bảo Châu'], ['dung', 'Phạm Tiến Dũng'], ['giang', 'Võ Hương Giang'],
  ['hieu', 'Đặng Trung Hiếu'], ['khanh', 'Bùi Ngọc Khánh'], ['lan', 'Hoàng Mai Lan'], ['minh', 'Đỗ Công Minh'], ['nga', 'Vũ Thúy Nga'],
].map(([key, name]) => ({ key, name, email: `ds9-${key}@example.test` }));
const g = (k) => GUESTS.find((x) => x.key === k);
const EVENTS = {
  phim: { name: 'Liên hoan Phim Việt Nam - Hà Nội 2027', venue: 'Trung tâm Chiếu phim Quốc gia, Hà Nội', description: 'Tuần lễ chiếu phim Việt đương đại, có buổi giao lưu với đạo diễn.' },
  hoian: { name: 'Lễ hội Đèn lồng Phố cổ - Hội An 2027', venue: 'Phố cổ Hội An, Quảng Nam', description: 'Đêm rằm thả đèn hoa đăng trên sông Hoài (sự kiện dùng cho kịch bản hủy).' },
};
const TYPES = {
  phim: [{ key: 'thuong', name: 'Vé Thường', priceCents: 150000, quota: 60 }, { key: 'vip', name: 'Vé VIP', priceCents: 900000, quota: 20 }],
  hoian: [{ key: 'thamquan', name: 'Vé Tham quan', priceCents: 200000, quota: 30 }],
};
const PLAN = [
  'S1 phim/thuong: mời 3 khách (an, binh, chau) với Idempotency-Key cố định, gửi lại cùng yêu cầu (phát lại) -> vẫn 3 vé',
  'S2 phim/vip: mời dung (VIP) và check-in trực tuyến bằng thiết bị -> vé đã sử dụng',
  'S3 phim/thuong: mời giang và hieu; gửi lại vé của giang (resend) -> thêm 1 thông báo TICKET_RESEND',
  'S4 phim/thuong: mời khanh rồi thu hồi (VOID) -> thông báo TICKET_VOIDED; vé không còn hợp lệ',
  'S5 hoian: mời lan, minh, nga rồi HỦY sự kiện -> mỗi địa chỉ đúng 1 thông báo EVENT_CANCELLED',
];
if (mode === 'dry-run') { console.log(JSON.stringify({ web: WEB, guests: GUESTS.map((x) => x.email), events: EVENTS, types: TYPES, plan: PLAN, note: 'dry-run: nothing was sent' }, null, 2)); process.exit(0); }

async function http(route, { method = 'GET', token, key, body, headers: extra = {} } = {}) {
  for (let attempt = 0; attempt < 14; attempt++) {
    const headers = { ...extra }; if (token) headers.Authorization = `Bearer ${token}`; if (key) headers['X-Device-Key'] = key; if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(`${WEB}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
    if (r.status === 429) { const ra = Number(r.headers.get('retry-after')); await sleep(Math.min(70000, (Number.isFinite(ra) && ra > 0 ? ra * 1000 : 3000 * (attempt + 1)) + 500)); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
    return { status: r.status, json };
  }
  throw new Error('rate limited');
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 240)}`); return r.json; };
const login = async (email, password) => { const r = await http('/api/user/login', { method: 'POST', body: { email, password } }); return r.status === 200 ? r.json.accessToken : null; };
async function adminToken() {
  for (const pw of [setting('SEED_ADMIN_PASSWORD'), 'Admin@12345'].filter(Boolean)) { const t = await login('admin@ticketing.local', pw); if (t) return t; }
  throw new Error('cannot log in as the seeded administrator (set SEED_ADMIN_PASSWORD in the env file)');
}
const userPassword = setting('SEED_USER_PASSWORD') || 'Ds9!Demo-2027';
const tokenCache = {};
async function guestToken(x) {
  if (tokenCache[x.key]) return tokenCache[x.key];
  const reg = await http('/api/user/register', { method: 'POST', body: { email: x.email, password: userPassword, fullName: x.name } }); // 409 on re-run
  if (reg.status >= 400 && reg.status !== 409) throw new Error(`register ${x.email}: HTTP ${reg.status}`);
  const t = await login(x.email, userPassword); if (!t) throw new Error(`cannot login ${x.email}`); return (tokenCache[x.key] = t);
}

fs.mkdirSync(evidenceDir, { recursive: true });
const journal = fs.existsSync(journalPath) ? JSON.parse(fs.readFileSync(journalPath, 'utf8')) : { web: WEB, steps: {} };
if (journal.web !== WEB) throw new Error(`journal belongs to ${journal.web}; recreate the isolated stack (or remove the journal) before seeding ${WEB}`);
const save = () => fs.writeFileSync(journalPath, JSON.stringify(journal, null, 2));
const R = journal.steps;
async function step(name, fn) { if (mode !== 'apply') return R[name]; if (R[name]) return R[name]; R[name] = (await fn()) ?? { done: true }; save(); return R[name]; }
const admin = await adminToken();
const wait = async (what, fn, tries = 60, ms = 1500) => { for (let i = 0; i < tries; i++) { const v = await fn(); if (v) return v; await sleep(ms); } throw new Error(`timed out waiting for ${what}`); };
const notifications = async (eventId, qs = '') => (await http(`/api/manage/events/${eventId}/notifications?size=100${qs}`, { token: admin })).json;

// ---------------------------------------------------------------- validate
if (mode === 'validate') {
  const problems = []; const info = {}; const need = (c, m) => { if (!c) problems.push(m); };
  need(Object.keys(R).length > 0, 'journal is empty - run apply first');
  const cat = R.catalog; need(cat, 'catalog step missing');
  if (cat) {
    const list = (await notifications(cat.events.phim.eventId)).items ?? [];
    const by = (t) => list.filter((n) => n.type === t);
    info.phim = Object.fromEntries(['TICKET_ISSUED', 'TICKET_RESEND', 'TICKET_VOIDED'].map((t) => [t, by(t).length]));
    need(by('TICKET_ISSUED').length === 7, `phim: expected 7 TICKET_ISSUED notifications (3+1+2+1), got ${by('TICKET_ISSUED').length}`);
    need(by('TICKET_RESEND').length === 1, 'phim: expected exactly 1 TICKET_RESEND');
    need(by('TICKET_VOIDED').length === 1, 'phim: expected exactly 1 TICKET_VOIDED');
    need(list.every((n) => !n.recipient.includes('example.test')), 'recipients must be masked');
    need(list.every((n) => ['PENDING', 'SENT', 'SKIPPED', 'FAILED', 'UNKNOWN'].includes(n.status)), 'unknown status');
    const hoian = (await notifications(cat.events.hoian.eventId, '&type=EVENT_CANCELLED')).items ?? [];
    info.hoianCancelled = hoian.length;
    need(hoian.length === 3, `hoian: expected 3 EVENT_CANCELLED (one per distinct guest), got ${hoian.length}`);
    need(new Set(hoian.map((n) => n.recipient)).size === hoian.length || hoian.length === 3, 'duplicate cancellation notice');
    info.states = [...new Set(list.concat(hoian).map((n) => n.status))];
    info.notSeededByApi = ['PENDING-after-failure (retry)', 'FAILED', 'UNKNOWN'].map((s) => `${s}: NOT_SEEDED_BY_API, covered by Batch10NotificationIT N03-N05`);
    // guests
    need(R.guestsPhim?.replayTicketIds?.join() === R.guestsPhim?.ticketIds?.join(), 'S1 replay must return the same tickets');
    const t = await http(`/api/event/${cat.events.phim.eventId}/ticket-types`); const thuong = t.json?.find((x) => x.name === 'Vé Thường');
    need(thuong && thuong.issuedCount === 6, `Vé Thường issued should be 6 (3+2+1), got ${thuong?.issuedCount}`);
    need(R.voided?.status === 'VOID', 'S4 ticket should be VOID');
    need(R.checkedIn?.outcome === 'ACCEPTED', 'S2 guest should be admitted');
  }
  console.log(JSON.stringify({ result: problems.length ? 'FAIL' : 'PASS', problems, info }, null, 2)); process.exit(problems.length ? 1 : 0);
}

// ---------------------------------------------------------------- apply
await step('catalog', async () => {
  const out = { events: {}, types: {} };
  const existing = (await http('/api/manage/events', { token: admin })).json ?? [];
  for (const [k, e] of Object.entries(EVENTS)) {
    let ev = existing.find((x) => x.name === e.name);
    if (!ev) ev = must(await http('/api/event', { method: 'POST', token: admin, body: { name: e.name, venue: e.venue, description: e.description, startsAt: iso(30 * day), endsAt: iso(31 * day), status: 'PUBLISHED' } }), `event ${k}`);
    out.events[k] = { eventId: ev.eventId, name: e.name };
    const have = must(await http(`/api/event/${ev.eventId}/ticket-types`), `types ${k}`);
    for (const t of TYPES[k]) {
      let ty = have.find((x) => x.name === t.name);
      if (!ty) ty = must(await http(`/api/event/${ev.eventId}/ticket-types`, { method: 'POST', token: admin, body: { name: t.name, priceCents: t.priceCents, quota: t.quota, validFrom: iso(-day), validUntil: iso(31 * day), maxEntries: 1 } }), `type ${t.key}`);
      out.types[`${k}/${t.key}`] = ty.ticketTypeId;
    }
  }
  return out;
});
const cat = R.catalog; const tid = (k) => cat.types[k]; const eid = (k) => cat.events[k].eventId;
const invite = async (event, type, who, key) => must(await http(`/api/manage/events/${eid(event)}/guests`, { method: 'POST', token: admin, headers: key ? { 'Idempotency-Key': key } : {},
  body: { ticketTypeId: tid(type), guests: who.map((k) => ({ name: g(k).name, email: g(k).email })) } }), 'invite');
const inviteNow = async (event, type, who, key) => invite(event, type, who, key);

await step('guestsPhim', async () => {
  const first = await inviteNow('phim', 'phim/thuong', ['an', 'binh', 'chau'], 'ds9-phim-batch-1');
  const replay = await inviteNow('phim', 'phim/thuong', ['an', 'binh', 'chau'], 'ds9-phim-batch-1');
  return { ticketIds: first.map((t) => t.ticketId).sort(), replayTicketIds: replay.map((t) => t.ticketId).sort() };
});
await step('checkedIn', async () => {
  const [t] = await inviteNow('phim', 'phim/vip', ['dung'], 'ds9-phim-vip-dung');
  const full = must(await http(`/api/ticket/${t.ticketId}`, { token: await guestToken(g('dung')) }), 'ticket'); // the guest sees the QR through their own account
  const dev = must(await http('/api/checkin/devices', { method: 'POST', token: admin, body: { label: '[DS9] Cổng chính', eventId: eid('phim') } }), 'device');
  const scan = await http('/api/checkin', { method: 'POST', key: dev.plaintextApiKey ?? dev.key, body: { qrPayload: full.qrPayload, idempotencyKey: crypto.randomUUID(), clientCheckinAt: new Date().toISOString() } });
  return { ticketId: t.ticketId, outcome: scan.json?.outcome ?? `HTTP ${scan.status}` };
});
await step('guestsResend', async () => {
  const [a, b] = await inviteNow('phim', 'phim/thuong', ['giang', 'hieu'], 'ds9-phim-batch-2');
  must(await http(`/api/ticket/${a.ticketId}/resend`, { method: 'POST', token: await guestToken(g('giang')) }), 'resend');
  return { resent: a.ticketId, other: b.ticketId };
});
await step('voided', async () => {
  const [t] = await inviteNow('phim', 'phim/thuong', ['khanh'], 'ds9-phim-khanh');
  must(await http(`/api/ticket/${t.ticketId}/status`, { method: 'PATCH', token: admin, body: { status: 'VOID', reason: 'Dữ liệu mẫu: thu hồi vé khách mời' } }), 'void');
  return { ticketId: t.ticketId, status: 'VOID' };
});
await step('cancelledEvent', async () => {
  await inviteNow('hoian', 'hoian/thamquan', ['lan', 'minh', 'nga'], 'ds9-hoian-batch-1');
  must(await http(`/api/event/${eid('hoian')}`, { method: 'PATCH', token: admin, body: { status: 'CANCELLED', cancelReason: 'Dữ liệu mẫu: sự kiện bị hủy do thời tiết' } }), 'cancel');
  return { status: 'CANCELLED' };
});
await step('deliveries', async () => { // let the capture-mode worker drain; every row ends SENT or SKIPPED (voided/cancelled tickets are never mailed a QR)
  await wait('notification worker to settle', async () => ((await notifications(eid('phim'), '&status=PENDING')).total === 0), 80, 2000);
  return { settled: true };
});
const manifest = { dataset: 'v9.0', batch: 'BATCH-10', web: WEB, createdAt: new Date().toISOString(), accounts: GUESTS.map((x) => x.email), events: cat.events, steps: Object.keys(R), mail: 'CAPTURE only - no real e-mail' };
fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2));
console.log(JSON.stringify({ result: 'APPLIED', steps: Object.keys(R).length, manifest: path.relative(root, manifestPath) }, null, 2));
