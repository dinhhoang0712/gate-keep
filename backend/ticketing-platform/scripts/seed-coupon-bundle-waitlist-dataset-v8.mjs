#!/usr/bin/env node
// BATCH-09 Dataset v8.0 - Coupon, Bundle and Waitlist (additive; datasets v5/v6/v7 are never read for modification, changed or removed).
// Everything is created ONLY through the public application APIs of an ISOLATED stack (scripts/qa-b09-live.ps1): events, ticket types, coupons,
// buyer accounts, reservations, MOCK/FREE payments, waitlist joins/leaves, cancellations. No SQL is written, no audit row is fabricated: every state
// in the data (ISSUED, OFFERED, CONVERTED, EXHAUSTED coupon...) was decided by the server's own rules, and the audit trail is whatever the real services recorded.
//
//   node backend/ticketing-platform/scripts/seed-coupon-bundle-waitlist-dataset-v8.mjs dry-run  --web http://localhost:58173 --env %TEMP%\qa-b09\stack.env
//   node backend/ticketing-platform/scripts/seed-coupon-bundle-waitlist-dataset-v8.mjs apply    --web http://localhost:58173 --env %TEMP%\qa-b09\stack.env
//   node backend/ticketing-platform/scripts/seed-coupon-bundle-waitlist-dataset-v8.mjs validate --web http://localhost:58173 --env %TEMP%\qa-b09\stack.env
//
// SAFETY
//  * Refuses any Development target (ports 5173, 5174, 8087, 8091, 5436, 5437) and requires the isolated web port >= 58000. There is no Dev option in v8
//    (the Technical Lead has not authorised seeding Development).
//  * Re-run safe: a journal (docs/qa/batch-09/evidence/dataset/seed-journal-v8.json) records each finished step with the ids it created. `apply` skips finished
//    steps and resumes an interrupted run; events/types/coupons are also looked up by their fixed Vietnamese names before being created, so an interrupted
//    step never duplicates them. A journal for a different web target is refused (recreate the isolated stack instead).
//  * Real e-mail: none. Accounts use @example.test and the stack has no outbound mail. Payments: MOCK/FREE only; forceOutcome and VNPay are never sent.
//  * Passwords come from the stack env file (SEED_USER_PASSWORD / SEED_ADMIN_PASSWORD) and are never written to the manifest.
//
// Natural expiry: a waitlist offer lapses after the 10-minute hold (server rule). Scenario S9 leaves one offer to lapse on its own; `validate` accepts
// OFFERED (still inside its hold) or EXPIRED and reports which one it saw. Nothing here sleeps for ten minutes.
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
if ([5173, 5174, 8087, 8091, 5436, 5437].includes(port) || port < 58000) throw new Error(`refusing ${WEB}: dataset v8 only targets the isolated qa-b09-live stack (web port >= 58000)`);
const envFile = opt('env', path.join(process.env.TEMP || '/tmp', 'qa-b09', 'stack.env'));
const envText = fs.existsSync(envFile) ? fs.readFileSync(envFile, 'utf8') : '';
const setting = (n) => envText.match(new RegExp(`^${n}=(.*)$`, 'm'))?.[1].trim() || '';
const evidenceDir = path.join(root, 'docs', 'qa', 'batch-09', 'evidence', 'dataset');
const journalPath = path.join(evidenceDir, 'seed-journal-v8.json');
const manifestPath = path.join(evidenceDir, 'seed-manifest-v8.json');

const day = 864e5;
const iso = (ms) => new Date(Date.now() + ms).toISOString();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ---------------------------------------------------------------- plan (all names are fixed so a re-run can find what it already made)
const BUYERS = [
  { key: 'minhanh', name: 'Nguyễn Minh Anh' }, { key: 'quocbao', name: 'Trần Quốc Bảo' }, { key: 'thuha', name: 'Lê Thu Hà' },
  { key: 'giahuy', name: 'Phạm Gia Huy' }, { key: 'thanhmai', name: 'Võ Thanh Mai' }, { key: 'hoanglong', name: 'Đặng Hoàng Long' },
  { key: 'thutrang', name: 'Phạm Thu Trang' }, { key: 'ducthinh', name: 'Bùi Đức Thịnh' },
].map((b) => ({ ...b, email: `ds8-${b.key}@example.test` }));
const EVENTS = {
  music: { name: 'Đêm nhạc Trịnh Công Sơn - Sài Gòn 2027', venue: 'Nhà hát Hòa Bình, TP.HCM', description: 'Đêm nhạc tri ân nhạc sĩ Trịnh Công Sơn với dàn nhạc giao hưởng và các giọng ca nổi tiếng. Dữ liệu mẫu Dataset v8.' },
  tech: { name: 'Hội thảo Chuyển đổi số - Đà Nẵng 2027', venue: 'Trung tâm Hội nghị Ariyana, Đà Nẵng', description: 'Hội thảo một ngày về chuyển đổi số cho doanh nghiệp vừa và nhỏ. Số chỗ giới hạn, có danh sách chờ. Dữ liệu mẫu Dataset v8.' },
  food: { name: 'Lễ hội Ẩm thực Cố đô - Huế 2027', venue: 'Đại Nội Huế, Thừa Thiên Huế', description: 'Ba ngày thưởng thức ẩm thực cung đình và đường phố Huế. Dữ liệu mẫu Dataset v8.' },
};
const TYPES = {
  music: [
    { key: 'thuong', name: 'Vé Thường', priceCents: 450000, quota: 100, bundleSize: 1 },
    { key: 'giadinh', name: 'Gói Gia đình (4 vé)', priceCents: 1500000, quota: 40, bundleSize: 4 },
    { key: 'nhom', name: 'Gói Nhóm bạn (6 vé)', priceCents: 2100000, quota: 6, bundleSize: 6 },
  ],
  tech: [{ key: 'thamdu', name: 'Vé Tham dự', priceCents: 300000, quota: 3, bundleSize: 1 }],
  food: [{ key: 'ngay', name: 'Vé Ngày', priceCents: 120000, quota: 1, bundleSize: 1 }],
};
const COUPONS = [
  { code: 'TRINH20', event: 'music', type: 'PERCENT', value: 20, max: 100, from: -1 * day, until: 60 * day, note: 'còn hiệu lực, mọi loại vé' },
  { code: 'GIAM50K', event: 'music', type: 'FIXED', value: 50000, scope: 'thuong', max: 50, from: -1 * day, until: 60 * day, note: 'giảm cố định, chỉ Vé Thường' },
  { code: 'HETHAN10', event: 'music', type: 'PERCENT', value: 10, from: -30 * day, until: -1 * day, note: 'đã hết hạn' },
  { code: 'DUNGMOT', event: 'music', type: 'PERCENT', value: 15, scope: 'thuong', max: 1, from: -1 * day, until: 60 * day, note: 'một lượt, sẽ bị dùng hết' },
  { code: 'CHIGIADINH', event: 'music', type: 'PERCENT', value: 25, scope: 'giadinh', max: 30, from: -1 * day, until: 60 * day, note: 'chỉ Gói Gia đình (không đủ điều kiện cho Vé Thường)' },
  { code: 'TANGBAN100', event: 'music', type: 'PERCENT', value: 100, scope: 'thuong', max: 5, from: -1 * day, until: 60 * day, note: 'miễn phí 100% -> đơn FREE' },
  { code: 'TAMDUNG', event: 'music', type: 'PERCENT', value: 30, max: 20, from: -1 * day, until: 60 * day, active: false, note: 'đã vô hiệu hóa' },
];
if (mode === 'dry-run') { console.log(JSON.stringify({ web: WEB, buyers: BUYERS.map((b) => b.email), events: EVENTS, types: TYPES, coupons: COUPONS, note: 'dry-run: nothing was sent' }, null, 2)); process.exit(0); }

// ---------------------------------------------------------------- http
async function http(route, { method = 'GET', token, body } = {}) {
  for (let attempt = 0; attempt < 14; attempt++) {
    const headers = {}; if (token) headers.Authorization = `Bearer ${token}`; if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(`${WEB}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
    if (r.status === 429) { const ra = Number(r.headers.get('retry-after')); await sleep(Math.min(70000, (Number.isFinite(ra) && ra > 0 ? ra * 1000 : 3000 * (attempt + 1)) + 500)); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
    return { status: r.status, json };
  }
  throw new Error('rate limited');
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 240)}`); return r.json; };

async function login(email, password) { const r = await http('/api/user/login', { method: 'POST', body: { email, password } }); return r.status === 200 ? r.json.accessToken : null; }
async function adminToken() {
  for (const pw of [setting('SEED_ADMIN_PASSWORD'), 'Admin@12345'].filter(Boolean)) { const t = await login('admin@ticketing.local', pw); if (t) return t; }
  throw new Error('cannot log in as the seeded administrator (set SEED_ADMIN_PASSWORD in the env file)');
}
const userPassword = setting('SEED_USER_PASSWORD') || 'Ds8!Demo-2027';
const tokenCache = {};
async function buyerToken(b) {
  if (tokenCache[b.key]) return tokenCache[b.key];
  const reg = await http('/api/user/register', { method: 'POST', body: { email: b.email, password: userPassword, fullName: b.name } }); // 409 when it already exists (re-run)
  if (reg.status >= 400 && reg.status !== 409) throw new Error(`register ${b.email}: HTTP ${reg.status} ${JSON.stringify(reg.json)?.slice(0, 160)}`);
  const t = await login(b.email, userPassword); if (!t) throw new Error(`cannot login ${b.email}`); return (tokenCache[b.key] = t);
}

// ---------------------------------------------------------------- journal (resume support)
fs.mkdirSync(evidenceDir, { recursive: true });
let journal = fs.existsSync(journalPath) ? JSON.parse(fs.readFileSync(journalPath, 'utf8')) : { web: WEB, steps: {} };
if (journal.web !== WEB) throw new Error(`journal belongs to ${journal.web}; recreate the isolated stack (or remove the journal) before seeding ${WEB}`);
const save = () => fs.writeFileSync(journalPath, JSON.stringify(journal, null, 2));
const R = journal.steps; // step name -> result
async function step(name, fn) { if (mode !== 'apply') return R[name]; if (R[name]) return R[name]; R[name] = (await fn()) ?? { done: true }; save(); return R[name]; }

const admin = await adminToken();
const tokens = {}; for (const b of BUYERS) tokens[b.key] = await buyerToken(b); // register-then-login; honours the login rate limit's Retry-After
const buyer = (k) => BUYERS.find((b) => b.key === k);

// ---------------------------------------------------------------- validate
if (mode === 'validate') {
  const problems = []; const info = {};
  const need = (cond, msg) => { if (!cond) problems.push(msg); };
  need(Object.keys(R).length > 0, 'journal is empty - run apply first');
  const m = R.catalog; need(m, 'catalog step missing');
  if (m) {
    for (const [ek, ev] of Object.entries(m.events)) {
      const list = must(await http(`/api/event/${ev.eventId}/ticket-types`), `types ${ek}`);
      for (const t of TYPES[ek]) {
        const got = list.find((x) => x.name === t.name); need(got, `${ek}/${t.key}: ticket type missing`);
        if (got) { need(got.bundleSize === t.bundleSize, `${t.key}: bundleSize ${got.bundleSize}`); need(got.issuedCount + (got.quota - got.issuedCount - got.remaining) <= got.quota, `${t.key}: oversold`); need(got.remaining >= 0, `${t.key}: negative remaining`); info[`${ek}/${t.key}`] = { quota: got.quota, issued: got.issuedCount, remaining: got.remaining }; }
      }
    }
    const cps = must(await http(`/api/manage/events/${m.events.music.eventId}/coupons`, { token: admin }), 'coupons');
    for (const c of COUPONS) {
      const got = cps.find((x) => x.code === c.code); need(got, `coupon ${c.code} missing`); if (!got) continue;
      need(got.maxRedemptions == null || got.redeemedCount <= got.maxRedemptions, `coupon ${c.code}: redeemed over max`);
      need(got.active === (c.active !== false), `coupon ${c.code}: active=${got.active}`);
      info[`coupon/${c.code}`] = { redeemed: got.redeemedCount, max: got.maxRedemptions ?? null, active: got.active };
    }
    need(cps.find((x) => x.code === 'DUNGMOT')?.redeemedCount === 1, 'DUNGMOT should be exhausted (1/1)');
    // eligibility through the public quote (no counter changes)
    const thuong = (await http(`/api/event/${m.events.music.eventId}/ticket-types`)).json.find((x) => x.name === 'Vé Thường');
    const q = async (code, qty = 1, t = thuong) => http(`/api/ticket-types/${t.ticketTypeId}/quote?quantity=${qty}&coupon=${code}`);
    need((await q('TRINH20')).json?.totalCents === 360000, 'TRINH20 on Vé Thường should quote 360000');
    need((await q('GIAM50K')).json?.totalCents === 400000, 'GIAM50K should quote 400000');
    for (const bad of ['HETHAN10', 'DUNGMOT', 'CHIGIADINH', 'TAMDUNG', 'KHONGTONTAI']) need((await q(bad)).status === 400, `${bad} must be refused (400) on Vé Thường`);
    const gd = (await http(`/api/event/${m.events.music.eventId}/ticket-types`)).json.find((x) => x.name.startsWith('Gói Gia đình'));
    const qg = await q('CHIGIADINH', 1, gd); need(qg.json?.ticketCount === 4 && qg.json?.totalCents === 1125000, 'CHIGIADINH on the family bundle should quote 4 tickets / 1125000');
    // bundle sold out and bundle issuance
    const nhom = (await http(`/api/event/${m.events.music.eventId}/ticket-types`)).json.find((x) => x.name.startsWith('Gói Nhóm'));
    need(nhom.remaining === 0, 'Gói Nhóm should be sold out'); info.sixPack = { issued: nhom.issuedCount };
    need(R.sixPackSale?.ticketCount === 6 && R.sixPackSale.priceSum === R.sixPackSale.total, 'six-pack purchase: 6 tickets whose prices add up to the total');
    need(R.familyPurchase?.ticketCount === 4 && R.familyPurchase.priceSum === R.familyPurchase.total && R.familyPurchase.total === 1125000, 'family pack with CHIGIADINH: 4 tickets, total 1125000, prices add up');
    // waitlist states of the buyers
    const states = {};
    for (const b of BUYERS) for (const e of (await http('/api/my/waitlist', { token: tokens[b.key] })).json ?? []) states[`${b.key}:${e.entryId.slice(0, 8)}`] = e.status;
    info.waitlist = states; const vals = Object.values(states);
    for (const s of ['WAITING', 'OFFERED', 'CONVERTED', 'CANCELLED']) need(vals.includes(s), `no waitlist entry in state ${s}`);
    need(vals.includes('EXPIRED') || vals.includes('OFFERED'), 'S9 offer should be OFFERED (inside its hold) or EXPIRED');
    info.s9 = R.expiryOffer ? ((await http('/api/my/waitlist', { token: tokens.ducthinh })).json ?? []).map((e) => e.status) : 'not seeded';
    need(vals.filter((s) => s === 'OFFERED' || s === 'CONVERTED').length <= 3, 'more offers than freed quota');
  }
  console.log(JSON.stringify({ result: problems.length ? 'FAIL' : 'PASS', problems, info }, null, 2)); process.exit(problems.length ? 1 : 0);
}

// ---------------------------------------------------------------- apply
const wait = async (what, fn, tries = 60, ms = 1500) => { for (let i = 0; i < tries; i++) { const v = await fn(); if (v) return v; await sleep(ms); } throw new Error(`timed out waiting for ${what}`); };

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
      if (!ty) ty = must(await http(`/api/event/${ev.eventId}/ticket-types`, { method: 'POST', token: admin, body: { name: t.name, priceCents: t.priceCents, quota: t.quota, validFrom: iso(-day), validUntil: iso(31 * day), maxEntries: 1, bundleSize: t.bundleSize } }), `type ${t.key}`);
      out.types[`${k}/${t.key}`] = ty.ticketTypeId;
    }
  }
  return out;
});
const cat = R.catalog; const tid = (k) => cat.types[k];

await step('coupons', async () => {
  const out = {}; const eid = cat.events.music.eventId;
  const have = must(await http(`/api/manage/events/${eid}/coupons`, { token: admin }), 'list coupons');
  for (const c of COUPONS) {
    let got = have.find((x) => x.code === c.code);
    if (!got) got = must(await http(`/api/manage/events/${eid}/coupons`, { method: 'POST', token: admin, body: { code: c.code, type: c.type, value: c.value, ticketTypeId: c.scope ? tid(`music/${c.scope}`) : undefined, maxRedemptions: c.max, validFrom: iso(c.from), validUntil: iso(c.until) } }), `coupon ${c.code}`);
    if (c.active === false && got.active) must(await http(`/api/manage/events/${eid}/coupons/${got.couponId}`, { method: 'PATCH', token: admin, body: { active: false } }), `disable ${c.code}`);
    out[c.code] = got.couponId;
  }
  return out;
});

// a paid purchase with MOCK/FREE; a randomly declined MOCK payment is a real "payment failed" outcome and is simply retried with a new reservation
async function buy(who, typeKey, quantity, coupon, attempts = 8) {
  const b = buyer(who);
  for (let a = 1; a <= attempts; a++) {
    const r = must(await http(`/api/ticket-types/${tid(typeKey)}/reservations`, { method: 'POST', token: tokens[who], body: { quantity, holderName: b.name, holderEmail: b.email, ...(coupon ? { couponCode: coupon } : {}) } }), `reserve ${who} ${typeKey}`);
    const p = must(await http('/api/payment/requests', { method: 'POST', token: tokens[who], body: { reservationId: r.reservationId } }), 'pay');
    if (p.status === 'COMPLETED') {
      await wait('ticket issuance', async () => (await http(`/api/reservations/${r.reservationId}`, { token: tokens[who] })).json?.status === 'FULFILLED');
      const mine = ((await http('/api/my/tickets?size=100', { token: tokens[who] })).json?.content ?? []).filter((y) => y.reservationId === r.reservationId && y.status === 'ISSUED');
      return { reservationId: r.reservationId, total: r.totalCents, discount: r.discountCents, ticketCount: mine.length, priceSum: mine.reduce((s2, y) => s2 + y.priceCents, 0), attempts: a, method: p.method };
    }
    // FAILED: the server already released the hold and the coupon redemption; try again
    await sleep(800);
  }
  throw new Error(`purchase ${who}/${typeKey} did not complete in ${attempts} attempts`);
}

// S1-S3 coupons in use on the main ticket
await step('purchaseTrinh20', () => buy('minhanh', 'music/thuong', 2, 'TRINH20'));
await step('purchaseGiam50k', () => buy('quocbao', 'music/thuong', 1, 'GIAM50K'));
await step('purchaseDungmot', () => buy('thuha', 'music/thuong', 1, 'DUNGMOT'));
await step('purchaseFree', () => buy('giahuy', 'music/thuong', 1, 'TANGBAN100'));
// S4 bundles: a family pack with a coupon, then the sold-out six-pack
await step('familyPurchase', async () => buy('thanhmai', 'music/giadinh', 1, 'CHIGIADINH'));
await step('sixPackSale', async () => buy('thutrang', 'music/nhom', 1, null));
// S5 a hold that is released (coupon returns): reserve with a coupon and cancel it
await step('cancelledHold', async () => {
  const b = buyer('hoanglong');
  const r = must(await http(`/api/ticket-types/${tid('music/thuong')}/reservations`, { method: 'POST', token: tokens.hoanglong, body: { quantity: 1, holderName: b.name, holderEmail: b.email, couponCode: 'TRINH20' } }), 'reserve');
  must(await http(`/api/reservations/${r.reservationId}/cancel`, { method: 'POST', token: tokens.hoanglong }), 'cancel');
  return { reservationId: r.reservationId };
});

// S6-S8 waitlist on a 3-seat event: A and B buy, C holds, three people wait, one leaves, C releases -> the first fitting waiter is offered and pays
await step('techBuyA', () => buy('minhanh', 'tech/thamdu', 1, null));
await step('techBuyB', () => buy('quocbao', 'tech/thamdu', 1, null));
await step('techSeats', async () => {
  const bu = buyer('thuha');
  const hold = must(await http(`/api/ticket-types/${tid('tech/thamdu')}/reservations`, { method: 'POST', token: tokens.thuha, body: { quantity: 1, holderName: bu.name, holderEmail: bu.email } }), 'hold');
  return { holdReservationId: hold.reservationId };
});
const join = async (who, typeKey) => must(await http(`/api/ticket-types/${tid(typeKey)}/waitlist`, { method: 'POST', token: tokens[who], body: { quantity: 1, holderName: buyer(who).name, holderEmail: buyer(who).email } }), `join ${who}`);
await step('techWaitlist', async () => {
  const w1 = await join('giahuy', 'tech/thamdu'), w2 = await join('thanhmai', 'tech/thamdu'), w3 = await join('hoanglong', 'tech/thamdu');
  must(await http(`/api/waitlist/${w3.entryId}`, { method: 'DELETE', token: tokens.hoanglong }), 'leave w3');
  return { w1: w1.entryId, w2: w2.entryId, w3: w3.entryId };
});
await step('techOffer', async () => {
  must(await http(`/api/reservations/${R.techSeats.holdReservationId}/cancel`, { method: 'POST', token: tokens.thuha }), 'release hold');
  const w1 = R.techWaitlist.w1; // the scheduled job (30 s) offers the freed seat to the first waiter in line
  const entry = await wait('waitlist offer (job runs every 30 s)', async () => { const l = (await http('/api/my/waitlist', { token: tokens.giahuy })).json ?? []; const e = l.find((x) => x.entryId === w1); return e?.status === 'OFFERED' ? e : null; }, 80, 2000);
  const p = must(await http('/api/payment/requests', { method: 'POST', token: tokens.giahuy, body: { reservationId: entry.reservationId } }), 'pay offer');
  if (p.status !== 'COMPLETED') return { offerPaymentStatus: p.status, reservationId: entry.reservationId, note: 'payment declined by the MOCK provider; offer left to lapse' };
  await wait('offer converted', async () => { const l = (await http('/api/my/waitlist', { token: tokens.giahuy })).json ?? []; return l.find((x) => x.entryId === w1)?.status === 'CONVERTED'; }, 60, 2000);
  return { reservationId: entry.reservationId, status: 'CONVERTED' };
});
// S9 an offer left to lapse by itself (EXPIRED after the 10-minute hold)
await step('expiryOffer', async () => {
  const holder = await (async () => { const b = buyer('quocbao'); return must(await http(`/api/ticket-types/${tid('food/ngay')}/reservations`, { method: 'POST', token: tokens.quocbao, body: { quantity: 1, holderName: b.name, holderEmail: b.email } }), 'hold food'); })();
  const w = await join('ducthinh', 'food/ngay');
  must(await http(`/api/reservations/${holder.reservationId}/cancel`, { method: 'POST', token: tokens.quocbao }), 'release food');
  await wait('offer for the lapsing entry', async () => { const l = (await http('/api/my/waitlist', { token: tokens.ducthinh })).json ?? []; return l.find((x) => x.entryId === w.entryId)?.status === 'OFFERED'; }, 80, 2000);
  return { entryId: w.entryId, note: 'left unpaid on purpose: becomes EXPIRED by itself after the hold lapses' };
});

if (mode === 'apply') {
  const manifest = { dataset: 'v8.0', batch: 'BATCH-09', web: WEB, createdAt: new Date().toISOString(), accounts: BUYERS.map((b) => b.email), events: cat.events, coupons: R.coupons, steps: Object.keys(R), purchases: { trinh20: R.purchaseTrinh20, giam50k: R.purchaseGiam50k, dungmot: R.purchaseDungmot, free: R.purchaseFree, familyPurchase: R.familyPurchase, sixPackSale: R.sixPackSale }, waitlist: { techWaitlist: R.techWaitlist, techOffer: R.techOffer, expiryOffer: R.expiryOffer }, containsSecrets: false };
  fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2));
  console.log(JSON.stringify({ result: 'APPLIED', steps: Object.keys(R).length, manifest: path.relative(root, manifestPath) }, null, 2));
}
