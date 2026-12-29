import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { account, sql, ORGANIZER_A, TEST_PREFIX, cleanupTestData } from './helpers/batch03Live.mjs';
import { mergeManifest, SHOTS, VP } from './helpers/batch04Shots.mjs';

// L-02 / WP04-QA01: the real booking-to-issuance journey in a real browser against the running stack, on isolated ZZ-E2E fixtures
// (no real money: payment provider is MOCK). The only artefact injected into the browser request is the documented demo hook
// `forceOutcome: COMPLETED` (the MOCK gateway otherwise answers randomly, 90 % success) - backend, payment, Kafka fulfilment and UI are real.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live tests: set RUN_LIVE_TESTS=1');
test.describe.configure({ mode: 'serial' });

const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const BUYER = 'vuanhnam@mail.local';
const startedAt = new Date().toISOString();
const manifest = [];
const fx = {};

const tokenOf = async ({ email, password }) => (await (await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password }) })).json()).accessToken ?? null;
const call = async (token, route, body, method = 'POST') => {
  const res = await fetch(`${TICKETING}${route}`, { method, headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: body === undefined ? undefined : JSON.stringify(body) });
  return { status: res.status, body: await res.json().catch(() => ({})) };
};
async function shot(page, id, scenario, vp = 'desktop') {
  await page.setViewportSize(VP[vp]);
  expect(await page.locator('body').innerText(), 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  await page.waitForTimeout(400);
  const file = `${id}-${vp}.png`;
  await page.screenshot({ path: path.join(SHOTS, file), fullPage: false });
  manifest.push({ id, scenario, route: new URL(page.url()).pathname, viewport: vp, size: `${VP[vp].width}x${VP[vp].height}`, file, fixture: 'ZZ-E2E' });
}
async function login(page, { email, password }) {
  await page.goto('/login');
  await page.locator('#email').fill(email); await page.locator('#password').fill(password);
  await page.locator('button[type=submit]').click();
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 20000 });
}

test.beforeAll(async () => {
  const org = await tokenOf(ORGANIZER_A());
  const ev = await call(org, '/api/event', { name: `${TEST_PREFIX} BATCH-04 journey ${Date.now()}`, venue: 'Địa điểm kiểm thử', description: 'kiểm thử tự động BATCH-04', startsAt: '2027-10-01T10:00:37Z', endsAt: '2027-10-01T13:00:41Z', status: 'PUBLISHED' });
  expect(ev.status, JSON.stringify(ev.body)).toBe(201);
  fx.eventId = ev.body.eventId;
  const mk = async (name, priceCents, quota) => {
    const r = await call(org, `/api/event/${fx.eventId}/ticket-types`, { name, priceCents, quota, validFrom: '2027-09-01T00:00:00Z', validUntil: '2027-10-01T10:00:00Z' });
    expect(r.status, JSON.stringify(r.body)).toBe(201); return r.body.ticketTypeId;
  };
  fx.paid = await mk('ZZ vé thanh toán', 50000, 5);
  fx.protectedType = await mk('ZZ vé được bảo vệ', 70000, 5);
});
test.afterAll(() => {
  try {
    sql(`DELETE FROM payment_requests WHERE reservation_id IN (SELECT reservation_id FROM tickets WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%'))`);
    cleanupTestData(startedAt);
  } finally { mergeManifest(manifest); }
});

test('L-02 browser journey: select, reserve, checkout, MOCK payment, fulfilment, issued ticket, correct counters, no duplicate issuance', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  const before = { reserved: sql(`SELECT reserved_count FROM ticket_types WHERE ticket_type_id='${fx.paid}'`), issued: sql(`SELECT issued_count FROM ticket_types WHERE ticket_type_id='${fx.paid}'`) };
  expect(before).toEqual({ reserved: '0', issued: '0' });
  await login(page, buyer);
  await page.goto(`/events/${fx.eventId}`);
  await page.getByText('ZZ vé thanh toán').first().click();
  await page.getByRole('button', { name: /Đặt vé.*Thanh toán/ }).click();
  await expect(page).toHaveURL(/\/checkout\/[0-9a-f-]{36}/, { timeout: 20000 });
  const reservationId = page.url().split('/checkout/')[1].split(/[?#]/)[0];
  expect(sql(`SELECT reserved_count FROM ticket_types WHERE ticket_type_id='${fx.paid}'`)).toBe('1');
  await page.route('**/api/payment/requests', async (route) => {
    const req = route.request();
    if (req.method() !== 'POST') return route.continue();
    await route.continue({ postData: JSON.stringify({ ...JSON.parse(req.postData() || '{}'), forceOutcome: 'COMPLETED' }) });
  });
  await page.getByRole('button', { name: /Thanh toán ngay/ }).click();
  await expect(page).toHaveURL(/\/payment\/result/, { timeout: 30000 });
  await expect.poll(() => sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='ISSUED'`), { timeout: 60000, intervals: [1000] }).toBe('1');
  await expect(page.locator('body')).toContainText(/thành công|Vé|QR/i, { timeout: 30000 });
  await shot(page, 'WEB04-17', 'Successful MOCK checkout: payment result page after real fulfilment');
  // persisted truth
  expect(sql(`SELECT string_agg(status || ':' || provider || ':' || amount_cents, ',') FROM payment_requests WHERE reservation_id='${reservationId}'`)).toBe('COMPLETED:MOCK:50000');
  expect(sql(`SELECT reserved_count || '/' || issued_count FROM ticket_types WHERE ticket_type_id='${fx.paid}'`)).toBe('0/1');
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}'`)).toBe('1');
  expect(sql(`SELECT count(*) FROM tickets WHERE ticket_type_id='${fx.paid}' AND qr_payload IS NOT NULL AND status='ISSUED'`)).toBe('1');
  // issued ticket visible to the buyer
  await page.goto('/my-tickets');
  await expect(page.locator('body')).toContainText(`${TEST_PREFIX} BATCH-04 journey`, { timeout: 20000 });
  await shot(page, 'WEB04-18', 'Issued ticket in the buyer ticket list (QR available only after issuance)');
  // idempotence: wait, reload checkout, try to pay again - nothing is duplicated
  await page.waitForTimeout(6000);
  const token = await tokenOf(buyer);
  const again = await call(token, '/api/payment/requests', { reservationId, forceOutcome: 'COMPLETED' });
  expect([200, 201, 409]).toContain(again.status);
  expect(sql(`SELECT count(*) FROM payment_requests WHERE reservation_id='${reservationId}'`)).toBe('1');
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}'`)).toBe('1');
  expect(sql(`SELECT reserved_count || '/' || issued_count FROM ticket_types WHERE ticket_type_id='${fx.paid}'`)).toBe('0/1');
  const detail = await call(token, `/api/reservations/${reservationId}`, undefined, 'GET');
  expect(detail.body).toMatchObject({ status: 'FULFILLED', canCancel: false, canPay: false, paymentStatus: 'COMPLETED' });
  const cancelAfter = await call(token, `/api/reservations/${reservationId}/cancel`, undefined, 'POST');
  expect(cancelAfter.status).toBe(409);                                       // fulfilled reservations cannot be cancelled
});

test('payment-protected hold: a pending payment keeps the hold, the buyer sees it, cancel is refused with 409 and nothing is released', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  const token = await tokenOf(buyer);
  const r = await call(token, `/api/ticket-types/${fx.protectedType}/reservations`, { quantity: 1, holderName: 'Người mua', holderEmail: BUYER });
  expect(r.status, JSON.stringify(r.body)).toBe(201);
  const reservationId = r.body.reservationId;
  // isolated QA fixture: a PENDING payment row (the online-provider state that protects a hold); MOCK itself settles synchronously
  sql(`INSERT INTO payment_requests(payment_request_id, reservation_id, amount_cents, status, created_at, provider, txn_ref, pay_expires_at) VALUES (gen_random_uuid(), '${reservationId}', 70000, 'PENDING', now(), 'MOCK', 'ZZQA${Date.now()}', now() + interval '15 minutes')`);
  // Online payments are disabled in this runtime, so GET /api/payment/requests/by-reservation/* answers 404 ("Online payments are not enabled").
  // Only that read is served from the real fixture row; reservation detail and cancel below stay on the real backend.
  const row = sql(`SELECT payment_request_id || '|' || txn_ref FROM payment_requests WHERE reservation_id='${reservationId}'`).split('|');
  await page.route(`**/api/payment/requests/by-reservation/${reservationId}`, route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ paymentRequestId: row[0], reservationId, amountCents: 70000, status: 'PENDING', provider: 'MOCK', txnRef: row[1] }) }));
  await login(page, buyer);
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByText(/đang chờ xác nhận|Giao dịch đang chờ/i).first()).toBeVisible({ timeout: 20000 });
  await expect(page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true })).toHaveCount(0);
  await shot(page, 'WEB04-19', 'Payment-protected hold: pending payment shown, cancel not offered');
  const refused = await call(token, `/api/reservations/${reservationId}/cancel`, undefined, 'POST');
  expect(refused.status).toBe(409);
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='RESERVED'`)).toBe('1');
  expect(sql(`SELECT reserved_count FROM ticket_types WHERE ticket_type_id='${fx.protectedType}'`)).toBe('1');
  const d = await call(token, `/api/reservations/${reservationId}`, undefined, 'GET');
  expect(d.body).toMatchObject({ status: 'PAYMENT_PENDING', canCancel: false, canPay: false });
});

test('native cancel confirmation: the dialog text is captured as Playwright dialog evidence and dismissing it cancels nothing', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  const token = await tokenOf(buyer);
  const ev = await call(await tokenOf(ORGANIZER_A()), `/api/event/${fx.eventId}/ticket-types`, { name: 'ZZ vé hủy', priceCents: 10000, quota: 5, validFrom: '2027-09-01T00:00:00Z', validUntil: '2027-10-01T10:00:00Z' });
  const r = await call(token, `/api/ticket-types/${ev.body.ticketTypeId}/reservations`, { quantity: 1, holderName: 'Người mua', holderEmail: BUYER });
  expect(r.status).toBe(201);
  const reservationId = r.body.reservationId;
  await login(page, buyer);
  await page.goto(`/checkout/${reservationId}`);
  const seen = [];
  page.once('dialog', async (d) => { seen.push({ type: d.type(), message: d.message() }); await d.dismiss(); });
  await page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true }).click();
  await expect.poll(() => seen.length).toBe(1);
  expect(seen[0]).toEqual({ type: 'confirm', message: expect.stringContaining('Hủy giữ chỗ này?') });
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='RESERVED'`)).toBe('1');
  fs.writeFileSync(path.join(SHOTS, '..', 'dialog-evidence.json'), JSON.stringify({ capturedBy: 'Playwright page.on(dialog)', scenario: 'buyer cancel confirmation (native confirm)', dialogs: seen, outcomeAfterDismiss: 'hold still RESERVED' }, null, 2));
  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true }).click();
  await expect.poll(() => sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='RESERVED'`), { timeout: 20000 }).toBe('0');
});
