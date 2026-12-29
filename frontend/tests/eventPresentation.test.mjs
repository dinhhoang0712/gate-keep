import { test } from 'node:test';
import assert from 'node:assert/strict';
import { formatCents, formatDateTime, formatVnd, imageSrcSet, imageUrl, lowestPriceCents, salesState } from '../src/utils/eventPresentation.js';

const ID = '123e4567-e89b-12d3-a456-426614174000';
const now = new Date('2026-12-11T05:00:00Z');
const hours = (h) => new Date(now.getTime() + h * 3600e3).toISOString();

test('application image URLs get the requested rendition; external URLs are untouched', () => {
  assert.equal(imageUrl(`/api/event-images/${ID}`, 'thumbnail', 'http://localhost:8091/'), `http://localhost:8091/api/event-images/${ID}?variant=thumbnail`);
  assert.equal(imageUrl(`http://localhost:8091/api/event-images/${ID}`, 'banner'), `http://localhost:8091/api/event-images/${ID}?variant=banner`);
  assert.equal(imageUrl('https://cdn.example.com/a.jpg', 'thumbnail'), 'https://cdn.example.com/a.jpg');
  assert.equal(imageUrl('', 'thumbnail'), '');
  assert.equal(imageUrl('/api/event-images/not-a-uuid', 'banner', 'http://x'), ''); // not an image path and not HTTPS: never rendered
  assert.equal(imageSrcSet('https://cdn.example.com/a.jpg'), undefined);
  assert.match(imageSrcSet(`/api/event-images/${ID}`, 'http://h'), /480w, .*1600w$/);
});

test('sales state follows lifecycle and sales window only', () => {
  const base = { status: 'PUBLISHED', endsAt: hours(100) };
  assert.equal(salesState({ ...base, status: 'DRAFT' }, now).key, 'DRAFT');
  assert.equal(salesState({ ...base, status: 'CANCELLED' }, now).key, 'CANCELLED');
  assert.equal(salesState({ ...base, endsAt: hours(-1) }, now).key, 'ENDED');
  assert.equal(salesState({ ...base, salesStartAt: hours(5), salesEndAt: hours(50) }, now).key, 'UPCOMING');
  assert.equal(salesState({ ...base, salesStartAt: hours(-50), salesEndAt: hours(-1) }, now).key, 'CLOSED');
  assert.equal(salesState({ ...base, salesStartAt: hours(-50), salesEndAt: hours(10) }, now).key, 'CLOSING_SOON');
  assert.equal(salesState({ ...base, salesStartAt: hours(-50), salesEndAt: hours(90) }, now).key, 'OPEN');
  assert.equal(salesState(base, now).onSale, true);
  assert.equal(salesState({ ...base, salesStartAt: hours(5), salesEndAt: hours(50) }, now).onSale, false);
});

test('currency and time zone formatting', () => {
  assert.equal(formatVnd(0), 'Miễn phí');
  assert.equal(formatVnd(35000000).replace(/\s| /g, ''), '350.000đ');
  assert.equal(formatVnd(undefined), '');
  assert.match(formatDateTime('2027-01-17T12:00:00Z'), /19:00/); // Asia/Ho_Chi_Minh = UTC+7
  assert.equal(formatDateTime('nope'), '');
  assert.equal(lowestPriceCents([{ priceCents: 90 }, { priceCents: 30 }, {}]), 30);
  assert.equal(lowestPriceCents([]), null);
});

// TC-MON-05: exact, non-rounding money presentation (1/100 VND units)
test('formatCents converts 1/100 VND exactly and never rounds to whole VND', () => {
  const nbsp = (s) => s.replace(/\s/g, ' ');
  assert.equal(nbsp(formatCents(0)), '0 ₫');
  assert.equal(nbsp(formatCents(5_000_000)), '50.000 ₫');
  assert.equal(nbsp(formatCents(1050)), '10,5 ₫');
  assert.equal(nbsp(formatCents(1)), '0,01 ₫');
  assert.equal(nbsp(formatCents(1999)), '19,99 ₫');
  assert.equal(nbsp(formatCents(220_000_000)), '2.200.000 ₫');
  // the highest price the API accepts: floor((2^53-1)/10) cents
  assert.equal(nbsp(formatCents(900_719_925_474_099)), '9.007.199.254.740,99 ₫');
  assert.equal(formatCents(null), '');
  assert.equal(formatCents(undefined), '');
  assert.equal(formatCents('abc'), '');
});

test('formatVnd keeps "Miễn phí" for free and shows fractional VND exactly', () => {
  assert.equal(formatVnd(0), 'Miễn phí');
  assert.equal(formatVnd(5_000_000), '50.000đ');
  assert.equal(formatVnd(1050), '10,5đ');
  assert.equal(formatVnd(900_719_925_474_099), '9.007.199.254.740,99đ');
});

// TC-EVT-07-03 (BATCH-03 part): catalog sales-state boundaries are start-inclusive and end-exclusive
test('salesState: the sale-end instant is exclusive and the sale-start instant is inclusive', () => {
  const T = Date.parse('2027-05-01T10:00:00Z');
  const ev = (over) => ({ status: 'PUBLISHED', startsAt: new Date(T + 30 * 864e5).toISOString(), endsAt: new Date(T + 31 * 864e5).toISOString(), ...over });
  const at = (iso) => new Date(iso);
  const e = ev({ salesStartAt: '2027-05-01T08:00:00Z', salesEndAt: '2027-05-01T10:00:00Z' });
  assert.equal(salesState(e, at('2027-05-01T09:59:59.999Z')).onSale, true, 'just before the end is on sale');
  assert.equal(salesState(e, at('2027-05-01T10:00:00Z')).key, 'CLOSED', 'the end instant itself is closed');
  assert.equal(salesState(e, at('2027-05-01T10:00:00Z')).onSale, false);
  assert.equal(salesState(e, at('2027-05-01T12:00:00Z')).key, 'CLOSED');
  assert.equal(salesState(e, at('2027-05-01T07:59:59.999Z')).key, 'UPCOMING');
  assert.equal(salesState(e, at('2027-05-01T08:00:00Z')).onSale, true, 'the start instant is on sale');
});
