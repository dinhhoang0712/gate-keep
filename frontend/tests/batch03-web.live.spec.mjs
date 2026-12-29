import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { ADMIN, BANNERS, EVIDENCE, ORGANIZER_A, ORGANIZER_B, TEST_PREFIX, account, cleanupTestData, sql } from './helpers/batch03Live.mjs';

// BATCH-03 live Web verification over the Standard Dataset v2.0. Opt-in: RUN_LIVE_TESTS=1.
// Only records named ZZ-E2E* are created and they are removed in afterAll; the dataset is re-validated by the seed script.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live tests: set RUN_LIVE_TESTS=1');
test.describe.configure({ mode: 'default' });

const SHOTS = path.join(EVIDENCE, 'screenshots');
const VP = { desktop: { width: 1440, height: 900 }, tablet: { width: 768, height: 1024 }, mobile: { width: 390, height: 844 } };
const TICKETING = process.env.TICKETING_URL || 'http://localhost:8091';
const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:8087';
const runStart = new Date().toISOString();
const manifest = [];
const state = {};

test.beforeAll(() => { fs.mkdirSync(SHOTS, { recursive: true }); });
test.afterAll(() => {
  const removed = cleanupTestData(runStart);
  fs.writeFileSync(path.join(EVIDENCE, 'web-test-cleanup.json'), JSON.stringify({ removedTestImages: removed, remainingTestEvents: Number(sql(`SELECT count(*) FROM events WHERE name LIKE '${TEST_PREFIX}%'`)), totalEvents: Number(sql('SELECT count(*) FROM events')) }, null, 2));
  manifest.sort((a, b) => a.id.localeCompare(b.id) || a.viewport.localeCompare(b.viewport));
  fs.writeFileSync(path.join(SHOTS, 'screenshot-manifest.json'), JSON.stringify({ generatedAt: new Date().toISOString(), baseline: 'BA v2.1.1 / BATCH-03 (Standard Dataset v2.0)', note: 'Captured from the running React Web app over the real dataset. Test-created ZZ-E2E records are removed afterwards. No credentials/tokens are rendered.', environment: 'local dev: Web 5173, Identity 8087, Ticketing 8091, RustFS object storage, PostgreSQL', screenshots: manifest }, null, 2));
  const rows = manifest.map((m) => `<figure><figcaption><b>${m.id}</b> — ${m.scenario}<br><small>${m.viewport} ${m.size} · route <code>${m.route}</code> · ${m.capturedAt}</small></figcaption><a href="${m.file}"><img loading="lazy" src="${m.file}" alt="${m.id} ${m.scenario}"></a></figure>`).join('\n');
  fs.writeFileSync(path.join(SHOTS, 'index.html'), `<!doctype html><meta charset="utf-8"><title>BATCH-03 Web screenshots</title><style>body{font:14px system-ui;margin:24px;background:#f4f5f7}figure{background:#fff;margin:0 0 24px;padding:12px;border:1px solid #ddd;border-radius:6px}img{max-width:100%;border:1px solid #ccc}</style><h1>BATCH-03 Web screenshots (${manifest.length})</h1>${rows}`);
});

async function shot(page, id, scenario, vp = 'desktop') {
  const body = await page.locator('body').innerText();
  expect(body, 'no JWT rendered').not.toMatch(/eyJ[A-Za-z0-9_-]{10,}\./);
  await page.waitForTimeout(250);
  const file = `${id}-${vp}.png`;
  await page.screenshot({ path: path.join(SHOTS, file), fullPage: false });
  manifest.push({ id, scenario, route: new URL(page.url()).pathname + new URL(page.url()).search, viewport: vp, size: `${VP[vp].width}x${VP[vp].height}`, capturedAt: new Date().toISOString(), file });
}
async function login(page, { email, password }) {
  await page.goto('/login');
  await page.locator('#email').fill(email); await page.locator('#password').fill(password);
  await page.locator('button[type=submit]').click();
  await expect(page).toHaveURL(/\/(home|manage|admin)/, { timeout: 20000 });
}
const imagesLoaded = (page) => page.evaluate(() => [...document.images].filter((i) => i.closest('[data-testid=event-card]')).every((i) => i.complete && i.naturalWidth > 0));
const apiToken = async (cred) => (await (await fetch(`${IDENTITY}/api/user/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(cred) })).json()).accessToken;

test.describe('public web', () => {
  test('home: populated catalog uses thumbnails, server-side pagination and lazy loading', async ({ page }) => {
    const requests = [];
    page.on('request', (r) => { if (/\/api\/event(\?|-images)/.test(r.url())) requests.push(r.url()); });
    await page.setViewportSize(VP.desktop);
    await page.goto('/home');
    const cards = page.getByTestId('event-card');
    await expect(cards).toHaveCount(12);
    await expect(page.getByRole('status').filter({ hasText: /sự kiện/ })).toContainText('30 sự kiện');
    await expect.poll(() => imagesLoaded(page)).toBe(true);
    expect(requests.some((u) => /page=0&size=12/.test(u) || /size=12&page=0/.test(u))).toBe(true);
    expect(requests.some((u) => u.includes('variant=thumbnail'))).toBe(true);
    expect(requests.every((u) => !u.includes('variant=banner') || u.includes('event-images'))).toBe(true);
    const lazy = await page.locator('[data-testid=event-card] img[loading=lazy]').count();
    expect(lazy).toBeGreaterThan(0);
    await shot(page, 'WEB03-01', 'Homepage populated with real catalog events (thumbnail renditions)');
    await page.getByRole('navigation', { name: 'Phân trang sự kiện' }).getByRole('button', { name: 'Trang sau' }).click();
    await expect(page.getByText('Trang 2 / 3')).toBeVisible();
    await expect(cards).toHaveCount(12);
    await shot(page, 'WEB03-02', 'Server-side pagination: page 2 of 3');
  });

  test('category filter and search are executed by the server', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.goto('/home');
    await page.getByRole('button', { name: 'Âm nhạc' }).click();
    const apiCount = (await (await fetch(`${TICKETING}/api/event?category=MUSIC&page=0&size=12`)).json()).totalElements;
    await expect(page.getByRole('status').filter({ hasText: /sự kiện/ })).toContainText(`${apiCount} sự kiện`);
    expect(apiCount).toBeGreaterThan(0);
    await shot(page, 'WEB03-03', 'Category filter: Âm nhạc');
    await page.getByRole('button', { name: 'Tất cả' }).click();
    await page.getByPlaceholder(/Tìm kiếm sự kiện/).fill('Marathon');
    await page.locator('form button[type=submit]').click();
    await expect(page.getByTestId('event-card').first()).toContainText(/Marathon/i);
    await shot(page, 'WEB03-04', 'Search results for "Marathon"');
    await page.getByPlaceholder(/Tìm kiếm sự kiện/).fill('zzzzqqqq-khong-ton-tai');
    await page.locator('form button[type=submit]').click();
    await expect(page.getByText('Không tìm thấy sự kiện nào phù hợp.')).toBeVisible();
    await shot(page, 'WEB03-05', 'Empty state for a search without results');
  });

  test('error state with retry when the catalog API fails', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    let fail = true;
    await page.route('**/api/event?**', (route) => fail ? route.fulfill({ status: 500, body: '{}' , contentType: 'application/json' }) : route.continue());
    await page.goto('/home');
    await expect(page.getByRole('alert')).toContainText('Không thể tải danh sách sự kiện');
    await shot(page, 'WEB03-06', 'Catalog error state with retry');
    fail = false;
    await page.getByRole('button', { name: 'Thử lại' }).click();
    await expect(page.getByTestId('event-card').first()).toBeVisible();
  });

  test('image fallback when storage fails for an image', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.route('**/api/event-images/**', (route) => route.fulfill({ status: 503, body: '' }));
    await page.goto('/home');
    await expect(page.getByTestId('event-card').first()).toBeVisible();
    await expect(page.getByTestId('event-image-fallback').first()).toBeVisible();
    await shot(page, 'WEB03-07', 'Image fallback when the storage backend is unavailable');
  });

  test('event detail: description, dates, venue, ticket types, sales state, banner rendition', async ({ page }) => {
    const row = sql("SELECT event_id FROM events WHERE name='Hà Nội Acoustic Night – Tiếng đàn mùa đông'");
    state.publishedId = row;
    const requests = [];
    page.on('request', (r) => { if (r.url().includes('event-images')) requests.push(r.url()); });
    await page.setViewportSize(VP.desktop);
    await page.goto(`/event/${row}`);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Hà Nội Acoustic Night');
    await expect(page.getByTestId('sales-state')).toBeVisible();
    await expect(page.getByText('Vé Early Bird').first()).toBeVisible();
    await expect(page.getByText(/350\.000\s?đ/).first()).toBeVisible();
    await expect(page.getByText('Nhà hát Tuổi Trẻ Sông Hồng').first()).toBeVisible();
    expect(requests.some((u) => u.includes('variant=banner'))).toBe(true);
    await shot(page, 'WEB03-08', 'Event detail with banner, schedule, venue and ticket types');
    await page.setViewportSize(VP.tablet); await shot(page, 'WEB03-08', 'Event detail', 'tablet');
    await page.setViewportSize(VP.mobile); await shot(page, 'WEB03-08', 'Event detail', 'mobile');
  });

  test('DRAFT and CANCELLED events are not exposed to anonymous visitors', async ({ page }) => {
    const draft = sql("SELECT event_id FROM events WHERE status='DRAFT' LIMIT 1");
    const cancelled = sql("SELECT event_id FROM events WHERE status='CANCELLED' LIMIT 1");
    for (const id of [draft, cancelled]) expect((await fetch(`${TICKETING}/api/event/${id}`)).status).toBe(404);
    const listed = await (await fetch(`${TICKETING}/api/event?page=0&size=100`)).json();
    expect(listed.content.every((e) => e.status === 'PUBLISHED')).toBe(true);
    await page.goto(`/event/${draft}`);
    await expect(page.getByText(/Không thể tải|không tồn tại|không tìm thấy/i).first()).toBeVisible();
    await shot(page, 'WEB03-09', 'Anonymous visitor cannot open a DRAFT event');
  });

  test('responsive catalog: tablet and mobile', async ({ page }) => {
    for (const vp of ['tablet', 'mobile']) {
      await page.setViewportSize(VP[vp]);
      await page.goto('/home');
      await expect(page.getByTestId('event-card').first()).toBeVisible();
      await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
      await shot(page, 'WEB03-10', 'Responsive homepage catalog', vp);
    }
  });

  test('keyboard navigation reaches a card link and activates it', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.goto('/home');
    await expect(page.getByTestId('event-card').first()).toBeVisible();
    await page.getByTestId('event-card').first().getByRole('link').focus();
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/event\//);
  });
});

test.describe('catalog URL state (QA01)', () => {
  const count = (page) => page.getByRole('status').filter({ hasText: /sự kiện/ });
  const apiTotal = async (qs) => (await (await fetch(`${TICKETING}/api/event?${qs}`)).json()).totalElements;

  test('a filtered URL opens directly, survives refresh and can be shared', async ({ page, browser }) => {
    await page.setViewportSize(VP.desktop);
    const total = await apiTotal('category=SPORTS&page=0&size=12');
    await page.goto('/home?category=SPORTS');
    await expect(page.getByRole('button', { name: 'Thể thao' })).toHaveAttribute('aria-pressed', 'true');
    await expect(count(page)).toContainText(`${total} sự kiện`);
    await page.reload();
    await expect(page.getByRole('button', { name: 'Thể thao' })).toHaveAttribute('aria-pressed', 'true');
    await expect(count(page)).toContainText(`${total} sự kiện`);
    const shared = await browser.newPage();
    await shared.goto(page.url());
    await expect(shared.getByRole('button', { name: 'Thể thao' })).toHaveAttribute('aria-pressed', 'true');
    await expect(shared.getByTestId('event-card').first()).toBeVisible();
    await shared.close();
  });

  test('search submission, category change and pagination write the URL and back/forward restore it', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.goto('/home');
    await expect(page.getByTestId('event-card').first()).toBeVisible();
    await page.getByPlaceholder(/Tìm kiếm sự kiện/).fill('Marathon');
    await page.locator('form button[type=submit]').click();
    await expect(page).toHaveURL(/[?&]q=Marathon/);
    await expect(page.getByTestId('event-card').first()).toContainText(/Marathon/i);
    await page.reload();
    await expect(page.getByPlaceholder(/Tìm kiếm sự kiện/)).toHaveValue('Marathon');
    await page.goBack();
    await expect(page).not.toHaveURL(/q=/);
    await expect(page.getByPlaceholder(/Tìm kiếm sự kiện/)).toHaveValue('');
    await page.goForward();
    await expect(page).toHaveURL(/q=Marathon/);
    await expect(page.getByPlaceholder(/Tìm kiếm sự kiện/)).toHaveValue('Marathon');
  });

  test('pagination is in the URL; changing the category or search resets to the first page', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.goto('/home');
    await page.getByRole('navigation', { name: 'Phân trang sự kiện' }).getByRole('button', { name: 'Trang sau' }).click();
    await expect(page).toHaveURL(/page=2/);
    await expect(page.getByText('Trang 2 / 3')).toBeVisible();
    await page.reload();
    await expect(page.getByText('Trang 2 / 3')).toBeVisible();
    await page.goBack();
    await expect(page.getByText('Trang 1 / 3')).toBeVisible();
    await page.goForward();
    await page.getByRole('button', { name: 'Âm nhạc' }).click();
    await expect(page).toHaveURL(/category=MUSIC/);
    await expect(page).not.toHaveURL(/page=/);
    await page.getByRole('button', { name: 'Tất cả' }).click();
    await page.getByRole('navigation', { name: 'Phân trang sự kiện' }).getByRole('button', { name: 'Trang sau' }).click();
    await expect(page).toHaveURL(/page=2/);
    await page.getByPlaceholder(/Tìm kiếm sự kiện/).fill('Hà Nội');
    await page.locator('form button[type=submit]').click();
    await expect(page).not.toHaveURL(/page=/);
  });

  test('the page size parameter is honoured and bounded', async ({ page }) => {
    await page.goto('/home?size=6');
    await expect(page.getByTestId('event-card')).toHaveCount(6);
    await expect(page.getByText(/Trang 1 \/ 5/)).toBeVisible();
    await page.goto('/home?size=100000');
    await expect(page.getByTestId('event-card').first()).toBeVisible();
    expect(await page.getByTestId('event-card').count()).toBeLessThanOrEqual(48);
  });

  test('invalid, hostile or out-of-range parameters fall back safely and never crash', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    const errors = [];
    page.on('pageerror', (e) => errors.push(e.message));
    await page.goto('/home?category=BOGUS&page=-3&size=abc&q=%00');
    await expect(page.getByTestId('event-card').first()).toBeVisible();
    await expect(page.getByRole('button', { name: 'Tất cả' })).toHaveAttribute('aria-pressed', 'true');
    await page.goto('/home?page=abc');
    await expect(page.getByText('Trang 1 / 3')).toBeVisible();
    await page.goto('/home?category=music');
    await expect(page.getByRole('button', { name: 'Tất cả' })).toHaveAttribute('aria-pressed', 'true');
    await page.goto('/home?page=999');
    await expect(page.getByText('Trang 3 / 3')).toBeVisible();
    await expect(page).toHaveURL(/page=3/);
    await page.goto('/home?q=%25_%5C'); // literal "%_\\": wildcards must not match everything
    expect(await apiTotal('q=%25_%5C&page=0&size=12')).toBe(0);
    await expect(page.getByText('Không tìm thấy sự kiện nào phù hợp.')).toBeVisible();
    expect(errors).toEqual([]);
  });

  test('an empty result is shown for a filtered URL and offers a way back', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await page.goto('/home?q=zzzzqqqq-khong-ton-tai&category=ARTS');
    await expect(page.getByText('Không tìm thấy sự kiện nào phù hợp.')).toBeVisible();
    await shot(page, 'WEB03-25', 'Empty result for a filtered URL (q + category)');
    await page.getByRole('button', { name: 'Tất cả' }).click();
    await expect(page).not.toHaveURL(/category=/);
  });
});

test.describe('organizer web', () => {
  test('organizer sees only owned events with server-side filtering and pagination', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    const requests = [];
    page.on('request', (r) => { if (r.url().includes('/api/manage/events?')) requests.push(r.url()); });
    await login(page, ORGANIZER_A());
    await page.goto('/manage');
    await expect(page.locator('.manage-events li').first()).toBeVisible();
    expect(requests.some((u) => /page=0/.test(u) && /size=10/.test(u))).toBe(true);
    const own = Number(sql("SELECT count(*) FROM events WHERE organizer_id='nga.do@hanoilive.local'"));
    const token = await apiToken(ORGANIZER_A());
    const body = await (await fetch(`${TICKETING}/api/manage/events?page=0&size=100`, { headers: { Authorization: `Bearer ${token}` } })).json();
    expect(body.totalElements).toBe(own);
    await shot(page, 'WEB03-11', 'Organizer event list (owned events, server-side page)');
    await page.getByRole('button', { name: 'Đang nháp' }).click();
    await expect(page.locator('.manage-status.draft').first()).toBeVisible();
    await shot(page, 'WEB03-12', 'Organizer filter: DRAFT');
    await page.setViewportSize(VP.tablet); await shot(page, 'WEB03-11', 'Organizer event list', 'tablet');
    await page.setViewportSize(VP.mobile); await shot(page, 'WEB03-11', 'Organizer event list', 'mobile');
  });

  test('create event with banner upload, preview, replacement, ticket type, publish, then cancel with reason', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 1400 });
    await login(page, ORGANIZER_A());
    await page.goto('/manage');
    const name = `${TEST_PREFIX} Sự kiện kiểm thử ${Date.now().toString(36)}`;
    state.name = name;
    await page.getByRole('button', { name: /Tạo sự kiện mới/ }).click();
    await page.getByPlaceholder('Nhập tên sự kiện...').fill(name);
    await page.locator('select[name=category]').selectOption('COMMUNITY');
    await page.getByPlaceholder('Giới thiệu về sự kiện của bạn...').fill('Sự kiện kiểm thử tự động, sẽ được xóa sau khi chạy xong.');
    await page.getByPlaceholder('Nhập địa điểm tổ chức...').fill('Địa điểm kiểm thử, Hà Nội');
    await page.getByLabel('Ngày giờ bắt đầu').fill('2027-09-01T19:00');
    await page.getByLabel('Ngày giờ kết thúc').fill('2027-09-01T22:00');
    // invalid image is rejected with feedback
    await page.getByLabel('Tải ảnh bìa').setInputFiles({ name: 'bad.png', mimeType: 'image/png', buffer: Buffer.from('this is not an image') });
    await expect(page.getByRole('alert').filter({ hasText: /Ảnh không hợp lệ/ })).toBeVisible();
    await shot(page, 'WEB03-13', 'Invalid image rejected with an error message');
    await page.getByLabel('Tải ảnh bìa').setInputFiles(path.join(BANNERS, 'SD2-EVT-001.jpg'));
    await expect(page.getByAltText('Xem trước ảnh bìa sự kiện')).toBeVisible();
    await shot(page, 'WEB03-14', 'Create-event form with banner preview');
    await page.getByRole('button', { name: /Lưu nháp/ }).click();
    await expect(page.getByText('Đã lưu bản nháp.')).toBeVisible();
    const row = sql(`SELECT event_id||'|'||banner_url FROM events WHERE name='${name}'`);
    const [eventId, firstBanner] = row.split('|');
    state.eventId = eventId;
    expect(firstBanner).toMatch(/\/api\/event-images\/[0-9a-f-]{36}$/);
    expect(await fetch(firstBanner.startsWith('http') ? firstBanner : `${TICKETING}${firstBanner}`).then((r) => r.status)).toBe(200);
    // replacement produces a new immutable URL (no stale cache)
    await page.locator('.manage-events li', { hasText: name }).locator('summary[aria-label^="Thao tác"]').click();
    await page.locator('.manage-events li', { hasText: name }).getByRole('button', { name: /Chỉnh sửa/ }).click();
    await page.getByLabel('Tải ảnh bìa').setInputFiles(path.join(BANNERS, 'SD2-EVT-002.jpg'));
    await expect(page.getByAltText('Xem trước ảnh bìa sự kiện')).toBeVisible();
    await shot(page, 'WEB03-15', 'Edit-event form with replacement banner preview');
    await page.getByRole('button', { name: /Lưu nháp/ }).click();
    await expect(page.getByText('Đã lưu bản nháp.')).toBeVisible();
    const secondBanner = sql(`SELECT banner_url FROM events WHERE name='${name}'`);
    expect(secondBanner).not.toBe(firstBanner);
    // ticket type creation
    await page.goto(`/manage/events/${eventId}?tab=types`);
    await page.getByRole('button', { name: '+ Tạo loại vé' }).click();
    await page.getByLabel(/Tên loại vé/).fill('Vé kiểm thử');
    await page.getByLabel(/Giá \(VNĐ/).fill('150000');
    await page.getByLabel(/Quota/).fill('50');
    await page.locator('dialog button[type=submit], dialog[open] button[type=submit]').first().click();
    await expect(page.getByText('Vé kiểm thử').first()).toBeVisible();
    await shot(page, 'WEB03-16', 'Ticket type created for the test event');
    // publish
    await page.goto('/manage');
    await page.getByPlaceholder(/Tìm kiếm sự kiện theo tên/).fill(name);
    await expect(page.locator('.manage-events li')).toHaveCount(1);
    await page.locator('.manage-events li').locator('summary[aria-label^="Thao tác"]').click();
    await page.locator('.manage-events li').getByRole('button', { name: /Chỉnh sửa/ }).click();
    await page.getByRole('button', { name: /Xuất bản/ }).click();
    await expect(page.getByText('Đã lưu sự kiện đã xuất bản.')).toBeVisible();
    expect(sql(`SELECT status FROM events WHERE name='${name}'`)).toBe('PUBLISHED');
    await shot(page, 'WEB03-17', 'Event published');
  });

  test('storage outage during upload is reported without losing the form', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 1200 });
    await login(page, ORGANIZER_A());
    await page.goto('/manage');
    await page.route('**/api/manage/event-images', (route) => route.fulfill({ status: 503, contentType: 'application/json', body: '{"message":"storage"}' }));
    await page.getByRole('button', { name: /Tạo sự kiện mới/ }).click();
    await page.getByPlaceholder('Nhập tên sự kiện...').fill(`${TEST_PREFIX} outage`);
    await page.locator('select[name=category]').selectOption('OTHER');
    await page.getByPlaceholder('Giới thiệu về sự kiện của bạn...').fill('Kiểm thử lỗi lưu trữ.');
    await page.getByPlaceholder('Nhập địa điểm tổ chức...').fill('Hà Nội');
    await page.getByLabel('Ngày giờ bắt đầu').fill('2027-10-01T19:00');
    await page.getByLabel('Ngày giờ kết thúc').fill('2027-10-01T21:00');
    await page.getByLabel('Tải ảnh bìa').setInputFiles(path.join(BANNERS, 'SD2-EVT-003.jpg'));
    await expect(page.getByAltText('Xem trước ảnh bìa sự kiện')).toBeVisible();
    await page.getByRole('button', { name: /Lưu nháp/ }).click();
    await expect(page.getByRole('alert').filter({ hasText: /lưu trữ ảnh/ })).toBeVisible();
    await expect(page.getByPlaceholder('Nhập tên sự kiện...')).toHaveValue(`${TEST_PREFIX} outage`);
    expect(Number(sql(`SELECT count(*) FROM events WHERE name='${TEST_PREFIX} outage'`))).toBe(0);
    await shot(page, 'WEB03-18', 'Storage outage: clear error, form preserved, nothing created');
  });

  test('cancellation requires a reason, then the event shows as cancelled', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    await login(page, ORGANIZER_A());
    await page.goto('/manage');
    await page.getByPlaceholder(/Tìm kiếm sự kiện theo tên/).fill(state.name);
    await expect(page.locator('.manage-events li')).toHaveCount(1);
    await page.locator('.manage-events li').locator('summary[aria-label^="Thao tác"]').click();
    await page.locator('.manage-events li').getByRole('button', { name: 'Hủy sự kiện' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('button', { name: 'Hủy sự kiện' })).toBeDisabled();
    await shot(page, 'WEB03-19', 'Cancellation dialog: reason is mandatory');
    await dialog.getByLabel(/Lý do hủy/).fill('Hủy trong kiểm thử tự động.');
    await dialog.getByRole('button', { name: 'Hủy sự kiện' }).click();
    await expect(page.getByText('Đã hủy sự kiện.')).toBeVisible();
    expect(sql(`SELECT status||'|'||cancel_reason FROM events WHERE name='${state.name}'`)).toBe('CANCELLED|Hủy trong kiểm thử tự động.');
    await page.getByRole('button', { name: 'Đã hủy' }).click();
    await expect(page.locator('.manage-status.cancelled').first()).toBeVisible();
    await shot(page, 'WEB03-20', 'Cancelled events listing');
  });

  test('ownership isolation: another organizer cannot see or change the event', async () => {
    const draftId = sql("SELECT event_id FROM events WHERE organizer_id='nga.do@hanoilive.local' AND status='DRAFT' LIMIT 1");
    const tokenB = await apiToken(ORGANIZER_B());
    const list = await (await fetch(`${TICKETING}/api/manage/events?page=0&size=100`, { headers: { Authorization: `Bearer ${tokenB}` } })).json();
    expect(list.content.some((e) => e.eventId === draftId)).toBe(false);
    for (const [method, body] of [['GET'], ['PATCH', { description: 'x' }]]) {
      const r = await fetch(`${TICKETING}/api/event/${draftId}`, { method, headers: { Authorization: `Bearer ${tokenB}`, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
      expect([403, 404]).toContain(r.status);
    }
    const unchanged = sql(`SELECT description FROM events WHERE event_id='${draftId}'`);
    expect(unchanged).not.toBe('x');
  });
});

test.describe('security of the image endpoints', () => {
  test('anonymous upload rejected; malformed, oversized and spoofed files rejected by the server', async () => {
    const form = (bytes, type, name) => { const f = new FormData(); f.append('file', new Blob([bytes], { type }), name); return f; };
    expect((await fetch(`${TICKETING}/api/manage/event-images`, { method: 'POST', body: form(fs.readFileSync(path.join(BANNERS, 'SD2-EVT-001.jpg')), 'image/jpeg', 'a.jpg') })).status).toBe(401);
    const token = await apiToken(ORGANIZER_A());
    const post = (bytes, type, name) => fetch(`${TICKETING}/api/manage/event-images`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form(bytes, type, name) });
    expect((await post(Buffer.from('<?php echo 1; ?>'), 'image/png', 'shell.php.png')).status).toBe(400);
    expect((await post(Buffer.from('GIF89a....'), 'image/gif', 'a.gif')).status).toBe(400);
    const over = await post(Buffer.alloc(5 * 1024 * 1024 + 1, 1), 'image/jpeg', 'big.jpg'); // TC-EVT-09-02(c) / TC-ERR-04 at the production limit
    expect(over.status).toBe(413);
    const overBody = await over.json();
    expect(overBody).toMatchObject({ status: 413 });
    expect(overBody.message).toBeTruthy();
    const ok = await post(fs.readFileSync(path.join(BANNERS, 'SD2-EVT-004.jpg')), 'image/jpeg', '../../etc/passwd.jpg');
    expect(ok.status).toBe(201);
    expect(ok.headers.get('location')).toMatch(/^\/api\/event-images\/[0-9a-f-]{36}$/);
    const { url, thumbnailUrl } = await ok.json();
    expect(url).toMatch(/^\/api\/event-images\/[0-9a-f-]{36}$/);
    expect(thumbnailUrl).toContain('variant=thumbnail');
    const get = await fetch(`${TICKETING}${url}`);
    expect(get.headers.get('x-content-type-options')).toBe('nosniff');
    expect(get.headers.get('content-type')).toBe('image/jpeg');
    // object storage is private: anonymous direct access is refused, internal endpoint never leaks into responses
    expect((await fetch('http://localhost:9000/ticketing-public-media/events/x/banner.jpg')).status).toBeGreaterThanOrEqual(400);
    expect(JSON.stringify(await get.arrayBuffer().then((b) => b.byteLength))).not.toBe('0');
  });
});

test.describe('admin web', () => {
  test('admin sees all events with category and lifecycle filters and pagination', async ({ page }) => {
    await page.setViewportSize(VP.desktop);
    const requests = [];
    page.on('request', (r) => { if (r.url().includes('/api/manage/events?')) requests.push(r.url()); });
    await login(page, ADMIN());
    await page.goto('/manage');
    await expect(page.locator('.manage-events li').first()).toBeVisible();
    const total = Number(sql("SELECT count(*) FROM events WHERE name NOT LIKE 'ZZ-E2E%'"));
    const token = await apiToken(ADMIN());
    const body = await (await fetch(`${TICKETING}/api/manage/events?page=0&size=10`, { headers: { Authorization: `Bearer ${token}` } })).json();
    expect(body.totalElements).toBeGreaterThanOrEqual(total);
    await expect(page.getByText(/Trang 1 \/ \d+/)).toBeVisible();
    await shot(page, 'WEB03-21', 'Admin: global event list with pagination');
    await page.locator('select[aria-label="Lọc theo danh mục"]').selectOption('SPORTS');
    await expect.poll(() => requests.some((u) => u.includes('category=SPORTS'))).toBe(true);
    await shot(page, 'WEB03-22', 'Admin: category filter SPORTS');
    await page.locator('select[aria-label="Lọc theo danh mục"]').selectOption('');
    await page.getByRole('button', { name: 'Đã hủy' }).click();
    await expect.poll(() => requests.some((u) => u.includes('status=CANCELLED'))).toBe(true);
    await shot(page, 'WEB03-23', 'Admin: lifecycle filter CANCELLED');
    await page.setViewportSize(VP.tablet); await shot(page, 'WEB03-21', 'Admin event list', 'tablet');
    await page.setViewportSize(VP.mobile); await shot(page, 'WEB03-21', 'Admin event list', 'mobile');
    await page.setViewportSize(VP.desktop);
    await page.getByRole('button', { name: 'Tất cả' }).click();
    await page.locator('.manage-events li a').first().click();
    await expect(page).toHaveURL(/\/manage\/events\//);
    await shot(page, 'WEB03-24', 'Admin: event management detail');
  });
});

// ------------------------------------------------------------------------------------------------------------------
// QA01 canonical closure: form rules, route guards, responsive layouts, legacy banners, loading/error states.
// Records are named ZZ-E2E* and removed by afterAll; tickets inserted for the lifecycle-lock case are deleted in the test.
// ------------------------------------------------------------------------------------------------------------------
const USER_ACCOUNT = () => account('tranthithuy@mail.local', 'USER');
const ZZ = () => `${TEST_PREFIX} ${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
async function apiPost(token, route, body, method = 'POST') {
  const res = await fetch(`${TICKETING}${route}`, { method, headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, body: JSON.stringify(body) });
  return { status: res.status, body: await res.json().catch(() => ({})) };
}
async function zzEvent(token, over = {}) {
  const res = await apiPost(token, '/api/event', { name: ZZ(), venue: 'Địa điểm kiểm thử', description: 'kiểm thử tự động', startsAt: '2027-10-01T10:00:37Z', endsAt: '2027-10-01T13:00:41Z', status: 'PUBLISHED', ...over });
  expect(res.status, JSON.stringify(res.body)).toBe(201);
  return res.body;
}
const noOverflow = (page) => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1);

test.describe('canonical web closure (QA01)', () => {
  test('TC-WEB-06 create form defaults and PD-18 limits', async ({ page }) => {
    await login(page, ORGANIZER_A());
    await page.goto('/manage');
    await page.getByRole('button', { name: /Tạo sự kiện mới/ }).click();
    await expect(page.locator('select[name=category]')).toHaveValue('OTHER');
    await expect(page.locator('input[name=name]')).toHaveAttribute('maxlength', '160');
    await expect(page.locator('input[name=venue]')).toHaveAttribute('maxlength', '200');
    await expect(page.locator('textarea[name=description]')).toHaveAttribute('maxlength', '4000');
    await expect(page.getByRole('button', { name: /Lưu nháp/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /Xuất bản/ })).toBeVisible();
  });

  test('TC-WEB-07/09 edit form sends only changed fields, keeps the form on 409, validates the sales schedule', async ({ page }) => {
    const token = await apiToken(ORGANIZER_A());
    const ev = await zzEvent(token);
    state.lockEvent = ev.eventId;
    const patches = [];
    page.on('request', (r) => { if (r.method() === 'PATCH' && r.url().includes(`/api/event/${ev.eventId}`)) patches.push(r.postDataJSON()); });
    await login(page, ORGANIZER_A());
    await page.goto(`/manage/events/${ev.eventId}`);
    const edit = async () => { await page.getByRole('button', { name: /Chỉnh sửa/ }).first().click(); await expect(page.getByRole('dialog')).toBeVisible(); };
    // (a) only the name changes: the minute-truncated dates are not re-sent (F03-29)
    await edit();
    await page.locator('dialog[open] input[name=name]').fill(`${ev.name} đổi`);
    await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await expect(page.getByText('Đã lưu thông tin sự kiện.')).toBeVisible();
    expect(patches.at(-1)).toEqual({ name: `${ev.name} đổi` });
    expect(sql(`SELECT to_char(starts_at AT TIME ZONE 'UTC','HH24:MI:SS') FROM events WHERE event_id='${ev.eventId}'`)).toBe('10:00:37');
    // (b) a single sales boundary is rejected in the browser, nothing is sent
    const before = patches.length;
    await edit();
    await page.locator('dialog[open] input[name=salesStartAt]').fill('2027-09-01T10:00');
    await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await expect(page.getByRole('alert').filter({ hasText: /Nhập đủ lịch mở bán/ })).toBeVisible();
    expect(patches.length).toBe(before);
    // (c) both boundaries together are saved as a pair; clearSalesSchedule is only sent when a schedule existed
    await page.locator('dialog[open] input[name=salesEndAt]').fill('2027-09-30T10:00');
    await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await expect(page.getByText('Đã lưu thông tin sự kiện.')).toBeVisible();
    expect(Object.keys(patches.at(-1)).sort()).toEqual(['salesEndAt', 'salesStartAt']);
    await edit();
    await page.locator('dialog[open] input[name=salesStartAt]').fill('');
    await page.locator('dialog[open] input[name=salesEndAt]').fill('');
    await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
    await expect(page.getByText('Đã lưu thông tin sự kiện.')).toBeVisible();
    expect(patches.at(-1)).toEqual({ clearSalesSchedule: true });
    expect(sql(`SELECT sales_start_at IS NULL FROM events WHERE event_id='${ev.eventId}'`)).toBe('t');
    // (d) with ticket history the dates are locked: the server answers 409 and the form keeps what the organizer typed
    const typeRes = await apiPost(token, `/api/event/${ev.eventId}/ticket-types`, { name: 'Khoá ngày', priceCents: 100000, quota: 5, validFrom: '2027-09-01T00:00:00Z', validUntil: '2027-10-01T10:00:00Z' });
    expect(typeRes.status).toBe(201);
    sql(`INSERT INTO tickets(ticket_type_id,event_id,status,valid_from,valid_until,owner_email,price_cents) VALUES ('${typeRes.body.ticketTypeId}','${ev.eventId}','ISSUED',now(),now()+interval '30 days','x@example.com',100000)`);
    try {
      await edit();
      await page.locator('dialog[open] input[name=startsAt]').fill('2027-10-02T10:00');
      await page.locator('dialog[open] input[name=name]').fill('Tên đang gõ dở');
      await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
      await expect(page.getByRole('alert').first()).toBeVisible();
      await expect(page.getByRole('dialog')).toBeVisible();
      await expect(page.locator('dialog[open] input[name=name]')).toHaveValue('Tên đang gõ dở');
      await expect(page.locator('dialog[open] input[name=startsAt]')).toHaveValue('2027-10-02T10:00');
      expect(sql(`SELECT to_char(starts_at AT TIME ZONE 'UTC','YYYY-MM-DD') FROM events WHERE event_id='${ev.eventId}'`)).toBe('2027-10-01');
      await shot(page, 'WEB03-26', 'Edit form keeps typed values when the server refuses a locked date (409)');
    } finally {
      sql(`DELETE FROM tickets WHERE event_id='${ev.eventId}'`);
    }
  });

  test('TC-WEB-12 ticket type form rules and disabled creation for cancelled events', async ({ page }) => {
    const token = await apiToken(ORGANIZER_A());
    const ev = await zzEvent(token);
    const posts = [];
    page.on('request', (r) => { if (r.method() === 'POST' && r.url().includes('/ticket-types')) posts.push(r.postDataJSON()); });
    await login(page, ORGANIZER_A());
    await page.goto(`/manage/events/${ev.eventId}?tab=types`);
    await page.getByRole('button', { name: '+ Tạo loại vé' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.locator('input[name=name]')).toHaveAttribute('maxlength', '120');
    const submit = () => dialog.locator('button[type=submit]').first().click();
    // price is required (browser validation blocks the submit)
    await dialog.locator('input[name=name]').fill('Vé quy tắc');
    await dialog.locator('input[name=quota]').fill('3');
    await submit();
    expect(posts).toHaveLength(0);
    expect(await dialog.locator('input[name=price]').evaluate((el) => el.validity.valueMissing)).toBe(true);
    // fractional and over-limit prices are blocked
    const maxVnd = Math.floor(Math.floor(Number.MAX_SAFE_INTEGER / 10) / 100);
    for (const bad of ['1.5', String(maxVnd + 1)]) {
      await dialog.locator('input[name=price]').fill(bad);
      await submit();
      expect(posts).toHaveLength(0);
      expect(await dialog.locator('input[name=price]').evaluate((el) => !el.validity.valid)).toBe(true);
    }
    // bundle larger than quota
    await dialog.locator('input[name=price]').fill('100000');
    await dialog.locator('input[name=bundleSize]').fill('4');
    await submit();
    await expect(page.getByRole('alert').filter({ hasText: /không được lớn hơn quota/ })).toBeVisible();
    expect(posts).toHaveLength(0);
    // the exact upper bound is accepted and stored in cents
    await dialog.locator('input[name=bundleSize]').fill('1');
    await dialog.locator('input[name=price]').fill(String(maxVnd));
    await submit();
    await expect(page.getByText('Vé quy tắc').first()).toBeVisible();
    expect(posts).toHaveLength(1);
    expect(sql(`SELECT price_cents FROM ticket_types WHERE event_id='${ev.eventId}'`)).toBe(String(maxVnd * 100));
    // a cancelled event cannot receive ticket types from the UI
    const cancelled = await zzEvent(token);
    expect((await apiPost(token, `/api/event/${cancelled.eventId}`, { status: 'CANCELLED', cancelReason: 'kiểm thử' }, 'PATCH')).status).toBe(200);
    await page.goto(`/manage/events/${cancelled.eventId}?tab=types`);
    await expect(page.getByRole('button', { name: '+ Tạo loại vé' })).toBeDisabled();
  });

  test('TC-WEB-13 /manage and /admin guards for anonymous, USER, ORGANIZER and ADMIN', async ({ browser }) => {
    const visit = async (cred, route) => {
      const ctx = await browser.newContext({ viewport: VP.desktop });
      const page = await ctx.newPage();
      if (cred) await login(page, cred);
      await page.goto(route);
      await page.waitForLoadState('networkidle');
      const result = { url: new URL(page.url()).pathname, body: await page.locator('body').innerText() };
      await ctx.close();
      return result;
    };
    expect((await visit(null, '/manage')).url).toBe('/login');
    expect((await visit(null, '/admin/users')).url).toBe('/login');
    const user = await visit(USER_ACCOUNT(), '/manage');
    expect(user.body).toMatch(/Không có quyền/);
    expect(user.body).not.toMatch(/Tạo sự kiện mới/);
    const organizer = await visit(ORGANIZER_A(), '/manage');
    expect(organizer.url).toBe('/manage');
    expect(organizer.body).toMatch(/Tạo sự kiện mới/);
    expect((await visit(ORGANIZER_A(), '/admin/users')).body).toMatch(/Không có quyền/);
    const admin = await visit(ADMIN(), '/manage');
    expect(admin.body).toMatch(/Tạo sự kiện mới/);
    expect((await visit(ADMIN(), '/admin/users')).body).not.toMatch(/Không có quyền/);
  });

  test('TC-WEB-14 catalog, pagination, manage list and cancel dialog fit 375/768/1280', async ({ page }) => {
    const token = await apiToken(ORGANIZER_A());
    const ev = await zzEvent(token, { status: 'DRAFT' });
    await login(page, ORGANIZER_A());
    for (const [name, width, height] of [['mobile', 375, 800], ['tablet', 768, 1024], ['desktop', 1280, 900]]) {
      await page.setViewportSize({ width, height });
      await page.goto('/home?page=2');
      await expect(page.getByText(/Trang 2 \//)).toBeVisible();
      expect(await noOverflow(page), `catalog ${name}`).toBe(true);
      await page.goto('/manage');
      await expect(page.locator('.manage-events li').first()).toBeVisible();
      expect(await noOverflow(page), `manage ${name}`).toBe(true);
      await page.getByPlaceholder(/Tìm kiếm sự kiện theo tên/).fill(ev.name);
      await page.locator('.manage-events li').first().locator('summary[aria-label^="Thao tác"]').click();
      await page.locator('.manage-events li').first().getByRole('button', { name: /Hủy/ }).first().click();
      await expect(page.getByRole('dialog')).toBeVisible();
      expect(await noOverflow(page), `cancel dialog ${name}`).toBe(true);
      const box = await page.getByRole('dialog').boundingBox();
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(width + 1);
      await page.screenshot({ path: path.join(SHOTS, `WEB03-27-${name}.png`) });
      manifest.push({ id: 'WEB03-27', scenario: 'Cancel dialog responsive layout', route: '/manage', viewport: name === 'mobile' ? 'mobile' : name === 'tablet' ? 'tablet' : 'desktop', size: `${width}x${height}`, capturedAt: new Date().toISOString(), file: `WEB03-27-${name}.png` });
      await page.keyboard.press('Escape');
    }
  });

  test('TC-WEB-11 banner input rejects javascript:/http: and legacy unsafe banners are never rendered', async ({ page }) => {
    const token = await apiToken(ORGANIZER_A());
    const ev = await zzEvent(token);
    sql(`UPDATE events SET banner_url='http://old.example/legacy.png' WHERE event_id='${ev.eventId}'`);
    // public API hides it, the database keeps it
    const pub = await (await fetch(`${TICKETING}/api/event/${ev.eventId}`)).json();
    expect(pub.bannerUrl).toBeNull();
    expect(sql(`SELECT banner_url FROM events WHERE event_id='${ev.eventId}'`)).toBe('http://old.example/legacy.png');
    await page.goto(`/event/${ev.eventId}`);
    await expect(page.getByRole('heading', { name: ev.name })).toBeVisible();
    expect(await page.evaluate(() => [...document.images].map((i) => i.src).filter((s) => s.includes('old.example')))).toEqual([]);
    await login(page, ORGANIZER_A());
    await page.goto(`/manage/events/${ev.eventId}`);
    await page.getByRole('button', { name: /Chỉnh sửa/ }).first().click();
    for (const bad of ['javascript:alert(1)', 'http://evil.example/x.png']) {
      await page.locator('dialog[open] input[name=bannerUrl]').fill(bad);
      await page.getByRole('button', { name: 'Lưu thay đổi' }).click();
      await expect(page.getByRole('alert').filter({ hasText: /HTTPS/ })).toBeVisible();
    }
    expect(sql(`SELECT banner_url FROM events WHERE event_id='${ev.eventId}'`)).toBe('http://old.example/legacy.png');
  });

  test('TC-WEB-02/03 loading state, and ended or cancelled events are 404 pages without a purchase action', async ({ page }) => {
    let slow = true;
    await page.route(/\/api\/event\?/, async (route) => { if (slow) await new Promise((r) => setTimeout(r, 1500)); await route.continue(); });
    await page.goto('/home');
    await expect(page.getByText('Đang tải danh sách sự kiện...')).toBeVisible();
    slow = false;
    await expect(page.locator('[data-testid=event-card]').first()).toBeVisible();
    const token = await apiToken(ORGANIZER_A());
    const cancelled = await zzEvent(token);
    await apiPost(token, `/api/event/${cancelled.eventId}`, { status: 'CANCELLED', cancelReason: 'kiểm thử' }, 'PATCH');
    const ended = await zzEvent(token);
    sql(`UPDATE events SET starts_at = now() - interval '3 hours', ends_at = now() - interval '1 hour' WHERE event_id='${ended.eventId}'`);
    for (const id of [cancelled.eventId, ended.eventId]) {
      await page.goto(`/event/${id}`);
      await expect(page.getByRole('heading', { name: 'Sự kiện không tồn tại' })).toBeVisible();
      await expect(page.getByRole('button', { name: /Đặt vé/ })).toHaveCount(0);
      expect((await fetch(`${TICKETING}/api/event/${id}`)).status).toBe(404);
    }
  });
  test('TC-MON-05 money is shown exactly (free, normal, fractional and the highest valid price) on detail and checkout (catalog shows none)', async ({ page }) => {
    const token = await apiToken(ORGANIZER_A());
    const ev = await zzEvent(token);
    const type = async (name, priceCents) => {
      const res = await apiPost(token, `/api/event/${ev.eventId}/ticket-types`, { name, priceCents, quota: 5, validFrom: '2027-09-01T00:00:00Z', validUntil: '2027-10-01T13:00:00Z' });
      expect(res.status, JSON.stringify(res.body)).toBe(201);
      return res.body;
    };
    const free = await type('Vé miễn phí', 0);
    await type('Vé tiêu chuẩn', 5000000);
    const high = await type('Vé giá cao nhất', 900719925474099);
    const fractional = await type('Vé lẻ', 1050);
    // detail page
    await page.goto(`/event/${ev.eventId}`);
    await expect(page.getByText('Vé miễn phí').first()).toBeVisible();
    const detail = await page.locator('body').innerText();
    expect(detail).toMatch(/Miễn phí/);
    expect(detail).toMatch(/50\.000\s?đ/);
    expect(detail).toMatch(/9\.007\.199\.254\.740,99\s?đ/);
    expect(detail).toMatch(/10,5\s?đ/);
    // the catalog list API carries no ticket types, so catalog cards present no money (nothing to round)
    await page.goto(`/home?q=${encodeURIComponent(ev.name)}`);
    const card = page.locator('[data-testid=event-card]').filter({ hasText: ev.name });
    await expect(card).toHaveCount(1);
    await expect(card).not.toContainText(/\d\s?(₫|đ)/);
    // checkout of real reservations by a USER (totals are derived from the stored cents, never rounded)
    const userToken = await apiToken(account('tranthithuy@mail.local', 'USER'));
    const reserve = async (t, quantity) => {
      const res = await apiPost(userToken, `/api/ticket-types/${t.ticketTypeId}/reservations`, { quantity, holderName: 'Người dùng kiểm thử', holderEmail: 'tranthithuy@mail.local' });
      expect(res.status, JSON.stringify(res.body)).toBe(201);
      return res.body.reservationId;
    };
    await login(page, account('tranthithuy@mail.local', 'USER'));
    const cases = [[fractional, 3, /31,5\s?₫/], [high, 1, /9\.007\.199\.254\.740,99\s?₫/]];
    for (const [t, qty, expected] of cases) {
      const reservationId = await reserve(t, qty);
      await page.goto(`/checkout/${reservationId}`);
      await expect(page.getByText(/Tổng thanh toán/)).toBeVisible();
      await expect(page.getByText(/Tổng thanh toán/).locator('xpath=..')).toContainText(expected);
    }
    const freeReservation = await reserve(free, 1);
    await page.goto(`/checkout/${freeReservation}`);
    await expect(page.getByRole('button', { name: 'Xác nhận (miễn phí)' })).toBeVisible();
    await shot(page, 'WEB03-28', 'Checkout of a free reservation (money presentation)');
  });
});
