import { test, expect } from '@playwright/test';
import { IDENTITY, api, apiLogin, psql, waitForMail, newQaAccount, cleanupQaAccounts, stableAccount, uiLogin } from './helpers/batch02Live.mjs';

// FINAL-04 (Project Owner decision): Admin API exposes the persisted createdAt; self-profile stays at six fields.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
test.afterAll(() => cleanupQaAccounts(created));
const ISO = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
const viDate = (iso) => new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date(iso));
const dbCreatedAt = (email) => psql('identity', `SELECT to_char(created_at,'YYYY-MM-DD"T"HH24:MI:SS') FROM users WHERE email='${email}'`);

test('admin list/detail expose the real persisted createdAt (ISO 8601); self-profile keeps six fields', async () => {
  const admin = stableAccount('ADMIN'); const adminToken = (await apiLogin(admin.email, admin.password)).data.accessToken;
  const list = await api('GET', `${IDENTITY}/api/user/admin/users?page=0&size=5&sort=email`, { token: adminToken });
  expect(list.status).toBe(200);
  for (const u of list.data.content) {
    expect(u.createdAt).toMatch(ISO);
    expect(u.createdAt.slice(0, 19)).toBe(dbCreatedAt(u.email));          // value comes from the DB column, not invented
    expect(Object.keys(u).sort()).toEqual(['createdAt', 'email', 'emailVerified', 'fullName', 'id', 'roles', 'status']);
  }
  const detail = await api('GET', `${IDENTITY}/api/user/admin/users/${list.data.content[0].id}`, { token: adminToken });
  expect(detail.data.createdAt).toBe(list.data.content[0].createdAt);
  const me = await api('GET', `${IDENTITY}/api/user/me`, { token: adminToken });
  expect(Object.keys(me.data).sort()).toEqual(['email', 'emailVerified', 'fullName', 'id', 'roles', 'status']);
});

test('createdAt is immutable across role change, lock/unlock, verification and password reset; unauthorised callers get no admin metadata', async () => {
  const admin = stableAccount('ADMIN'); const adminToken = (await apiLogin(admin.email, admin.password)).data.accessToken;
  const a = newQaAccount('created'); created.push(a.email);
  const since = Date.now() - 500;
  const reg = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
  expect(reg.status).toBe(201); expect(reg.data.createdAt).toBeUndefined();
  const id = reg.data.id;
  const read = async () => (await api('GET', `${IDENTITY}/api/user/admin/users/${id}`, { token: adminToken })).data;
  const first = (await read()).createdAt; expect(first).toMatch(ISO);
  expect(Math.abs(Date.now() - new Date(first).getTime())).toBeLessThan(10 * 60 * 1000);   // really "now", not a placeholder
  const step = async (label, fn) => { await fn(); expect((await read()).createdAt, label).toBe(first); };
  await step('grant role', () => api('PATCH', `${IDENTITY}/api/user/admin/users/${id}/roles`, { token: adminToken, body: { roles: ['USER', 'ORGANIZER'] } }));
  await step('revoke role', () => api('PATCH', `${IDENTITY}/api/user/admin/users/${id}/roles`, { token: adminToken, body: { roles: ['USER'] } }));
  await step('lock', () => api('PATCH', `${IDENTITY}/api/user/admin/users/${id}/status`, { token: adminToken, body: { status: 'LOCKED' } }));
  await step('unlock', () => api('PATCH', `${IDENTITY}/api/user/admin/users/${id}/status`, { token: adminToken, body: { status: 'ACTIVE' } }));
  const vmail = await waitForMail(a.email, 'Verify your email', since);
  await step('verify email', () => api('POST', `${IDENTITY}/api/user/email/verify`, { body: { token: vmail.token } }));
  expect((await read()).emailVerified).toBe(true);
  const since2 = Date.now() - 500;
  await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: a.email } });
  const rmail = await waitForMail(a.email, 'password', since2);
  await step('password reset', () => api('POST', `${IDENTITY}/api/user/password/reset`, { body: { token: rmail.token, newPassword: a.password + '#2' } }));
  expect(dbCreatedAt(a.email)).toBe(first.slice(0, 19));
  // unauthorised / non-admin callers never see admin metadata
  const anon = await api('GET', `${IDENTITY}/api/user/admin/users/${id}`);
  expect(anon.status).toBe(401); expect(JSON.stringify(anon.data)).not.toContain('createdAt');
  const user = stableAccount('USER'); const userToken = (await apiLogin(user.email, user.password)).data.accessToken;
  for (const path of [`/${id}`, '?page=0&size=5']) {
    const r = await api('GET', `${IDENTITY}/api/user/admin/users${path}`, { token: userToken });
    expect(r.status).toBe(403); expect(JSON.stringify(r.data)).not.toContain('createdAt');
  }
});

test('Web: Admin User List keeps the "Tham gia" column (dd/MM/yyyy, Asia/Ho_Chi_Minh) and detail shows the same date', async ({ page }) => {
  const admin = stableAccount('ADMIN');
  const token = (await apiLogin(admin.email, admin.password)).data.accessToken;
  await uiLogin(page, admin.email, admin.password);
  await page.waitForURL((u) => !u.pathname.startsWith('/login'));
  await page.goto('/admin/users');
  await expect(page.getByRole('columnheader', { name: 'Tham gia' })).toBeVisible();
  const row = page.locator('tbody tr').first();
  const email = (await row.locator('td').nth(1).innerText()).trim();
  const api1 = await api('GET', `${IDENTITY}/api/user/admin/users?page=0&size=200`, { token });
  const mine = api1.data.content.find((u) => u.email === email);
  const idx = (await page.locator('thead th').allInnerTexts()).findIndex((t) => t.trim() === 'Tham gia');
  await expect(row.locator('td').nth(idx)).toHaveText(viDate(mine.createdAt));
  await row.locator('summary').click();
  await row.getByRole('button', { name: /Xem chi tiết/ }).click();
  await expect(page.getByText('Ngày tham gia')).toBeVisible();
  await expect(page.locator('dd', { hasText: viDate(mine.createdAt) }).first()).toBeVisible();
});
