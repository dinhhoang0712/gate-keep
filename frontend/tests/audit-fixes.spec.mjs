import { test, expect } from '@playwright/test';

const RESERVATION_ID = '55555555-5555-4555-8555-555555555555';
const EVENT_ID = '11111111-1111-4111-8111-111111111111';
const TICKET_ID = '33333333-3333-4333-8333-333333333333';

test('FE-C2: VNPay return with only vnp_TxnRef syncs payment and resolves reservation', async ({ page }) => {
  let syncCalls = 0;
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'buyer-token');
    localStorage.setItem('user', JSON.stringify({ id: 'u1', email: 'buyer@example.com', fullName: 'Buyer', roles: ['USER'], emailVerified: true }));
  });
  await page.route('http://localhost:8091/**', async (route) => {
    const req = route.request();
    const path = new URL(req.url()).pathname;
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204 });
    if (path === '/api/payment/vnpay/sync/EH-TXN-99' && req.method() === 'POST') {
      syncCalls += 1;
      return route.fulfill({
        json: {
          paymentRequestId: '66666666-6666-4666-8666-666666666666',
          reservationId: RESERVATION_ID,
          amountCents: 25000000,
          status: 'COMPLETED',
          statusDetail: 'PAID',
          provider: 'VNPAY',
          txnRef: 'EH-TXN-99',
          createdAt: '2026-12-18T00:00:00Z',
        },
      });
    }
    if (path === `/api/reservations/${RESERVATION_ID}`) {
      return route.fulfill({
        json: {
          reservationId: RESERVATION_ID,
          eventId: EVENT_ID,
          ticketTypeId: '22222222-2222-4222-8222-222222222222',
          status: 'FULFILLED',
          physicalTicketCount: 1,
          quantity: 1,
          totalCents: 25000000,
          expiresAt: '2099-12-20T12:00:00Z',
          serverTime: new Date().toISOString(),
          paymentStatus: 'COMPLETED',
          canCancel: false,
          canPay: false,
        },
      });
    }
    if (path === `/api/payment/requests/by-reservation/${RESERVATION_ID}`) {
      return route.fulfill({
        json: {
          paymentRequestId: '66666666-6666-4666-8666-666666666666',
          reservationId: RESERVATION_ID,
          amountCents: 25000000,
          status: 'COMPLETED',
          statusDetail: 'PAID',
          provider: 'VNPAY',
          txnRef: 'EH-TXN-99',
          createdAt: '2026-12-18T00:00:00Z',
        },
      });
    }
    if (path === `/api/event/${EVENT_ID}`) {
      return route.fulfill({
        json: { eventId: EVENT_ID, name: 'Concert VNPay', venue: 'Hà Nội', startsAt: '2099-12-20T12:00:00Z', endsAt: '2099-12-20T16:00:00Z', status: 'PUBLISHED' },
      });
    }
    return route.fulfill({ status: 404, json: {} });
  });

  await page.goto('/payment/result?vnp_TxnRef=EH-TXN-99&vnp_ResponseCode=00');
  await expect.poll(() => syncCalls).toBe(1);
  await expect(page.getByText('Thanh toán thành công, vé đã sẵn sàng')).toBeVisible();
  await expect(page.getByText(RESERVATION_ID)).toBeVisible();
});

test('FE-H3 & FE-M7: AccountOverview shows VerifyEmailGate on 403 and ticket cache is purged on 403', async ({ page }) => {
  let blockTickets = false;
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'buyer-token');
    localStorage.setItem('user', JSON.stringify({ id: 'u1', email: 'unverified@example.com', fullName: 'Unverified', roles: ['USER'], emailVerified: false }));
  });
  await page.route('http://localhost:8087/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/user/me') {
      return route.fulfill({ json: { id: 'u1', email: 'unverified@example.com', fullName: 'Unverified', roles: ['USER'], emailVerified: false, status: 'ACTIVE' } });
    }
    return route.fulfill({ status: 204 });
  });
  await page.route('http://localhost:8091/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/my/tickets') {
      if (blockTickets) return route.fulfill({ status: 403, json: { message: 'Email address must be verified' } });
      return route.fulfill({
        json: {
          content: [{ ticketId: TICKET_ID, eventId: EVENT_ID, status: 'ISSUED', canDisplayQr: true, qrPayload: 'SECRET-QR', maxEntries: 1, event: { name: 'Cached Concert', startsAt: '2099-12-20T12:00:00Z', endsAt: '2099-12-20T16:00:00Z', status: 'PUBLISHED' } }],
          totalPages: 1,
          totalElements: 1,
        },
      });
    }
    if (path === '/api/my/waitlist') return route.fulfill({ json: [] });
    return route.fulfill({ status: 404, json: {} });
  });

  // First load populates cache; then 403 must purge stale cache and display VerifyEmailGate
  await page.goto('/me/tickets');
  await expect(page.getByText('Cached Concert')).toBeVisible();
  blockTickets = true;
  await page.goto('/me');
  await expect(page.getByText('Cần xác minh email')).toBeVisible();
  await expect(page.getByText('Cached Concert')).toHaveCount(0);
});

test('FE-H4: AdminOfflineAuthority exposes public JWK alongside SHA-256 fingerprint', async ({ page }) => {
  const jwk = { kty: 'RSA', kid: 'offline-key-1', n: 'abc123', e: 'AQAB' };
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'admin-token');
    localStorage.setItem('user', JSON.stringify({ id: 'a1', email: 'admin@example.com', fullName: 'Admin', roles: ['ADMIN'], emailVerified: true }));
  });
  await page.route('http://localhost:8091/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/checkin/offline/designations/bundle-keys') {
      return route.fulfill({ json: [{ kid: 'offline-key-1', jwk, fingerprint: 'a'.repeat(64), current: true }] });
    }
    if (path === '/api/checkin/offline/designations') {
      return route.fulfill({ json: { items: [], total: 0, page: 0, size: 10 } });
    }
    if (path === '/api/manage/events') return route.fulfill({ json: [] });
    if (path === '/api/checkin/devices') return route.fulfill({ json: [] });
    return route.fulfill({ status: 200, json: [] });
  });

  await page.goto('/admin/offline-authority');
  await expect(page.getByLabel('Khóa công khai (JWK)')).toHaveValue(JSON.stringify(jwk));
  await expect(page.getByLabel('Vân tay SHA-256')).toHaveValue('a'.repeat(64));
});

test('FE-H5: ORGANIZER on /admin/devices gets Organizer sidebar and /manage home link', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'org-token');
    localStorage.setItem('user', JSON.stringify({ id: 'o1', email: 'org@example.com', fullName: 'Organizer', roles: ['ORGANIZER'], emailVerified: true }));
  });
  await page.route('http://localhost:8091/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/manage/events') return route.fulfill({ json: [{ eventId: EVENT_ID, name: 'Org Event', status: 'PUBLISHED' }] });
    if (path === '/api/checkin/devices') return route.fulfill({ json: [] });
    return route.fulfill({ status: 200, json: [] });
  });

  await page.goto('/admin/devices');
  await expect(page.locator('aside nav[aria-label="Điều hướng nhà tổ chức"] a[href="/manage"]')).toHaveCount(1);
  await expect(page.locator('aside nav[aria-label="Điều hướng nhà tổ chức"] a[href="/manage/events/new"]')).toHaveCount(1);
  await expect(page.locator('aside nav[aria-label="Điều hướng nhà tổ chức"] a[href="/admin/devices"]')).toHaveCount(1);
  await expect(page.locator('aside a[href="/admin/users"]')).toHaveCount(0);
});

test('FE-M12: CasesTab reset filter keeps tab=cases active', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('access_token', 'admin-token');
    localStorage.setItem('user', JSON.stringify({ id: 'a1', email: 'admin@example.com', fullName: 'Admin', roles: ['ADMIN'], emailVerified: true }));
  });
  await page.route('http://localhost:8091/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/admin/payments/financial-cases' || path === '/api/admin/payments') {
      return route.fulfill({ json: { items: [], total: 0, page: 0, size: 10 } });
    }
    return route.fulfill({ status: 200, json: [] });
  });

  await page.goto('/admin/payments?tab=cases&severity=HIGH');
  await expect(page.getByRole('button', { name: 'Xóa bộ lọc', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Xóa bộ lọc', exact: true }).click();
  await expect(page).toHaveURL(/tab=cases/);
  await expect(page).not.toHaveURL(/severity=HIGH/);
});
