import { test, expect } from '@playwright/test';
import jsQR from 'jsqr';
import { formatCents } from '../src/utils/eventPresentation.js';

const eventId = '11111111-1111-4111-8111-111111111111';
const reservationId = '22222222-2222-4222-8222-222222222222';
const typeId = '33333333-3333-4333-8333-333333333333';
const user = { email: 'buyer@example.test', fullName: 'Buyer Example', roles: ['USER'], emailVerified: true };
const event = { eventId, name: 'Buyer Test Concert', status: 'PUBLISHED', venue: 'Test Venue', description: 'Buyer regression', startsAt: '2028-01-01T09:00:00Z', endsAt: '2028-01-01T18:00:00Z', category: 'MUSIC' };
const type = { ticketTypeId: typeId, eventId, name: 'Buyer Ticket', priceCents: 10000000, remaining: 50, quota: 50, issuedCount: 0, bundleSize: 1 };
const payload = n => `ticket-service-key-1.${Buffer.from(JSON.stringify({ tid: `44444444-4444-4444-8444-${String(n).padStart(12, '0')}`, eid: eventId, tt: typeId, vf: 1700000000, vu: 2000000000, me: 1 })).toString('base64url')}.${Buffer.from(Array.from({ length: 256 }, (_, i) => (n * 13 + i * 71) % 256)).toString('base64url')}`;
const makeTicket = (n, changes = {}) => ({ ticketId: `44444444-4444-4444-8444-${String(n).padStart(12, '0')}`, eventId, ticketTypeId: typeId, reservationId, holderName: `Holder ${n}`, holderEmail: user.email, ownerEmail: user.email, priceCents: 10000000, status: 'ISSUED', qrPayload: payload(n), validFrom: event.startsAt, validUntil: event.endsAt, ...changes });

async function setup(page, options = {}) {
  const calls = [], state = { tickets: options.tickets || [], payment: options.payment || null, waitlist: options.waitlist || [], readsAfterPayment: 0 };
  await page.addInitScript(({ user, navigationState }) => {
    localStorage.setItem('user', JSON.stringify(user)); localStorage.setItem('access_token', 'buyer-test-token');
    if (navigationState) history.replaceState({ usr: navigationState, key: 'buyer-test', idx: 0 }, '');
  }, { user, navigationState: options.navigationState });
  await page.route(/^https:\/\//, route => route.abort());
  page.on('dialog', dialog => dialog.accept());
  await page.route('http://localhost:8091/**', async route => {
    const req = route.request(), url = new URL(req.url()), path = url.pathname;
    if (req.method() === 'OPTIONS') return route.fulfill({ status: 204 });
    const body = req.postData() ? req.postDataJSON() : null;
    calls.push({ path, method: req.method(), params: url.searchParams, body });
    if (path === '/api/event') {
      // The catalog is paged and filtered by the server: honour category/q/page like the real endpoint.
      const all = [event, { ...event, eventId: 'sports', name: 'Sports Test', category: 'SPORTS' }];
      const category = url.searchParams.get('category'), q = (url.searchParams.get('q') || '').toLowerCase();
      const content = all.filter(e => (!category || e.category === category) && (!q || e.name.toLowerCase().includes(q)));
      if (!url.searchParams.has('page')) return route.fulfill({ json: content });
      return route.fulfill({ json: { content, page: 0, size: 12, totalElements: content.length, totalPages: content.length ? 1 : 0, first: true, last: true } });
    }
    if (path === `/api/event/${eventId}`) return route.fulfill({ json: event });
    if (path.endsWith('/ticket-types')) return route.fulfill({ json: [{ ...type, ...options.type }] });
    if (path.endsWith('/views')) return route.fulfill({ status: 204 });
    if (path.endsWith('/quote')) {
      if (options.quote) return options.quote(route);
      if (url.searchParams.get('coupon') === 'INVALID') return route.fulfill({ status: 400, json: { message: 'Mã giảm giá không hợp lệ' } });
      const gross = (options.type?.priceCents ?? type.priceCents) * Number(url.searchParams.get('quantity'));
      return route.fulfill({ json: { grossCents: gross, discountCents: 0, totalCents: gross, ticketCount: Number(url.searchParams.get('quantity')) * (options.type?.bundleSize || 1) } });
    }
    if (path.endsWith('/reservations')) {
      if (options.reserveError) return route.fulfill(options.reserveError);
      if (!body.holderName || !body.holderEmail) return route.fulfill({ status: 400, json: { message: 'Thiếu người nhận' } });
      const count = body.quantity * (options.type?.bundleSize || 1), totalCents = options.lockedTotal ?? (options.type?.priceCents ?? type.priceCents) * body.quantity;
      state.tickets = Array.from({ length: count }, (_, i) => makeTicket(i, { holderName: body.holderName, holderEmail: body.holderEmail, priceCents: Math.floor(totalCents / count) + (i < totalCents % count ? 1 : 0), status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + (options.serverSkewMs || 0) + (options.holdMs || 120000)).toISOString() }));
      return route.fulfill({ status: 201, json: { reservationId, totalCents, discountCents: 0, tickets: state.tickets } });
    }
    const maybeIssue = () => {
      if (state.payment?.status === 'COMPLETED' && ++state.readsAfterPayment >= (options.issueAfter || 1)) state.tickets = state.tickets.map((ticket, i) => ({ ...ticket, status: 'ISSUED', qrPayload: payload(i) }));
    };
    if (path.startsWith('/api/reservations/')) {
      const held = state.tickets.filter(t => t.status === 'RESERVED');
      if (path.endsWith('/cancel') && req.method() === 'POST') {
        if (options.cancelConflict) return route.fulfill({ status: 409, json: { message: 'Reservation cannot be cancelled: a payment is in progress' } });
        state.tickets = state.tickets.map(t => t.status === 'RESERVED' ? { ...t, status: 'CANCELLED' } : t);
        return route.fulfill({ status: 204 });
      }
      if (!state.tickets.length) return route.fulfill({ status: 404, json: {} });
      const expiresAt = state.tickets[0].reservationExpiresAt || null;
      return route.fulfill({ json: { reservationId, eventId, ticketTypeId: typeId, status: held.length ? (state.payment ? 'PAYMENT_PENDING' : 'HELD') : state.tickets.every(t => t.status === 'CANCELLED') ? 'CANCELLED' : 'FULFILLED', physicalTicketCount: state.tickets.length, quantity: null, totalCents: state.tickets.reduce((s, t) => s + t.priceCents, 0), expiresAt, serverTime: new Date(Date.now() + (options.serverSkewMs || 0)).toISOString(), paymentStatus: state.payment?.status || null, canCancel: held.length > 0 && !state.payment, canPay: held.length > 0 && !state.payment } });
    }
    if (path === '/api/my/tickets') {
      maybeIssue();
      const pageIndex = Number(url.searchParams.get('page') || 0), size = options.pageSize || Number(url.searchParams.get('size') || 20);
      return route.fulfill({ json: { content: state.tickets.slice(pageIndex * size, (pageIndex + 1) * size), totalPages: Math.ceil(state.tickets.length / size), totalElements: state.tickets.length } });
    }
    if (path.startsWith('/api/ticket/')) {
      maybeIssue();
      const ticket = state.tickets.find(ticket => ticket.ticketId === path.split('/')[3]);
      return route.fulfill({ status: ticket ? 200 : 404, json: ticket || {} });
    }
    if (path === '/api/my/waitlist') return route.fulfill({ json: state.waitlist });
    if (path.startsWith('/api/waitlist/')) {
      const entry = state.waitlist.find(entry => entry.entryId === path.split('/').at(-1));
      if (!entry) return route.fulfill({ status: 404, json: {} });
      entry.status = 'CANCELLED'; return route.fulfill({ json: entry });
    }
    if (path === '/api/payment/capabilities') return route.fulfill(options.capabilities ? { json: options.capabilities } : { status: 404, json: {} });
    if (path === '/api/payment/requests' && req.method() === 'POST') {
      if (options.payError) return route.fulfill(options.payError);
      state.payment ||= { paymentRequestId: '55555555-5555-4555-8555-555555555555', reservationId, status: 'COMPLETED', provider: state.tickets.reduce((sum, t) => sum + t.priceCents, 0) === 0 ? 'FREE' : 'MOCK', amountCents: state.tickets.reduce((sum, t) => sum + t.priceCents, 0) };
      return route.fulfill({ status: 201, json: state.payment });
    }
    if (path.includes('/api/payment/requests/by-reservation/')) {
      if (options.paymentLookup) return options.paymentLookup(route);
      return state.payment?.provider === 'VNPAY'
        ? route.fulfill({ json: state.payment }) : route.fulfill({ status: 404, json: { message: 'Online payments are not enabled' } });
    }
    if (path.includes('/api/payment/vnpay/sync/')) {
      if (options.sync) return options.sync(route);
      return route.fulfill({ json: state.payment });
    }
    return route.fulfill({ status: 404, json: {} });
  });
  return { calls, state };
}

async function reserve(page) {
  await page.goto(`/events/${eventId}`);
  const button = page.getByRole('button', { name: /Đặt vé.*(Thanh toán|miễn phí)/ });
  await expect(button).toBeEnabled(); await button.click();
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
}

async function decodeQr(locator) {
  await expect(locator).toHaveAttribute('src', /^data:image\/png/);
  const data = await locator.evaluate(async image => {
    await image.decode();
    const canvas = document.createElement('canvas'); canvas.width = Math.round(image.getBoundingClientRect().width); canvas.height = Math.round(image.getBoundingClientRect().height);
    const context = canvas.getContext('2d'); context.imageSmoothingEnabled = false; context.drawImage(image, 0, 0, canvas.width, canvas.height);
    return { data: Array.from(context.getImageData(0, 0, canvas.width, canvas.height).data), width: canvas.width, height: canvas.height };
  });
  return jsQR(new Uint8ClampedArray(data.data), data.width, data.height)?.data;
}

test('prefilled buyer can reserve, sees locked amount/expiry, pays and receives a decodable ticket QR', async ({ page }, testInfo) => {
  const { calls, state } = await setup(page, { lockedTotal: 8000000 });
  await reserve(page);
  expect(calls.find(call => call.path.endsWith('/reservations')).body).toMatchObject({ holderName: user.fullName, holderEmail: user.email });
  await expect(page.getByLabel('Thời gian giữ chỗ')).toHaveText(/0[12]:\d{2}/);
  const pay = page.getByRole('button', { name: /Thanh toán ngay/ });
  await expect(pay).toContainText('80.000');
  await page.screenshot({ path: testInfo.outputPath('checkout-desktop.png'), fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.screenshot({ path: testInfo.outputPath('checkout-mobile.png'), fullPage: true });
  await pay.click();
  await expect(page.getByRole('heading', { name: 'Vé đã được phát hành', exact: true })).toBeVisible();
  expect(calls.find(call => call.path === '/api/payment/requests' && call.method === 'POST').body).toEqual({ reservationId });
  expect(await decodeQr(page.getByRole('img', { name: `QR vé ${state.tickets[0].ticketId}` }))).toBe(state.tickets[0].qrPayload);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.screenshot({ path: testInfo.outputPath('result-mobile.png'), fullPage: true });
});

test('free bundle issues every ticket and renders a distinct real QR per ticket', async ({ page }) => {
  const { state } = await setup(page, { type: { priceCents: 0, bundleSize: 2 } });
  await reserve(page);
  await page.getByRole('button', { name: 'Xác nhận (miễn phí)', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Vé đã được phát hành', exact: true })).toBeVisible();
  const images = page.getByRole('img', { name: /^QR vé / }); await expect(images).toHaveCount(2);
  const decoded = await Promise.all([decodeQr(images.nth(0)), decodeQr(images.nth(1))]);
  expect(decoded).toEqual(state.tickets.map(ticket => ticket.qrPayload)); expect(decoded[0]).not.toBe(decoded[1]);
});

test('an email checkout loads an owned reservation beyond the first API page and survives reload', async ({ page }) => {
  const tickets = Array.from({ length: 25 }, (_, i) => makeTicket(i, { reservationId: i === 24 ? reservationId : 'another', status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + 120000).toISOString() }));
  const { calls } = await setup(page, { tickets, pageSize: 7 });
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByText('Holder 24', { exact: false })).toBeVisible();
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
  expect(calls.filter(call => call.path === '/api/my/tickets')).toHaveLength(4);
  await page.reload(); await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
});

for (const backendStatus of ['PENDING', 'FAILED', 'REFUND_REQUIRED', 'REFUNDED']) {
  test(`callback query cannot override backend ${backendStatus}`, async ({ page }) => {
    await setup(page, { payment: { paymentRequestId: 'payment', reservationId, provider: 'VNPAY', amountCents: 10000000, status: backendStatus, txnRef: 'buyer-txn' } });
    await page.goto('/payment/result?vnp_TxnRef=buyer-txn&vnp_ResponseCode=00');
    await expect(page.getByRole('heading', { name: /Giao dịch|Thanh toán không thành công|Đang chờ bạn thanh toán/ })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Thanh toán thành công!', exact: true })).toHaveCount(0);
    await expect(page.getByRole('img', { name: /^QR vé / })).toHaveCount(0);
  });
}

test('missing transaction and failed synchronization never claim success', async ({ page }) => {
  await setup(page, { sync: route => route.abort('failed') });
  await page.goto('/payment-result');
  await expect(page.getByRole('heading', { name: 'Chưa có giao dịch để tra cứu', exact: true })).toBeVisible();
  await page.goto('/payment-result?vnp_TxnRef=buyer-txn&vnp_ResponseCode=00');
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Thanh toán thành công!', exact: true })).toHaveCount(0);
});

test('completed payment waits for asynchronous ticket issuance before exposing QR', async ({ page }) => {
  const { state } = await setup(page, { issueAfter: 3 });
  await reserve(page); await page.getByRole('button', { name: /Thanh toán ngay/ }).click();
  await expect(page.getByRole('img', { name: /^QR vé / })).toHaveCount(0);
  await expect(page.getByRole('heading', { name: 'Vé đã được phát hành', exact: true })).toBeVisible({ timeout: 10000 });
  expect(await decodeQr(page.getByRole('img', { name: /^QR vé / }))).toBe(state.tickets[0].qrPayload);
});

test('invalid coupon shows the API error and blocks purchase instead of inventing a discount', async ({ page }) => {
  const { calls } = await setup(page); await page.goto(`/events/${eventId}`);
  await page.getByPlaceholder('MÃ GIẢM GIÁ').fill('INVALID'); await page.getByRole('button', { name: 'Áp dụng', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('Mã giảm giá không hợp lệ');
  await expect(page.getByRole('button', { name: /Đặt vé.*Thanh toán/ })).toBeDisabled();
  await expect(page.getByText('Giảm: -10.000đ', { exact: true })).toHaveCount(0);
  expect(calls.some(call => call.path.endsWith('/reservations'))).toBe(false);
});

test('gateway renders VNPay link without polling sync until user returns from VNPay', async ({ page }) => {
  const payment = { paymentRequestId: 'payment', reservationId, provider: 'VNPAY', status: 'PENDING', amountCents: 10000000, txnRef: 'buyer-txn', paymentUrl: 'https://sandbox.vnpayment.vn/synthetic-test' };
  const { calls } = await setup(page, { payment, navigationState: { ...payment, expiresAt: new Date(Date.now() + 120000).toISOString() } });
  await page.goto('/payment-gateway');
  await expect(page.getByRole('link', { name: 'Mở trang thanh toán VNPay', exact: true })).toHaveAttribute('href', payment.paymentUrl);
  await expect(page.getByRole('button', { name: 'Tôi đã thanh toán thành công', exact: true })).toHaveCount(0);
  await page.waitForTimeout(3500);
  expect(calls.filter(call => call.path.includes('/sync/'))).toHaveLength(0);
});

test('waitlist uses entryId, cancels one entry, and offered checkout uses reservationId', async ({ page }) => {
  const waitlist = [{ entryId: 'wait-1', ticketTypeId: typeId, quantity: 1, status: 'WAITING' }, { entryId: 'offer-1', ticketTypeId: typeId, quantity: 1, status: 'OFFERED', reservationId }];
  const { calls } = await setup(page, { waitlist, tickets: [makeTicket(0, { status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + 120000).toISOString() })] });
  await page.goto('/my-tickets'); await page.getByRole('button', { name: /danh sách chờ/i }).click();
  await page.getByRole('button', { name: 'Rời danh sách', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Rời danh sách', exact: true })).toHaveCount(0);
  expect(calls.find(call => call.method === 'DELETE').path).toBe('/api/waitlist/wait-1');
  await page.getByRole('button', { name: 'Thanh toán ngay', exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
});

test('personal tickets show later API pages and only ISSUED tickets expose decodable QR', async ({ page }, testInfo) => {
  const tickets = Array.from({ length: 25 }, (_, i) => makeTicket(i, i === 24 ? { status: 'REFUNDED', qrPayload: null } : {}));
  await setup(page, { tickets, pageSize: 7 }); await page.goto('/my-tickets');
  const firstQr = page.getByRole('img', { name: `QR vé ${tickets[0].ticketId}` });
  expect(await decodeQr(firstQr)).toBe(tickets[0].qrPayload);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await decodeQr(firstQr)).toBe(tickets[0].qrPayload);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.screenshot({ path: testInfo.outputPath('tickets-mobile.png'), fullPage: true });
  await page.getByRole('button', { name: '7', exact: true }).click();
  await expect(page.getByText('Holder 24', { exact: true })).toBeVisible();
  await expect(page.getByRole('img', { name: /^QR vé / })).toHaveCount(0);
  await page.setViewportSize({ width: 390, height: 844 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test('home categories filter real event categories', async ({ page }) => {
  await setup(page); await page.goto('/home'); await expect(page.getByText('Sports Test', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Âm nhạc', exact: true }).click();
  await expect(page.getByText(event.name, { exact: true })).toBeVisible();
  await expect(page.getByText('Sports Test', { exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Hội thảo', exact: true }).click();
  await expect(page.getByText('Không tìm thấy sự kiện nào phù hợp.', { exact: true })).toBeVisible();
});

test('my tickets groups RESERVED tickets by reservationId and keeps ISSUED tickets separate', async ({ page }) => {
  const tickets = [
    makeTicket(0, { status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + 120000).toISOString() }),
    makeTicket(1, { status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + 120000).toISOString() }),
    makeTicket(2, { reservationId: 'expired-res', status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() - 10000).toISOString() }),
    makeTicket(3, { reservationId: '', status: 'RESERVED', qrPayload: null }),
    makeTicket(4, { reservationId: 'issued-res-1', status: 'ISSUED' }),
    makeTicket(5, { reservationId: 'issued-res-2', status: 'ISSUED' }),
  ];
  await setup(page, { tickets });
  await page.goto('/my-tickets');
  await expect(page.getByRole('heading', { name: 'Danh sách vé (6 vé)', exact: true })).toBeVisible();
  await expect(page.getByText('2 vé đang giữ chỗ', { exact: true })).toHaveCount(1);
  await expect(page.getByText('1 vé đang giữ chỗ', { exact: true })).toHaveCount(1);
  await expect(page.getByText('Đang giữ chỗ.', { exact: true })).toHaveCount(1);
  await expect(page.getByRole('link', { name: 'Tiếp tục thanh toán', exact: true })).toHaveCount(1);
  await expect(page.getByRole('link', { name: 'Tiếp tục thanh toán', exact: true })).toHaveAttribute('href', `/checkout/${reservationId}`);
  await expect(page.getByRole('link', { name: 'Xem đơn đặt chỗ', exact: true })).toHaveAttribute('href', '/checkout/expired-res');
  await expect(page.getByRole('img', { name: /^QR vé / })).toHaveCount(1);
  await page.getByRole('button', { name: '2', exact: true }).click();
  await expect(page.getByRole('img', { name: /^QR vé / })).toHaveCount(1);
  await page.getByRole('button', { name: '1', exact: true }).click();
  await page.getByRole('link', { name: 'Tiếp tục thanh toán', exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
});

test('checkout refreshes once on countdown expiry and handles missing vs pending vs error payment lookup', async ({ page }) => {
  const expiringTicket = makeTicket(0, { status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() + 1800).toISOString() });
  const { calls } = await setup(page, { tickets: [expiringTicket] });
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByText('Đã hết thời gian giữ chỗ', { exact: true })).toBeVisible({ timeout: 8000 });
  await expect(page.getByRole('link', { name: 'Quay lại sự kiện để đặt vé', exact: true })).toHaveAttribute('href', `/events/${eventId}`);
  await expect(page.getByText('Đơn đã bị hủy', { exact: true })).toHaveCount(0);
  const lookupCalls = calls.filter(call => call.path.includes('/api/payment/requests/by-reservation/')).length;
  expect(lookupCalls).toBe(2);
  await page.waitForTimeout(2200);
  expect(calls.filter(call => call.path.includes('/api/payment/requests/by-reservation/'))).toHaveLength(2);

  const expiredTicket = makeTicket(0, { status: 'RESERVED', qrPayload: null, reservationExpiresAt: new Date(Date.now() - 5000).toISOString() });
  await setup(page, {
    tickets: [expiredTicket],
    payment: { paymentRequestId: 'payment', reservationId, provider: 'VNPAY', status: 'PENDING', amountCents: 10000000, txnRef: 'pending-txn' },
  });
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByRole('heading', { name: 'Đang chờ bạn thanh toán', exact: true })).toBeVisible();
  await expect(page.getByLabel('Thời gian giữ chỗ')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Tiếp tục giao dịch hiện tại', exact: true })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Kiểm tra trạng thái', exact: true })).toHaveAttribute('href', `/payment/result?vnp_TxnRef=pending-txn&reservationId=${reservationId}`);

  await setup(page, {
    tickets: [expiredTicket],
    paymentLookup: route => route.fulfill({ status: 500, json: { message: 'Lỗi máy chủ' } }),
  });
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByRole('heading', { name: 'Không kiểm tra được trạng thái giao dịch', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Thử lại', exact: true })).toBeVisible();
});

test('buyer cancels an unpaid hold from checkout; the released state comes from the server', async ({ page }) => {
  const { calls, state } = await setup(page, {});
  await reserve(page);
  await page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Đơn đã bị hủy', exact: true })).toBeVisible();
  expect(calls.filter(call => call.method === 'POST' && call.path === `/api/reservations/${reservationId}/cancel`)).toHaveLength(1);
  expect(state.tickets.every(ticket => ticket.status === 'CANCELLED')).toBe(true);
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true })).toHaveCount(0);
});

test('a conflicting cancel (payment in progress) shows the protection message and releases nothing client-side', async ({ page }) => {
  const { state } = await setup(page, { cancelConflict: true });
  await reserve(page);
  await page.getByRole('button', { name: 'Hủy giữ chỗ', exact: true }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'không thể hủy' })).toBeVisible();
  expect(state.tickets.every(ticket => ticket.status === 'RESERVED')).toBe(true);
  await expect(page.getByLabel('Thời gian giữ chỗ')).toBeVisible();
});

test('the hold countdown follows the server clock (serverTime), not the device clock', async ({ page }) => {
  await setup(page, { serverSkewMs: 100000 }); // the server is 100 s ahead of this device; its hold is 120 s from ITS clock, so ~2 min remain (a device-clock countdown would show ~20 s)
  await reserve(page);
  await expect(page.getByLabel('Thời gian giữ chỗ')).toHaveText(/^01:(5\d)$|^02:00$/);
});

test('TC-MON-06 (Web): two bundles of two show the PD-16 split [5001,5001,5000,5000] and a total that is its exact sum', async ({ page }) => {
  await setup(page, { type: { priceCents: 10001, bundleSize: 2 } });
  await page.goto(`/events/${eventId}`);
  await page.getByRole('button', { name: 'Tăng số lượng', exact: true }).click(); // quantity 2 = two bundles = four physical tickets
  const button = page.getByRole('button', { name: /Đặt vé.*(Thanh toán|miễn phí)/ });
  await expect(button).toBeEnabled(); await button.click();
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toContainText(formatCents(20002));
  const prices = await page.locator('main ul li p:nth-of-type(2)').allTextContents();
  expect(prices.map(text => text.split(' · ')[0])).toEqual([5001, 5001, 5000, 5000].map(formatCents));
});

// ------------------------------------------------------------------------------------------------ BATCH-04 QA matrix (Web, mocked API)
const reserveButton = page => page.getByRole('button', { name: /Đặt vé.*(Thanh toán|miễn phí)/ });
const gotoEvent = page => page.goto(`/events/${eventId}`);

test('W-01 the purchase button stays disabled while the quote is loading', async ({ page }) => {
  await setup(page, { quote: async route => { await new Promise(r => setTimeout(r, 1200)); return route.fulfill({ json: { grossCents: 10000000, discountCents: 0, totalCents: 10000000, ticketCount: 1 } }); } });
  await gotoEvent(page);
  await expect(page.getByRole('button', { name: /Đang tải báo giá|Đặt vé & Thanh toán/ })).toBeDisabled();
  await expect(reserveButton(page)).toBeEnabled({ timeout: 8000 });
});

test('W-02 a quote refusal (429 / 400) shows its reason and blocks the purchase', async ({ page }) => {
  await setup(page, { quote: route => route.fulfill({ status: 429, json: { message: 'Too many requests - please try again later' } }) });
  await gotoEvent(page);
  await expect(page.getByRole('alert').first()).toContainText('thao tác quá nhanh');
  await expect(page.getByRole('button', { name: /Đặt vé/ })).toBeDisabled();
});

test('W-03 checkout shows the server total even when it differs from the quote', async ({ page }) => {
  await setup(page, { lockedTotal: 12000000 });
  await reserve(page);
  await expect(page.getByText(formatCents(12000000), { exact: false }).first()).toBeVisible();
});

test('W-04 an unknown coupon blocks the purchase and invents no discount', async ({ page }) => {
  await setup(page); await gotoEvent(page);
  await page.getByPlaceholder('MÃ GIẢM GIÁ').fill('INVALID'); await page.getByRole('button', { name: 'Áp dụng', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('Mã giảm giá không hợp lệ');
  await expect(reserveButton(page)).toBeDisabled();
  await expect(page.getByText(/Giảm: -/)).toHaveCount(0);
});

test('W-05 a bundle shows its physical ticket count and more than 10 physical tickets is blocked with an explanation', async ({ page }) => {
  await setup(page, { type: { bundleSize: 4, remaining: 400, quota: 400 } });
  await gotoEvent(page);
  await expect(page.getByTestId('physical-count')).toContainText('1 gói × 4 = 4 vé');
  await page.getByRole('button', { name: 'Tăng số lượng', exact: true }).click(); await page.getByRole('button', { name: 'Tăng số lượng', exact: true }).click();
  await expect(page.getByTestId('physical-count')).toContainText('3 gói × 4 = 12 vé');
  await expect(page.getByRole('alert').filter({ hasText: 'vượt giới hạn 10 vé' })).toBeVisible();
  await expect(page.getByRole('button', { name: /Đặt vé/ })).toBeDisabled();
});

test('W-06 a sold-out quantity switches to the waitlist and a reserve conflict (409) is reported', async ({ page }) => {
  await setup(page, { type: { remaining: 0 } }); await gotoEvent(page);
  await expect(page.getByRole('button', { name: /danh sách chờ/i })).toBeVisible();
  await page.unroute('http://localhost:8091/**');
  await setup(page, { reserveError: { status: 409, json: { message: 'Ticket type is sold out' } } }); await gotoEvent(page);
  await reserveButton(page).click();
  await expect(page.getByRole('alert')).toContainText('sold out');
});

test('W-07 / W-23 the 10-ticket account cap is explained and is different from the rate-limit message', async ({ page }) => {
  const { calls } = await setup(page, { reserveError: { status: 429, json: { message: 'Too many unpaid reservations for this email (limit 10); pay for or wait out your existing reservations first' } } });
  await gotoEvent(page); await reserveButton(page).click();
  await expect(page.getByRole('alert')).toContainText('tối đa 10 vé');
  await expect(page.getByRole('alert')).not.toContainText('quá nhanh');
  expect(calls.filter(c => c.path.endsWith('/reservations')).length).toBe(1);
});

test('W-08 a 403 explains that email verification is needed and does not loop', async ({ page }) => {
  const { calls } = await setup(page, { reserveError: { status: 403, json: { message: 'Email must be verified' } } });
  await gotoEvent(page); await reserveButton(page).click();
  await expect(page.getByRole('alert')).toContainText('xác minh email');
  expect(calls.filter(c => c.path.endsWith('/reservations')).length).toBe(1);
});

test('W-09 a 401 sends the buyer to login', async ({ page }) => {
  await setup(page, { reserveError: { status: 401, json: { message: 'Unauthorized' } } });
  await gotoEvent(page); await reserveButton(page).click();
  await expect(page).toHaveURL(/\/login/);
});

test('W-10 a 503 asks to retry and never pretends success', async ({ page }) => {
  await setup(page, { reserveError: { status: 503, json: { message: 'busy' } } });
  await gotoEvent(page); await reserveButton(page).click();
  await expect(page.getByRole('alert')).toContainText('chưa được tạo');
  await expect(page).toHaveURL(/\/events\//);
});

test('W-11 a double click sends one reserve request', async ({ page }) => {
  const { calls } = await setup(page); await gotoEvent(page);
  await expect(reserveButton(page)).toBeEnabled(); await reserveButton(page).dblclick();
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
  expect(calls.filter(c => c.path.endsWith('/reservations') && c.method === 'POST').length).toBe(1);
});

test('W-12 checkout reads the single reservation endpoint and never scans my tickets for it', async ({ page }) => {
  const { calls } = await setup(page); await reserve(page);
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeVisible();
  expect(calls.some(c => c.path === `/api/reservations/${reservationId}` && c.method === 'GET')).toBe(true);
  expect(calls.some(c => c.path === '/api/my/tickets')).toBe(false);
});

test('W-13 reload and a direct URL both restore the same checkout', async ({ page }) => {
  await setup(page); await reserve(page); await page.reload();
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
  await page.goto(`/checkout/${reservationId}`);
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeEnabled();
});

for (const skew of [600000, -600000]) {
  test(`W-15 a device clock ${skew > 0 ? 'ahead' : 'behind'} by 10 minutes still shows the server countdown`, async ({ page }) => {
    await setup(page, { serverSkewMs: skew, holdMs: 600000 }); await reserve(page);
    await expect(page.getByLabel('Thời gian giữ chỗ')).toHaveText(/^(0[89]|10):\d\d$/);
  });
}

test('W-18 the cancel button follows canCancel and asks for confirmation', async ({ page }) => {
  await setup(page);
  let message = ''; page.removeAllListeners('dialog'); page.on('dialog', d => { message = d.message(); d.dismiss(); });
  await reserve(page);
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
  expect(message).toContain('Hủy giữ chỗ này?');
  await expect(page.getByRole('button', { name: 'Hủy giữ chỗ' })).toBeVisible();   // dismissed: nothing cancelled
});

test('W-21 a double click on cancel sends one cancel request', async ({ page }) => {
  const { calls } = await setup(page); await reserve(page);
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).dblclick();
  await expect.poll(() => calls.filter(c => c.path.endsWith('/cancel')).length).toBeGreaterThanOrEqual(1);
  expect(calls.filter(c => c.path.endsWith('/cancel')).length).toBe(1);
});

test('W-22 when the hold is already being paid elsewhere, the other tab gets a conflict and refreshes', async ({ page }) => {
  const { calls } = await setup(page, { cancelConflict: true }); await reserve(page);
  await expect(page.getByRole('button', { name: /Thanh toán ngay/ })).toBeVisible();
  const before = calls.filter(c => c.path === `/api/reservations/${reservationId}` && c.method === 'GET').length;
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).click();
  await expect(page.getByRole('alert').filter({ hasText: 'không thể hủy' })).toBeVisible();
  expect(calls.filter(c => c.path.endsWith('/cancel')).length).toBe(1);
  await expect.poll(() => calls.filter(c => c.path === `/api/reservations/${reservationId}` && c.method === 'GET').length).toBeGreaterThan(before);
});

for (const width of [375, 768, 1280]) {
  test(`W-24 event page and checkout have no horizontal overflow at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await setup(page); await gotoEvent(page);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1)).toBe(true);
    await reserveButton(page).click(); await expect(page).toHaveURL(/checkout/);
    await expect(page.getByLabel('Thời gian giữ chỗ')).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1)).toBe(true);
  });
}

test('W-25 accessibility: named timer that is not a per-second live region, alerts and keyboard-reachable actions', async ({ page }) => {
  await setup(page, { cancelConflict: true }); await reserve(page);
  const timer = page.getByLabel('Thời gian giữ chỗ');
  await expect(timer).toBeVisible();
  expect(await timer.evaluate(el => el.getAttribute('aria-live') || el.closest('[aria-live]')?.getAttribute('aria-live') || null)).toBeNull();
  await page.getByRole('button', { name: 'Hủy giữ chỗ' }).focus();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('alert').first()).toBeVisible();
});

// ------------------------------------------------------------------------------------------------ W-25 basic accessibility (BATCH-04 Web scope)
const unnamedControls = page => page.evaluate(() => [...document.querySelectorAll('main button, main input, main select, main textarea, main a[href]')]
  .filter(el => el.offsetParent !== null)
  .filter(el => !(el.getAttribute('aria-label') || el.getAttribute('aria-labelledby') || el.textContent.trim() || el.getAttribute('placeholder') || el.getAttribute('title') || (el.labels && el.labels.length)))
  .map(el => el.outerHTML.slice(0, 100)));

test('W-25a the event page is operable by keyboard alone: quantity, coupon, holder form and the reserve button are reachable in order and the purchase completes', async ({ page }) => {
  await setup(page, {}); await gotoEvent(page);
  await expect(reserveButton(page)).toBeEnabled();
  const seen = [];
  for (let i = 0; i < 60 && !seen.includes('reserve'); i++) {
    await page.keyboard.press('Tab');
    const name = await page.evaluate(() => { const a = document.activeElement; return (a.getAttribute('aria-label') || a.getAttribute('placeholder') || a.textContent || a.tagName).trim().slice(0, 40); });
    if (name === 'Tăng số lượng' && !seen.includes('plus')) { seen.push('plus'); await page.keyboard.press('Enter'); }
    else if (name === 'Giảm số lượng') seen.push('minus');
    else if (/MÃ GIẢM GIÁ/.test(name)) seen.push('coupon');
    else if (/Họ và tên/.test(name)) seen.push('name');
    else if (/^Email/.test(name)) seen.push('email');
    else if (/Đặt vé/.test(name)) { seen.push('reserve'); await page.keyboard.press('Enter'); }
  }
  expect(seen).toEqual(expect.arrayContaining(['plus', 'minus', 'coupon', 'reserve']));
  expect(seen.indexOf('minus')).toBeLessThan(seen.indexOf('reserve'));      // visual order = tab order: the quantity precedes the purchase action
  await expect(page).toHaveURL(new RegExp(`/checkout/${reservationId}$`));
});

test('W-25b every interactive control of the event page and the checkout has an accessible name; the quantity buttons are not just "+" and "-"', async ({ page }) => {
  await setup(page, {}); await gotoEvent(page);
  await expect(reserveButton(page)).toBeEnabled();
  expect(await unnamedControls(page)).toEqual([]);
  await expect(page.getByRole('button', { name: 'Tăng số lượng', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Giảm số lượng', exact: true })).toBeVisible();
  await expect(page.getByRole('textbox', { name: /Họ và tên/ })).toBeVisible();
  await expect(page.getByRole('textbox', { name: /Email/ })).toBeVisible();
  await reserve(page);
  expect(await unnamedControls(page)).toEqual([]);
});

test('W-25c a refused reservation is announced (role=alert), keeps keyboard focus on the action and never leaves the page', async ({ page }) => {
  await setup(page, { reserveError: { status: 503, message: 'busy' } }); await gotoEvent(page);
  await expect(reserveButton(page)).toBeEnabled();
  await reserveButton(page).focus();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('alert').first()).toBeVisible();
  expect(await page.evaluate(() => document.activeElement && document.activeElement.tagName)).toBe('BUTTON');
  await expect(page).toHaveURL(new RegExp(`/events/${eventId}`));
});

test('W-25d the countdown has a name and a minutes:seconds text, is not a live region, and the cancel control is a labelled button reachable by Tab', async ({ page }) => {
  await setup(page, {}); await reserve(page);
  const timer = page.getByLabel('Thời gian giữ chỗ');
  await expect(timer).toHaveText(/^\d\d:\d\d$/);
  expect(await timer.evaluate(el => !el.closest('[aria-live]') && el.getAttribute('role') !== 'timer')).toBe(true);
  let reached = false;
  for (let i = 0; i < 30 && !reached; i++) { await page.keyboard.press('Tab'); reached = await page.evaluate(() => /Hủy giữ chỗ/.test(document.activeElement.textContent || '')); }
  expect(reached).toBe(true);
});

test('W-26 the server clock is re-synced when the tab becomes visible and every 60 seconds, not only at load', async ({ page }) => {
  await page.clock.install();
  const { calls } = await setup(page); await reserve(page);
  const reads = () => calls.filter(c => c.path === `/api/reservations/${reservationId}` && c.method === 'GET').length;
  const initial = reads();
  await page.evaluate(() => { Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => 'visible' }); document.dispatchEvent(new Event('visibilitychange')); });
  await expect.poll(reads).toBeGreaterThan(initial);
  const afterVisible = reads();
  await page.clock.fastForward(61000);
  await expect.poll(reads).toBeGreaterThan(afterVisible);
});

test('checkout offers only server-authorized payment methods and sends the selected one', async ({ page }) => {
  const { calls } = await setup(page, { capabilities: { methods: [{ code: 'VNPAY', environment: 'VNPAY_SANDBOX', purpose: 'CUSTOMER' }] } });
  await reserve(page);
  await expect(page.getByText(/mô phỏng/i)).toHaveCount(0);
  await page.getByRole('button', { name: /Thanh toán ngay/ }).click();
  await expect.poll(() => calls.some(call => call.path === '/api/payment/requests' && call.method === 'POST')).toBe(true);
  expect(calls.find(call => call.path === '/api/payment/requests' && call.method === 'POST').body.method).toBe('VNPAY');
});

test('an authorized test account can pick MOCK; a direct MOCK rejection shows a friendly message', async ({ page }) => {
  const { calls } = await setup(page, { capabilities: { methods: [{ code: 'VNPAY', environment: 'VNPAY_SANDBOX', purpose: 'CUSTOMER' }, { code: 'MOCK', environment: 'MOCK_SIMULATED', purpose: 'TEST' }] }, payError: { status: 403, json: { message: 'PaymentMethodForbiddenException internal' } } });
  await reserve(page);
  await page.getByRole('radio', { name: /mô phỏng/i }).check();
  await page.getByRole('button', { name: /Thanh toán ngay/ }).click();
  await expect(page.getByRole('alert')).toContainText('không được dùng phương thức thanh toán này');
  await expect(page.getByText('PaymentMethodForbiddenException')).toHaveCount(0);
  expect(calls.find(call => call.path === '/api/payment/requests' && call.method === 'POST').body.method).toBe('MOCK');
});
