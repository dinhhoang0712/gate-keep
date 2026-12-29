import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { repoRoot, account } from './helpers/batch03Live.mjs';

// BATCH-06 ticket lifecycle verification.
//  * "live" tests run in a real browser against the REAL Identity + Ticketing backends and Dataset v5.0 fixtures (opt-in RUN_LIVE_TESTS=1).
//  * tests tagged "[route-mock]" intercept the transfer API and verify only the UI mapping of stable error codes; they are NOT
//    backend integration evidence and are reported separately.
// No credential, token or QR payload is written to disk or asserted in clear text.
const live = process.env.RUN_LIVE_TESTS === '1';
const strip = (s) => s.replace(/^﻿/, '');
const dir = path.join(repoRoot, 'docs/qa/batch-06/evidence/dataset');
const read = (f) => JSON.parse(strip(fs.readFileSync(path.join(dir, f), 'utf8')));
const SHOTS = path.join(repoRoot, 'docs/qa/batch-06/evidence/playwright');
fs.mkdirSync(SHOTS, { recursive: true });
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';

async function token(email, group) {
  const r = await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(account(email, group)) });
  return (await r.json()).accessToken;
}
async function api(method, url, tok, body) {
  const r = await fetch(`${TICKETING}${url}`, { method, headers: { Authorization: `Bearer ${tok}`, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
  let json = null; try { json = await r.json(); } catch { /* empty */ }
  return { status: r.status, json };
}
async function loginUi(page, email, group) {
  const { password } = account(email, group);
  await page.goto('/login');
  await page.locator('#email').fill(email); await page.locator('#password').fill(password);
  await page.locator('button[type=submit]').click();
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 20000 });
}
const noSecrets = async (page) => {
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
};

test.describe('BATCH-06 live (real backend, Dataset v5.0)', () => {
  test.skip(!live, 'live tests: set RUN_LIVE_TESTS=1');
  let plan, m;
  test.beforeAll(() => { plan = read('seed-plan-v5.json'); m = read('seed-manifest-v5.json'); });

  test('buyer: current holder after one transfer sees an enabled Transfer action with deadline and remaining count', async ({ page }) => {
    const recipient = plan.accounts.recipients[0];
    await loginUi(page, recipient, 'USER');
    await page.goto('/my-tickets');
    const btn = page.getByRole('button', { name: /Chuyển nhượng/ }).first();
    await expect(btn).toBeEnabled({ timeout: 20000 });
    await btn.click();
    await expect(page.getByText(/Hạn chuyển nhượng/)).toBeVisible();
    await expect(page.getByText(/Số lần chuyển còn lại/)).toContainText('1');
    await expect(page.getByText(/không thể hoàn tác/)).toBeVisible();
    await noSecrets(page);
    await page.screenshot({ path: path.join(SHOTS, 'live-buyer-transfer-dialog.png'), mask: [page.locator('img[alt^="QR vé"]')] });
  });

  test('buyer: end of a two-transfer chain cannot transfer again (server-derived capability)', async ({ page }) => {
    const holder = plan.accounts.recipients[2];
    const tok = await token(holder, 'USER');
    const list = await api('GET', '/api/my/tickets', tok);
    const issued = (list.json.content ?? list.json).find((t) => t.ticketId === m.steps['DS5-03'].thirdTicketId);
    expect(issued.canTransfer).toBe(false);
    expect(issued.unavailableReasonCode).toBe('TRANSFER_LIMIT');
    expect(issued.remainingTransfers).toBe(0);
    await loginUi(page, holder, 'USER');
    await page.goto('/my-tickets');
    await expect(page.getByRole('button', { name: /Chuyển nhượng/ }).first()).toBeDisabled({ timeout: 20000 });
    await page.screenshot({ path: path.join(SHOTS, 'live-buyer-limit-reached.png'), mask: [page.locator('img[alt^="QR vé"]')] });
  });

  test('buyer: previous owner keeps a historical TRANSFERRED ticket with no QR and a neutral reason; new owner holds a usable one', async () => {
    const prev = plan.accounts.buyers[1];
    const tokPrev = await token(prev, 'USER');
    const hist = ((await api('GET', '/api/my/tickets', tokPrev)).json);
    const row = (hist.content ?? hist).find((t) => t.ticketId === m.steps['DS5-02'].ticketId);
    expect(row.status).toBe('TRANSFERRED');
    expect(row.qrPayload).toBeNull();
    expect(row.canDisplayQr).toBe(false);
    expect(String(row.statusReason ?? '')).not.toMatch(/@/);
    const tokNew = await token(plan.accounts.recipients[0], 'USER');
    const cur = (await api('GET', `/api/ticket/${m.steps['DS5-02'].newTicketId}`, tokNew)).json;
    expect(cur.status).toBe('ISSUED');
    expect(cur.canDisplayQr).toBe(true);
    expect(cur.qrPayload).toBeTruthy();
    expect(cur.rootTicketId).toBe(m.steps['DS5-02'].ticketId);
    expect(cur.transferCount).toBe(1);
  });

  test('buyer: ticket of a cancelled event hides the QR and offers neither transfer nor resend', async () => {
    const tok = await token(plan.accounts.buyers[6], 'USER');
    const list = (await api('GET', '/api/my/tickets', tok)).json;
    const row = (list.content ?? list).find((t) => t.ticketId === m.steps['DS5-08b'].ticketId);
    expect(row.status).toBe('ISSUED');
    expect(row.canDisplayQr).toBe(false);
    expect(row.canTransfer).toBe(false);
    expect(row.canResend).toBe(false);
    expect(row.unavailableReasonCode).toBe('EVENT_CANCELLED');
    expect(row.qrPayload).toBeNull();
  });

  test('admin: ticket list offers only VOID (reason required); no manual REFUNDED action; direct REFUNDED and used-ticket VOID are rejected', async ({ page }) => {
    const admin = plan.accounts.admin;
    const tok = await token(admin, 'ADMIN');
    // API-level rejections (stable codes)
    const t1 = m.steps['DS5-01'].ticketId;
    const refunded = await api('PATCH', `/api/ticket/${t1}/status`, tok, { status: 'REFUNDED', reason: 'manual' });
    expect(refunded.status).toBe(409);
    expect(refunded.json.code).toBe('MANUAL_REFUNDED_NOT_ALLOWED');
    const noReason = await api('PATCH', `/api/ticket/${t1}/status`, tok, { status: 'VOID' });
    expect(noReason.status).toBe(400);
    const used = await api('PATCH', `/api/ticket/${m.steps['DS5-06'].newTicketId}/status`, tok, { status: 'VOID', reason: 'attempt after admission' });
    expect(used.status).toBe(409);
    expect(used.json.code).toBe('ALREADY_USED');
    const transferred = await api('PATCH', `/api/ticket/${m.steps['DS5-02'].ticketId}/status`, tok, { status: 'VOID', reason: 'attempt on a transferred ticket' });
    expect(transferred.status).toBe(409);
    // the rejected calls changed nothing
    const after = await api('GET', `/api/ticket/${t1}`, tok);
    expect(after.json.status).toBe('ISSUED');
    expect(after.json.qrPayload ?? null).toBeNull(); // managers never receive the credential
    // UI
    await loginUi(page, admin, 'ADMIN');
    await page.goto(`/manage/events/${m.steps['EVT-A'].eventId}?tab=tickets`);
    await expect(page.getByRole('button', { name: 'Hủy vé' }).first()).toBeVisible({ timeout: 20000 });
    await expect(page.getByRole('button', { name: /REFUNDED|Hoàn tiền thủ công/ })).toHaveCount(0);
    await page.getByRole('button', { name: 'Hủy vé' }).first().click();
    const reason = page.locator('textarea[name=reason]');
    await expect(reason).toBeVisible();
    await expect(reason).toHaveAttribute('required', '');
    await noSecrets(page);
    await page.screenshot({ path: path.join(SHOTS, 'live-admin-void-dialog.png') });
  });

  test('admin: non-financial disposition of the cancelled-event MOCK order is visible in the financial case history', async () => {
    const tok = await token(plan.accounts.admin, 'ADMIN');
    const pays = await api('GET', `/api/admin/payments/by-reservation/${m.steps['DS5-08a'].reservationId}`, tok);
    expect(pays.status).toBe(200);
    const pid = pays.json.paymentRequestId ?? pays.json.id;
    const cases = await api('GET', `/api/admin/payments/${pid}/financial-cases`, tok);
    const list = cases.json.content ?? cases.json;
    expect(list.length).toBe(1);
    expect(list[0].state).toBe('CLOSED');
    expect(list[0].closeReason).toBe('NON_FINANCIAL_MOCK');
    const detail = await api('GET', `/api/admin/payments/financial-cases/${list[0].caseId}`, tok);
    const actions = (detail.json.dispositions ?? detail.json.history ?? []).map((d) => d.action);
    expect(actions).toEqual(expect.arrayContaining(['RECORD_ACTION', 'NON_FINANCIAL_CLOSE']));
    const payment = await api('GET', `/api/admin/payments/${pid}`, tok);
    expect(payment.json.status).toBe('COMPLETED'); // never a fake refund
  });
});

test.describe('BATCH-06 UI mapping [route-mock] - not backend evidence', () => {
  test('[route-mock] the transfer dialog maps the stable server code to Vietnamese text, not by matching English strings', async ({ page }) => {
    await page.route('**/api/auth/**', (r) => r.fallback());
    await page.addInitScript(() => {});
    test.skip(!live, 'needs a logged-in session; run with RUN_LIVE_TESTS=1');
    const holder = read('seed-plan-v5.json').accounts.recipients[0];
    await loginUi(page, holder, 'USER');
    await page.route('**/api/ticket/*/transfer', (route) => route.fulfill({ status: 409, contentType: 'application/json',
      body: JSON.stringify({ status: 409, error: 'Conflict', message: 'a deliberately unrelated English sentence', code: 'TRANSFER_CLOSED' }) }));
    await page.goto('/my-tickets');
    await page.getByRole('button', { name: /Chuyển nhượng/ }).first().click();
    await page.locator('input[type=email]').fill('someone@example.test');
    await page.locator('input[type=text]').last().fill('Người nhận');
    await page.getByRole('button', { name: 'Xác nhận chuyển' }).click();
    await expect(page.getByRole('alert')).toContainText('Đã quá thời hạn chuyển nhượng');
    await expect(page.getByRole('alert')).not.toContainText('deliberately unrelated');
  });
});

const mkTicket = (over) => ({ ticketId: crypto.randomUUID(), ticketTypeId: crypto.randomUUID(), eventId: crypto.randomUUID(), ownerEmail: 'x@example.test',
  holderName: 'Người giữ', holderEmail: 'h@example.test', status: 'ISSUED', validFrom: '2030-01-01T10:00:00Z', validUntil: '2030-01-01T12:00:00Z',
  source: 'PURCHASE', maxEntries: 1, transferCount: 0, priceCents: 100, canDisplayQr: false, canTransfer: false, canResend: false, canVoid: false,
  remainingTransfers: 0, financialProtection: false, nonFinancial: false, ...over });
async function mockList(page, rows, status = 200) {
  await page.route('**/api/my/tickets**', (route) => status === 200
    ? route.fulfill({ status, contentType: 'application/json', body: JSON.stringify({ content: rows, totalPages: 1, totalElements: rows.length }) })
    : route.fulfill({ status, contentType: 'application/json', body: JSON.stringify({ message: 'boom' }) }));
  await page.route('**/api/my/waitlist**', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
}

test.describe('BATCH-06 UI states [route-mock] - not backend evidence', () => {
  test.skip(!live, 'needs a logged-in session; run with RUN_LIVE_TESTS=1');
  test('[route-mock] refund-in-progress and non-financial notices; transfer disabled; no QR', async ({ page }) => {
    await loginUi(page, read('seed-plan-v5.json').accounts.recipients[0], 'USER');
    await mockList(page, [mkTicket({ financialProtection: true, unavailableReasonCode: 'REFUND_IN_PROGRESS' }),
      mkTicket({ status: 'VOID', nonFinancial: true })]);
    await page.goto('/my-tickets');
    await expect(page.getByTestId('refund-in-progress-note')).toBeVisible({ timeout: 20000 });
    await expect(page.getByTestId('non-financial-note')).toBeVisible();
    await expect(page.getByTestId('non-financial-note')).toContainText('không có khoản hoàn tiền');
    for (const b of await page.getByRole('button', { name: /Chuyển nhượng/ }).all()) await expect(b).toBeDisabled();
    await expect(page.locator('img[alt*="QR"], canvas')).toHaveCount(0);
    await page.screenshot({ path: path.join(SHOTS, 'mock-refund-and-nonfinancial-notices.png') });
  });
  for (const [w, h] of [[360, 780], [768, 1024], [1280, 800]]) {
    test(`[route-mock] responsive ${w}px: no horizontal overflow`, async ({ page }) => {
      await page.setViewportSize({ width: w, height: h });
      await loginUi(page, read('seed-plan-v5.json').accounts.recipients[0], 'USER');
      await mockList(page, [mkTicket({ canTransfer: true, canResend: true, canDisplayQr: true, remainingTransfers: 2 }), mkTicket({ status: 'TRANSFERRED' })]);
      await page.goto('/my-tickets');
      await expect(page.getByText('Người giữ').first()).toBeVisible({ timeout: 20000 });
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow).toBeLessThanOrEqual(1);
      await page.screenshot({ path: path.join(SHOTS, `mock-responsive-${w}.png`), fullPage: true });
    });
  }
  test('[route-mock] empty and error states', async ({ page }) => {
    await loginUi(page, read('seed-plan-v5.json').accounts.recipients[0], 'USER');
    await mockList(page, []);
    await page.goto('/my-tickets');
    await expect(page.getByText('Bạn chưa có vé nào.')).toBeVisible({ timeout: 20000 });
    await page.screenshot({ path: path.join(SHOTS, 'mock-empty.png') });
    await page.unroute('**/api/my/tickets**');
    await page.route('**/api/my/tickets**', (route) => route.fulfill({ status: 500, contentType: 'application/json', body: '{"message":"boom"}' }));
    await page.reload();
    await expect(page.locator('body')).toContainText(/Không thể tải|boom|lỗi|Lỗi|thất bại/i, { timeout: 20000 });
    await page.screenshot({ path: path.join(SHOTS, 'mock-error.png') });
  });
});
