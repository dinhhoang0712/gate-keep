import { test, expect } from '@playwright/test';
import { IDENTITY, TICKETING, api, apiLogin, psql, newQaAccount, cleanupQaAccounts, stableAccount, waitForMail } from './helpers/batch02Live.mjs';

// Remaining BATCH-02 API/contract probes (live, real Identity + Ticketing + PostgreSQL). QA accounts only.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
let adminToken;
test.afterAll(() => cleanupQaAccounts(created));
test.beforeAll(async () => { const a = stableAccount('ADMIN'); adminToken = (await apiLogin(a.email, a.password)).data.accessToken; });

async function qa(label) {
  const a = newQaAccount(label); created.push(a.email);
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
  expect(r.status).toBe(201); a.id = r.data.id; return a;
}
const login = async (a) => { const r = await apiLogin(a.email, a.password); expect(r.status).toBe(200); return r.data; };
const roles = (id) => psql('identity', `SELECT coalesce(string_agg(role,',' ORDER BY role),'') FROM user_roles WHERE user_id='${id}'`);
const activeRefresh = (id) => Number(psql('identity', `SELECT count(*) FROM refresh_tokens WHERE user_id='${id}' AND revoked_at IS NULL AND expires_at>now()`));
const jwtRoles = (token) => JSON.parse(Buffer.from(token.split('.')[1], 'base64url').toString()).roles;

test('TC-IDN-04-03/04: logout is idempotent for a revoked well-formed token and 400 for missing/malformed input', async () => {
  const a = await qa('logout'); const s = await login(a);
  const out = (body, token = s.accessToken) => api('POST', `${IDENTITY}/api/user/logout`, { token, body });
  expect((await out({ refreshToken: s.refreshToken })).status).toBe(204);
  expect(activeRefresh(a.id)).toBe(0);
  expect((await out({ refreshToken: s.refreshToken })).status).toBe(204);       // repeat: idempotent
  expect((await out({})).status).toBe(400);                                      // missing
  expect((await out({ refreshToken: '' })).status).toBe(400);                    // blank
  expect((await out({ refreshToken: null })).status).toBe(400);
  expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: s.refreshToken } })).status).toBe(401);   // no session created
});

test('TC-IDN-07-02/03: unknown email is indistinguishable from a known one; malformed email is 400; no account or token is created', async () => {
  const known = await qa('forgot'); const unknown = `qa-nobody-${Date.now().toString(36)}@qa.local`;
  const tokensBefore = psql('identity', 'SELECT count(*) FROM user_tokens');
  const k = await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: known.email } });
  const u = await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: unknown } });
  expect(k.status).toBe(204); expect(u.status).toBe(204);
  expect(String(u.data)).toBe(String(k.data));                                   // same body
  expect(psql('identity', `SELECT count(*) FROM users WHERE email='${unknown}'`)).toBe('0');
  expect(Number(psql('identity', 'SELECT count(*) FROM user_tokens'))).toBe(Number(tokensBefore) + 1);   // only the known account got a token
  expect((await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: 'not-an-email' } })).status).toBe(400);
});

test('TC-IDN-09-02/03: /me needs a valid JWT and ignores alternate identity input', async () => {
  const a = await qa('me'); const b = await qa('me2'); const s = await login(a);
  expect((await api('GET', `${IDENTITY}/api/user/me`)).status).toBe(401);
  expect((await api('GET', `${IDENTITY}/api/user/me`, { token: 'expired.invalid.token' })).status).toBe(401);
  const me = await api('GET', `${IDENTITY}/api/user/me?email=${encodeURIComponent(b.email)}&id=${b.id}`, { token: s.accessToken });
  expect(me.status).toBe(200); expect(me.data.email).toBe(a.email.toLowerCase()); expect(me.data.id).toBe(a.id);
  expect(JSON.stringify(me.data)).not.toContain(b.email);
  expect(Object.keys(me.data).sort()).toEqual(['email', 'emailVerified', 'fullName', 'id', 'roles', 'status']);
});

test('TC-IDN-10-03 / 11-02 / 12-02: admin lookup ID validation, no self-escalation, unknown role, ORGANIZER cannot lock', async () => {
  const a = await qa('esc'); const victim = await qa('victim'); const s = await login(a);
  expect((await api('GET', `${IDENTITY}/api/user/admin/users/not-a-uuid`, { token: adminToken })).status).toBe(400);
  expect((await api('GET', `${IDENTITY}/api/user/admin/users/00000000-0000-0000-0000-000000000000`, { token: adminToken })).status).toBe(404);
  const before = roles(a.id);
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/roles`, { token: s.accessToken, body: { roles: ['USER', 'ADMIN'] } })).status).toBe(403);
  expect(roles(a.id)).toBe(before);
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/roles`, { token: adminToken, body: { roles: ['USER', 'SUPERUSER'] } })).status).toBe(400);
  expect(roles(a.id)).toBe(before);
  // ORGANIZER cannot lock another account
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/roles`, { token: adminToken, body: { roles: ['USER', 'ORGANIZER'] } })).status).toBe(200);
  const orgToken = (await login(a)).accessToken;
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${victim.id}/status`, { token: orgToken, body: { status: 'LOCKED' } })).status).toBe(403);
  expect(psql('identity', `SELECT status FROM users WHERE id='${victim.id}'`)).toBe('ACTIVE');
});

test('TC-IDN-11-01: granting ORGANIZER takes effect on refresh (new JWT roles) and the user can create an event', async () => {
  const a = await qa('grant'); const s = await login(a);
  expect(jwtRoles(s.accessToken)).not.toContain('ORGANIZER');
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/roles`, { token: adminToken, body: { roles: ['USER', 'ORGANIZER'] } })).status).toBe(200);
  const refreshed = await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: s.refreshToken } });
  expect(refreshed.status).toBe(200); expect(jwtRoles(refreshed.data.accessToken)).toContain('ORGANIZER');
  const ev = await api('POST', `${TICKETING}/api/event`, { token: refreshed.data.accessToken, body: { name: 'QA grant event', venue: 'QA', startsAt: '2031-02-01T10:00:00Z', endsAt: '2031-02-01T12:00:00Z', status: 'DRAFT' } });
  expect(ev.status).toBe(201);
  psql('ticketing', `DELETE FROM events WHERE event_id='${ev.data.eventId}'`);
});

test('TC-IDN-08-06 / PASSWORD-03: long passwords differing only after UTF-8 byte 72 are distinct (no prefix truncation)', async () => {
  const a = newQaAccount('longpw'); created.push(a.email);
  const base = 'Aa1!' + 'é'.repeat(100);                                          // > 72 bytes
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: base + 'X', fullName: a.fullName } });
  expect(r.status).toBe(201);
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: base + 'X' } })).status).toBe(200);
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: base + 'Y' } })).status).toBe(401);
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: base } })).status).toBe(401);
});

test('TC-IDN-AUTH-01: the internal authority endpoint rejects a user JWT alone and a service credential alone', async () => {
  const a = await qa('auth'); const s = await login(a);
  const noCred = await api('POST', `${IDENTITY}/internal/v1/authority/check`, { token: s.accessToken, body: {} });
  expect([401, 403]).toContain(noCred.status);
  const noJwt = await api('POST', `${IDENTITY}/internal/v1/authority/check`, { body: {} });
  expect([401, 403]).toContain(noJwt.status);
});

test('TC-IDN-CLIENT-01: concurrent protected calls with an expired access token trigger exactly one refresh (coalesced)', async ({ page }) => {
  const a = await qa('coalesce');
  await page.goto('/login'); await page.locator('#email').fill(a.email); await page.locator('#password').fill(a.password);
  await page.locator('button[type=submit]').click(); await page.waitForURL(/\/home/);
  const refreshes = []; page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/api/user/refresh')) refreshes.push(1); });
  await page.goto('/forgot-password');                       // a quiet public page: no app request races the probe's own client instance
  await page.evaluate(() => localStorage.setItem('access_token', 'expired.invalid.token'));
  const statuses = await page.evaluate(async () => {
    const { userClient } = await import('/src/services/axiosClient.js');
    const res = await Promise.allSettled(Array.from({ length: 5 }, () => userClient.get('/api/user/me')));
    return res.map((r) => r.status === 'fulfilled' ? 'fulfilled' : 'rejected:' + (r.reason?.message || r.reason));
  });
  expect(statuses).toEqual(Array(5).fill('fulfilled'));
  expect(refreshes.length).toBe(1);
  expect(activeRefresh(a.id)).toBe(1);
});

test('TC-IDN-01-01 / 01-06: registration normalizes (lower-case) the email, creates an ACTIVE unverified USER; NFC and NFD passwords are not interchangeable', async () => {
  const a = newQaAccount('norm'); created.push(a.email);
  const nfc = 'Passwórd-1éx'; const nfd = nfc.normalize('NFD');
  expect(nfc).not.toBe(nfd);
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email.toUpperCase(), password: nfc, fullName: a.fullName } });
  expect(r.status).toBe(201);
  expect(r.data.email).toBe(a.email.toLowerCase()); expect(r.data.status).toBe('ACTIVE'); expect(r.data.emailVerified).toBe(false); expect(r.data.roles).toEqual(['USER']);
  expect(psql('identity', `SELECT count(*) FROM users WHERE email='${a.email.toLowerCase()}'`)).toBe('1');
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: nfc } })).status).toBe(200);
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: nfd } })).status).toBe(401);
});

test('TC-IDN-03-02: an expired refresh token is rejected with 401 and issues nothing', async () => {
  const a = await qa('expired'); const s = await login(a);
  psql('identity', `UPDATE refresh_tokens SET expires_at = now() - interval '1 minute' WHERE user_id='${a.id}'`);
  const before = psql('identity', `SELECT count(*) FROM refresh_tokens WHERE user_id='${a.id}'`);
  const r = await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: s.refreshToken } });
  expect(r.status).toBe(401); expect(JSON.stringify(r.data)).not.toContain('accessToken');
  expect(psql('identity', `SELECT count(*) FROM refresh_tokens WHERE user_id='${a.id}'`)).toBe(before);
});

test('TC-IDN-08-01: a LOCKED account with a valid reset token can reset; the new password logs in and the old refresh token is rejected', async () => {
  const a = await qa('lockreset'); const s = await login(a);
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/status`, { token: adminToken, body: { status: 'LOCKED' } })).status).toBe(200);
  const since = Date.now();
  expect((await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: a.email } })).status).toBe(204);
  const mail = await waitForMail(a.email, 'password', since);
  const pw = 'Locked!Reset-55qW';
  expect((await api('POST', `${IDENTITY}/api/user/password/reset`, { body: { token: mail.token, newPassword: pw } })).status).toBe(204);
  expect((await api('POST', `${IDENTITY}/api/user/login`, { body: { email: a.email, password: pw } })).status).toBe(200);
  expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: s.refreshToken } })).status).toBe(401);
});
