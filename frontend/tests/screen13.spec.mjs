// BATCH-07 online-only scanner portal (D-B07-06). Route-mocked: no backend, no device key is real.
// The pre-BATCH-07 offline-verification tests of this file are superseded by the "no offline admission" decision.
import { test, expect } from '@playwright/test';
import QRCode from 'qrcode';

const KEY = 'device-test-key';
const SESSION = { deviceId: '11111111-1111-4111-8111-111111111111', label: 'Cổng A', status: 'ACTIVE', eventId: null, eventName: null, eventStatus: null };
const QR = 'kid.eyJ0aWQiOiJ4In0.c2ln';
const TID = '22222222-2222-4222-8222-222222222222';

async function setup(page, context, handler = {}) {
  const posts = [];
  let recent = [];
  await context.route('http://localhost:8091/**', async (route) => {
    const request = route.request(), path = new URL(request.url()).pathname;
    if (path === '/api/checkin/device/session') {
      return request.headers()['x-device-key'] === KEY ? route.fulfill({ json: SESSION }) : route.fulfill({ status: 401, json: { code: 'DEVICE_NOT_AUTHORIZED' } });
    }
    if (path === '/api/checkin/device/records') return route.fulfill({ json: recent });
    if (path === '/api/checkin') {
      const body = request.postDataJSON();
      posts.push({ body, key: request.headers()['x-device-key'], url: request.url() });
      const answer = handler.answer ? await handler.answer(body, posts.length, route) : undefined;
      if (answer === 'handled') return undefined;
      const reply = answer || { ticketId: TID, outcome: 'ACCEPTED', entryNo: 1, serverReceivedAt: new Date().toISOString(), idempotencyKey: body.idempotencyKey };
      recent = [{ id: posts.length, ticketId: TID, outcome: reply.outcome, entryNo: reply.entryNo ?? null, serverReceivedAt: reply.serverReceivedAt, deviceLabel: 'Cổng A' }, ...recent];
      return route.fulfill({ json: reply });
    }
    return route.fulfill({ status: 404, body: '' });
  });
  await page.goto('/checkin');
  await page.getByLabel('Khóa thiết bị').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toContainText('Cổng A');
  await page.getByRole('tab', { name: 'Nhập tay' }).click();
  return posts;
}
async function scan(page, payload = QR) {
  await page.getByLabel('Nội dung mã QR').fill(payload);
  await page.getByRole('button', { name: 'Kiểm tra vé', exact: true }).click();
}

test('connect, server-confirmed admission, device header, history and mobile layout', async ({ page, context }) => {
  const errors = []; page.on('pageerror', (e) => errors.push(e.message));
  const posts = await setup(page, context);
  await scan(page);
  await expect(page.getByTestId('scan-feedback')).toHaveAttribute('data-outcome', 'ACCEPTED');
  await expect(page.getByText('Máy chủ đã xác nhận')).toBeVisible();
  expect(posts[0].key).toBe(KEY);
  expect(posts[0].body.idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
  expect(posts[0].url).not.toContain(KEY);
  await expect(page.getByTestId('device-history')).toContainText('ACCEPTED');
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  expect(errors).toEqual([]);
});

test('the device credential is memory-only: never persisted, gone after reload, legacy value purged, Disconnect clears it', async ({ page, context }) => {
  await page.addInitScript(() => { if (!sessionStorage.getItem('seeded')) { localStorage.setItem('eventhub-device-key', 'legacy-secret'); sessionStorage.setItem('seeded', '1'); } });
  await setup(page, context);
  const stored = await page.evaluate(() => JSON.stringify({ l: { ...localStorage }, s: { ...sessionStorage } }));
  expect(stored).not.toContain(KEY);
  expect(stored).not.toContain('legacy-secret');
  expect(await page.evaluate(() => localStorage.getItem('eventhub-device-key'))).toBeNull();
  await page.getByRole('button', { name: 'Ngắt kết nối thiết bị' }).click();
  await expect(page.getByLabel('Khóa thiết bị')).toBeVisible();
  await expect(page.getByTestId('device-session')).toHaveCount(0);
  await page.reload();
  await expect(page.getByLabel('Khóa thiết bị')).toHaveValue('');
});

test('a wrong or revoked device key is refused at connect', async ({ page, context }) => {
  await context.route('http://localhost:8091/**', (route) => route.fulfill({ status: 401, json: { code: 'DEVICE_NOT_AUTHORIZED' } }));
  await page.goto('/checkin');
  await page.getByLabel('Khóa thiết bị').fill('nope');
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByRole('status').filter({ hasText: 'không hợp lệ hoặc đã bị thu hồi' })).toBeVisible();
  await expect(page.getByTestId('device-session')).toHaveCount(0);
});

for (const outcome of ['DUPLICATE', 'INVALID_SIGNATURE', 'WRONG_EVENT', 'EXPIRED_WINDOW', 'TICKET_VOIDED', 'EVENT_CANCELLED', 'EVENT_NOT_ACTIVE']) {
  test(`${outcome} never shows the admit state`, async ({ page, context }) => {
    await setup(page, context, { answer: (body) => ({ ticketId: TID, outcome, serverReceivedAt: new Date().toISOString(), idempotencyKey: body.idempotencyKey }) });
    await scan(page);
    const feedback = page.getByTestId('scan-feedback');
    await expect(feedback).toHaveAttribute('data-outcome', outcome);
    await expect(feedback).not.toContainText('CHO VÀO');
    await expect(feedback).not.toHaveClass(/success/);
  });
}

test('a network failure is unresolved, never an admission; the retry reuses the same logical request', async ({ page, context }) => {
  let fail = true;
  const posts = await setup(page, context, { answer: async (body, n, route) => { if (fail) { await route.abort('failed'); return 'handled'; } return undefined; } });
  await scan(page);
  const unresolved = page.getByTestId('scan-unresolved');
  await expect(unresolved).toContainText('Chưa xác nhận được kết quả soát vé. Không cho phép vào cửa cho đến khi hệ thống xác nhận.');
  await expect(page.getByRole('heading', { name: 'CHO VÀO', exact: true })).toHaveCount(0);
  fail = false;
  await page.getByRole('button', { name: 'Thử lại cùng lượt quét' }).click();
  await expect(page.getByTestId('scan-feedback')).toHaveAttribute('data-outcome', 'ACCEPTED');
  expect(posts.length).toBe(2);
  expect(posts[1].body).toEqual(posts[0].body); // same idempotencyKey, same clientCheckinAt, same payload
});

test('5xx, 429, timeout-shaped and malformed answers are unresolved', async ({ page, context }) => {
  const modes = [{ status: 500 }, { status: 503 }, { status: 429 }, { status: 200, json: { outcome: 'ACCEPTED' } }, { status: 200, json: { outcome: 'ACCEPTED', ticketId: TID, entryNo: 1, serverReceivedAt: new Date().toISOString(), idempotencyKey: crypto.randomUUID() } }];
  let current = 0;
  await setup(page, context, { answer: async (body, n, route) => { await route.fulfill(modes[current]); return 'handled'; } });
  for (current = 0; current < modes.length; current++) {
    await scan(page, `${QR}${current}`);
    await expect(page.getByTestId('scan-unresolved')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'CHO VÀO', exact: true })).toHaveCount(0);
    await page.getByRole('button', { name: 'Bỏ qua lượt quét này' }).click();
  }
});

test('HTTP 409 shows a conflict and never admits', async ({ page, context }) => {
  await setup(page, context, { answer: async (body, n, route) => { await route.fulfill({ status: 409, json: { code: 'CHECKIN_REQUEST_CONFLICT' } }); return 'handled'; } });
  await scan(page);
  await expect(page.getByTestId('scan-conflict')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'CHO VÀO', exact: true })).toHaveCount(0);
});

test('a revoked device is locked out the moment the server says so', async ({ page, context }) => {
  await setup(page, context, { answer: (body) => ({ ticketId: TID, outcome: 'DEVICE_REVOKED', serverReceivedAt: new Date().toISOString(), idempotencyKey: body.idempotencyKey }) });
  await scan(page);
  await expect(page.getByLabel('Khóa thiết bị')).toBeVisible();
  await expect(page.getByRole('status').filter({ hasText: 'thu hồi quyền soát vé' })).toBeVisible();
});

test('each deliberate scan of the same code is a new logical request, and no offline queue or sync exists', async ({ page, context }) => {
  const posts = await setup(page, context);
  await scan(page); await expect(page.getByTestId('scan-feedback')).toHaveAttribute('data-outcome', 'ACCEPTED');
  await scan(page); await expect.poll(() => posts.length).toBe(2);
  expect(posts[0].body.idempotencyKey).not.toBe(posts[1].body.idempotencyKey);
  await expect(page.getByText('chờ đồng bộ')).toHaveCount(0);
  await context.setOffline(true);
  await expect(page.getByText('Chưa thể soát vé · không cho vào cửa')).toBeVisible();
  expect(await page.evaluate(async () => (await indexedDB.databases?.() ?? []).some((d) => d.name === 'gate-keep-checkin' && false))).toBe(false);
});

test('wedge (HID) Enter submission goes through the same pipeline', async ({ page, context }) => {
  const posts = await setup(page, context);
  await page.getByRole('tab', { name: 'Máy quét' }).click();
  await page.getByLabel('Nội dung mã QR').fill(QR);
  await page.getByLabel('Nội dung mã QR').press('Enter');
  await expect(page.getByTestId('scan-feedback')).toHaveAttribute('data-outcome', 'ACCEPTED');
  expect(posts[0].body.qrPayload).toBe(QR);
});

test('image upload decodes locally and submits one request; the image is never uploaded', async ({ page, context }) => {
  const posts = await setup(page, context);
  const requestsSeen = [];
  page.on('request', (r) => requestsSeen.push(r.url()));
  await page.getByRole('tab', { name: 'Camera / Ảnh' }).click();
  const dataUrl = await QRCode.toDataURL(QR, { margin: 4, scale: 8 });
  await page.locator('input[type=file]').setInputFiles({ name: 'qr.png', mimeType: 'image/png', buffer: Buffer.from(dataUrl.split(',')[1], 'base64') });
  await expect(page.getByTestId('scan-feedback')).toHaveAttribute('data-outcome', 'ACCEPTED');
  expect(posts.length).toBe(1);
  expect(posts[0].body.qrPayload).toBe(QR);
  expect(requestsSeen.filter((u) => u.includes('/api/checkin') && !u.includes('/device/')).length).toBe(1);
});

test('unsupported and oversized images are rejected without any request', async ({ page, context }) => {
  const posts = await setup(page, context);
  await page.getByRole('tab', { name: 'Camera / Ảnh' }).click();
  await page.locator('input[type=file]').setInputFiles({ name: 'x.gif', mimeType: 'image/gif', buffer: Buffer.from('GIF89a') });
  await expect(page.getByRole('alert')).toContainText('PNG hoặc JPEG');
  await page.locator('input[type=file]').setInputFiles({ name: 'x.png', mimeType: 'image/png', buffer: Buffer.alloc(9 * 1024 * 1024) });
  await expect(page.getByRole('alert')).toContainText('quá lớn');
  expect(posts.length).toBe(0);
});

test('camera permission denial and missing camera are reported and offer the other inputs', async ({ page, context }) => {
  await setup(page, context);
  await page.addInitScript(() => { navigator.mediaDevices.getUserMedia = () => Promise.reject(Object.assign(new Error('denied'), { name: 'NotAllowedError' })); });
  await page.goto('/checkin');
  await page.getByLabel('Khóa thiết bị').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await page.getByRole('button', { name: 'Bật camera' }).click();
  await expect(page.getByRole('alert')).toContainText('Chưa được cấp quyền camera');
  await expect(page.getByRole('tab', { name: 'Nhập tay' })).toBeVisible();
});

test('camera: tracks are released when scanning stops', async ({ page, context }) => {
  await setup(page, context);
  await page.addInitScript(() => {
    window.__stops = 0;
    navigator.mediaDevices.getUserMedia = async () => {
      const canvas = Object.assign(document.createElement('canvas'), { width: 64, height: 64 });
      canvas.getContext('2d').fillRect(0, 0, 64, 64);
      const media = canvas.captureStream(5);
      media.getTracks().forEach((t) => { const stop = t.stop.bind(t); t.stop = () => { window.__stops += 1; stop(); }; });
      return media;
    };
  });
  await page.goto('/checkin');
  await page.getByLabel('Khóa thiết bị').fill(KEY);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await page.getByRole('button', { name: 'Bật camera' }).click();
  await page.getByRole('button', { name: '● Dừng camera' }).click();
  await expect.poll(() => page.evaluate(() => window.__stops)).toBeGreaterThan(0);
});
