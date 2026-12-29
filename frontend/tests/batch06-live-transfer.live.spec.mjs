import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { repoRoot, account, sql } from './helpers/batch03Live.mjs';

// BATCH-06 ACTUAL LIVE verification (no page.route / no response mocking anywhere in this file).
// Dedicated, identifiable QA fixtures ("QA-B06-LIVE <run>") are created through the real public APIs (Dataset v5.0 is NOT re-seeded):
// organizer API creates events/ticket types, buyers reserve and pay through the MOCK checkout (dev success rate is retried until COMPLETED),
// all transfers are submitted through the browser UI. Only fixture ids and statuses are written to evidence (never tokens, passwords or QR payloads).
const live = process.env.RUN_LIVE_TESTS === '1';
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const EVID = path.join(repoRoot, 'docs/qa/batch-06/evidence/playwright-live');
fs.mkdirSync(EVID, { recursive: true });
const RUN = new Date().toISOString().replace(/[-:.TZ]/g, '').slice(0, 14);
const plan = JSON.parse(fs.readFileSync(path.join(repoRoot, 'docs/qa/batch-06/evidence/dataset/seed-plan-v5.json'), 'utf8').replace(/^﻿/, ''));

const tokens = {};
async function token(email, group) {
  if (tokens[email]) return tokens[email];
  for (let i = 0; i < 6; i++) {
    const r = await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(account(email, group)) });
    if (r.ok) return (tokens[email] = (await r.json()).accessToken);
    await new Promise((res) => setTimeout(res, 12000));
  }
  throw new Error('login failed for a fixture account');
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
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 30000 });
}
const noSecrets = async (page) => {
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
};
async function buy(buyer, typeId) {
  const tok = await token(buyer, 'USER');
  for (let attempt = 0; attempt < 8; attempt++) {
    const res = await api('POST', `/api/ticket-types/${typeId}/reservations`, tok, { quantity: 1, holderName: buyer.split('@')[0], holderEmail: buyer });
    expect(res.status, 'reservation').toBe(201);
    const pay = await api('POST', '/api/payment/requests', tok, { reservationId: res.json.reservationId });
    if (pay.json?.status === 'COMPLETED') {
      for (let i = 0; i < 30; i++) {
        const t = await api('GET', `/api/ticket/${res.json.tickets[0].ticketId}`, tok);
        if (t.json?.status === 'ISSUED') return { ticketId: res.json.tickets[0].ticketId, reservationId: res.json.reservationId, paymentRequestId: pay.json.paymentRequestId ?? pay.json.id };
        await new Promise((r) => setTimeout(r, 1500));
      }
      throw new Error('ticket not issued in time');
    }
  }
  throw new Error('MOCK payment never completed');
}
async function makeEvent(orgTok, label) {
  const starts = new Date(Date.now() + 25 * 86400000), ends = new Date(starts.getTime() + 5 * 3600000);
  const iso = (d) => d.toISOString().replace(/\.\d+Z$/, 'Z');
  const ev = await api('POST', '/api/event', orgTok, { name: `QA-B06-LIVE ${RUN} ${label}`, venue: 'QA live venue', description: 'BATCH-06 live QA fixture', startsAt: iso(starts), endsAt: iso(ends), status: 'PUBLISHED', category: 'OTHER' });
  expect(ev.status).toBe(201);
  const ty = await api('POST', `/api/event/${ev.json.eventId}/ticket-types`, orgTok, { name: 'QA live admission', priceCents: 10000000, quota: 20, validFrom: iso(new Date(Date.now() - 3600000)), validUntil: iso(ends), maxEntries: 1, bundleSize: 1 });
  expect(ty.status).toBe(201);
  return { eventId: ev.json.eventId, ticketTypeId: ty.json.ticketTypeId };
}

test.describe('BATCH-06 actual live browser verification', () => {
  test.skip(!live, 'live tests: set RUN_LIVE_TESTS=1');
  test.describe.configure({ mode: 'serial' });
  const fx = { run: RUN };
  const buyer = plan.accounts.buyers[7];
  const [r1, r2, r3] = [plan.accounts.recipients[3], plan.accounts.recipients[4], plan.accounts.recipients[5]];

  test.beforeAll(async () => {
    test.setTimeout(240000);
    const org = await token(plan.accounts.organizer, 'ORGANIZER');
    fx.chainEvent = await makeEvent(org, 'transfer-chain');
    fx.cancelEvent = await makeEvent(org, 'cancel');
    fx.chain = await buy(buyer, fx.chainEvent.ticketTypeId);
    fx.cancelled = await buy(r3, fx.cancelEvent.ticketTypeId);
    fx.before = { tickets: sql("SELECT count(*) FROM tickets") };
  });
  test.afterAll(() => {
    fx.after = { tickets: sql("SELECT count(*) FROM tickets") };
    fs.writeFileSync(path.join(EVID, `live-fixtures-${RUN}.json`), JSON.stringify({ ...fx, buyer, recipients: [r1, r2, r3], note: 'ids and counts only; no credentials, tokens or QR payloads' }, null, 2));
  });

  async function transferViaUi(page, to) {
    await page.goto('/my-tickets');
    await expect(page.getByRole('button', { name: /Chuyển nhượng/ }).first()).toBeEnabled({ timeout: 30000 });
    await page.getByRole('button', { name: /Chuyển nhượng/ }).first().click();
    await expect(page.getByText(/Hạn chuyển nhượng/)).toBeVisible();
    await page.locator('input[type=email]').fill(to);
    await page.locator('input[type=text]').last().fill(to.split('@')[0]);
    await page.getByRole('button', { name: 'Xác nhận chuyển' }).click();
  }

  test('TC-UIB-03 buyer transfers through the browser; chain A->B->C then the third transfer is refused', async ({ page }) => {
    test.setTimeout(240000);
    const tokA = await token(buyer, 'USER');
    // the QA buyer also holds the cancel-event ticket, so isolate the chain ticket by checking the API afterwards
    await loginUi(page, buyer, 'USER');
    await page.goto('/my-tickets');
    await expect(page.getByText(/Số lần chuyển còn lại|Chuyển nhượng/).first()).toBeVisible({ timeout: 30000 });
    // transfer the chain ticket via the UI: open the Transfer dialog of the card that belongs to the chain event
    await page.getByRole('button', { name: /Chuyển nhượng/ }).first().click();
    await expect(page.getByText(/Số lần chuyển còn lại/)).toContainText('2');
    await page.locator('input[type=email]').fill(r1);
    await page.locator('input[type=text]').last().fill('QA nguoi nhan 1');
    await page.getByRole('button', { name: 'Xác nhận chuyển' }).click();
    await expect(page.getByRole('alert').or(page.getByRole('status')).first()).toBeVisible({ timeout: 30000 });
    // right after submission the transferred card must not keep any usable action or QR (regression for a stale local update)
    const sent = page.locator('div.rounded-2xl.border').filter({ hasText: new RegExp('#' + fx.chain.ticketId.slice(0, 8), 'i') }).first();
    await expect(sent).toContainText('TRANSFERRED');
    await expect(sent.getByRole('button', { name: /Chuyển nhượng/ })).toBeDisabled();
    await expect(sent.getByRole('button', { name: /Gửi lại email/ })).toBeDisabled();
    await expect(sent.locator('img[alt^="QR vé"]')).toHaveCount(0);
    await page.screenshot({ path: path.join(EVID, 'live-transfer-1-submitted.png') });
    await noSecrets(page);
    const old = (await api('GET', `/api/ticket/${fx.chain.ticketId}`, tokA)).json;
    expect(old.status).toBe('TRANSFERRED');
    expect(old.qrPayload ?? null).toBeNull();
    expect(old.canDisplayQr).toBe(false);
    const tok1 = await token(r1, 'USER');
    const list1 = (await api('GET', '/api/my/tickets', tok1)).json; const row1 = (list1.content ?? list1).find((t) => t.rootTicketId === fx.chain.ticketId && t.status === 'ISSUED');
    expect(row1.canDisplayQr).toBe(true); expect(row1.transferCount).toBe(1); expect(row1.remainingTransfers).toBe(1);
    expect(row1.qrPayload).toBeTruthy(); expect(row1.ticketId).not.toBe(fx.chain.ticketId);
    fx.second = row1.ticketId;

    // second transfer by the new holder, again through the UI
    await page.context().clearCookies(); await page.evaluate(() => { localStorage.clear(); sessionStorage.clear(); });
    await loginUi(page, r1, 'USER');
    await transferViaUi(page, r2);
    await expect(page.getByRole('alert').or(page.getByRole('status')).first()).toBeVisible({ timeout: 30000 });
    const tok2 = await token(r2, 'USER');
    const list2 = (await api('GET', '/api/my/tickets', tok2)).json; const row2 = (list2.content ?? list2).find((t) => t.rootTicketId === fx.chain.ticketId && t.status === 'ISSUED');
    expect(row2.transferCount).toBe(2); expect(row2.canTransfer).toBe(false); expect(row2.unavailableReasonCode).toBe('TRANSFER_LIMIT'); expect(row2.remainingTransfers).toBe(0);
    fx.third = row2.ticketId;
    // old QR of the first ticket (A) is no longer accepted: the parent of the second hop is TRANSFERRED, historical visibility for the previous owner
    const hist = (await api('GET', `/api/ticket/${fx.second}`, tok1)).json; expect(hist.status).toBe('TRANSFERRED'); expect(hist.qrPayload ?? null).toBeNull();

    // third transfer is rejected by the server and the UI keeps the action disabled
    let third = await api('POST', `/api/ticket/${fx.third}/transfer`, tok2, { toEmail: r3, holderName: 'QA nguoi nhan 3' });
    for (let i = 0; i < 3 && third.status === 429; i++) { // the per-route rate limit is a separate control; wait out its window
      await new Promise((r) => setTimeout(r, 31000));
      third = await api('POST', `/api/ticket/${fx.third}/transfer`, tok2, { toEmail: r3, holderName: 'QA nguoi nhan 3' });
    }
    expect([409, 422, 400]).toContain(third.status); expect(third.json.code).toBe('TRANSFER_LIMIT');
    await page.context().clearCookies(); await page.evaluate(() => { localStorage.clear(); sessionStorage.clear(); });
    await loginUi(page, r2, 'USER');
    await page.goto('/my-tickets');
    await expect(page.getByRole('button', { name: /Chuyển nhượng/ }).first()).toBeDisabled({ timeout: 30000 });
    await page.screenshot({ path: path.join(EVID, 'live-transfer-3-limit.png'), mask: [page.locator('img[alt^="QR vé"]')] });
    expect(sql(`SELECT count(*) FROM tickets WHERE root_ticket_id='${fx.chain.ticketId}' AND status='ISSUED'`)).toBe('1');
  });

  test('TC-UIB-01 every state a buyer can see renders without a QR when unusable (live data: TRANSFERRED history, cancelled-event ISSUED)', async ({ page }) => {
    test.setTimeout(240000);
    // cancel the second event through the real organizer API, then inspect the buyer UI
    const org = await token(plan.accounts.organizer, 'ORGANIZER');
    const cancel = await api('PATCH', `/api/event/${fx.cancelEvent.eventId}`, org, { status: 'CANCELLED', cancelReason: 'QA-B06 live cancellation fixture' });
    expect(cancel.status).toBe(200);
    await loginUi(page, r3, 'USER');
    await page.goto('/my-tickets');
    const shortId = '#' + fx.cancelled.ticketId.slice(0, 8).toUpperCase();
    const card = page.locator('div.rounded-2xl.border').filter({ hasText: new RegExp(shortId, 'i') }).first();
    await expect(card).toContainText(/Vé này chưa có QR/, { timeout: 30000 });
    const tokA = await token(r3, 'USER');
    const row = (((await api('GET', '/api/my/tickets', tokA)).json));
    const c = (row.content ?? row).find((t) => t.ticketId === fx.cancelled.ticketId);
    expect(c.canDisplayQr).toBe(false); expect(c.canTransfer).toBe(false); expect(c.unavailableReasonCode).toBe('EVENT_CANCELLED'); expect(c.qrPayload ?? null).toBeNull();
    const prev = ((await api('GET', `/api/ticket/${fx.chain.ticketId}`, await token(buyer, 'USER'))).json);
    expect(prev.status).toBe('TRANSFERRED');
    await expect(card.locator('img[alt^="QR vé"]')).toHaveCount(0);
    await expect(card.getByRole('button', { name: /Chuyển nhượng/ })).toBeDisabled();
    await expect(card.getByRole('button', { name: /Gửi lại email/ })).toBeDisabled();
    await noSecrets(page);
    await page.screenshot({ path: path.join(EVID, 'live-buyer-states.png'), fullPage: true, mask: [page.locator('img[alt^="QR vé"]')] });
  });

  test('TC-UIA-01 admin ticket management lists status badges and never exposes a QR', async ({ page }) => {
    const admin = plan.accounts.admin;
    await loginUi(page, admin, 'ADMIN');
    await page.goto(`/manage/events/${fx.chainEvent.eventId}?tab=tickets`);
    await expect(page.getByText(/Đã chuyển nhượng|TRANSFERRED/i).first()).toBeVisible({ timeout: 30000 });
    await expect(page.locator('img[alt^="QR vé"]')).toHaveCount(0);
    await noSecrets(page);
    const tok = await token(admin, 'ADMIN');
    const all = (await api('GET', `/api/ticket/${fx.chain.ticketId}`, tok)).json;
    expect(all.qrPayload ?? null).toBeNull();
    await page.screenshot({ path: path.join(EVID, 'live-admin-tickets.png'), fullPage: true });
  });

  test('TC-UIA-03 admin financial queue shows the non-financial closure of the cancelled-event order (cases exist after cancellation)', async ({ page }) => {
    const admin = plan.accounts.admin;
    const tok = await token(admin, 'ADMIN');
    const cases = await api('GET', `/api/admin/payments/${fx.cancelled.paymentRequestId}/financial-cases`, tok);
    expect(cases.status).toBe(200);
    const caseList = cases.json.content ?? cases.json;
    expect(caseList.length).toBe(1);
    expect(caseList[0].caseType).toBe('CAPTURE_ON_CANCELLED_EVENT_ISSUED');
    await loginUi(page, admin, 'ADMIN');
    await page.goto('/admin/payments');
    await expect(page.getByRole('heading', { name: /Hàng đợi xử lý tài chính/ })).toBeVisible({ timeout: 30000 });
    await expect(page.getByRole('button', { name: /Sự kiện hủy, vé đã phát hành · Mới mở/ }).first()).toBeVisible();
    await page.getByText('Tìm theo mã thanh toán (Payment ID)').click();
    await page.locator('#ap-query').fill(fx.cancelled.paymentRequestId);
    await page.getByRole('button', { name: /Tra cứu/ }).last().click();
    await expect(page.getByText(/Thông tin giao dịch/)).toBeVisible({ timeout: 30000 });
    await expect(page.getByText('Hoàn tiền thủ công')).toHaveCount(0);
    const pay = await api('GET', `/api/admin/payments/${fx.cancelled.paymentRequestId}`, tok);
    expect(pay.json.status).toBe('COMPLETED'); // never a fabricated refund
    await noSecrets(page);
    await page.screenshot({ path: path.join(EVID, 'live-admin-financial.png'), fullPage: true });
  });

  test('TC-UIA-04 buyer and organizer cannot use the admin financial screen or API', async ({ page }) => {
    await loginUi(page, buyer, 'USER');
    await page.goto('/admin/payments');
    await expect(page.getByText(/Danh sách giao dịch|Hàng đợi xử lý tài chính/)).toHaveCount(0);
    expect((await api('GET', `/api/admin/payments/${fx.cancelled.paymentRequestId}/financial-cases`, await token(buyer, 'USER'))).status).toBe(403);
    expect((await api('GET', `/api/admin/payments/${fx.cancelled.paymentRequestId}/financial-cases`, await token(plan.accounts.organizer, 'ORGANIZER'))).status).toBe(403);
    await page.screenshot({ path: path.join(EVID, 'live-buyer-denied-admin.png') });
  });
});
