import test from 'node:test';
import assert from 'node:assert/strict';
import { toCents, buildEventPatch, localDate, MAX_PRICE_CENTS } from '../src/pages/EventManagementPage/eventManagementUtils.js';
import { imageUrl, isValidBannerInput, isSafeExternalImage } from '../src/utils/eventPresentation.js';
import { salesSchedule } from '../src/components/events/eventFields.js';

// TC-MON-01 / TC-MON-02 (client side)
test('toCents accepts whole VND and rejects lossy or unsafe input', () => {
  assert.equal(toCents('50000'), 5_000_000);
  assert.equal(toCents('0'), 0);
  assert.equal(toCents(' 120 '), 12_000);
  for (const bad of ['1.005', '1e3', '-1', '', '   ', '1,000', '1.000', '+5', '0x10', 'abc', null, undefined, '9'.repeat(16)]) {
    assert.throws(() => toCents(bad), /VNĐ/, `must reject ${JSON.stringify(bad)}`);
  }
});
test('toCents honours the API limit floor((2^53-1)/10) cents exactly', () => {
  const maxVnd = Math.floor(MAX_PRICE_CENTS / 100);
  assert.equal(toCents(String(maxVnd)), maxVnd * 100);
  assert.ok(maxVnd * 100 <= MAX_PRICE_CENTS);
  assert.throws(() => toCents(String(maxVnd + 1)), /giới hạn/);
});

// TC-WEB-07 / TC-WEB-15 buildEventPatch
const event = {
  eventId: 'e1', name: 'Show', venue: 'Hall', description: 'D', bannerUrl: '/api/event-images/11111111-1111-1111-1111-111111111111',
  startsAt: '2027-03-01T10:00:00.123456Z', endsAt: '2027-03-01T12:00:00.987654Z', category: 'MUSIC', salesStartAt: null, salesEndAt: null,
};
const sameForm = () => ({ name: 'Show', venue: 'Hall', description: 'D', startsAt: localDate(event.startsAt), endsAt: localDate(event.endsAt), category: 'MUSIC', salesStartAt: '', salesEndAt: '' });
const resolved = { startsAt: '2027-03-01T10:00:00.000Z', endsAt: '2027-03-01T12:00:00.000Z', bannerUrl: event.bannerUrl, schedule: {} };
test('an untouched form produces an empty patch (dates with sub-minute precision are not re-sent)', () => {
  assert.deepEqual(buildEventPatch(event, sameForm(), resolved), {});
});
test('only the changed fields are sent', () => {
  const form = { ...sameForm(), name: ' New name ', venue: 'Hall 2' };
  assert.deepEqual(buildEventPatch(event, form, resolved), { name: 'New name', venue: 'Hall 2' });
  const dates = { ...sameForm(), startsAt: '2027-03-02T10:00' };
  assert.deepEqual(Object.keys(buildEventPatch(event, dates, resolved)), ['startsAt']);
  assert.deepEqual(buildEventPatch(event, { ...sameForm(), category: 'ARTS' }, resolved), { category: 'ARTS' });
});
test('sales schedule: boundaries travel together; clearSalesSchedule only when a schedule existed', () => {
  const withSchedule = { ...event, salesStartAt: '2027-02-01T00:00:00Z', salesEndAt: '2027-02-28T00:00:00Z' };
  const form = { ...sameForm(), salesStartAt: localDate(withSchedule.salesStartAt), salesEndAt: localDate(withSchedule.salesEndAt) };
  assert.deepEqual(buildEventPatch(withSchedule, form, resolved), {});
  const changed = buildEventPatch(withSchedule, { ...form, salesEndAt: '2027-02-27T00:00' }, { ...resolved, schedule: { salesStartAt: 'S', salesEndAt: 'E' } });
  assert.deepEqual(changed, { salesStartAt: 'S', salesEndAt: 'E' });
  assert.deepEqual(buildEventPatch(withSchedule, { ...form, salesStartAt: '', salesEndAt: '' }, resolved), { clearSalesSchedule: true });
  assert.deepEqual(buildEventPatch(event, sameForm(), resolved), {}); // no schedule before and none now: nothing to clear
});

// TC-WEB-09 client validation of the sales schedule
test('salesSchedule rejects a single boundary, an inverted window and a close after the event end', () => {
  const ends = '2027-03-01T12:00:00Z';
  assert.deepEqual(salesSchedule({ salesStartAt: '', salesEndAt: '' }, ends), {});
  assert.throws(() => salesSchedule({ salesStartAt: '2027-02-01T10:00', salesEndAt: '' }, ends));
  assert.throws(() => salesSchedule({ salesStartAt: '', salesEndAt: '2027-02-01T10:00' }, ends));
  assert.throws(() => salesSchedule({ salesStartAt: '2027-02-02T10:00', salesEndAt: '2027-02-01T10:00' }, ends));
  assert.throws(() => salesSchedule({ salesStartAt: '2027-02-01T10:00', salesEndAt: '2027-03-02T10:00' }, ends));
  const ok = salesSchedule({ salesStartAt: '2027-02-01T10:00', salesEndAt: '2027-02-02T10:00' }, ends);
  assert.ok(ok.salesStartAt && ok.salesEndAt);
});

// TC-WEB-11 / TC-WEB-15 banner safety
test('banner input accepts only HTTPS or uploaded-image paths', () => {
  const id = '11111111-1111-1111-1111-111111111111';
  for (const ok of ['', '  ', 'https://cdn.example/x.png', `/api/event-images/${id}`]) assert.ok(isValidBannerInput(ok), ok);
  for (const bad of ['http://evil.example/x.png', 'javascript:alert(1)', 'data:image/png;base64,AAAA', 'file:///etc/passwd', '//host/x.png', 'ftp://h/x.png', '/other/path.png']) {
    assert.ok(!isValidBannerInput(bad), bad);
  }
});
test('stored legacy banners that are not safe are never rendered', () => {
  for (const legacy of ['http://old.example/a.png', 'javascript:alert(1)', 'data:text/html,x', '//host/a.png']) {
    assert.equal(imageUrl(legacy, 'banner', 'http://localhost:8091'), '', legacy);
    assert.equal(isSafeExternalImage(legacy), false);
  }
  assert.equal(imageUrl('https://cdn.example/a.png', 'banner'), 'https://cdn.example/a.png');
});
