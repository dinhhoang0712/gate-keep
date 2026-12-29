import { test, expect } from '@playwright/test';
import path from 'node:path';
import { account, sql, ORGANIZER_A, TEST_PREFIX, cleanupTestData } from './helpers/batch03Live.mjs';
import { mergeManifest, SHOTS, VP } from './helpers/batch04Shots.mjs';

// BATCH-04 live bundle / money verification against the real Identity + Ticketing + Vite stack (WP04-QA01, XB-18 / TC-MON-06).
// Everything is created under the isolated prefix ZZ-E2E (organizer API, PUBLISHED future event) and removed afterwards;
// the Standard Dataset v3.0 is never modified. The buyer's own holds are cancelled by the test.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live tests: set RUN_LIVE_TESTS=1');
test.describe.configure({ mode: 'serial' });

const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const BUYER = 'vuanhnam@mail.local';
const OTHER_BUYER = 'tranthithuy@mail.local';
const startedAt = new Date().toISOString();
const manifest = [];
const fx = {};   // fixtures created by this run

const tokenOf = async ({ email, password }) => (await (await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password }) })).json()).accessToken
  ?? null;
const call = async (token, route, body, method = 'POST') => {
  const res = await fetch(`${TICKETING}${route}`, { method, headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: body === undefined ? undefined : JSON.stringify(body) });
  return { status: res.status, body: await res.json().catch(() => ({})) };
};
const heldBy = (email) => Number(sql(`SELECT count(*) FROM tickets WHERE lower(owner_email)=lower('${email}') AND status='RESERVED'`));
const fmt = (c) => `${(c / 100).toLocaleString('vi-VN')}`;   // display helper only for log messages

async function shot(page, id, scenario, vp, fixture) {
  await page.setViewportSize(VP[vp]);
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  await page.waitForTimeout(300);
  const file = `${id}-${vp}.png`;
  await page.screenshot({ path: path.join(SHOTS, file) });
  manifest.push({ id, scenario, route: new URL(page.url()).pathname, viewport: vp, size: `${VP[vp].width}x${VP[vp].height}`, file, fixture });
}
async function login(page, { email, password }) {
  await page.goto('/login');
  await page.locator('#email').fill(email); await page.locator('#password').fill(password);
  await page.locator('button[type=submit]').click();
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 20000 });
}

test.beforeAll(async () => {
  const org = await tokenOf(ORGANIZER_A());
  const ev = await call(org, '/api/event', { name: `${TEST_PREFIX} BATCH-04 bundle ${Date.now()}`, venue: 'Địa điểm kiểm thử', description: 'kiểm thử tự động BATCH-04', startsAt: '2027-10-01T10:00:37Z', endsAt: '2027-10-01T13:00:41Z', status: 'PUBLISHED' });
  expect(ev.status, JSON.stringify(ev.body)).toBe(201);
  fx.eventId = ev.body.eventId; fx.org = org;
  const mk = async (name, priceCents, quota, bundleSize = 1) => {
    const r = await call(org, `/api/event/${fx.eventId}/ticket-types`, { name, priceCents, quota, validFrom: '2027-09-01T00:00:00Z', validUntil: '2027-10-01T10:00:00Z', bundleSize });
    expect(r.status, JSON.stringify(r.body)).toBe(201);
    return r.body.ticketTypeId;
  };
  fx.bundle = await mk('ZZ gói 2 vé', 10001, 40, 2);          // PD-16: 10001 per bundle of 2 → [5001, 5000]
  fx.free = await mk('ZZ vé miễn phí', 0, 30);
  fx.low = await mk('ZZ sắp hết', 5000, 3);
  fx.sold = await mk('ZZ hết vé', 5000, 1);
  fx.coupon = 'ZZQA' + Date.now().toString(36).toUpperCase();
  const c = await call(org, `/api/manage/events/${fx.eventId}/coupons`, { code: fx.coupon, type: 'FIXED', value: 700, ticketTypeId: fx.bundle });
  expect(c.status, JSON.stringify(c.body)).toBe(201);
  // sold out: another buyer takes the only unit through the real API
  const other = await tokenOf(account(OTHER_BUYER, 'USER'));
  const r = await call(other, `/api/ticket-types/${fx.sold}/reservations`, { quantity: 1, holderName: 'Người mua khác', holderEmail: OTHER_BUYER });
  expect(r.status, JSON.stringify(r.body)).toBe(201); fx.otherHold = r.body.reservationId ?? r.body.tickets?.[0]?.reservationId;
});
test.afterAll(async () => {
  try {
    sql(`UPDATE tickets SET status='CANCELLED' WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%') AND status='RESERVED'`);
    sql(`DELETE FROM coupons WHERE event_id IN (SELECT event_id FROM events WHERE name LIKE '${TEST_PREFIX}%')`);
    cleanupTestData(startedAt);
  } finally { mergeManifest(manifest); }
});

test('bundle: quantity × bundleSize, exact money, coupon, persisted allocations [5001,5000,…], server countdown, cancel restores inventory', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  expect(heldBy(BUYER)).toBe(0);
  await login(page, buyer);
  await page.goto(`/events/${fx.eventId}`);
  await page.getByText('ZZ gói 2 vé').first().click();
  await expect(page.getByText('Gói 2 vé').first()).toBeVisible();
  await shot(page, 'WEB04-06', 'Event details with a bundle type (bundleSize 2) selected', 'desktop', 'ZZ-E2E');
  await page.getByRole('button', { name: 'Tăng số lượng', exact: true }).click();                    // 2 bundles = 4 physical tickets
  await expect(page.getByTestId('physical-count')).toContainText('2 gói × 2 = 4 vé');
  const quote = await call(await tokenOf(buyer), `/api/ticket-types/${fx.bundle}/quote?quantity=2`, undefined, 'GET');
  expect(quote.body).toMatchObject({ ticketCount: 4, grossCents: 20002, discountCents: 0, totalCents: 20002 });
  await page.getByPlaceholder('MÃ GIẢM GIÁ').fill(fx.coupon);
  await page.getByRole('button', { name: 'Áp dụng' }).click();
  const couponQuote = await call(await tokenOf(buyer), `/api/ticket-types/${fx.bundle}/quote?quantity=2&coupon=${fx.coupon}`, undefined, 'GET');
  expect(couponQuote.body).toMatchObject({ ticketCount: 4, grossCents: 20002, discountCents: 1400, totalCents: 18602 });   // FIXED 700 per purchased unit (bundle) × 2 units (PD-16)
  await expect(page.getByText(/Đã áp dụng mã/)).toBeVisible();
  await shot(page, 'WEB04-07', 'Bundle selection: 2 bundles = 4 tickets, coupon applied, exact total from the server quote', 'desktop', 'ZZ-E2E');
  await page.getByRole('button', { name: /Đặt vé.*Thanh toán/ }).click();
  await expect(page).toHaveURL(/\/checkout\/[0-9a-f-]{36}/, { timeout: 20000 });
  const reservationId = page.url().split('/checkout/')[1].split(/[?#]/)[0];
  const token = await tokenOf(buyer);
  const detail = (await call(token, `/api/reservations/${reservationId}`, undefined, 'GET')).body;
  expect(detail).toMatchObject({ status: 'HELD', physicalTicketCount: 4, canCancel: true, canPay: true, totalCents: 18602 });
  const prices = sql(`SELECT string_agg(price_cents::text, ',' ORDER BY price_cents DESC, ticket_id) FROM tickets WHERE reservation_id='${reservationId}'`).split(',').map(Number);
  expect(prices.reduce((a, b) => a + b, 0)).toBe(18602);                                   // persisted allocations sum to the exact total
  expect(prices.length).toBe(4);
  expect(Math.max(...prices) - Math.min(...prices)).toBeLessThanOrEqual(1);                // PD-16 remainder spread, never more than 1 cent apart
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toContainText('186');
  await expect(page.getByLabel('Thời gian giữ chỗ')).toHaveText(/^(0[89]|10):\d\d$/);
  expect(new Date(detail.expiresAt) - new Date(detail.serverTime)).toBeGreaterThan(9 * 60 * 1000);
  await shot(page, 'WEB04-08', 'Checkout of the bundle: persisted prices, exact total and active server countdown', 'desktop', 'ZZ-E2E');
  await shot(page, 'WEB04-09', 'Active hold on a tablet viewport', 'tablet', 'ZZ-E2E');
  await shot(page, 'WEB04-10', 'Active hold on a mobile viewport', 'mobile', 'ZZ-E2E');
  const before = sql(`SELECT reserved_count FROM ticket_types WHERE ticket_type_id='${fx.bundle}'`);
  expect(before).toBe('4');
  await page.setViewportSize(VP.desktop);
  page.once('dialog', async (d) => { expect(d.message()).toContain('Hủy giữ chỗ này?'); await d.accept(); });
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
  await expect.poll(() => heldBy(BUYER), { timeout: 20000 }).toBe(0);
  expect(sql(`SELECT reserved_count FROM ticket_types WHERE ticket_type_id='${fx.bundle}'`)).toBe('0');   // inventory restored
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='CANCELLED'`)).toBe('4');
  expect(sql(`SELECT redeemed_count FROM coupons WHERE code='${fx.coupon}'`)).toBe('0');                  // redemption returned with the hold
  await shot(page, 'WEB04-11', 'Reservation cancelled: no pay action, inventory and coupon redemption restored', 'desktop', 'ZZ-E2E');
});

test('PD-16 remainder: 10001 for a single bundle of 2 persists as [5001,5000] and sums to the exact price', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  await login(page, buyer);
  await page.goto(`/events/${fx.eventId}`);
  await page.getByText('ZZ gói 2 vé').first().click();
  await page.getByRole('button', { name: /Đặt vé.*Thanh toán/ }).click();
  await expect(page).toHaveURL(/\/checkout\/[0-9a-f-]{36}/, { timeout: 20000 });
  const reservationId = page.url().split('/checkout/')[1].split(/[?#]/)[0];
  expect(sql(`SELECT string_agg(price_cents::text, ',' ORDER BY price_cents DESC) FROM tickets WHERE reservation_id='${reservationId}'`)).toBe('5001,5000');
  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
  await expect.poll(() => heldBy(BUYER), { timeout: 20000 }).toBe(0);
});

test('cap feedback: 6 bundles = 12 physical tickets is blocked in the UI with an explanation and sends nothing', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  await login(page, buyer);
  await page.goto(`/events/${fx.eventId}`);
  await page.getByText('ZZ gói 2 vé').first().click();
  for (let i = 0; i < 5; i++) await page.getByRole('button', { name: 'Tăng số lượng', exact: true }).click();
  await expect(page.getByTestId('physical-count')).toContainText('6 gói × 2 = 12 vé');
  await expect(page.getByRole('alert').filter({ hasText: /giới hạn 10/ })).toBeVisible();
  await expect(page.getByRole('button', { name: /Đặt vé.*Thanh toán/ })).toBeDisabled();
  expect(heldBy(BUYER)).toBe(0);
  await shot(page, 'WEB04-12', 'Hold-cap feedback: 12 physical tickets exceed the limit of 10 — purchase disabled with an explanation', 'desktop', 'ZZ-E2E');
});

test('free, low inventory and sold-out states', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  await login(page, buyer);
  await page.goto(`/events/${fx.eventId}`);
  await page.getByText('ZZ vé miễn phí').first().click();
  await expect(page.getByRole('button', { name: /Đặt vé miễn phí/ })).toBeEnabled({ timeout: 15000 });
  await shot(page, 'WEB04-13', 'Free ticket type: free reservation action', 'desktop', 'ZZ-E2E');
  await page.getByText('ZZ sắp hết').first().click();
  await expect(page.getByText(/còn 3|3 vé|Còn lại.*3/i).first()).toBeVisible();
  await shot(page, 'WEB04-14', 'Low inventory (3 remaining)', 'desktop', 'ZZ-E2E');
  await page.getByText('ZZ hết vé').first().click();
  await expect(page.getByRole('button', { name: /danh sách chờ|Waitlist/i })).toBeVisible();
  await shot(page, 'WEB04-15', 'Sold out type: the action becomes the waitlist', 'desktop', 'ZZ-E2E');
});

test('an expired hold is shown as ended and cannot be paid', async ({ page }) => {
  test.setTimeout(180000);
  const buyer = account(BUYER, 'USER');
  const token = await tokenOf(buyer);
  const r = await call(token, `/api/ticket-types/${fx.low}/reservations`, { quantity: 1, holderName: 'Người mua', holderEmail: BUYER });
  expect(r.status, JSON.stringify(r.body)).toBe(201);
  const reservationId = r.body.reservationId ?? r.body.tickets?.[0]?.reservationId;
  sql(`UPDATE tickets SET reservation_expires_at = now() - interval '1 minute' WHERE reservation_id='${reservationId}'`);   // isolated QA fixture only
  await login(page, buyer);
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByText(/đã kết thúc|Đơn đã bị hủy/).first()).toBeVisible({ timeout: 20000 });   // before the sweep: ended; after it: released (both are server-truthful)
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toHaveCount(0);
  const pay = await call(token, '/api/payment/requests', { reservationId, forceOutcome: 'COMPLETED' });
  expect(pay.status).toBe(409);
  await shot(page, 'WEB04-16', 'Expired hold: ended message, not payable (server 409 on payment)', 'desktop', 'ZZ-E2E');
  await expect.poll(() => heldBy(BUYER), { timeout: 100000, intervals: [5000] }).toBe(0);   // ExpireReservationsJob (60 s) releases it
  expect(sql(`SELECT count(*) FROM tickets WHERE reservation_id='${reservationId}' AND status='CANCELLED'`)).toBe('1');
});
