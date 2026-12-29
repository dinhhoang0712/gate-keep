import { formatCents } from '../../utils/eventPresentation.js';
export const number = (value) => new Intl.NumberFormat('vi-VN').format(value ?? 0);
export const money = (cents) => formatCents(cents ?? 0);
export const dateTime = (value) => value ? new Date(value).toLocaleString('vi-VN', { dateStyle: 'medium', timeStyle: 'short' }) : '—';
export function localDate(value) {
  if (!value) return '';
  const date = new Date(value);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}
/** Largest price the API accepts: floor((2^53 - 1) / 10) cents. */
export const MAX_PRICE_CENTS = Math.floor(Number.MAX_SAFE_INTEGER / 10);
/** Whole VND only ("50000" -> 5000000 cents). Decimals, exponents, signs, separators and over-limit values are rejected, never rounded. */
export function toCents(value) {
  const text = String(value ?? '').trim();
  if (!/^\d{1,15}$/.test(text)) throw new Error('Số tiền VNĐ không hợp lệ: chỉ nhập số nguyên, không dùng dấu phân cách.');
  const cents = Number(text) * 100;
  if (!Number.isSafeInteger(cents) || cents > MAX_PRICE_CENTS) throw new Error('Số tiền VNĐ vượt quá giới hạn cho phép.');
  return cents;
}
/**
 * PATCH body containing only what the organizer changed. Dates are compared at the form's resolution (minutes), so a date the
 * organizer did not touch is never re-sent in a truncated form (which the server would treat as a date change).
 */
export function buildEventPatch(event, form, { startsAt, endsAt, bannerUrl, schedule = {} }) {
  const patch = {};
  for (const key of ['name', 'venue', 'description']) {
    const next = String(form[key] ?? '').trim();
    if (next !== String(event[key] ?? '')) patch[key] = next;
  }
  if (bannerUrl !== undefined && bannerUrl !== (event.bannerUrl || '')) patch.bannerUrl = bannerUrl;
  if (form.startsAt !== localDate(event.startsAt)) patch.startsAt = startsAt;
  if (form.endsAt !== localDate(event.endsAt)) patch.endsAt = endsAt;
  if (form.category && form.category !== event.category) patch.category = form.category;
  const hadSchedule = Boolean(event.salesStartAt || event.salesEndAt);
  if (!form.salesStartAt && !form.salesEndAt) {
    if (hadSchedule) patch.clearSalesSchedule = true;
  } else if ((form.salesStartAt || '') !== localDate(event.salesStartAt) || (form.salesEndAt || '') !== localDate(event.salesEndAt)) {
    Object.assign(patch, schedule); // both boundaries are always sent together
  }
  return patch;
}
export function dateRange(from, until) {
  const start = new Date(from), end = new Date(until);
  if (!Number.isFinite(start.getTime()) || !Number.isFinite(end.getTime()) || end <= start) throw new Error('Thời gian kết thúc phải sau thời gian bắt đầu.');
  return [start.toISOString(), end.toISOString()];
}
export function parseGuests(text) {
  const lines = text.split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
  if (!lines.length || lines.length > 200) throw new Error('Nhập từ 1 đến 200 khách, mỗi dòng: Họ tên, email.');
  return lines.map((line, index) => {
    const split = line.lastIndexOf(',');
    const name = line.slice(0, split).trim(), email = line.slice(split + 1).trim();
    if (split < 1 || !name || !/^[^\s@,]+@[^\s@,]+\.[^\s@,]+$/.test(email)) throw new Error(`Dòng ${index + 1} không hợp lệ. Dùng định dạng: Họ tên, email.`);
    return { name, email };
  });
}
export function requiredText(value, label) {
  const text = String(value ?? '').trim();
  if (!text) throw new Error(`Vui lòng nhập ${label}.`);
  return text;
}
export async function downloadCsv(api, id, kind) {
  const blob = await api.exportCsv(id, kind);
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `${kind}-${id}.csv`;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
