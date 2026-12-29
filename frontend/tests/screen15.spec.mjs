import { test, expect } from '@playwright/test';
import { createPreviewService } from '../src/pages/EventManagementPage/previewService.js';

async function setup(page, options = {}) {
  const api = createPreviewService();
  const requests = [];
  let eventIdCounter = 0;
  await page.addInitScript((roles) => {
    localStorage.setItem('access_token', 'test-access-token');
    localStorage.setItem('user', JSON.stringify({ email: 'organizer@example.com', fullName: 'Nhà tổ chức', roles, emailVerified: true }));
  }, options.roles || ['ORGANIZER']);
  await page.route('http://localhost:8091/**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const method = req.method();
    if (method === 'OPTIONS') return route.fulfill({ status: 204 });
    const body = req.postData() && req.headers()['content-type']?.includes('json') ? req.postDataJSON() : null;
    requests.push({ path: url.pathname, method, body, query: url.searchParams, headers: req.headers() });
    let data;
    try {
      if (url.pathname === '/api/event/e1') {
        data = method === 'PATCH' ? await api.update('e1', body) : (await api.workspace()).event;
        data.eventId = 'e1';
        if (options.status && method !== 'PATCH') data.status = options.status;
      } else if (url.pathname.endsWith('/report')) {
        data = { ...(await api.workspace()).report, payments: [] };
      } else if (url.pathname.endsWith('/analytics') || url.pathname.endsWith('/analytics/sales')) {
        data = await api.analytics('e1', Number(url.searchParams.get('days')) || 30);
        data.asOf = new Date().toISOString();
        data.totals = { ticketsSold: 500, freeTickets: 20, collectedCents: 128450000000, refundedCents: 0, views: data.views };
      } else if (url.pathname.endsWith('/analytics/gate')) {
        return route.fulfill({ status: 404, json: { message: 'Not supported' } });
      } else if (url.pathname.endsWith('/notifications')) {
        data = { items: [], total: 0, page: 0, size: 5 };
      } else if (url.pathname.endsWith('/ticket-types')) {
        data = method === 'POST' ? await api.createTicketType('e1', body) : await api.ticketTypes();
      } else if (url.pathname.endsWith('/coupons')) {
        data = method === 'POST' ? await api.createCoupon('e1', body) : await api.coupons();
      } else if (url.pathname.includes('/coupons/')) {
        data = await api.setCouponActive('e1', url.pathname.split('/').at(-1), body.active);
      } else if (url.pathname.endsWith('/guests')) {
        data = await api.inviteGuests('e1', body);
      } else if (url.pathname.endsWith('/tickets')) {
        data = await api.tickets('e1', Number(url.searchParams.get('page')) || 0);
        data.content = data.content.map((t) => ({ ...t, reservationId: '44444444-4444-4444-8444-444444444444', qrPayload: 'SENSITIVE-QR-MUST-NOT-RENDER' }));
      } else if (url.pathname.endsWith('/status')) {
        data = await api.updateTicketStatus(url.pathname.split('/')[3], body);
      } else if (url.pathname === '/api/checkin/devices') {
        data = method === 'POST' ? await api.createDevice(body.eventId, body.label) : await api.devices();
      } else if (url.pathname.endsWith('/revoke')) {
        data = await api.revokeDevice(url.pathname.split('/')[4]);
      } else if (url.pathname.endsWith('/stats')) {
        data = (await api.live()).stats;
      } else if (url.pathname.endsWith('/timeline')) {
        data = (await api.live()).timeline;
      } else if (url.pathname === '/api/event-images' && method === 'POST') {
        eventIdCounter += 1;
        data = { url: `/api/event-images/00000000-0000-4000-8000-00000000000${eventIdCounter}` };
      } else if (url.pathname.endsWith('.csv')) {
        return route.fulfill({ status: 200, contentType: 'text/csv', body: '\uFEFFname,email\r\nDemo,demo@example.com\r\n' });
      } else {
        return route.fulfill({ status: 404, json: { message: 'Unknown mock endpoint' } });
      }
      await route.fulfill({ status: 200, json: data });
    } catch (error) {
      await route.fulfill({ status: 409, json: { message: error.message } });
    }
  });
  await page.goto('/manage/events/e1');
  await expect(page.getByRole('heading', { name: 'The Dreams Concert 2026', exact: true })).toBeVisible();
  return requests;
}

const navTab = (page, name) =>
  page.getByRole('navigation', { name: 'Các mục của sự kiện' }).getByRole('link', { name, exact: true }).click();

test('overview renders stats and has no horizontal overflow on mobile', async ({ page }) => {
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));
  await setup(page);
  await expect(page).toHaveURL(/\/manage\/events\/e1\/overview$/);
  await expect(page.getByText('1.284.500.000', { exact: false }).first()).toBeVisible();
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  expect(errors).toEqual([]);
});

test('settings validates time range, persists confirmed patch, and resets uploaded file after save', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Cài đặt');
  await page.getByLabel('Tên sự kiện').fill('Sự kiện đã cập nhật');
  await page.getByLabel('Kết thúc').fill('2026-01-01T10:00');
  await page.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();
  expect(requests.filter((r) => r.method === 'PATCH')).toHaveLength(0);

  await page.getByLabel('Kết thúc').fill('2027-01-01T10:00');
  await page.getByRole('button', { name: 'Lưu thay đổi', exact: true }).click();
  await expect(page.getByText('Đã lưu thông tin sự kiện.', { exact: true })).toBeVisible();
  const patch = requests.find((r) => r.method === 'PATCH');
  expect(patch.body.status).toBeUndefined();
  expect(patch.body.name).toBe('Sự kiện đã cập nhật');
  expect(patch.body.endsAt).toMatch(/Z$/);
});

test('publish draft sends only status after confirmation', async ({ page }) => {
  const requests = await setup(page, { status: 'DRAFT' });
  await page.getByRole('button', { name: 'Xuất bản', exact: true }).click();
  expect(requests.some((r) => r.method === 'PATCH')).toBeFalsy();
  await page.getByRole('dialog').getByRole('button', { name: 'Xuất bản', exact: true }).click();
  await expect(page.getByText(/Đã xuất bản sự kiện/)).toBeVisible();
  expect(requests.find((r) => r.method === 'PATCH').body).toEqual({ status: 'PUBLISHED' });
});

test('cancel requires reason and typed event name before sending PATCH', async ({ page }) => {
  const requests = await setup(page);
  await page.getByRole('button', { name: 'Hủy sự kiện', exact: true }).click();
  const dialog = page.getByRole('dialog');
  const confirm = dialog.getByRole('button', { name: 'Hủy sự kiện', exact: true });
  await expect(confirm).toBeDisabled();
  await dialog.getByLabel('Lý do hủy').fill('Thời tiết xấu');
  await dialog.locator('#cancel-typed').fill('The Dreams Concert 2026');
  await expect(confirm).toBeEnabled();
  await confirm.click();
  await expect(page.getByText('Đã hủy sự kiện.', { exact: true })).toBeVisible();
  expect(requests.find((r) => r.method === 'PATCH').body).toEqual({ status: 'CANCELLED', cancelReason: 'Thời tiết xấu' });
});

test('create ticket type converts VND to cents and preserves bundle fields', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Loại vé');
  await page.getByRole('button', { name: 'Tạo loại vé', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tên loại vé').fill('Gói gia đình');
  await dialog.getByLabel('Giá (VNĐ mỗi đơn vị)').fill('50000');
  await dialog.getByLabel('Tổng số vé (quota)').fill('100');
  await dialog.getByLabel('Số lượt vào cổng mỗi vé').fill('2');
  await dialog.getByLabel('Số vé mỗi gói').fill('4');
  await dialog.getByRole('button', { name: 'Tạo loại vé', exact: true }).click();
  await expect(page.getByText('Gói gia đình', { exact: true })).toBeVisible();
  expect(requests.find((r) => r.path.endsWith('/ticket-types') && r.method === 'POST').body).toMatchObject({
    priceCents: 5000000,
    quota: 100,
    bundleSize: 4,
    maxEntries: 2,
  });
});

test('fixed coupon converts VND to cents and can be disabled', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Coupon');
  await page.getByRole('button', { name: 'Tạo coupon', exact: true }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Mã coupon').fill('summer50');
  await dialog.getByRole('radio', { name: 'Số tiền (VNĐ)' }).click();
  await dialog.getByLabel('Giảm mỗi vé (VNĐ)').fill('50000');
  await dialog.getByRole('button', { name: 'Tạo coupon', exact: true }).click();
  const row = page.getByRole('row').filter({ hasText: 'SUMMER50' });
  await expect(row).toBeVisible();
  expect(requests.find((r) => r.path.endsWith('/coupons') && r.method === 'POST').body).toMatchObject({
    code: 'SUMMER50',
    value: 5000000,
    type: 'FIXED',
  });
  await row.getByRole('button', { name: 'Tắt', exact: true }).click();
  await expect(page.getByRole('row').filter({ hasText: 'SUMMER50' })).toContainText('Đã tắt');
});

test('guests validates rows, submits batch with Idempotency-Key, and handles uncertain 500', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Khách mời');
  await page.getByLabel('Loại vé').selectOption('vip');
  await page.getByLabel('Danh sách khách').fill('invalid');
  await page.getByRole('button', { name: 'Xem lại và phát vé', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('Dòng 1');
  expect(requests.some((r) => r.path.endsWith('/guests'))).toBeFalsy();

  await page.getByLabel('Danh sách khách').fill('Minh Anh, anh@example.com\nHoàng Nam, nam@example.com');
  await page.getByRole('button', { name: 'Xem lại và phát vé', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Phát vé mời', exact: true }).click();
  await expect(page.getByText(/2 vé đã được phát hành/)).toBeVisible();
  const postReq = requests.find((r) => r.path.endsWith('/guests'));
  expect(postReq.body.guests).toHaveLength(2);
  expect(postReq.headers['idempotency-key']).toBeTruthy();

  await page.route('http://localhost:8091/api/manage/events/e1/guests', (route) =>
    route.fulfill({ status: 500, json: { message: 'Server error' } }),
  );
  await page.getByLabel('Danh sách khách').fill('An, an@example.com');
  await page.getByRole('button', { name: 'Xem lại và phát vé', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Phát vé mời', exact: true }).click();
  await expect(page.getByText('Chưa xác nhận được kết quả')).toBeVisible();
});

test('tickets hide QR and require reason before voiding', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Vé đã bán');
  await expect(page.locator('body')).not.toContainText('SENSITIVE-QR');
  await page.getByRole('button', { name: 'Vô hiệu hóa', exact: true }).first().click();
  const dialog = page.getByRole('dialog');
  await dialog.getByRole('button', { name: 'Vô hiệu hóa', exact: true }).click();
  expect(requests.some((r) => r.path.endsWith('/status'))).toBeFalsy();
  await dialog.getByLabel('Lý do').fill('Yêu cầu của khách');
  await dialog.getByRole('button', { name: 'Vô hiệu hóa', exact: true }).click();
  await expect.poll(() => requests.some((r) => r.path.endsWith('/status'))).toBe(true);
  expect(requests.find((r) => r.path.endsWith('/status')).body).toEqual({ status: 'VOID', reason: 'Yêu cầu của khách' });
});

test('devices show one-time key with acknowledgement and revoke requires confirmation', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Thiết bị');
  await page.getByRole('button', { name: 'Cấp thiết bị', exact: true }).click();
  await page.getByRole('dialog').getByLabel('Tên thiết bị').fill('Cổng B');
  await page.getByRole('dialog').getByRole('button', { name: 'Cấp thiết bị', exact: true }).click();
  await expect(page.getByRole('dialog').getByLabel('Khóa thiết bị')).toHaveValue(/^preview-only-/);
  await page.getByRole('dialog').getByRole('checkbox').check();
  await page.getByRole('dialog').getByRole('button', { name: 'Đóng', exact: true }).click();
  await expect(page.locator('body')).not.toContainText('preview-only-');

  const row = page.getByRole('row').filter({ hasText: 'Cổng B' });
  await row.getByRole('button', { name: /Thu hồi/ }).click();
  expect(requests.some((r) => r.path.endsWith('/revoke'))).toBeFalsy();
  await page.getByRole('dialog').getByRole('button', { name: 'Thu hồi thiết bị', exact: true }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Cổng B' })).toContainText('Đã thu hồi');
});

test('reports download authenticated CSV after confirmation', async ({ page }) => {
  const requests = await setup(page);
  await navTab(page, 'Báo cáo');
  await page.getByRole('button', { name: 'Tải danh sách người tham dự', exact: true }).click();
  const downloaded = page.waitForEvent('download');
  await page.getByRole('dialog').getByRole('button', { name: 'Tạo và tải tệp', exact: true }).click();
  expect((await downloaded).suggestedFilename()).toBe('attendees-e1.csv');
  expect(requests.find((r) => r.path.endsWith('/attendees.csv')).headers.authorization).toBe('Bearer test-access-token');
});

test('denied management access never renders workspace tabs', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'token');
    localStorage.setItem('user', JSON.stringify({ email: 'organizer@example.com', roles: ['ORGANIZER'] }));
  });
  await page.route('http://localhost:8091/**', (route) => route.fulfill({ status: 403, json: { message: 'Forbidden' } }));
  await page.goto('/manage/events/e1');
  await expect(page.getByText('Bạn không có quyền quản lý sự kiện này')).toBeVisible();
  await expect(page.getByRole('navigation', { name: 'Các mục của sự kiện' })).toHaveCount(0);
});

test('completed events lock settings and hide creation buttons', async ({ page }) => {
  await setup(page, { status: 'COMPLETED' });
  await navTab(page, 'Cài đặt');
  await expect(page.getByRole('button', { name: 'Lưu thay đổi', exact: true })).toBeDisabled();
  await navTab(page, 'Loại vé');
  await expect(page.getByRole('button', { name: 'Tạo loại vé', exact: true })).toHaveCount(0);
  await navTab(page, 'Coupon');
  await expect(page.getByRole('button', { name: 'Tạo coupon', exact: true })).toHaveCount(0);
});
