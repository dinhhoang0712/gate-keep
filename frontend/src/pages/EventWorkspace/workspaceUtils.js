// Pure helpers for the organizer workspace (unit-tested in tests/orgA.test.mjs). No React, no network.
/** Largest price the API accepts: floor((2^53 - 1) / 10) cents. */
export const MAX_PRICE_CENTS = Math.floor(Number.MAX_SAFE_INTEGER / 10);

/** DEC-M11: the form takes whole VND, the API takes cents (x100). Rejects decimals, signs, separators, over-limit (never rounds). */
export function vndToCents(value) {
  const text = String(value ?? '').trim();
  if (!/^\d{1,15}$/.test(text)) throw new Error('Số tiền VNĐ không hợp lệ: chỉ nhập số nguyên, không dùng dấu phân cách.');
  const cents = Number(text) * 100;
  if (!Number.isSafeInteger(cents) || cents > MAX_PRICE_CENTS) throw new Error('Số tiền VNĐ vượt quá giới hạn cho phép.');
  return cents;
}
export const centsToVnd = (cents) => (cents == null ? '' : String(Math.round(Number(cents) / 100)));

export const EVENT_STATUS = {
  DRAFT: { label: 'Nháp', tone: 'neutral', icon: 'edit' },
  PUBLISHED: { label: 'Đang mở bán', tone: 'success', icon: 'dot' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger', icon: 'ban' },
  COMPLETED: { label: 'Đã kết thúc', tone: 'neutral', icon: 'clock' },
};
export const eventStatus = (value) => EVENT_STATUS[value] || { label: value || 'Không rõ', tone: 'neutral', icon: 'help' };

/** What the organizer may do with an event right now (the server stays authoritative; this only hides impossible actions). */
export function capabilities(event, now = Date.now()) {
  if (!event) return { edit: false, publish: false, cancel: false, sell: false, invite: false, voidTicket: false };
  const open = !['CANCELLED', 'COMPLETED'].includes(event.status);
  const future = Date.parse(event.endsAt) > now;
  return {
    edit: open,
    publish: event.status === 'DRAFT',
    cancel: ['DRAFT', 'PUBLISHED'].includes(event.status),
    sell: open && future,
    invite: open && future,
    voidTicket: event.status !== 'COMPLETED',
  };
}

/** One-line description of the schedule used by the list and header. */
export function salesWindowText(event) {
  if (!event?.salesStartAt && !event?.salesEndAt) return 'Mở bán từ khi xuất bản đến khi sự kiện kết thúc';
  return 'Có lịch mở/đóng bán riêng';
}

export function parseGuests(text) {
  const lines = String(text || '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  if (!lines.length || lines.length > 200) throw new Error('Nhập từ 1 đến 200 khách, mỗi dòng: Họ tên, email.');
  const seen = new Set();
  return lines.map((line, i) => {
    const cut = line.lastIndexOf(',');
    const name = line.slice(0, cut).trim(), email = line.slice(cut + 1).trim();
    if (cut < 1 || !name || !/^[^\s@,]+@[^\s@,]+\.[^\s@,]+$/.test(email)) throw new Error(`Dòng ${i + 1} không hợp lệ. Dùng định dạng: Họ tên, email.`);
    const key = email.toLowerCase();
    if (seen.has(key)) throw new Error(`Dòng ${i + 1}: email ${email} bị trùng trong danh sách.`);
    seen.add(key);
    return { name, email };
  });
}

/** Builds a PATCH body with only the changed fields; datetimes arrive as ISO strings (already converted by the form). */
export function buildEventPatch(event, form) {
  const patch = {};
  for (const key of ['name', 'venue', 'description']) {
    const next = String(form[key] ?? '').trim();
    if (next !== String(event[key] ?? '')) patch[key] = next;
  }
  if ((form.bannerUrl ?? '') !== (event.bannerUrl || '')) patch.bannerUrl = form.bannerUrl;
  if (form.category && form.category !== event.category) patch.category = form.category;
  if (form.startsAt && Date.parse(form.startsAt) !== Date.parse(event.startsAt)) patch.startsAt = form.startsAt;
  if (form.endsAt && Date.parse(form.endsAt) !== Date.parse(event.endsAt)) patch.endsAt = form.endsAt;
  const had = Boolean(event.salesStartAt || event.salesEndAt);
  if (!form.salesStartAt && !form.salesEndAt) {
    if (had) patch.clearSalesSchedule = true;
  } else if (Date.parse(form.salesStartAt || '') !== Date.parse(event.salesStartAt || '') || Date.parse(form.salesEndAt || '') !== Date.parse(event.salesEndAt || '')) {
    patch.salesStartAt = form.salesStartAt; patch.salesEndAt = form.salesEndAt;
  }
  return patch;
}

/** Client-side validation of the event form; returns { field: message }. */
export function validateEventForm(f) {
  const err = {};
  if (!String(f.name || '').trim()) err.name = 'Vui lòng nhập tên sự kiện.';
  const s = Date.parse(f.startsAt), en = Date.parse(f.endsAt);
  if (!Number.isFinite(s)) err.startsAt = 'Chọn thời gian bắt đầu.';
  if (!Number.isFinite(en)) err.endsAt = 'Chọn thời gian kết thúc.';
  else if (Number.isFinite(s) && en <= s) err.endsAt = 'Thời gian kết thúc phải sau thời gian bắt đầu.';
  if (f.salesStartAt || f.salesEndAt) {
    const a = Date.parse(f.salesStartAt), b = Date.parse(f.salesEndAt);
    if (!Number.isFinite(a) || !Number.isFinite(b)) err.salesEndAt = 'Nhập đủ cả giờ mở bán và giờ đóng bán, hoặc để trống cả hai.';
    else if (b <= a) err.salesEndAt = 'Giờ đóng bán phải sau giờ mở bán.';
    else if (Number.isFinite(en) && b > en) err.salesEndAt = 'Giờ đóng bán không được sau giờ kết thúc sự kiện.';
  }
  return err;
}

/**
 * Quota change preview for the "Thêm slot" dialog. mode 'add' adds the typed amount, 'set' sets the new total.
 * Returns { quota, error }; the server re-checks everything under a row lock (floor = issued + held).
 */
export function planQuotaChange(type, mode, raw) {
  const n = Number(String(raw ?? '').trim());
  if (!String(raw ?? '').trim() || !Number.isInteger(n)) return { quota: null, error: 'Nhập một số nguyên.' };
  const quota = mode === 'add' ? type.quota + n : n;
  const committed = Math.max(0, type.quota - type.remaining); // issued + currently held
  if (mode === 'add' && n < 1) return { quota, error: 'Số slot thêm phải từ 1.' };
  if (quota < 1) return { quota, error: 'Tổng số vé phải từ 1.' };
  if (quota < committed) return { quota, error: 'Tổng số vé không được thấp hơn ' + committed + ' (vé đã phát hành hoặc đang giữ chỗ).' };
  if (type.bundleSize > quota) return { quota, error: 'Tổng số vé không được nhỏ hơn số vé mỗi gói.' };
  if (quota === type.quota) return { quota, error: 'Tổng số vé không thay đổi.' };
  return { quota, error: '' };
}
