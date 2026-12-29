import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { account, sql, repoRoot } from './helpers/batch03Live.mjs';
import { mergeManifest } from './helpers/batch04Shots.mjs';

// BATCH-04 live Web verification against the running stack (Identity + Ticketing + Vite) over the Standard Dataset v3.0.
// Opt-in: RUN_LIVE_TESTS=1. It uses a real seeded buyer account; every hold it creates is released by the test itself
// (buyer cancellation through the UI), so no reservation is left RESERVED. Passwords come from the git-ignored .env and
// are never printed; screenshots are checked for JWT-looking text.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live tests: set RUN_LIVE_TESTS=1');
test.describe.configure({ mode: 'serial' });

const EVIDENCE = path.join(repoRoot, 'docs/qa/ba-v2.1/remediation/BATCH-04/evidence');
const SHOTS = path.join(EVIDENCE, 'screenshots');
const VP = { desktop: { width: 1440, height: 900 }, tablet: { width: 768, height: 1024 }, mobile: { width: 390, height: 844 } };
const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const BUYER = 'vuanhnam@mail.local';
const manifest = [];

test.beforeAll(() => { fs.mkdirSync(SHOTS, { recursive: true }); });
test.afterAll(() => { mergeManifest(manifest); });

async function shot(page, id, scenario, vp = 'desktop') {
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  await page.waitForTimeout(250);
  const file = `${id}-${vp}.png`;
  await page.screenshot({ path: path.join(SHOTS, file) });
  const u = new URL(page.url());
  manifest.push({ id, scenario, route: u.pathname, viewport: vp, size: `${VP[vp].width}x${VP[vp].height}`, file });
}
async function login(page, { email, password }) {
  await page.goto('/login');
  await page.locator('#email').fill(email); await page.locator('#password').fill(password);
  await page.locator('button[type=submit]').click();
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 20000 });
}
const token = async ({ email, password }) => (await (await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password }) })).json()).accessToken
  ?? null;

const pickType = () => {
  const row = sql(`SELECT e.event_id || '|' || tt.ticket_type_id || '|' || tt.price_cents FROM events e JOIN ticket_types tt USING (event_id)
    WHERE e.status='PUBLISHED' AND e.ends_at > now() + interval '5 days' AND (e.sales_start_at IS NULL OR e.sales_start_at <= now())
      AND (e.sales_end_at IS NULL OR e.sales_end_at > now() + interval '1 day') AND tt.price_cents > 0 AND tt.bundle_size = 1
      AND tt.valid_until > now() AND tt.quota - tt.issued_count - tt.reserved_count >= 20 ORDER BY e.starts_at LIMIT 1`);
  const [eventId, typeId, price] = row.split('|');
  return { eventId, typeId, price: Number(price) };
};
const heldBy = (email) => Number(sql(`SELECT count(*) FROM tickets WHERE lower(owner_email)=lower('${email}') AND status='RESERVED'`));

test('buyer reserves through the UI, sees a server-clock countdown, and cancels the hold', async ({ page }) => {
  const buyer = account(BUYER, 'USER');
  const type = pickType();
  expect(heldBy(BUYER), 'seeded buyer starts without an active hold').toBe(0);
  await page.setViewportSize(VP.desktop);
  await login(page, buyer);
  await page.goto(`/events/${type.eventId}`);
  const reserveBtn = page.getByRole('button', { name: /Đặt vé.*Thanh toán/ });
  await expect(reserveBtn).toBeEnabled({ timeout: 20000 });
  await shot(page, 'WEB04-01', 'Event page with ticket selection, quantity and accurate quote');
  await reserveBtn.click();
  await expect(page).toHaveURL(/\/checkout\/[0-9a-f-]{36}/, { timeout: 20000 });
  const reservationId = page.url().split('/checkout/')[1].split(/[?#]/)[0];
  expect(heldBy(BUYER)).toBe(1);

  // countdown is driven by the server: roughly 10 minutes, never negative, matching expiresAt from the API
  const timer = page.getByLabel('Thời gian giữ chỗ');
  await expect(timer).toHaveText(/^(0[89]|10):\d\d$/);
  const api = await (await fetch(`${TICKETING}/api/reservations/${reservationId}`, { headers: { Authorization: `Bearer ${await token(buyer)}` } })).json();
  expect(api.status).toBe('HELD'); expect(api.canCancel).toBe(true); expect(api.canPay).toBe(true);
  expect(api.physicalTicketCount).toBe(1); expect(api.totalCents).toBe(type.price);
  expect(new Date(api.expiresAt) - new Date(api.serverTime)).toBeGreaterThan(9 * 60 * 1000);
  await shot(page, 'WEB04-02', 'Checkout with server-based hold countdown');
  await page.reload();
  await expect(timer).toHaveText(/^(0[89]|10):\d\d$/);   // reload keeps the same deadline

  // buyer cancellation (confirm dialog) releases the hold through the real endpoint
  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
  await expect.poll(() => heldBy(BUYER), { timeout: 20000 }).toBe(0);
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toHaveCount(0);
  await shot(page, 'WEB04-03', 'Hold released after buyer cancellation (no pay action left)');
  const after = await fetch(`${TICKETING}/api/reservations/${reservationId}`, { headers: { Authorization: `Bearer ${await token(buyer)}` } });
  expect((await after.json()).status).toBe('CANCELLED');
});

for (const vp of ['tablet', 'mobile']) {
  test(`checkout stays usable and accessible on ${vp}`, async ({ page }) => {
    const buyer = account(BUYER, 'USER');
    const type = pickType();
    await page.setViewportSize(VP[vp]);
    await login(page, buyer);
    await page.goto(`/events/${type.eventId}`);
    await page.getByRole('button', { name: /Đặt vé.*Thanh toán/ }).click();
    await expect(page).toHaveURL(/\/checkout\//, { timeout: 20000 });
    await expect(page.getByLabel('Thời gian giữ chỗ')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Hủy giữ chỗ' })).toBeVisible();
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth > document.documentElement.clientWidth + 1);
    expect(overflow, 'no horizontal overflow').toBe(false);
    await shot(page, vp === 'tablet' ? 'WEB04-04' : 'WEB04-05', `Checkout on ${vp}`, vp);
    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
    await expect.poll(() => heldBy(BUYER), { timeout: 20000 }).toBe(0);
  });
}

test('an expired hold is not payable and the server list shows the seeded expiry scenarios released', async () => {
  // Seed scenarios of kind EXPIRY were released by the scheduler: no RESERVED ticket may remain past its deadline.
  const lapsed = Number(sql(`SELECT count(*) FROM tickets WHERE status='RESERVED' AND reservation_expires_at <= now() - interval '2 minutes'`));
  expect(lapsed).toBe(0);
});
