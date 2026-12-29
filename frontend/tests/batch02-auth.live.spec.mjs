import { test, expect } from '@playwright/test';
import { IDENTITY, api, apiLogin, psql, waitForMail, newQaAccount, cleanupQaAccounts, stableAccount, uiLogin } from './helpers/batch02Live.mjs';

// Live BATCH-02 Web regression: FR-IDN-01/02 (WEB-01), FR-IDN-05/06 (WEB-02), FR-IDN-07/08 (WEB-03).
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
test.afterAll(() => cleanupQaAccounts(created));

async function uiRegister(page, a, { confirm = a.password } = {}) {
  await page.goto('/register');
  await page.locator('#fullName').fill(a.fullName);
  await page.locator('#email').fill(a.email);
  await page.locator('#password').fill(a.password);
  await page.locator('#confirmPassword').fill(confirm);
  await page.locator('button[type=submit]').click();
}

test.describe('WEB-01 Authentication', () => {
  test('AC-IDN-01-03/07: browser enforces 8..128 code points and agrees with the backend', async ({ page }) => {
    const a = newQaAccount('val');
    for (const [pw, msg] of [['1234567', /8 đến 128/], ['a'.repeat(129), /8 đến 128/], ['😀'.repeat(129), /8 đến 128/]]) {
      await uiRegister(page, { ...a, password: pw });
      await expect(page.getByText(msg)).toBeVisible();
      expect(page.url()).toContain('/register');
    }
    await uiRegister(page, a, { confirm: a.password + 'x' });
    await expect(page.getByText(/không khớp/)).toBeVisible();
    // backend agrees on the same boundaries (no user created by any of the rejected inputs)
    for (const pw of ['1234567', 'a'.repeat(129), '😀'.repeat(129)]) {
      const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: pw, fullName: a.fullName } });
      expect(r.status).toBe(400);
    }
    expect(psql('identity', `SELECT count(*) FROM users WHERE email='${a.email}'`)).toBe('0');
  });

  test('AC-IDN-01-04/05/07: 8 supplementary code points and exactly 128 code points are accepted and log in unchanged', async ({ page }) => {
    for (const [label, pw] of [['emoji8', '😀😁😂😃😄😅😆😇'], ['pw128', 'é'.repeat(128)]]) {
      const a = { ...newQaAccount(label), password: pw }; created.push(a.email);
      await uiRegister(page, a);
      await expect(page).toHaveURL(/\/home/);
      const login = await apiLogin(a.email, pw);
      expect(login.status).toBe(200);
      expect((await apiLogin(a.email, pw.normalize('NFD') + 'x')).status).toBe(401);
      await page.evaluate(() => localStorage.clear());
    }
  });

  test('AC-IDN-01-02/01-03: duplicate email (case-insensitive) is reported, name boundary 120/121', async ({ page }) => {
    const a = newQaAccount('dup'); created.push(a.email);
    await uiRegister(page, a); await expect(page).toHaveURL(/\/home/);
    await page.evaluate(() => localStorage.clear());
    await uiRegister(page, { ...a, email: a.email.toUpperCase() });
    await expect(page.locator('body')).toContainText(/đã (được )?(tồn tại|đăng ký|sử dụng)|already|exist/i);
    expect(psql('identity', `SELECT count(*) FROM users WHERE lower(email)=lower('${a.email}')`)).toBe('1');
    const long = newQaAccount('nm'); long.fullName = 'Á'.repeat(121);
    await uiRegister(page, long);
    await expect(page.getByText(/1 đến 120/)).toBeVisible();
  });

  test('AC-IDN-02-01/02/03/04: login outcomes in the browser for verified, unverified, wrong password and LOCKED', async ({ page }) => {
    const ok = stableAccount('USER'); await uiLogin(page, ok.email, ok.password); await expect(page).toHaveURL(/\/home/);
    await page.evaluate(() => localStorage.clear());
    const un = stableAccount('USER', 'ACTIVE', false); await uiLogin(page, un.email, un.password); await expect(page).toHaveURL(/\/home/);
    expect(await page.evaluate(() => JSON.parse(localStorage.getItem('user')).emailVerified)).toBe(false);
    await page.evaluate(() => localStorage.clear());
    await uiLogin(page, ok.email, 'Sai-mat-khau-1'); await expect(page.locator('body')).toContainText(/không chính xác|Invalid/i);
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull();
    const lk = stableAccount('USER', 'LOCKED', true); await uiLogin(page, lk.email, lk.password);
    await expect(page.locator('body')).toContainText(/khóa|locked/i);
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull();
    // restore: a failed login on an ACTIVE stable account increments its counter; clear it (mutable counter only)
    psql('identity', `UPDATE users SET failed_login_attempts=0 WHERE email='${ok.email}'`);
  });
});

test.describe('WEB-02 Email verification', () => {
  test('register -> captured mail -> verify link -> replay rejected -> status true after refresh', async ({ page }) => {
    const a = newQaAccount('verify'); created.push(a.email); const since = Date.now() - 1000;
    await uiRegister(page, a); await expect(page).toHaveURL(/\/home/);
    expect(psql('identity', `SELECT email_verified FROM users WHERE email='${a.email}'`)).toBe('f');
    const mail = await waitForMail(a.email, 'Verify your email', since);
    expect(mail.token).toBeTruthy();
    await page.goto(new URL(mail.link).pathname + new URL(mail.link).search);
    await expect(page.getByText(/Xác minh email thành công/)).toBeVisible();
    await expect(page.getByText(/không hợp lệ|hết hạn/)).toHaveCount(0);
    expect(psql('identity', `SELECT email_verified FROM users WHERE email='${a.email}'`)).toBe('t');
    // consumed token replay (AC-IDN-05-03): rejected, user stays verified
    const replay = await api('POST', `${IDENTITY}/api/user/email/verify`, { body: { token: mail.token } });
    expect(replay.status).toBe(400);
    expect(psql('identity', `SELECT email_verified FROM users WHERE email='${a.email}'`)).toBe('t');
    // session/profile refresh reflects verification
    const login = await apiLogin(a.email, a.password);
    expect(login.data.accessToken.split('.')[1]).toBeTruthy();
    const me = await api('GET', `${IDENTITY}/api/user/me`, { token: login.data.accessToken });
    expect(me.data.emailVerified).toBe(true);
  });

  test('AC-IDN-05-02: invalid and expired tokens are rejected without changing state', async ({ page }) => {
    const a = newQaAccount('expired'); created.push(a.email); const since = Date.now() - 1000;
    await uiRegister(page, a); await expect(page).toHaveURL(/\/home/);
    const mail = await waitForMail(a.email, 'Verify your email', since);
    await page.goto('/verify-email?token=not-a-real-token');
    await expect(page.getByText(/không hợp lệ|hết hạn/).first()).toBeVisible();
    psql('identity', `UPDATE user_tokens SET expires_at = now() - interval '1 minute' WHERE type='EMAIL_VERIFICATION' AND user_id=(SELECT id FROM users WHERE email='${a.email}') AND used_at IS NULL`);
    await page.goto(new URL(mail.link).pathname + new URL(mail.link).search);
    await expect(page.getByText(/không hợp lệ|hết hạn/).first()).toBeVisible();
    expect(psql('identity', `SELECT email_verified FROM users WHERE email='${a.email}'`)).toBe('f');
    await page.goto('/verify-email'); await expect(page.getByText(/không hợp lệ|thiếu/).first()).toBeVisible();
  });

  test('AC-IDN-06-01/02: resend from profile produces a fresh message; anonymous resend is 401', async ({ page }) => {
    const a = newQaAccount('resend'); created.push(a.email);
    await uiRegister(page, a); await expect(page).toHaveURL(/\/home/);
    await page.goto('/profile');
    const since = Date.now() - 500;
    await page.getByRole('button', { name: /gửi lại/i }).click();
    await expect(page.locator('body')).toContainText(/đã gửi|đã yêu cầu|thành công/i);
    const mail = await waitForMail(a.email, 'Verify your email', since);
    expect(mail.token).toBeTruthy();
    expect((await api('POST', `${IDENTITY}/api/user/email/verify/resend`)).status).toBe(401);
  });
});

test.describe('WEB-03 Password recovery', () => {
  test('forgot -> mail -> reset: bounds, replay, old password rejected, prior sessions revoked, new session survives replay', async ({ page }) => {
    const a = newQaAccount('reset'); created.push(a.email);
    expect((await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } })).status).toBe(201);
    const oldSession = (await apiLogin(a.email, a.password)).data;
    // non-enumeration: same message for unknown address
    await page.goto('/forgot-password'); await page.locator('#email').fill(`qa-unknown-${Date.now()}@qa.local`);
    await page.locator('button[type=submit]').click();
    await expect(page.getByText(/Nếu email tồn tại/)).toBeVisible();
    await page.goto('/forgot-password'); await page.locator('#email').fill('khong-phai-email');
    await page.locator('button[type=submit]').click();
    expect(page.url()).toContain('/forgot-password');
    const since = Date.now() - 500;
    await page.goto('/forgot-password'); await page.locator('#email').fill(a.email);
    await page.locator('button[type=submit]').click();
    await expect(page.getByText(/Nếu email tồn tại/)).toBeVisible();
    const mail = await waitForMail(a.email, 'password', since);
    const path = new URL(mail.link).pathname + new URL(mail.link).search;
    // invalid bounds keep the token usable (AC-IDN-08-06)
    await page.goto(path);
    for (const pw of ['1234567', 'a'.repeat(129)]) {
      await page.locator('#newPassword').fill(pw); await page.locator('#confirmPassword').fill(pw);
      await page.locator('button[type=submit]').click(); await expect(page.getByText(/8 đến 128/)).toBeVisible();
    }
    expect((await api('POST', `${IDENTITY}/api/user/password/reset`, { body: { token: mail.token, newPassword: 'short' } })).status).toBe(400);
    const newPw = a.password + '#2';
    await page.locator('#newPassword').fill(newPw); await page.locator('#confirmPassword').fill(newPw);
    await page.locator('button[type=submit]').click();
    await expect(page).toHaveURL(/\/login/);
    expect((await apiLogin(a.email, a.password)).status).toBe(401);                 // old password rejected
    const fresh = await apiLogin(a.email, newPw); expect(fresh.status).toBe(200);    // new password works
    expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: oldSession.refreshToken } })).status).toBe(401); // AC-IDN-08-07
    // replay of the consumed token (AC-IDN-08-03) must not change the password nor revoke the new session
    expect((await api('POST', `${IDENTITY}/api/user/password/reset`, { body: { token: mail.token, newPassword: 'Another#Pass9' } })).status).toBe(400);
    expect((await apiLogin(a.email, newPw)).status).toBe(200);
    expect((await api('POST', `${IDENTITY}/api/user/refresh`, { body: { refreshToken: fresh.data.refreshToken } })).status).toBe(200);
  });

  test('AC-IDN-08-02/04: expired and unknown reset tokens are rejected in the browser', async ({ page }) => {
    const a = newQaAccount('resetexp'); created.push(a.email);
    await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
    const since = Date.now() - 500;
    await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: a.email } });
    const mail = await waitForMail(a.email, 'password', since);
    psql('identity', `UPDATE user_tokens SET expires_at = now() - interval '1 minute' WHERE type<>'EMAIL_VERIFICATION' AND used_at IS NULL AND user_id=(SELECT id FROM users WHERE email='${a.email}')`);
    for (const token of [mail.token, 'unknown-token-value']) {
      await page.goto(`/reset-password?token=${encodeURIComponent(token)}`);
      await page.locator('#newPassword').fill('Valid#Pass12'); await page.locator('#confirmPassword').fill('Valid#Pass12');
      await page.locator('button[type=submit]').click();
      await expect(page.locator('body')).toContainText(/không hợp lệ|hết hạn|Invalid|expired/i);
    }
    expect((await apiLogin(a.email, a.password)).status).toBe(200);
  });
});
