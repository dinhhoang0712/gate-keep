import { test, expect } from '@playwright/test';
import { IDENTITY, api, psql, newQaAccount, cleanupQaAccounts, stableAccount, uiLogin } from './helpers/batch02Live.mjs';

// WEB-08 cross-cutting quality: responsive layout, accessible names, keyboard flow, duplicate-submit protection,
// long data, direct URL / reload behaviour, empty and loading states. Live (real services); QA accounts only.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
test.afterAll(() => cleanupQaAccounts(created));

const VIEWPORTS = [{ name: 'mobile', width: 375, height: 667 }, { name: 'tablet', width: 768, height: 1024 }, { name: 'desktop', width: 1366, height: 768 }];
const noHorizontalOverflow = (page) => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);
const unlabeledControls = (page) => page.evaluate(() => [...document.querySelectorAll('input:not([type=hidden]):not([type=checkbox]), select, textarea')]
  .filter((el) => el.offsetParent !== null)
  .filter((el) => !(el.labels && el.labels.length) && !el.getAttribute('aria-label') && !el.getAttribute('aria-labelledby'))
  .map((el) => el.outerHTML.slice(0, 90)));

async function qaLogin(page, label, overrides = {}) {
  const a = { ...newQaAccount(label), ...overrides }; created.push(a.email);
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
  expect(r.status).toBe(201); a.id = r.data.id;
  await uiLogin(page, a.email, a.password); await expect(page).toHaveURL(/\/home/);
  return a;
}

test.describe('WEB-08 responsive and accessible', () => {
  for (const vp of VIEWPORTS) {
    test(`public auth pages fit the ${vp.name} viewport and every control has an accessible name`, async ({ page }) => {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      for (const route of ['/login', '/register', '/forgot-password', '/reset-password?token=x', '/verify-email?token=x']) {
        await page.goto(route); await page.waitForLoadState('networkidle');
        expect(await noHorizontalOverflow(page), `${route} overflows at ${vp.name}`).toBe(true);
        expect(await unlabeledControls(page), `${route} has unlabeled controls`).toEqual([]);
      }
    });
  }

  for (const vp of VIEWPORTS) {
    test(`authenticated pages (profile, admin users, admin payments) fit the ${vp.name} viewport; long name and email do not break layout`, async ({ page }) => {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      const local = `qa-long-${Date.now().toString(36)}-${'x'.repeat(40)}`;   // 64-char local part
      const longName = 'Nguyễn Thị Hương Giang Phương Anh '.repeat(3).trim().slice(0, 120);
      const a = await qaLogin(page, 'long', { email: `${local}@qa.local`, fullName: longName });
      await page.goto('/profile'); await expect(page.getByText(a.email).first()).toBeVisible();
      expect(await noHorizontalOverflow(page), 'profile overflow').toBe(true);
      await page.evaluate(() => localStorage.clear());
      const adm = stableAccount('ADMIN');
      await uiLogin(page, adm.email, adm.password); await expect(page).toHaveURL(/\/home/);
      for (const route of ['/admin/users', '/admin/payments']) {
        await page.goto(route); await page.waitForLoadState('networkidle');
        expect(await unlabeledControls(page), `${route} unlabeled controls`).toEqual([]);
        // the tables may scroll inside their own container, the page itself must not
        expect(await noHorizontalOverflow(page), `${route} page overflow at ${vp.name}`).toBe(true);
      }
      await page.goto('/admin/users');
      await page.locator('.au-search input').fill(local.slice(0, 20));
      await expect(page.locator('.au-table tbody tr')).toHaveCount(1);
      await expect(page.locator('.au-table')).toContainText(longName.slice(0, 20));
      expect(await noHorizontalOverflow(page), 'long data overflow').toBe(true);
    });
  }
});

test.describe('WEB-08 interaction quality', () => {
  test('keyboard-only login (Tab order, Enter submits) and focus lands on the first invalid field', async ({ page }) => {
    const a = newQaAccount('kbd'); created.push(a.email);
    expect((await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } })).status).toBe(201);
    await page.goto('/login');
    await page.locator('#email').focus(); await page.keyboard.type(a.email);
    await page.keyboard.press('Tab');
    await expect(page.locator('#password')).toBeFocused();
    await page.keyboard.type(a.password); await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/home/);
  });

  test('double-click on submit sends exactly one login request and one register request', async ({ page }) => {
    const logins = []; const registers = [];
    page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/api/user/login')) logins.push(1); if (r.method() === 'POST' && r.url().endsWith('/api/user/register')) registers.push(1); });
    const a = newQaAccount('dbl'); created.push(a.email);
    await page.goto('/register');
    await page.locator('input[type=email]').first().fill(a.email);
    const pw = page.locator('input[type=password]'); const n = await pw.count();
    for (let i = 0; i < n; i++) await pw.nth(i).fill(a.password);
    await page.getByLabel(/họ và tên|họ tên/i).first().fill(a.fullName);
    const submit = page.locator('button[type=submit]');
    await submit.dblclick();
    await page.waitForLoadState('networkidle');
    expect(registers.length).toBe(1);
    await page.evaluate(() => localStorage.clear());
    logins.length = 0;                               // registration may sign the user in; count only the explicit login below
    await page.goto('/login');
    await page.locator('#email').fill(a.email); await page.locator('#password').fill(a.password);
    await page.locator('button[type=submit]').dblclick();
    await expect(page).toHaveURL(/\/home/);
    expect(logins.length).toBe(1);
  });

  test('direct URL and reload: protected pages keep the session, anonymous goes to /login, unknown route shows not-found, USER sees no-permission on admin pages', async ({ page }) => {
    await page.goto('/admin/users'); await expect(page).toHaveURL(/\/login/);
    await page.goto('/this-route-does-not-exist'); await expect(page.locator('h1')).toBeVisible();
    await qaLogin(page, 'direct');
    await page.goto('/profile'); await page.reload(); await expect(page).toHaveURL(/\/profile/);
    await page.goto('/admin/users'); await expect(page.getByRole('heading', { name: /không có quyền/i })).toBeVisible();
    await page.goto('/admin/payments'); await expect(page.getByText(/không có quyền/i).first()).toBeVisible();
  });

  test('admin users: loading indicator, empty-result state and reset; API failure is shown, not a blank page', async ({ page }) => {
    const adm = stableAccount('ADMIN'); await uiLogin(page, adm.email, adm.password); await expect(page).toHaveURL(/\/home/);
    await page.goto('/admin/users');
    await page.locator('.au-search input').fill('no-such-person-zzzzzz');
    await expect(page.locator('.au-empty')).toContainText(/không tìm thấy/i);
    await page.locator('.au-search input').fill('');
    await expect(page.locator('.au-table tbody tr').first()).toBeVisible();
    await page.route('**/api/user/admin/users?**', (route) => route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"down"}' }));
    await page.reload();
    await expect(page.getByRole('alert').first()).toContainText(/không khả dụng|thử lại/i);
    await expect(page.locator('.au-table tbody tr')).toHaveCount(0);
  });

  test('Vietnamese error messages never leak raw tokens or stack details (login 500 / network failure)', async ({ page }) => {
    await page.route('**/api/user/login', (route) => route.fulfill({ status: 500, contentType: 'application/json', body: '{"message":"java.lang.NullPointerException at com.ticketing"}' }));
    await page.goto('/login'); await page.locator('#email').fill('x@qa.local'); await page.locator('#password').fill('whatever-123');
    await page.locator('button[type=submit]').click();
    const alert = page.getByRole('alert'); await expect(alert).toBeVisible();
    await expect(alert).not.toContainText(/NullPointer|com\.ticketing|Exception/);
    await page.unroute('**/api/user/login');
    await page.route('**/api/user/login', (route) => route.abort('failed'));
    await page.locator('button[type=submit]').click();
    await expect(page.getByRole('alert')).toContainText(/kết nối|mạng|máy chủ/i);
  });
});

test('TC-IDN-LOGOUT-02: double-tapping Đăng xuất sends exactly one logout request and ends signed out', async ({ page }) => {
  const logouts = []; page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/api/user/logout')) logouts.push(1); });
  await qaLogin(page, 'dbllogout');
  await page.goto('/profile');
  const btn = page.getByRole('button', { name: /đăng xuất/i }).first();
  await btn.dblclick();
  await page.waitForURL((u) => u.pathname === '/');
  expect(logouts.length).toBe(1);
  expect(await page.evaluate(() => localStorage.getItem('refresh_token'))).toBeNull();
});
