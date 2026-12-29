import assert from 'node:assert/strict';
import test from 'node:test';
import { formatAccountDate } from '../src/utils/accountDate.js';

test('formats an ISO instant as dd/MM/yyyy in Asia/Ho_Chi_Minh', () => {
  assert.equal(formatAccountDate('2026-03-12T08:00:00Z'), '12/03/2026');
  // 18:30Z is already the next day in UTC+7
  assert.equal(formatAccountDate('2026-03-12T18:30:00Z'), '13/03/2026');
  assert.equal(formatAccountDate('2026-12-31T17:00:00Z'), '01/01/2027');
});

test('missing or invalid values never become a fabricated date', () => {
  for (const value of [undefined, null, '', 'not-a-date']) assert.equal(formatAccountDate(value), '—');
});
