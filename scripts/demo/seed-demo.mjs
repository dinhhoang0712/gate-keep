// Gate-Keep Unified Demo Dataset (unified-demo-v1). Runs inside the compose network as the `demo-seed` job, through the PUBLIC APIs of the stack it
// belongs to (nginx frontend -> identity / ticketing). SQL is used in exactly two places, both documented: marking the fake demo mailboxes as
// verified (MAIL_MODE=CAPTURE cannot deliver a link) and moving the 12 "ended" roster events into the past after they were created and sold
// (the API refuses past start dates). Everything else - events, banners, ticket types, reservations, MOCK/FREE payments, coupons, bundles, waitlist,
// guest tickets, transfers, online check-in - goes through the real business flows, so the outbox, Kafka, notification worker and the centralized
// audit ledger see it exactly like user activity.
//
//   node seed-demo.mjs auto      gate (DEMO_SEED_ENABLED) -> guard -> accounts -> events -> scenarios -> manifest -> validate   (container default)
//   node seed-demo.mjs validate  only the validation (exit 1 on any problem)
//
// Idempotent and resumable: every entity is looked up by its natural key before it is created; the manifest records the state; a re-run adds nothing.
// Existing data: when the stack already holds events/users that this job did not create, nothing is seeded unless DEMO_SEED_ALLOW_EXISTING=true.
// Secrets: passwords come from the environment, are never printed, and no token is written to the manifest.
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';

const VERSION = 'unified-demo-v1';
const WEB = (process.env.DEMO_WEB || 'http://frontend:8080').replace(/\/$/, '');
const STATE = process.env.DEMO_STATE_DIR || '/state';
const DATA = process.env.DEMO_DATA_DIR || path.join(path.dirname(new URL(import.meta.url).pathname), 'data');
const mode = process.argv[2] || 'auto';
const flag = (n, d = false) => { const v = (process.env[n] ?? '').toLowerCase(); return v === '' ? d : ['1', 'true', 'yes', 'on'].includes(v); };
const PW = { organizer: process.env.SEED_ORGANIZER_PASSWORD, buyer: process.env.SEED_USER_PASSWORD };
const ADMIN = { email: 'admin@ticketing.local', passwords: [process.env.SEED_ADMIN_PASSWORD, 'Admin@12345'].filter(Boolean) };
const DAY = 864e5, now = Date.now();
const iso = (v) => new Date(v).toISOString();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const log = (m) => console.log(`[demo ${new Date().toISOString().slice(11, 19)}] ${m}`);
const list = (j) => (Array.isArray(j) ? j : j?.content ?? []);

// ---------------------------------------------------------------------------------------------------------------------------------- HTTP
async function http(route, { method = 'GET', token, body, form, key } = {}) {
  const started = Date.now();
  for (let attempt = 0; attempt < 8; attempt++) {
    const headers = {};
    if (token) headers.Authorization = `Bearer ${token}`;
    if (key) headers['X-Device-Key'] = key;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    let res;
    try { res = await fetch(`${WEB}${route}`, { method, headers, body: form ?? (body !== undefined ? JSON.stringify(body) : undefined), signal: AbortSignal.timeout(60000) }); }
    catch (e) { if (attempt < 7) { await sleep(2000); continue; } throw e; }
    if (res.status === 429) { // the default auth limit is 5 requests per minute per IP: wait it out instead of weakening the limit (patient, bounded by a wall-clock budget)
      if (Date.now() - started > 25 * 60000) throw new Error(`rate limited for over 25 minutes: ${method} ${route}`);
      const ra = Number(res.headers.get('retry-after')); await sleep(Math.min(65000, (Number.isFinite(ra) && ra > 0 ? ra * 1000 : 15000)) + 500); attempt--; continue; }
    if (res.status === 502 || res.status === 503) { await sleep(2000 * (attempt + 1)); continue; }
    const text = await res.text(); let json = null; try { json = JSON.parse(text); } catch { /* not JSON */ }
    return { status: res.status, json };
  }
  throw new Error(`gave up after retries: ${method} ${route}`);
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what}: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 220)}`); return r.json; };
const tokens = new Map();
async function login(email, passwords) {
  if (tokens.has(email)) return tokens.get(email);
  for (const password of passwords) {
    const r = await http('/api/user/login', { method: 'POST', body: { email, password } });
    if (r.status === 200) { tokens.set(email, r.json.accessToken); return r.json.accessToken; }
  }
  return null;
}
const asAdmin = () => login(ADMIN.email, ADMIN.passwords);
const asOrganizer = (email) => login(email, [PW.organizer]);
const asBuyer = (email) => login(email, [PW.buyer]);

// ---------------------------------------------------------------------------------------------------------------------------------- SQL (two documented uses)
function sql(db, statement) {
  const bin = (process.env.DEMO_PSQL || 'psql -h postgres -U postgres').split(' ');
  const env = { ...process.env, PGPASSWORD: process.env.POSTGRES_ADMIN_PASSWORD || '' };
  const r = spawnSync(bin[0], [...bin.slice(1), '-d', db, '-At', '-v', 'ON_ERROR_STOP=1', '-c', statement], { env, encoding: 'utf8' });
  if (r.status !== 0) throw new Error(`psql ${db} failed: ${(r.stderr || '').slice(0, 300)}`);
  return r.stdout.trim();
}

// ---------------------------------------------------------------------------------------------------------------------------------- dataset
const roster = JSON.parse(fs.readFileSync(path.join(DATA, 'ticketing-roster.json'), 'utf8'));
const content = JSON.parse(fs.readFileSync(path.join(DATA, 'ticketing-content.json'), 'utf8')).events;
const ORGANIZERS = [...new Set(roster.events.map((e) => e.organizerEmail))].sort();
const prettyName = (email) => email.split('@')[0].split('.').map((p) => p[0].toUpperCase() + p.slice(1)).reverse().join(' ');
const BUYERS = ['Nguyễn Minh Anh', 'Trần Quốc Bảo', 'Lê Thu Hà', 'Phạm Gia Huy', 'Hoàng Đức Thịnh', 'Vũ Ngọc Lan', 'Đặng Hoài Nam', 'Bùi Khánh Linh', 'Đỗ Thanh Tùng', 'Ngô Bảo Châu', 'Dương Hải Yến', 'Lý Anh Khoa']
  .map((name, i) => ({ email: `khach.hang${String(i + 1).padStart(2, '0')}@example.test`, name }));
const MANIFEST_FILE = path.join(STATE, 'manifest.json');
const readManifest = () => { try { return JSON.parse(fs.readFileSync(MANIFEST_FILE, 'utf8')); } catch { return null; } };
const writeManifest = (m) => { fs.mkdirSync(STATE, { recursive: true }); fs.writeFileSync(MANIFEST_FILE, JSON.stringify(m, null, 2)); };

// ---------------------------------------------------------------------------------------------------------------------------------- phases
async function accounts() {
  const admin = await asAdmin(); if (!admin) throw new Error('cannot log in as admin@ticketing.local: is IDENTITY_SERVICE_FLYWAY_LOCATIONS=...,classpath:db/dev-seed set in .env?');
  const wanted = [...ORGANIZERS.map((email) => ({ email, name: prettyName(email), roles: ['USER', 'ORGANIZER'], password: PW.organizer })),
    ...BUYERS.map((b) => ({ ...b, roles: ['USER'], password: PW.buyer }))];
  const lookup = async (email) => list((await http(`/api/user/admin/users?q=${encodeURIComponent(email)}&size=5`, { token: admin })).json).find((u) => u.email === email);
  let created = 0; const rows = new Map();
  for (const a of wanted) {
    let row = await lookup(a.email);
    if (!row) {
      const reg = await http('/api/user/register', { method: 'POST', body: { email: a.email, password: a.password, fullName: a.name } });
      if (reg.status >= 400 && reg.status !== 409) throw new Error(`register ${a.email}: HTTP ${reg.status} ${JSON.stringify(reg.json)?.slice(0, 160)}`);
      row = await lookup(a.email); created++;
    }
    if (!row) throw new Error(`user ${a.email} missing after register`);
    rows.set(a.email, row);
  }
  // mailboxes are fake and MAIL_MODE=CAPTURE cannot deliver a verification link: mark exactly these demo addresses as verified (documented SQL use #1)
  const emails = wanted.map((a) => `'${a.email}'`).join(',');
  sql('identity_service', `UPDATE users SET email_verified = true WHERE email IN (${emails}) AND email_verified = false`);
  for (const a of wanted) {
    const row = rows.get(a.email);
    const have = (row.roles ?? []).map((r) => (typeof r === 'string' ? r : r.name ?? r.role));
    if (a.roles.some((r) => !have.includes(r))) must(await http(`/api/user/admin/users/${row.id ?? row.userId}/roles`, { method: 'PATCH', token: admin, body: { roles: a.roles } }), `roles ${a.email}`);
  }
  log(`accounts: ${ORGANIZERS.length} organizers + ${BUYERS.length} buyers ready (${created} newly registered)`);
}

async function ownEvents(token) {
  const out = []; for (let p = 0; p < 20; p++) { const j = (await http(`/api/manage/events?page=${p}&size=100`, { token })).json; const rows = list(j); out.push(...rows); if (Array.isArray(j) || !rows.length || p + 1 >= (j.totalPages ?? 1)) break; }
  return out;
}
async function uploadBanner(token, key) {
  const file = path.join(DATA, 'banners', `${key}.jpg`); if (!fs.existsSync(file)) return null;
  const form = new FormData(); form.append('file', new Blob([fs.readFileSync(file)], { type: 'image/jpeg' }), `${key}.jpg`);
  return must(await http('/api/manage/event-images', { method: 'POST', token, form }), `banner ${key}`).url;
}

async function events() {
  const shifted = []; let created = 0, total = 0;
  for (const email of ORGANIZERS) {
    const token = await asOrganizer(email); if (!token) throw new Error(`organizer ${email} cannot log in`);
    const mine = await ownEvents(token);
    for (const e of roster.events.filter((x) => x.organizerEmail === email)) {
      total++;
      let ev = mine.find((x) => x.name === e.name);
      const historical = new Date(e.startsAt).getTime() < now + DAY;
      const delta = historical ? new Date(e.startsAt).getTime() - (now + 4 * DAY) : 0; // negative: how far back the final dates move
      const at = (v) => (v ? iso(new Date(v).getTime() - delta) : undefined);
      if (!ev) {
        const bannerUrl = await uploadBanner(token, e.seedKey);
        const text = content[e.seedKey]?.description ?? e.description;
        ev = must(await http('/api/event', { method: 'POST', token, body: { name: e.name, venue: e.venue, description: text, bannerUrl, category: e.category,
          startsAt: at(e.startsAt), endsAt: at(e.endsAt), salesStartAt: at(e.salesStartAt), salesEndAt: at(e.salesEndAt), status: e.targetStatus === 'DRAFT' ? 'DRAFT' : 'PUBLISHED' } }), `event ${e.seedKey}`);
        created++;
      }
      const have = list((await http(`/api/event/${ev.eventId}/ticket-types`, { token })).json);
      for (const t of e.ticketTypes ?? []) if (!have.find((x) => x.name === t.name))
        must(await http(`/api/event/${ev.eventId}/ticket-types`, { method: 'POST', token, body: { name: t.name, priceCents: t.priceCents, quota: t.quota, maxEntries: t.maxEntries ?? 1,
          bundleSize: t.bundleSize ?? 1, validFrom: at(t.validFrom) ?? iso(now - DAY), validUntil: at(t.validUntil) ?? at(e.endsAt) } }), `type ${t.seedKey}`);
      if (e.targetStatus === 'CANCELLED' && ev.status !== 'CANCELLED')
        must(await http(`/api/event/${ev.eventId}`, { method: 'PATCH', token, body: { status: 'CANCELLED', cancelReason: e.cancelReason ?? 'Ban tổ chức hủy chương trình.' } }), `cancel ${e.seedKey}`);
      if (historical) shifted.push({ eventId: ev.eventId, delta });
    }
  }
  log(`events: ${total} roster events present (${created} newly created)`);
  return shifted;
}

// Moves the ended events (and their ticket types) back into the past once their sales are done (documented SQL use #2). Idempotent: only events still in the future move.
function moveEndedIntoThePast(shifted) {
  let moved = 0;
  for (const s of shifted) {
    const ms = Math.round(s.delta / 1000); // seconds, negative
    const n = sql('ticketing_platform', `WITH e AS (UPDATE events SET starts_at = starts_at + interval '${ms} seconds', ends_at = ends_at + interval '${ms} seconds',
      sales_start_at = sales_start_at + interval '${ms} seconds', sales_end_at = sales_end_at + interval '${ms} seconds' WHERE event_id = '${s.eventId}' AND starts_at > now() RETURNING event_id),
      t AS (UPDATE ticket_types SET valid_from = valid_from + interval '${ms} seconds', valid_until = valid_until + interval '${ms} seconds' WHERE event_id IN (SELECT event_id FROM e) RETURNING 1)
      SELECT count(*) FROM e`);
    moved += Number(n);
  }
  log(`history: ${moved} ended events moved into the past`);
}

const SHOW = { organizer: 'nam.vo@reliableticket.local' };
async function scenarios(state, persist = () => {}) {
  const token = await asOrganizer(SHOW.organizer);
  const mine = await ownEvents(token);
  const ensureEvent = async (name, venue, description, startsInDays, types, extra = {}) => {
    let ev = mine.find((x) => x.name === name);
    if (!ev) ev = must(await http('/api/event', { method: 'POST', token, body: { name, venue, description, category: extra.category ?? 'MUSIC', status: 'PUBLISHED',
      startsAt: iso(now + startsInDays * DAY), endsAt: iso(now + startsInDays * DAY + 4 * 36e5), bannerUrl: extra.banner ? await uploadBanner(token, extra.banner) : undefined } }), `event ${name}`);
    const have = list((await http(`/api/event/${ev.eventId}/ticket-types`, { token })).json); const ids = {};
    for (const t of types) { let x = have.find((h) => h.name === t.name);
      if (!x) x = must(await http(`/api/event/${ev.eventId}/ticket-types`, { method: 'POST', token, body: { ...t, maxEntries: t.maxEntries ?? 1, bundleSize: t.bundleSize ?? 1, validFrom: iso(now - DAY), validUntil: iso(now + (startsInDays + 1) * DAY) } }), `type ${t.name}`);
      ids[t.name] = x.ticketTypeId ?? x.id; }
    return { eventId: ev.eventId, ids };
  };
  const reserve = async (buyer, typeId, qty = 1, couponCode) => http(`/api/ticket-types/${typeId}/reservations`, { method: 'POST', token: await asBuyer(buyer.email),
    body: { quantity: qty, holderName: buyer.name, holderEmail: buyer.email, ...(couponCode ? { couponCode } : {}) } });
  const pay = async (buyer, reservationId) => must(await http('/api/payment/requests', { method: 'POST', token: await asBuyer(buyer.email), body: { reservationId } }), 'pay');
  // The MOCK gateway declines a share of the charges on purpose (a declined payment cancels its reservation): try again, so a scenario ends with the ticket it promises.
  const buy = async (buyer, typeId, qty = 1, coupon) => {
    for (let attempt = 1; ; attempt++) {
      const r = must(await reserve(buyer, typeId, qty, coupon), 'reserve'); const payment = await pay(buyer, r.reservationId);
      if (String(payment?.status ?? payment?.paymentStatus ?? 'COMPLETED').toUpperCase() !== 'FAILED' || attempt >= 8) return { reservation: r, payment };
    }
  };
  const myTickets = async (b) => list((await http('/api/my/tickets?size=200', { token: await asBuyer(b.email) })).json);
  // ticket issuance is asynchronous (payment -> outbox -> Kafka -> consumer): wait until the ticket is ISSUED and carries its QR
  const issuedTicket = async (b, eventId) => { for (let i = 0; i < 60; i++) { const t = (await myTickets(b)).find((x) => x.eventId === eventId && x.status === 'ISSUED' && x.qrPayload); if (t) return t; await sleep(2000); } return null; };

  // S1 - catalogue purchases: MOCK paid + FREE tickets on the rich events (2 buyers each, 6 events)
  const orgAll = await ownEvents(token); const eligible = roster.events.filter((e) => e.organizerEmail === SHOW.organizer && e.targetStatus === 'PUBLISHED' && new Date(e.startsAt) > now + 2 * DAY).slice(0, 2);
  if (!state.s1) {
    for (const e of eligible) { const ev = orgAll.find((x) => x.name === e.name); if (!ev) continue; const types = list((await http(`/api/event/${ev.eventId}/ticket-types`)).json);
      for (const [i, b] of BUYERS.slice(0, 3).entries()) { const t = types[i % types.length]; if (t) await buy(b, t.ticketTypeId ?? t.id); } }
    state.s1 = true; persist(); log('S1 purchases (MOCK and FREE tickets) done');
  }

  // S2 - concurrency: 5 seats, 8 buyers racing; the losers join the waitlist (asynchronous offer when a hold is released)
  const hot = await ensureEvent('Demo - Đêm diễn giới hạn 5 chỗ (tranh vé đồng thời)', 'Nhà hát Hòa Bình, TP.HCM', 'Sự kiện minh họa tranh chấp đồng thời: 5 chỗ, 8 người mua cùng lúc. Hệ thống không bao giờ bán vượt số lượng.', 20,
    [{ name: 'Hạng đặc biệt', priceCents: 80000000, quota: 5 }], { banner: 'SD2-EVT-002' });
  if (!state.s2) {
    const results = await Promise.all(BUYERS.slice(0, 8).map((b) => reserve(b, hot.ids['Hạng đặc biệt'])));
    const won = []; const lost = [];
    results.forEach((r, i) => (r.status === 201 ? won : lost).push({ b: BUYERS[i], r }));
    for (const w of won.slice(0, 4)) await pay(w.b, w.r.json.reservationId); // 4 pay, 1 keeps holding the last seat
    state.holdBuyer = won[4]?.b.email; state.holdReservation = won[4]?.r.json.reservationId;
    for (const l of lost.slice(0, 3)) await http(`/api/ticket-types/${hot.ids['Hạng đặc biệt']}/waitlist`, { method: 'POST', token: await asBuyer(l.b.email), body: { quantity: 1, holderName: l.b.name, holderEmail: l.b.email } });
    state.s2 = { won: won.length, lost: lost.length }; persist(); log(`S2 concurrency: ${won.length} reserved, ${lost.length} refused (sold out), waitlist joined`);
  }

  // S3 - coupon + bundle + FREE
  const promo = await ensureEvent('Demo - Hòa nhạc Mùa xuân (mã giảm giá, vé nhóm, vé miễn phí)', 'Nhà hát Lớn Hà Nội', 'Sự kiện minh họa mã giảm giá DEMO20 (giảm 20%), vé nhóm 4 người và vé miễn phí.', 35,
    [{ name: 'Vé thường', priceCents: 45000000, quota: 100 }, { name: 'Vé nhóm 4 người', priceCents: 150000000, quota: 20, bundleSize: 4 }, { name: 'Vé miễn phí', priceCents: 0, quota: 50 }], { banner: 'SD2-EVT-001' });
  if (!state.s3) {
    const have = list((await http(`/api/manage/events/${promo.eventId}/coupons`, { token })).json);
    if (!have.find((c) => c.code === 'DEMO20')) must(await http(`/api/manage/events/${promo.eventId}/coupons`, { method: 'POST', token, body: { code: 'DEMO20', type: 'PERCENT', value: 20, maxRedemptions: 50, validFrom: iso(now - DAY), validUntil: iso(now + 30 * DAY) } }), 'coupon');
    await buy(BUYERS[3], promo.ids['Vé thường'], 2, 'DEMO20'); await buy(BUYERS[4], promo.ids['Vé nhóm 4 người']); await buy(BUYERS[5], promo.ids['Vé miễn phí']);
    state.s3 = true; persist(); log('S3 coupon DEMO20, 4-person bundle and free ticket done');
  }

  // S4 - guest tickets + transfer + online check-in with duplicate detection
  const gate = await ensureEvent('Demo - Hội thảo Công nghệ (khách mời và soát vé)', 'Trung tâm Hội nghị Quốc gia, Hà Nội', 'Sự kiện minh họa vé khách mời, chuyển nhượng vé và soát vé trực tuyến với phát hiện vé trùng.', 2,
    [{ name: 'Vé tham dự', priceCents: 30000000, quota: 100 }], { category: 'SEMINAR', banner: 'SD2-EVT-020' });
  const s4 = state.s4 ?? (state.s4 = {});
  if (!s4.guests) {
    must(await http(`/api/manage/events/${gate.eventId}/guests`, { method: 'POST', token, body: { ticketTypeId: gate.ids['Vé tham dự'], guests: [
      { name: BUYERS[6].name, email: BUYERS[6].email }, { name: BUYERS[7].name, email: BUYERS[7].email }, { name: 'Khách mời chưa có tài khoản', email: 'khach.moi.chua.dang.ky@example.test' }] } }), 'guests');
    s4.guests = 3; persist();
  }
  if (!s4.bought) { await buy(BUYERS[8], gate.ids['Vé tham dự']); s4.bought = true; persist(); }
  if (!s4.transferred) {
    const mineT = await issuedTicket(BUYERS[8], gate.eventId);
    if (mineT) { must(await http(`/api/ticket/${mineT.ticketId}/transfer`, { method: 'POST', token: await asBuyer(BUYERS[8].email), body: { toEmail: BUYERS[9].email, holderName: BUYERS[9].name } }), 'transfer'); s4.transferred = true; persist(); }
    else log('S4: purchased ticket not issued in time; transfer skipped (re-run to retry)');
  }
  if (!s4.first) {
    const guestTicket = await issuedTicket(BUYERS[6], gate.eventId);
    if (guestTicket) {
      const dev = must(await http('/api/checkin/devices', { method: 'POST', token, body: { label: 'Demo - Cổng A', eventId: gate.eventId } }), 'device');
      const key = dev.apiKey ?? dev.key;
      const scan = () => http('/api/checkin', { method: 'POST', key, body: { qrPayload: guestTicket.qrPayload, idempotencyKey: randomUUID(), clientCheckinAt: iso(Date.now()) } });
      const first = await scan(); s4.first = first.json?.outcome ?? first.status; persist();
      const second = await scan(); s4.second = second.json?.outcome ?? second.status; persist();
    } else log('S4: guest ticket not issued in time; check-in skipped (re-run to retry)');
  }
  s4.eventId = gate.eventId; persist(); log(`S4 guests, transfer and check-in: ${JSON.stringify(s4)}`);
  // S5 - phone check-in rehearsal: 12 ISSUED tickets (6 buyers x 2) for an event that starts today; the buyers' QR codes are scanned from a PC screen
  const phone = await ensureEvent('Demo - Soát vé thử trên điện thoại (hôm nay)', 'Nhà văn hóa Thanh Niên, TP.HCM', 'Sự kiện dành cho buổi thử soát vé bằng điện thoại thật: đăng nhập khach.hang01…khach.hang06 để lấy mã QR, rồi quét bằng thiết bị soát vé.', 0.25,
    [{ name: 'Vé vào cửa', priceCents: 20000000, quota: 60 }], { category: 'SEMINAR', banner: 'SD2-EVT-005' });
  const s5 = state.s5 ?? (state.s5 = {});
  if (!s5.bought) {
    for (const b of BUYERS.slice(0, 6)) { // top-up to exactly 2 live tickets per buyer, so a re-run after a declined payment never over-buys
      const have = (await myTickets(b)).filter((x) => x.eventId === phone.eventId && ['ISSUED', 'RESERVED'].includes(x.status)).length;
      if (have < 2) await buy(b, phone.ids['Vé vào cửa'], 2 - have);
    }
    s5.bought = true; s5.eventId = phone.eventId; persist(); log('S5 phone rehearsal event: 6 buyers x 2 tickets bought');
  }
  state.showcase = { hot: hot.eventId, promo: promo.eventId, gate: gate.eventId, phone: phone.eventId };
  return state;
}

// ---------------------------------------------------------------------------------------------------------------------------------- validation
async function validate() {
  const problems = [], facts = {};
  const need = (ok, msg) => { if (!ok) problems.push(msg); };
  const admin = await asAdmin(); need(!!admin, 'admin login failed');
  for (const email of [ORGANIZERS[0]]) need(!!(await asOrganizer(email)), `organizer login failed: ${email}`);
  need(!!(await asBuyer(BUYERS[0].email)), 'buyer login failed');
  const pub = list((await http('/api/event?size=200')).json); facts.publicEvents = pub.length;
  const expectPublished = roster.events.filter((e) => e.targetStatus === 'PUBLISHED' && new Date(e.startsAt) > now).length;
  need(pub.length >= Math.min(expectPublished, 100) - 5, `public catalog has ${pub.length} events (roster expects ~${expectPublished}+)`);
  const rosterNames = new Set(roster.events.map((e) => e.name)); const orgToken = await asOrganizer(ORGANIZERS[0]); const demoPub = (await ownEvents(orgToken)).filter((e) => rosterNames.has(e.name) && e.status === 'PUBLISHED'); const withBanner = demoPub.filter((e) => e.bannerUrl); facts.demoPublicEvents = demoPub.length;
  need(demoPub.length > 0 && withBanner.length >= demoPub.length * 0.8, `only ${withBanner.length}/${demoPub.length} public demo events have a banner`);
  if (withBanner[0]) { const img = await fetch(`${WEB}${withBanner[0].bannerUrl}`); need(img.status === 200 && (img.headers.get('content-type') ?? '').startsWith('image/'), `banner not served: HTTP ${img.status}`); }
  const dbq = (db, q) => Number(sql(db, q));
  const inv = {
    oversell: dbq('ticketing_platform', 'SELECT count(*) FROM ticket_types WHERE issued_count + reserved_count > quota'),
    duplicatePaymentPerReservation: dbq('ticketing_platform', "SELECT count(*) FROM (SELECT reservation_id FROM payment_requests WHERE status='COMPLETED' GROUP BY 1 HAVING count(*) > 1) x"),
    completedPaymentWithoutTicket: dbq('ticketing_platform', "SELECT count(*) FROM payment_requests p WHERE p.status='COMPLETED' AND p.completed_at < now() - interval '2 minutes' AND NOT EXISTS (SELECT 1 FROM tickets t WHERE t.reservation_id=p.reservation_id)"),
    unverifiedDemoAccounts: dbq('identity_service', `SELECT count(*) FROM users WHERE email IN (${[...ORGANIZERS, ...BUYERS.map((b) => b.email)].map((e) => `'${e}'`).join(',')}) AND NOT email_verified`),
  };
  facts.invariants = inv; for (const [k, v] of Object.entries(inv)) need(v === 0, `invariant ${k} = ${v}`);
  const counts = { events: dbq('ticketing_platform', 'SELECT count(*) FROM events'), tickets: dbq('ticketing_platform', 'SELECT count(*) FROM tickets'),
    payments: dbq('ticketing_platform', "SELECT count(*) FROM payment_requests WHERE status='COMPLETED'"), coupons: dbq('ticketing_platform', 'SELECT count(*) FROM coupons WHERE code=\'DEMO20\''),
    waitlist: dbq('ticketing_platform', 'SELECT count(*) FROM waitlist_entries'), checkins: dbq('ticketing_platform', 'SELECT count(*) FROM checkin_records'),
    auditSourceEvents: dbq('ticketing_platform', 'SELECT count(*) FROM audit_source_event'), historicalEvents: dbq('ticketing_platform', 'SELECT count(*) FROM events WHERE ends_at < now()'),
    cancelledEvents: dbq('ticketing_platform', "SELECT count(*) FROM events WHERE status='CANCELLED'"), draftEvents: dbq('ticketing_platform', "SELECT count(*) FROM events WHERE status='DRAFT'") };
  facts.counts = counts;
  need(counts.events >= roster.events.length, `events ${counts.events} < roster ${roster.events.length}`); need(counts.tickets > 5, 'no tickets sold'); need(counts.payments > 3, 'no completed payments');
  need(counts.coupons === 1, 'coupon DEMO20 missing'); need(counts.waitlist >= 1, 'no waitlist entry'); need(counts.checkins >= 2, 'no check-in records (first scan + duplicate expected)');
  need(counts.historicalEvents >= 10, `only ${counts.historicalEvents} ended events`); need(counts.cancelledEvents >= 6, `only ${counts.cancelledEvents} cancelled events`); need(counts.draftEvents >= 12, `only ${counts.draftEvents} draft events`);
  need(counts.auditSourceEvents > 50, 'audit source events missing');
  const phoneSql = "SELECT count(*) FROM tickets t JOIN events e ON e.event_id = t.event_id WHERE e.name LIKE 'Demo - Soát vé thử trên điện thoại%' AND t.status = 'ISSUED'";
  let phoneIssued = dbq('ticketing_platform', phoneSql);
  for (let i = 0; i < 30 && phoneIssued < 12; i++) { await sleep(5000); phoneIssued = dbq('ticketing_platform', phoneSql); } // issuance is asynchronous (outbox -> Kafka)
  facts.phoneRehearsalTicketsIssued = phoneIssued; need(phoneIssued >= 12, `phone rehearsal event has ${phoneIssued}/12 issued tickets`);
  const dup = dbq('ticketing_platform', "SELECT count(*) FROM checkin_records WHERE outcome = 'DUPLICATE'"); facts.duplicateScans = dup; need(dup >= 1, 'no DUPLICATE check-in outcome recorded');
  return { result: problems.length ? 'FAIL' : 'PASS', problems, facts };
}

// ---------------------------------------------------------------------------------------------------------------------------------- main
async function waitForStack() {
  for (let i = 0; i < 90; i++) { try { const r = await fetch(`${WEB}/api/event?size=1`, { signal: AbortSignal.timeout(5000) }); if (r.status === 200) return; } catch { /* not up yet */ } await sleep(5000); }
  throw new Error('stack did not become ready in time');
}
async function main() {
  if (mode === 'validate') { const v = await validate(); console.log(JSON.stringify(v, null, 1)); process.exit(v.result === 'PASS' ? 0 : 1); }
  if (!flag('DEMO_SEED_ENABLED')) { log('DEMO_SEED_ENABLED is not true: clean mode, nothing seeded'); return; }
  for (const k of ['SEED_ORGANIZER_PASSWORD', 'SEED_USER_PASSWORD', 'POSTGRES_ADMIN_PASSWORD']) if (!process.env[k]) throw new Error(`${k} must be set in .env`);
  await waitForStack();
  let manifest = readManifest();
  if (!manifest) {
    const existing = list((await http('/api/event?size=1')).json).length > 0 || (await (async () => { const a = await asAdmin(); const u = a ? list((await http('/api/user/admin/users?size=5', { token: a })).json) : []; return u.length > 1; })());
    if (existing && !flag('DEMO_SEED_ALLOW_EXISTING')) { log('the stack already holds data this job did not create: nothing seeded (set DEMO_SEED_ALLOW_EXISTING=true to add the demo dataset anyway)'); return; }
    manifest = { dataset: VERSION, startedAt: iso(Date.now()), phases: {}, state: {} };
    writeManifest(manifest); // recorded before the first account exists: a run that is interrupted resumes instead of being mistaken for foreign data
  }
  if (manifest.dataset !== VERSION) log(`manifest was written by ${manifest.dataset}; running ${VERSION} idempotently`);
  const phase = async (name, fn) => { const r = await fn(); manifest.phases[name] = { at: iso(Date.now()) }; writeManifest(manifest); return r; };
  await phase('accounts', accounts);
  const shifted = await phase('events', events);
  manifest.state = manifest.state ?? {};
  manifest.state = await phase('scenarios', () => scenarios(manifest.state, () => writeManifest(manifest)));
  // sales of the ended events are over: move them into the past (only events that are still in the future move)
  moveEndedIntoThePast(shifted); manifest.phases.history = { at: iso(Date.now()) };
  // outbox -> Kafka -> ticket issuance is asynchronous: give it a moment before validating
  await sleep(20000);
  const v = await validate(); manifest.validation = { result: v.result, at: iso(Date.now()), facts: v.facts, problems: v.problems }; manifest.completedAt = iso(Date.now()); writeManifest(manifest);
  console.log(JSON.stringify(v, null, 1)); if (v.result !== 'PASS') process.exit(1);
}
main().catch((e) => { console.error(`demo seed failed: ${e.message}`); process.exit(1); });
