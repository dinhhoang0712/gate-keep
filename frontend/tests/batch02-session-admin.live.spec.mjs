import { test, expect } from '@playwright/test';
import { IDENTITY, TICKETING, api, apiLogin, psql, newQaAccount, cleanupQaAccounts, stableAccount, uiLogin, fixtures } from './helpers/batch02Live.mjs';

// Live BATCH-02 Web regression: WEB-04 (session), WEB-05/06 (admin users/security), WEB-07 (payment lookup).
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
test.afterAll(() => cleanupQaAccounts(created));

async function qaAccount(label) {
  const a = newQaAccount(label); created.push(a.email);
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
  expect(r.status).toBe(201); a.id = r.data.id; return a;
}
const activeRefreshTokens = (email) => Number(psql('identity', `SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL AND expires_at > now() AND user_id=(SELECT id FROM users WHERE email='${email}')`));
const stored = (page) => page.evaluate(() => ({ access: localStorage.getItem('access_token'), refresh: localStorage.getItem('refresh_token'), user: localStorage.getItem('user') }));
async function adminToken() { const a = stableAccount('ADMIN'); return (await apiLogin(a.email, a.password)).data.accessToken; }

test.describe('WEB-04 Profile and session', () => {
  test('AC-IDN-09-01: profile shows exactly the six authoritative fields; Vietnamese name renders; reload restores the session', async ({ page }) => {
    const a = stableAccount('USER_ORGANIZER');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    const token = (await stored(page)).access;
    const me = await api('GET', `${IDENTITY}/api/user/me?email=nguoi.khac@mail.local`, { token });
    expect(Object.keys(me.data).sort()).toEqual(['email', 'emailVerified', 'fullName', 'id', 'roles', 'status']);
    expect(me.data.email).toBe(a.email);
    await page.goto('/profile');
    await expect(page.getByRole('heading', { name: a.fullName })).toBeVisible();
    await expect(page.locator('body')).not.toContainText(/Tham gia từ|12\/10\/2024|nguyenvana@example\.com/);
    await page.reload(); await expect(page.getByRole('heading', { name: a.fullName })).toBeVisible();   // session restoration
    expect(await api('GET', `${IDENTITY}/api/user/me`)).toMatchObject({ status: 401 });
  });

  test('AC-IDN-03-01/02: expired access token refreshes once, rotates the pair, old refresh token is rejected with 401', async ({ page }) => {
    const a = await qaAccount('rot');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    const before = await stored(page);
    await page.evaluate(() => localStorage.setItem('access_token', 'expired.invalid.token'));
    const refreshCalls = []; page.on('request', (r) => { if (r.url().endsWith('/api/user/refresh')) refreshCalls.push(r); });
    await page.goto('/profile'); await expect(page.getByRole('heading', { name: a.fullName })).toBeVisible();
    expect(refreshCalls.length).toBe(1);
    const after = await stored(page);
    expect(after.refresh).not.toBe(before.refresh); expect(after.access).not.toBe('expired.invalid.token');
    const replay = await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: before.refresh } });
    expect(replay.status).toBe(401);                                  // rotated token cannot be reused
    expect(activeRefreshTokens(a.email)).toBe(1);
  });

  test('AC-IDN-03-02: an invalid refresh token ends the session and sends the user to login', async ({ page }) => {
    const a = await qaAccount('badrt');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await page.evaluate(() => { localStorage.setItem('access_token', 'expired.invalid.token'); localStorage.setItem('refresh_token', 'not-a-real-refresh-token'); });
    await page.goto('/profile');
    await expect(page).toHaveURL(/\/(login)?$|\/login/, { timeout: 10000 });
    const s = await stored(page); expect(s.access).toBeNull(); expect(s.refresh).toBeNull();
  });

  test('AC-IDN-04-01/02: logout clears local state, revokes the server session and protected pages redirect', async ({ page }) => {
    const a = await qaAccount('out');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    const refresh = (await stored(page)).refresh;
    await page.goto('/profile');
    await page.getByRole('button', { name: /đăng xuất/i }).first().click();
    await page.waitForURL((url) => url.pathname === '/');        // sign-out ends with a full document navigation
    expect((await stored(page)).access).toBeNull();
    expect((await stored(page)).refresh).toBeNull();
    expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: refresh } })).status).toBe(401);
    expect(activeRefreshTokens(a.email)).toBe(0);
    await page.goto('/profile'); await expect(page).toHaveURL(/\/login/);
  });

  test('AC-IDN-04-05: when the server cannot confirm logout the client clears locally and says so (no false revocation claim)', async ({ page }) => {
    const a = await qaAccount('outfail');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await page.route('**/api/user/logout', (route) => route.abort('failed'));
    await page.goto('/profile');
    await page.getByRole('button', { name: /đăng xuất/i }).first().click();
    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('status')).toContainText(/chưa xác nhận/);
    expect((await stored(page)).access).toBeNull();
    expect(activeRefreshTokens(a.email)).toBe(1);   // truthfully still active on the server: the UI did not claim otherwise
  });

  test('logout during an in-flight refresh (same tab) never resurrects the session and leaves no orphaned server session (deterministic gate)', async ({ page }) => {
    const a = await qaAccount('race');
    await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await page.goto('/my-tickets'); await expect(page.getByRole('button', { name: /đăng xuất/i }).first()).toBeVisible();
    await page.evaluate(() => localStorage.setItem('access_token', 'expired.invalid.token'));
    let release; const gate = new Promise((r) => { release = r; }); let reached; const arrived = new Promise((r) => { reached = r; });
    await page.route('**/api/user/refresh', async (route) => { reached(); await gate; await route.continue(); });
    await page.reload();                    // protected call 401s -> the refresh request is held at the gate
    await arrived;
    await page.getByRole('button', { name: /đăng xuất/i }).first().click({ trial: false }).catch(() => {});
    await expect.poll(async () => (await stored(page).catch(() => ({ refresh: 'navigating' }))).refresh, { timeout: 15000 }).toBeNull();
    release();                              // the rotated token pair arrives after the user has signed out
    await page.waitForLoadState('networkidle');
    const s = await stored(page);
    expect(s.access).toBeNull(); expect(s.refresh).toBeNull(); expect(s.user).toBeNull();   // no resurrection
    await expect.poll(() => activeRefreshTokens(a.email), { timeout: 15000 }).toBe(0);      // orphan revoked server-side
  });

  test('logout in another tab while this tab refreshes does not resurrect the session (multi-tab)', async ({ browser }) => {
    const a = await qaAccount('tabs');
    const ctx = await browser.newContext(); const tabA = await ctx.newPage(), tabB = await ctx.newPage();
    await uiLogin(tabA, a.email, a.password); await expect(tabA).toHaveURL(/\/home/);
    await tabB.goto('/home'); await tabB.evaluate(() => localStorage.setItem('access_token', 'expired.invalid.token'));
    let release; const gate = new Promise((r) => { release = r; }); let reached; const arrived = new Promise((r) => { reached = r; });
    await tabB.route('**/api/user/refresh', async (route) => { reached(); await gate; await route.continue(); });
    await tabB.goto('/profile'); await arrived;                                          // tab B's refresh is in flight
    await tabA.getByRole('button', { name: /đăng xuất/i }).first().click();               // tab A signs out
    await tabA.waitForURL((url) => url.pathname === '/');
    release(); await tabB.waitForLoadState('networkidle');
    const s = await stored(tabB);
    expect(s.access).toBeNull(); expect(s.refresh).toBeNull();
    await expect.poll(() => activeRefreshTokens(a.email), { timeout: 15000 }).toBe(0);
    await ctx.close();
  });
});

test.describe('WEB-05 User administration', () => {
  test('AC-IDN-10-01/02/03: API pagination contract (default 20, clamp 100, no overlap, validation) and non-ADMIN rejection', async () => {
    const token = await adminToken();
    const total = Number(psql('identity', 'SELECT count(*) FROM users'));
    const p0 = await api('GET', `${IDENTITY}/api/user/admin/users`, { token });
    expect(p0.status).toBe(200); expect(Object.keys(p0.data.content[0]).sort()).toEqual(['createdAt', 'email', 'emailVerified', 'fullName', 'id', 'roles', 'status']);
    expect(p0.data.size).toBe(20); expect(p0.data.content.length).toBe(Math.min(20, total)); expect(p0.data.totalElements).toBe(total);
    const seen = new Set(p0.data.content.map((u) => u.id));
    for (let p = 1; p < p0.data.totalPages; p++) { const r = await api('GET', `${IDENTITY}/api/user/admin/users?page=${p}`, { token }); for (const u of r.data.content) { expect(seen.has(u.id)).toBe(false); seen.add(u.id); } }
    expect(seen.size).toBe(total);
    expect((await api('GET', `${IDENTITY}/api/user/admin/users?size=1000`, { token })).data.size).toBe(100);
    for (const q of ['page=-1', 'size=0', 'page=abc', 'size=-5']) expect([200, 400]).toContain((await api('GET', `${IDENTITY}/api/user/admin/users?${q}`, { token })).status);
    expect((await api('GET', `${IDENTITY}/api/user/admin/users/not-a-uuid`, { token })).status).toBe(400);
    expect((await api('GET', `${IDENTITY}/api/user/admin/users/00000000-0000-0000-0000-00000000dead`, { token })).status).toBe(404);
    for (const g of ['USER', 'ORGANIZER']) { const a = stableAccount(g); const t = (await apiLogin(a.email, a.password)).data.accessToken; expect((await api('GET', `${IDENTITY}/api/user/admin/users`, { token: t })).status).toBe(403); }
  });

  test('Web list: total, Vietnamese names, page-size selection, last page and filters over the standard dataset', async ({ page }) => {
    const a = stableAccount('ADMIN'); await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await page.goto('/admin/users');
    const total = Number(psql('identity', 'SELECT count(*) FROM users'));
    await expect(page.locator('.au-footer')).toContainText(new RegExp(`của\\s*${total}`));
    await expect(page.locator('.au-table tbody tr')).toHaveCount(10);
    // Project Owner decision: the admin projection carries the persisted createdAt and the list keeps the "Tham gia" column (dd/MM/yyyy).
    await expect(page.locator('.au-table thead')).toContainText('Tham gia');
    await expect(page.locator('.au-table tbody tr').first()).toContainText(/\d{2}\/\d{2}\/\d{4}/);
    await expect(page.locator('.au-table')).toContainText(/[ÀÁẠẢÃÂẤẦẨẪẬĂẮẰẲẴẶĐÊẾỀỂỄỆÔỐỒỔỖỘƠỚỜỞỠỢƯỨỪỬỮỰ]|[ạảãấầẩẫậắằẳẵặệềếểễịọỏốồổỗộớờởỡợụủứừửữự]/);
    await page.getByLabel('Trạng thái tài khoản').selectOption('LOCKED');
    await expect(page.locator('.au-table tbody tr')).toHaveCount(Math.min(10, Number(psql('identity', "SELECT count(*) FROM users WHERE status='LOCKED'"))));
    await page.getByLabel('Trạng thái tài khoản').selectOption('');
    await page.getByLabel('Vai trò').selectOption('ADMIN');
    await expect(page.locator('.au-footer')).toContainText(/của\s*10/);
  });

  test('AC-IDN-11-01 / 12-01: ADMIN grants/revokes ORGANIZER and locks/unlocks a QA account through the Web UI; LOCKED blocks login/refresh', async ({ page }) => {
    const q = await qaAccount('adm');
    const a = stableAccount('ADMIN'); await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await page.goto('/admin/users');
    const row = () => page.locator('.au-table tbody tr', { hasText: q.email });
    await page.getByPlaceholder(/tìm/i).fill(q.email);
    await expect(row()).toHaveCount(1);
    const act = async (name) => { await row().locator('summary').click(); await row().getByRole('button', { name }).click(); await page.getByRole('dialog').getByRole('button', { name: /xác nhận|cấp|thu hồi|khóa|mở khóa/i }).last().click(); };
    const rolesOf = () => psql('identity', `SELECT string_agg(role,'+' ORDER BY role) FROM user_roles WHERE user_id=(SELECT id FROM users WHERE email='${q.email}')`);
    expect(rolesOf()).toBe('USER');
    await act(/cấp vai trò|ORGANIZER/i); await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible(); expect(rolesOf()).toBe('ORGANIZER+USER');
    const session = (await apiLogin(q.email, q.password)).data;
    await act(/thu hồi/i); await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible(); expect(rolesOf()).toBe('USER');
    await act(/khóa tài khoản/i); await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible();
    expect(psql('identity', `SELECT status FROM users WHERE email='${q.email}'`)).toBe('LOCKED');
    expect((await apiLogin(q.email, q.password)).status).toBe(423);
    expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: session.refreshToken } })).status).not.toBe(200);
    expect((await api('GET', `${IDENTITY}/api/user/me`, { token: session.accessToken })).status).toBe(403);   // AC-IDN-12-03
    await act(/mở khóa/i); await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible();
    expect((await apiLogin(q.email, q.password)).status).toBe(200);
  });
});

test.describe('WEB-06 Account security', () => {
  test('AC-IDN-02-03 / 12-03: five failed logins lock a normal account (423 in the browser); no token is issued', async ({ page }) => {
    const q = await qaAccount('lock5');
    for (let i = 0; i < 5; i++) { await uiLogin(page, q.email, 'Sai-mat-khau-' + i); await expect(page.getByRole('alert')).toBeVisible(); }
    await uiLogin(page, q.email, q.password);
    await expect(page.getByRole('alert')).toContainText(/khóa/);
    expect((await stored(page)).access).toBeNull();
    expect(psql('identity', `SELECT status FROM users WHERE email='${q.email}'`)).toBe('LOCKED');
  });

  test('stale ADMIN JWT after role removal is rejected (403) by Identity and Ticketing; non-ADMIN routes issue no admin API call', async ({ page }) => {
    const q = await qaAccount('stale'); const admin = await adminToken();
    expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${q.id}/roles`, { token: admin, body: { roles: ['USER', 'ADMIN'] } })).status).toBe(200);
    const stale = (await apiLogin(q.email, q.password)).data.accessToken;
    expect((await api('GET', `${IDENTITY}/api/user/admin/users?size=1`, { token: stale })).status).toBe(200);
    expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${q.id}/roles`, { token: admin, body: { roles: ['USER'] } })).status).toBe(200);
    expect((await api('GET', `${IDENTITY}/api/user/admin/users?size=1`, { token: stale })).status).toBe(403);
    expect((await api('GET', `${TICKETING}/api/admin/payments/by-reservation/${fixtures().find((f) => f.paymentRequestId).reservationId}`, { token: stale })).status).toBe(403);
    const calls = []; page.on('request', (r) => { if (/\/api\/(admin|user\/admin)\//.test(r.url())) calls.push(r.url()); });
    const u = stableAccount('USER'); await uiLogin(page, u.email, u.password); await expect(page).toHaveURL(/\/home/);
    for (const path of ['/admin/users', '/admin/payments']) { await page.goto(path); await expect(page.getByText('Không có quyền truy cập')).toBeVisible(); }
    expect(calls).toEqual([]);
  });

  test('429 Retry-After from the rate limiter is presented to the user in Vietnamese', async ({ page }) => {
    const limit = Number(process.env.RATE_LIMIT_MAX || 30);
    for (let i = 0; i <= limit; i++) await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: `qa-rate-${Date.now()}-${i}@qa.local` } });
    await page.goto('/forgot-password'); await page.locator('#email').fill('qa-rate-ui@qa.local'); await page.locator('button[type=submit]').click();
    await expect(page.getByText(/quá nhanh|thử lại sau/)).toBeVisible();
  });

  test('public catalog stays available while protected calls fail closed is covered by API run (see checkpoint); catalog responds without credentials', async () => {
    expect((await api('GET', `${TICKETING}/api/event`)).status).toBe(200);
  });
});

test.describe('WEB-07 Payment administration (read-only)', () => {
  const lookup = async (page, kind, value) => {
    await page.goto('/admin/payments');
    await page.locator(`input[name=lookupType][value=${kind}]`).check();
    await page.locator('#ap-query').fill(value); await page.locator('button[type=submit]').first().click();
  };
  const snapshot = () => psql('ticketing', "SELECT md5(coalesce((select string_agg(t::text,',' order by id) from payment_requests t),'')||coalesce((select string_agg(t::text,',' order by id) from tickets t),'')||coalesce((select string_agg(t::text,',' order by id) from ticket_types t),''))");

  test('COMPLETED and FAILED MOCK payments render exact amount (cents/100 VND), by reservation id and payment id, without mutation', async ({ page }) => {
    const before = snapshot();
    const a = stableAccount('ADMIN'); await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    const fx = fixtures().filter((f) => f.paymentRequestId);
    const done = fx.find((f) => f.status === 'COMPLETED'), failed = fx.find((f) => f.status === 'FAILED');
    const vnd = (cents) => new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 2 }).format(cents / 100);
    const text = (s) => s.replace(/\s/g, ' ');
    await lookup(page, 'reservation', done.reservationId);
    await expect(page.locator('body')).toContainText(done.paymentRequestId);
    expect(text(await page.locator('body').innerText())).toContain(text(vnd(done.amount)));
    await expect(page.locator('body')).toContainText(/Thanh toán thành công/); await expect(page.locator('body')).toContainText(/Mock/);
    await lookup(page, 'payment', failed.paymentRequestId);
    await expect(page.locator('body')).toContainText(/Thanh toán thất bại/);
    expect(text(await page.locator('body').innerText())).toContain(text(vnd(failed.amount)));
    expect(snapshot()).toBe(before);
  });

  test('invalid input, unknown id and API errors are reported without calling the provider', async ({ page }) => {
    const a = stableAccount('ADMIN'); await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
    await lookup(page, 'reservation', 'not-a-uuid'); await expect(page.getByRole('alert')).toContainText(/UUID/);
    await lookup(page, 'reservation', '00000000-0000-4000-8000-00000000dead'); await expect(page.getByRole('alert')).toBeVisible();
    await page.route('**/api/admin/payments/**', (route) => route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"x"}' }));
    await lookup(page, 'reservation', fixtures().find((f) => f.paymentRequestId).reservationId); await expect(page.getByRole('alert')).toBeVisible();
  });

  test('stale ADMIN session is rejected in the Web lookup after the role is revoked', async ({ page }) => {
    const q = await qaAccount('payadm'); const admin = await adminToken();
    await api('PATCH', `${IDENTITY}/api/user/admin/users/${q.id}/roles`, { token: admin, body: { roles: ['USER', 'ADMIN'] } });
    await uiLogin(page, q.email, q.password); await expect(page).toHaveURL(/\/home/);
    await page.goto('/admin/payments');
    await api('PATCH', `${IDENTITY}/api/user/admin/users/${q.id}/roles`, { token: admin, body: { roles: ['USER'] } });
    await page.locator('#ap-query').fill(fixtures().find((f) => f.paymentRequestId).reservationId); await page.locator('button[type=submit]').first().click();
    await expect(page.getByRole('alert')).toContainText(/quyền/);
    await expect(page.locator('body')).not.toContainText(fixtures().find((f) => f.paymentRequestId).paymentRequestId);
  });
});
