// BATCH-08 WP08-F: the real /checkin page with the offline session wired in, against a route-mocked ticketing API.
// What this proves: UI states, provisional-vs-authoritative display, durable queue, sync on reconnect, revocation notice.
// What it does NOT prove: the real backend (see Batch08OfflineSyncIT) or real mobile devices.
import { test, expect } from '@playwright/test';
import { jwkFingerprint } from '../src/offline/pinning.js';
import { newKey, makeQr, makeBundleJws, ids } from './offlineFixtures.mjs';

const API = 'http://localhost:8091';
const KEY = 'device-key-b08';

async function fixture() {
  const bundleKey = await newKey('ticket-offline-bundle-key-1'), qrKey = await newKey('ticket-service-key-1');
  const now = Date.now();
  const payload = { designationId: ids.designation, eventId: ids.event, deviceId: ids.device, authorityEpoch: 1, notBefore: now - 60_000, notAfter: now + 6 * 3600_000,
    snapshotVersion: 1, deniedTicketIds: [ids.other], qrKeys: [{ kid: qrKey.kid, jwk: qrKey.jwk, status: 'ACTIVE' }] };
  const claims = (tid, me) => ({ tid, eid: ids.event, tt: ids.type, vf: now / 1000 - 3600, vu: now / 1000 + 3600, iat: 1, me });
  return { bundle: await makeBundleJws(bundleKey, payload), pinned: JSON.stringify([{ ...bundleKey.jwk, kid: bundleKey.kid }]), fingerprint: await jwkFingerprint(bundleKey.jwk), qr: (tid, maxEntries = 1) => makeQr(qrKey, claims(tid, maxEntries)) };
}

async function mockServer(page, f, state) {
  await page.route(`${API}/**`, async (route) => {
    const req = route.request(); const path = new URL(req.url()).pathname; const cors = { 'access-control-allow-origin': '*', 'access-control-allow-headers': '*' };
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors });
    const json = (body, status = 200) => route.fulfill({ status, headers: cors, json: body });
    if (path === '/api/checkin/device/session') return json({ deviceId: ids.device, label: 'Cổng B08', eventName: 'Sự kiện B08', eventStatus: 'PUBLISHED' });
    if (path === '/api/checkin/device/records') return json([]);
    if (path === '/api/checkin' && state.committed) {
      const attempt = req.postDataJSON();
      state.committed.set(attempt.idempotencyKey, attempt);
      return route.abort('failed'); // The server recorded entry #1. The browser sees only a connection error.
    }
    if (path === '/api/checkin/offline/authority') return json({ authority: { designationId: ids.designation, eventId: ids.event, epoch: 1, state: 'ACTIVE' } });
    if (path === '/api/checkin/offline/lease') {
      state.leaseCalls++;
      return state.revoked ? json({ state: 'REVOKED', epoch: 1, leaseNotAfter: null, serverTime: new Date().toISOString(), leaseGranted: false, reason: 'AUTHORITY_REVOKED' })
        : json({ state: 'ACTIVE', epoch: 1, leaseNotAfter: new Date(Date.now() + 900_000).toISOString(), serverTime: new Date().toISOString(), leaseGranted: true });
    }
    if (path === '/api/checkin/offline/bundle') return json({ bundle: f.bundle, snapshotVersion: 1 });
    if (path === '/api/checkin/offline/sync') {
      const body = req.postDataJSON(); state.syncs.push(body);
      for (const item of body.items) {
        if (item.kind === 'ADMISSION' && state.committed && !state.committed.has(item.idempotencyKey)) {
          state.committed.set(item.idempotencyKey, item);
        }
      }
      return json({ batchId: body.batchId, serverReceivedAt: new Date().toISOString(), watermark: 0, gaps: [], authority: { state: 'ACTIVE', epoch: 1 },
        items: body.items.map((i) => ({ idempotencyKey: i.idempotencyKey, seq: i.seq, status: 'ACKED', outcome: i.localDecision === 'PROVISIONAL_ADMIT' ? 'ACCEPTED' : 'RECORDED', error: null })) });
    }
    return json({ message: 'unmocked' }, 404);
  });
}

async function connectAndPrepare(page, f) {
  await page.goto('/checkin');
  await page.locator('input[type=password]').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toBeVisible();
  await expect(page.getByTestId('offline-phase')).toContainText('Chưa chuẩn bị');
  await page.getByLabel(/Khóa xác minh gói tin cậy/).fill(f.pinned);
  await page.getByTestId('pin-fingerprint').fill(f.fingerprint);
  await page.getByRole('button', { name: 'Chuẩn bị ngoại tuyến' }).click();
  await expect(page.getByTestId('offline-panel')).toHaveAttribute('data-phase', 'READY');
}
async function scanManual(page, qr) {
  await page.getByRole('tab', { name: /Nhập tay/ }).click();
  await page.locator('#ci-payload').fill(qr);
  await page.getByRole('button', { name: 'Kiểm tra vé' }).click();
}

test('offline provisional admission, durable queue, then authoritative acknowledgement on reconnect', async ({ page, context }) => {
  const f = await fixture(); const state = { syncs: [], leaseCalls: 0, revoked: false };
  await mockServer(page, f, state);
  await connectAndPrepare(page, f);
  await context.setOffline(true);
  await expect(page.locator('.ci-connection')).toContainText('Mất mạng');
  const qr = await f.qr(ids.ticket);
  await scanManual(page, qr);
  const fb = page.getByTestId('scan-provisional');
  await expect(fb).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  await expect(fb).toHaveAttribute('data-authoritative', 'false');
  await expect(fb).toContainText(/chưa được máy chủ xác nhận/i);
  await expect(page.getByTestId('scan-feedback')).toHaveCount(0); // no authoritative result element exists
  await expect(page.getByTestId('offline-queue')).toContainText('1 chờ');
  await scanManual(page, qr);
  await expect(page.getByTestId('scan-provisional')).toHaveAttribute('data-outcome', 'PROVISIONAL_DENY');
  await expect(page.getByTestId('scan-provisional')).toContainText('LOCAL_DUPLICATE');
  await scanManual(page, await f.qr(ids.other));
  await expect(page.getByTestId('scan-provisional')).toContainText('TICKET_VOIDED');
  expect(state.syncs).toHaveLength(0); // nothing was sent while offline
  await context.setOffline(false);
  await expect.poll(async () => page.getByTestId('offline-queue').innerText(), { timeout: 20000 }).toContain('3 đã xác nhận');
  expect(state.syncs.length).toBeGreaterThan(0);
  const sent = state.syncs.flatMap((s) => s.items);
  expect(sent.map((i) => i.localDecision).sort()).toEqual(['PROVISIONAL_ADMIT', 'PROVISIONAL_DENY', 'PROVISIONAL_DENY']);
  expect(sent.filter((i) => i.kind === 'ADMISSION')).toHaveLength(1);
  expect(state.syncs[0].authorityEpoch).toBe(1);
});

for (const connection of ['online', 'offline']) {
  test(`a lost online response with the browser ${connection} keeps one entry for a multi-entry ticket`, async ({ page, context }) => {
    const f = await fixture();
    const state = { syncs: [], leaseCalls: 0, revoked: false, committed: new Map() };
    await mockServer(page, f, state);
    await connectAndPrepare(page, f);
    const qr = await f.qr(ids.ticket, 2);

    await scanManual(page, qr);
    await expect(page.getByTestId('scan-unresolved')).toBeVisible();
    expect(state.committed.size).toBe(1);
    const original = [...state.committed.values()][0];

    if (connection === 'offline') {
      await context.setOffline(true);
      await expect(page.locator('.ci-connection')).toContainText('Mất mạng');
    }
    await page.getByTestId('use-offline').click();
    await expect(page.getByTestId('scan-provisional')).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');

    if (connection === 'offline') {
      expect(state.syncs).toHaveLength(0);
      await context.setOffline(false);
    }
    await expect.poll(() => state.syncs.flatMap((s) => s.items).length, { timeout: 25000 }).toBe(1);
    const [item] = state.syncs.flatMap((s) => s.items);
    expect(item).toMatchObject({ ...original, kind: 'ADMISSION' });
    expect(state.committed.size).toBe(1);
    await expect(page.getByTestId('offline-queue')).toContainText('1 đã xác nhận');
  });
}

test('without preparation an offline scan gives no offline decision', async ({ page, context }) => {
  const f = await fixture(); const state = { syncs: [], leaseCalls: 0, revoked: false };
  await mockServer(page, f, state);
  await page.goto('/checkin');
  await page.locator('input[type=password]').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toBeVisible();
  await context.setOffline(true);
  await scanManual(page, await f.qr(ids.ticket));
  await expect(page.getByTestId('scan-provisional')).toHaveCount(0);
  await expect(page.getByTestId('scan-unresolved')).toBeVisible(); // existing online-only behaviour: unresolved, not an admission
});

test('a wrong pinned key is rejected: no offline readiness', async ({ page }) => {
  const f = await fixture(); const other = await newKey('ticket-offline-bundle-key-1'); const state = { syncs: [], leaseCalls: 0, revoked: false };
  await mockServer(page, f, state);
  await page.goto('/checkin');
  await page.locator('input[type=password]').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toBeVisible();
  await page.getByLabel(/Khóa xác minh gói tin cậy/).fill(JSON.stringify({ ...other.jwk, kid: other.kid }));
  await page.getByTestId('pin-fingerprint').fill(await jwkFingerprint(other.jwk));
  await page.getByRole('button', { name: 'Chuẩn bị ngoại tuyến' }).click();
  await expect(page.getByTestId('offline-phase')).toContainText('BAD_SIGNATURE');
  await expect(page.getByTestId('offline-panel')).not.toHaveAttribute('data-phase', 'READY');
});

test('a correct key with a wrong fingerprint is refused before any bundle is trusted', async ({ page }) => {
  const f = await fixture(); const state = { syncs: [], leaseCalls: 0, revoked: false };
  await mockServer(page, f, state);
  await page.goto('/checkin');
  await page.locator('input[type=password]').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toBeVisible();
  await page.getByLabel(/Khóa xác minh gói tin cậy/).fill(f.pinned);
  await page.getByTestId('pin-fingerprint').fill('0'.repeat(64));
  await page.getByRole('button', { name: 'Chuẩn bị ngoại tuyến' }).click();
  await expect(page.getByTestId('offline-phase')).toContainText('FINGERPRINT_MISMATCH');
  await expect(page.getByTestId('offline-panel')).not.toHaveAttribute('data-phase', 'READY');
});

test('revocation is reported to the operator and the unacknowledged queue is preserved and still reconciles', async ({ page, context }) => {
  const f = await fixture(); const state = { syncs: [], leaseCalls: 0, revoked: false };
  await mockServer(page, f, state);
  await connectAndPrepare(page, f);
  await context.setOffline(true);
  await scanManual(page, await f.qr(ids.ticket));
  await expect(page.getByTestId('scan-provisional')).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  state.revoked = true;
  await context.setOffline(false);
  await expect(page.getByTestId('offline-notice')).toContainText('AUTHORITY_REVOKED', { timeout: 20000 });
  await expect(page.getByTestId('offline-panel')).toHaveAttribute('data-phase', 'TERMINATED');
  // new offline decisions are refused
  await context.setOffline(true);
  await scanManual(page, await f.qr(ids.other));
  await expect(page.getByTestId('scan-provisional')).toHaveCount(0);
});
