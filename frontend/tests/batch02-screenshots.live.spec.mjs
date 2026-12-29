import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { IDENTITY, api, apiLogin, waitForMail, newQaAccount, cleanupQaAccounts, stableAccount, uiLogin, fixtures } from './helpers/batch02Live.mjs';

// Representative evidence screenshots of the real running Web app over the development dataset (FINAL closeout).
// Opt-in: RUN_LIVE_TESTS=1 RUN_SCREENSHOTS=1. No credentials, tokens or storage are rendered or captured (only page pixels).
test.skip(process.env.RUN_LIVE_TESTS !== '1' || process.env.RUN_SCREENSHOTS !== '1', 'screenshot capture: set RUN_LIVE_TESTS=1 RUN_SCREENSHOTS=1');
test.describe.configure({ mode: 'serial' });

const OUT = path.resolve(import.meta.dirname, '../../docs/qa/ba-v2.1/remediation/BATCH-02/evidence/screenshots');
const VP = { desktop: { width: 1440, height: 900 }, tablet: { width: 768, height: 1024 }, mobile: { width: 375, height: 812 } };
const manifest = []; const created = [];
test.beforeAll(() => { fs.rmSync(OUT, { recursive: true, force: true }); fs.mkdirSync(OUT, { recursive: true }); });
test.afterAll(() => {
  cleanupQaAccounts(created);
  manifest.sort((a, b) => a.id.localeCompare(b.id) || a.viewport.localeCompare(b.viewport));
  fs.writeFileSync(path.join(OUT, 'screenshot-manifest.json'), JSON.stringify({ generatedAt: new Date().toISOString(), baseline: 'BA v2.1.1 / BATCH-02', note: 'Counts shown in the UI can include transient @qa.local fixtures created during capture; they are removed afterwards and the 120-account dataset is re-validated.', environment: 'local dev: Web 5173, Identity 8087, Ticketing 8091, mail sink 127.0.0.1:2525, MOCK payments', screenshots: manifest }, null, 2));
  const rows = manifest.map((m) => `<figure id="${m.file}"><figcaption><b>${m.id}</b> — ${m.scenario}<br><small>${m.viewport} ${m.size} · route <code>${m.route}</code> · ${m.fr} / ${m.ac} / ${m.tc} · ${m.capturedAt}</small></figcaption><a href="${m.file}"><img loading="lazy" src="${m.file}" alt="${m.id} ${m.scenario}"></a></figure>`).join('\n');
  fs.writeFileSync(path.join(OUT, 'index.html'), `<!doctype html><meta charset="utf-8"><title>BATCH-02 screenshots</title><style>body{font:14px system-ui;margin:24px;background:#f4f5f7}figure{background:#fff;margin:0 0 24px;padding:12px;border:1px solid #ddd;border-radius:6px}img{max-width:100%;border:1px solid #ccc}</style><h1>BATCH-02 Web screenshots (${manifest.length})</h1><p>Captured from the running React Web app with Playwright. See screenshot-manifest.json.</p>${rows}`);
});

async function shot(page, id, key, scenario, vpName, refs) {
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  const file = `${id}-${key}-${vpName}.png`;
  await page.screenshot({ path: path.join(OUT, file) });
  manifest.push({ id, scenario, route: new URL(page.url()).pathname, viewport: vpName, size: `${VP[vpName].width}x${VP[vpName].height}`, ...refs, capturedAt: new Date().toISOString(), file });
}
const ref = (fr, ac, tc) => ({ fr, ac, tc });
const login = async (page, acct) => { await uiLogin(page, acct.email, acct.password); await expect(page).toHaveURL(/\/home/); };
const qa = async (label) => { const a = newQaAccount(label); created.push(a.email); const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } }); expect(r.status).toBe(201); a.id = r.data.id; return a; };

test('SS02-01/02/04/17 public auth screens (desktop)', async ({ page }) => {
  await page.setViewportSize(VP.desktop);
  await page.goto('/login'); await expect(page.locator('#email')).toBeVisible();
  await shot(page, 'SS02-01', 'login', 'Login form', 'desktop', ref('FR-IDN-02', 'AC-IDN-02-01', 'TC-IDN-02-01'));
  const a = newQaAccount('shot');
  await page.goto('/register');
  await page.locator('#fullName').fill(a.fullName); await page.locator('#email').fill(a.email);
  await page.locator('#password').fill(a.password); await page.locator('#confirmPassword').fill(a.password);
  await shot(page, 'SS02-02', 'register', 'Registration form filled with a QA identity (password masked, not submitted)', 'desktop', ref('FR-IDN-01', 'AC-IDN-01-01', 'TC-IDN-01-01'));
  await page.goto('/forgot-password'); await page.locator('#email').fill(`qa-unknown-${Date.now()}@qa.local`); await page.locator('button[type=submit]').click();
  await expect(page.getByText(/Nếu email tồn tại/)).toBeVisible();
  await shot(page, 'SS02-04', 'forgot-password', 'Forgot password: non-enumerating confirmation', 'desktop', ref('FR-IDN-07', 'AC-IDN-07-01;AC-IDN-07-02', 'TC-IDN-07-01;TC-IDN-07-02'));
  const locked = stableAccount('USER', 'LOCKED');
  await page.goto('/login'); await page.locator('#email').fill(locked.email); await page.locator('#password').fill(locked.password); await page.locator('button[type=submit]').click();
  await expect(page.getByRole('alert').first()).toBeVisible();
  await shot(page, 'SS02-17', 'locked-login', 'Login attempt by a LOCKED account is refused', 'desktop', ref('FR-IDN-12', 'AC-IDN-12-01', 'TC-IDN-12-01'));
});

test('SS02-03/05 email verification success and reset password (QA identities, desktop)', async ({ page }) => {
  await page.setViewportSize(VP.desktop);
  const a = newQaAccount('mailshot'); created.push(a.email);
  const since = Date.now() - 500;
  expect((await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } })).status).toBe(201);
  const v = await waitForMail(a.email, 'Verify your email', since);
  await page.goto(new URL(v.link).pathname + new URL(v.link).search);
  await expect(page.getByText(/đã được xác minh|xác minh thành công|Xác minh email thành công/i).first()).toBeVisible();
  await shot(page, 'SS02-03', 'verify-email-success', 'Email verification success', 'desktop', ref('FR-IDN-05', 'AC-IDN-05-01', 'TC-IDN-05-01'));
  const since2 = Date.now() - 500;
  await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: a.email } });
  const r = await waitForMail(a.email, 'password', since2);
  await page.goto(new URL(r.link).pathname + new URL(r.link).search);
  await expect(page.locator('#newPassword')).toBeVisible();
  await shot(page, 'SS02-05', 'reset-password', 'Reset password form (token only in URL, never rendered)', 'desktop', ref('FR-IDN-08', 'AC-IDN-08-06', 'TC-IDN-08-06'));
});

test('SS02-06/07/08/16 profiles and unauthorised route (desktop)', async ({ page }) => {
  await page.setViewportSize(VP.desktop);
  const u = stableAccount('USER'); await login(page, u); await page.goto('/profile'); await expect(page.locator('body')).toContainText(u.email);
  await shot(page, 'SS02-06', 'profile-user', 'USER profile', 'desktop', ref('FR-IDN-09', 'AC-IDN-09-01', 'TC-IDN-09-01'));
  await page.goto('/admin/users'); await expect(page.getByText('Không có quyền truy cập')).toBeVisible();
  await shot(page, 'SS02-16', 'unauthorized-route', 'USER opening an ADMIN route is denied', 'desktop', ref('FR-IDN-10', 'AC-IDN-10-02', 'TC-IDN-10-02'));
  await page.evaluate(() => localStorage.clear());
  const ad = stableAccount('ADMIN'); await login(page, ad); await page.goto('/profile'); await expect(page.locator('body')).toContainText(ad.email);
  await shot(page, 'SS02-07', 'profile-admin', 'ADMIN profile', 'desktop', ref('FR-IDN-09', 'AC-IDN-09-01', 'TC-IDN-09-01'));
  await page.evaluate(() => localStorage.clear());
  const mr = stableAccount('USER_ORGANIZER_ADMIN'); await login(page, mr); await page.goto('/profile'); await expect(page.locator('body')).toContainText(mr.email);
  await shot(page, 'SS02-08', 'profile-multi-role', 'Multi-role (USER+ORGANIZER+ADMIN) profile', 'desktop', ref('FR-IDN-09', 'AC-IDN-09-01', 'TC-IDN-09-01'));
});

test('SS02-09/10/11/12/13 admin user administration (desktop)', async ({ page }) => {
  await page.setViewportSize(VP.desktop);
  const q = await qa('shotadm');
  await login(page, stableAccount('ADMIN')); await page.goto('/admin/users');
  await expect(page.getByRole('columnheader', { name: 'Tham gia' })).toBeVisible(); await expect(page.locator('.au-table tbody tr').first()).toBeVisible();
  await shot(page, 'SS02-09', 'admin-user-list', 'Admin user list with the "Tham gia" column (dd/MM/yyyy, Asia/Ho_Chi_Minh)', 'desktop', ref('FR-IDN-10', 'AC-IDN-10-01', 'TC-IDN-10-01'));
  const first = page.locator('.au-table tbody tr').first();
  await first.locator('summary').click(); await first.getByRole('button', { name: /Xem chi tiết/ }).click(); await expect(page.getByRole('dialog')).toBeVisible();
  await shot(page, 'SS02-10', 'admin-user-detail', 'Admin user detail (includes "Ngày tham gia")', 'desktop', ref('FR-IDN-10', 'AC-IDN-10-01', 'TC-IDN-10-01'));
  await page.keyboard.press('Escape'); if (await page.getByRole('dialog').isVisible()) await page.getByRole('dialog').getByRole('button', { name: /đóng|hủy/i }).first().click();
  await page.getByPlaceholder(/tìm/i).fill(q.email);
  const row = page.locator('.au-table tbody tr', { hasText: q.email }); await expect(row).toHaveCount(1);
  await row.locator('summary').click(); await row.getByRole('button', { name: /cấp vai trò/i }).click(); await expect(page.getByRole('dialog')).toBeVisible();
  await shot(page, 'SS02-11', 'role-grant-dialog', 'Grant ORGANIZER confirmation (multi-role management)', 'desktop', ref('FR-IDN-11', 'AC-IDN-11-01', 'TC-IDN-11-01'));
  await page.getByRole('dialog').getByRole('button', { name: /xác nhận|cấp/i }).last().click();
  await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible();
  await shot(page, 'SS02-11', 'role-granted', 'USER now holds USER+ORGANIZER after the grant', 'desktop', ref('FR-IDN-11', 'AC-IDN-11-01', 'TC-IDN-11-01'));
  await row.locator('summary').click(); await row.getByRole('button', { name: /khóa tài khoản/i }).click(); await expect(page.getByRole('dialog')).toBeVisible();
  await shot(page, 'SS02-12', 'lock-dialog', 'Lock account confirmation', 'desktop', ref('FR-IDN-12', 'AC-IDN-12-01', 'TC-IDN-12-01'));
  await page.getByRole('dialog').getByRole('button', { name: /xác nhận|khóa/i }).last().click();
  await expect(page.getByRole('status').filter({ hasText: /thành công/ })).toBeVisible();
  await shot(page, 'SS02-12', 'locked-state', 'Account is LOCKED (unlock action available)', 'desktop', ref('FR-IDN-12', 'AC-IDN-12-01', 'TC-IDN-12-01'));
  await page.getByPlaceholder(/tìm/i).fill('');
  await page.getByRole('button', { name: 'Trang sau' }).click(); await page.getByRole('button', { name: 'Trang sau' }).click(); await expect(page.getByRole('button', { name: 'Trang 3' })).toHaveAttribute('aria-current', 'page');
  await shot(page, 'SS02-13', 'admin-pagination', 'Admin user list, page 3 of the paginated result', 'desktop', ref('FR-IDN-10', 'AC-IDN-10-01', 'TC-IDN-10-01'));
});

test('SS02-14/15 payment lookup COMPLETED and FAILED (desktop, MOCK data)', async ({ page }) => {
  await page.setViewportSize(VP.desktop);
  await login(page, stableAccount('ADMIN'));
  const fx = fixtures().filter((f) => f.paymentRequestId);
  const look = async (kind, value) => { await page.goto('/admin/payments'); await page.locator(`input[name=lookupType][value=${kind}]`).check(); await page.locator('#ap-query').fill(value); await page.locator('button[type=submit]').first().click(); };
  await look('reservation', fx.find((f) => f.status === 'COMPLETED').reservationId); await expect(page.locator('body')).toContainText(/Thanh toán thành công/);
  await shot(page, 'SS02-14', 'payment-completed', 'ADMIN payment lookup: COMPLETED MOCK payment', 'desktop', ref('FR-PAY-09', 'AC-PAY-09-01', 'TC-PAY-09-01'));
  await look('payment', fx.find((f) => f.status === 'FAILED').paymentRequestId); await expect(page.locator('body')).toContainText(/Thanh toán thất bại/);
  await shot(page, 'SS02-15', 'payment-failed', 'ADMIN payment lookup: FAILED MOCK payment', 'desktop', ref('FR-PAY-09', 'AC-PAY-09-01', 'TC-PAY-09-01'));
});

for (const vpName of ['tablet', 'mobile']) {
  test(`SS02-18/19/20 responsive login, profile and admin users (${vpName})`, async ({ page }) => {
    await page.setViewportSize(VP[vpName]);
    await page.goto('/login'); await expect(page.locator('#email')).toBeVisible();
    await shot(page, 'SS02-18', 'responsive-login', 'Responsive login', vpName, ref('FR-IDN-02', 'AC-IDN-02-01', 'TC-IDN-02-01'));
    const mr = stableAccount('USER_ORGANIZER_ADMIN'); await login(page, mr); await page.goto('/profile'); await expect(page.locator('body')).toContainText(mr.email);
    await shot(page, 'SS02-19', 'responsive-profile', 'Responsive profile (multi-role)', vpName, ref('FR-IDN-09', 'AC-IDN-09-01', 'TC-IDN-09-01'));
    await page.goto('/admin/users'); await expect(page.locator('.au-table tbody tr').first()).toBeVisible();
    await page.locator('.au-table').scrollIntoViewIfNeeded(); await page.evaluate(() => window.scrollBy(0, -80));
    await shot(page, 'SS02-20', 'responsive-admin-users', 'Responsive admin user list (table scrolls inside its own container)', vpName, ref('FR-IDN-10', 'AC-IDN-10-01', 'TC-IDN-10-01'));
    await page.locator('.au-table-scroll').evaluate((el) => { el.scrollLeft = el.scrollWidth; });
    await shot(page, 'SS02-20', 'responsive-admin-users-scrolled', 'Responsive admin user list scrolled to the "Tham gia" column', vpName, ref('FR-IDN-10', 'AC-IDN-10-01', 'TC-IDN-10-01'));
  });
}
