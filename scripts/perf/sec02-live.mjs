#!/usr/bin/env node
// SEC-02 live verification (BATCH-14) against the ISOLATED stack only (ticketing.require-verified-email=true, mail sink reachable).
//   node scripts/perf/sec02-live.mjs <mail-dir> <result.json>
// <mail-dir> is the directory the capture SMTP sink writes .eml files to. Tokens and passwords are never printed or stored.
import fs from 'node:fs';
import { randomUUID } from 'node:crypto';

const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:18087';
const TICKETING = process.env.TICKETING_URL || 'http://localhost:18091';
for (const u of [IDENTITY, TICKETING]) if (/:(8087|8091|5173)\b/.test(u)) throw new Error(`refusing to run against the development stack: ${u}`);
const [mailDir, resultPath] = process.argv.slice(2);
const tag = randomUUID().slice(0, 6);
const results = [];
const record = (id, name, expected, actual) => {
  const pass = String(actual) === String(expected);
  results.push({ id, name, expected, actual, status: pass ? 'PASS' : 'FAIL' });
  console.log(`${pass ? 'PASS' : 'FAIL'}  ${id} ${name} -> ${actual}${pass ? '' : ` (expected ${expected})`}`);
};

async function call(base, route, { method = 'GET', token, body, key } = {}) {
  const r = await fetch(base + route, {
    method,
    headers: { ...(token && { Authorization: `Bearer ${token}` }), ...(key && { 'X-Device-Key': key }), ...(body !== undefined && { 'Content-Type': 'application/json' }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await r.text();
  let json = null; try { json = text ? JSON.parse(text) : null; } catch { /* not JSON */ }
  return { status: r.status, json, text };
}
const login = async (email, password) => (await call(IDENTITY, '/api/user/login', { method: 'POST', body: { email, password } })).json;
const iso = (ms) => new Date(Date.now() + ms).toISOString();
const day = 86400000;

/** Token of the newest captured mail for `to` whose subject matches; polls up to 90 s. */
async function mailToken(to, subjectRe, notBefore = 0) {
  for (let i = 0; i < 45; i++) {
    const files = fs.readdirSync(mailDir).filter((f) => f.includes(to)).sort().reverse();
    for (const f of files) {
      const p = `${mailDir}/${f}`;
      if (fs.statSync(p).mtimeMs < notBefore) continue;
      const text = fs.readFileSync(p, 'latin1').replace(/=\r?\n/g, '');
      if (subjectRe.test(text.match(/^Subject:.*$/m)?.[0] ?? '')) { const m = text.match(/[?&]token=([A-Za-z0-9._~-]+)/); if (m) return m[1]; }
    }
    await new Promise((r) => setTimeout(r, 2000));
  }
  throw new Error(`no mail for ${to}`);
}

// ---- fixtures: an event with a free ticket type and three invited guests (tickets are ISSUED to their emails)
const admin = (await login('admin@ticketing.local', process.env.SEED_ADMIN_PASSWORD || 'Admin@12345')).accessToken;
const A = admin;
const event = (await call(TICKETING, '/api/event', { method: 'POST', token: A, body: { name: `SEC02 ${tag}`, venue: 'Hall', description: 'sec02', startsAt: iso(3 * day), endsAt: iso(4 * day), category: 'OTHER' } })).json;
const type = (await call(TICKETING, `/api/event/${event.eventId}/ticket-types`, { method: 'POST', token: A, body: { name: 'Guest', priceCents: 0, quota: 20, validFrom: iso(-3600000), validUntil: iso(30 * day) } })).json;
const emails = { g1: `sec02-g1-${tag}@guest.invalid`, g2: `sec02-g2-${tag}@guest.invalid`, g3: `sec02-g3-${tag}@guest.invalid`, other: `sec02-other-${tag}@guest.invalid` };
const invite = await call(TICKETING, `/api/manage/events/${event.eventId}/guests`, { method: 'POST', token: A, body: { ticketTypeId: type.ticketTypeId, guests: ['g1', 'g2', 'g3'].map((k) => ({ name: k, email: emails[k] })) } });
record('S02-00', 'organizer invites three guests', 201, invite.status);
await new Promise((r) => setTimeout(r, 6000)); // issuance is asynchronous
const tickets = (await call(TICKETING, `/api/event/${event.eventId}/tickets?size=50`, { token: A })).json.content;
const ticketOf = (k) => tickets.find((t) => t.ownerEmail === emails[k]);
record('S02-01', 'guest tickets exist and are ISSUED', 'ISSUED,ISSUED,ISSUED', ['g1', 'g2', 'g3'].map((k) => ticketOf(k)?.status).join(','));

const P1 = `Pre-hijack-${tag}-1`, P2 = `Owner-new-${tag}-2`, PG = `Guest-ok-${tag}-3`;
const register = (email, password) => call(IDENTITY, '/api/user/register', { method: 'POST', body: { email, password, fullName: 'Sec02' } });

// ---- A. pre-hijacking: an attacker registers the guest's address first and never verifies it
const t0 = Date.now();
record('S02-02', 'attacker registers the guest address (account is created unverified)', 201, (await register(emails.g1, P1)).status);
const atk = await login(emails.g1, P1);
const T1 = ticketOf('g1').ticketId;
const fresh = (r) => ({ status: r.status, leaked: /qrPayload"\s*:\s*"[^"]/.test(r.text) });
let r = await call(TICKETING, '/api/my/tickets', { token: atk.accessToken });
record('S02-03', 'unverified account: GET /api/my/tickets', 403, r.status);
r = await call(TICKETING, `/api/ticket/${T1}`, { token: atk.accessToken });
record('S02-04', 'unverified account: GET /api/ticket/{id} of the guest (direct API)', 403, r.status);
record('S02-05', 'no QR payload in any refused body', false, fresh(r).leaked);
record('S02-06', 'unverified account: POST resend', 403, (await call(TICKETING, `/api/ticket/${T1}/resend`, { method: 'POST', token: atk.accessToken })).status);
record('S02-07', 'unverified account: POST transfer', 403, (await call(TICKETING, `/api/ticket/${T1}/transfer`, { method: 'POST', token: atk.accessToken, body: { toEmail: 'x@guest.invalid', holderName: 'X' } })).status);
const stillOwner = (await call(TICKETING, `/api/event/${event.eventId}/tickets?size=50`, { token: A })).json.content.find((t) => t.ticketId === T1);
record('S02-08', 'the ticket is untouched by the refused transfer (still ISSUED to the guest)', `ISSUED,${emails.g1}`, `${stillOwner.status},${stillOwner.ownerEmail}`);

// ---- B. the mailbox owner proves control: verification now grants the account access (current authority, token not re-issued)
const vtoken = await mailToken(emails.g1, /Verify/i, t0);
record('S02-09', 'mailbox owner verifies the address', 204, (await call(IDENTITY, '/api/user/email/verify', { method: 'POST', body: { token: vtoken } })).status);
r = await call(TICKETING, `/api/ticket/${T1}`, { token: atk.accessToken });
record('S02-10', 'after verification, the SAME old access token reads the ticket (authority is re-read, claim is not trusted)', 200, r.status);
record('S02-11', 'owner sees the QR', true, /qrPayload"\s*:\s*"[^"]/.test(r.text));

// ---- C. account recovery: attacker pre-registered g2, the real owner recovers the account by password reset
const t1 = Date.now();
await register(emails.g2, P1);
const atk2 = await login(emails.g2, P1);
await call(IDENTITY, '/api/user/password/forgot', { method: 'POST', body: { email: emails.g2 } });
const rtoken = await mailToken(emails.g2, /reset/i, t1);
record('S02-12', 'owner resets the password through the mailbox', 204, (await call(IDENTITY, '/api/user/password/reset', { method: 'POST', body: { token: rtoken, newPassword: P2 } })).status);
record('S02-13', "attacker's refresh token is revoked by the reset", 401, (await call(IDENTITY, '/api/user/refresh', { method: 'POST', body: { refreshToken: atk2.refreshToken } })).status);
record('S02-14', "attacker's old password no longer logs in", 401, (await call(IDENTITY, '/api/user/login', { method: 'POST', body: { email: emails.g2, password: P1 } })).status);
const T2 = ticketOf('g2').ticketId;
record('S02-15', "attacker's still-valid access token gets no ticket (reset does NOT verify the address)", 403, (await call(TICKETING, `/api/ticket/${T2}`, { token: atk2.accessToken })).status);
const owner2 = await login(emails.g2, P2);
record('S02-16', 'owner after reset but before verification is also gated', 403, (await call(TICKETING, '/api/my/tickets', { token: owner2.accessToken })).status);
const t2 = Date.now();
await call(IDENTITY, '/api/user/email/verify/resend', { method: 'POST', token: owner2.accessToken, body: { email: emails.g2 } });
const v2 = await mailToken(emails.g2, /Verify/i, t2);
await call(IDENTITY, '/api/user/email/verify', { method: 'POST', body: { token: v2 } });
record('S02-17', 'owner verifies, then reads the ticket', 200, (await call(TICKETING, `/api/ticket/${T2}`, { token: owner2.accessToken })).status);

// ---- D. a legitimate guest registers normally
const t3 = Date.now();
await register(emails.g3, PG);
const v3 = await mailToken(emails.g3, /Verify/i, t3);
await call(IDENTITY, '/api/user/email/verify', { method: 'POST', body: { token: v3 } });
const g3 = await login(emails.g3, PG);
const T3 = ticketOf('g3').ticketId;
r = await call(TICKETING, '/api/my/tickets', { token: g3.accessToken });
record('S02-18', 'legitimate verified guest lists tickets', 200, r.status);
const g3Ticket = (await call(TICKETING, `/api/ticket/${T3}`, { token: g3.accessToken })).json;
record('S02-19', 'legitimate verified guest reads the ticket with its QR', true, Boolean(g3Ticket?.qrPayload));
record('S02-20', 'legitimate verified guest can request a resend', 202, (await call(TICKETING, `/api/ticket/${T3}/resend`, { method: 'POST', token: g3.accessToken })).status);

// ---- E. other boundaries
await register(emails.other, PG);
const t4 = Date.now();
const vo = await mailToken(emails.other, /Verify/i, t4 - 5000).catch(() => null);
if (vo) await call(IDENTITY, '/api/user/email/verify', { method: 'POST', body: { token: vo } });
const other = await login(emails.other, PG);
record('S02-21', "a VERIFIED stranger gets 404 for someone else's ticket", 404, (await call(TICKETING, `/api/ticket/${T3}`, { token: other.accessToken })).status);
const adminView = await call(TICKETING, `/api/ticket/${T3}`, { token: A });
record('S02-22', 'ADMIN reads state of a guest ticket', 200, adminView.status);
record('S02-23', "ADMIN never receives the guest's QR", false, /qrPayload"\s*:\s*"[^"]/.test(adminView.text));

// ---- F. check-in devices are unaffected by the Buyer rules
const device = (await call(TICKETING, '/api/checkin/devices', { method: 'POST', token: A, body: { label: `sec02-${tag}`, eventId: event.eventId } })).json;
const scan = await call(TICKETING, '/api/checkin', { method: 'POST', key: device.apiKey, body: { qrPayload: g3Ticket.qrPayload, idempotencyKey: randomUUID(), clientCheckinAt: new Date().toISOString() } });
record('S02-24', 'device key (no user JWT, unverified-email rules do not apply) scans the guest QR online', 'ACCEPTED', scan.json?.outcome);
const scan2 = await call(TICKETING, '/api/checkin', { method: 'POST', key: device.apiKey, body: { qrPayload: g3Ticket.qrPayload, idempotencyKey: randomUUID(), clientCheckinAt: new Date().toISOString() } });
record('S02-25', 'second scan is a DUPLICATE (anti-reuse intact)', 'DUPLICATE', scan2.json?.outcome);
record('S02-26', 'device offline-authority endpoint still answers', 200, (await call(TICKETING, '/api/checkin/offline/authority', { method: 'POST', key: device.apiKey })).status);
const ownerAfterScan = await call(TICKETING, `/api/ticket/${T3}`, { token: g3.accessToken });
record('S02-27', 'owner still reads the ticket after the scan', 200, ownerAfterScan.status);

fs.writeFileSync(resultPath, JSON.stringify({ tag, results }, null, 1));
const failed = results.filter((x) => x.status !== 'PASS');
console.log(`\n${results.length - failed.length}/${results.length} PASS`);
process.exitCode = failed.length ? 1 : 0;
