// Pure helpers for the public pages (unit-tested in tests/pub.test.mjs). No React, no network.
import { imageUrl } from '../../utils/eventPresentation.js';

export const CATEGORIES = [
  ['MUSIC', 'Âm nhạc'], ['SPORTS', 'Thể thao'], ['SEMINAR', 'Hội thảo'],
  ['ARTS', 'Nghệ thuật & điện ảnh'], ['COMMUNITY', 'Cộng đồng'], ['OTHER', 'Khác'],
];
const CATEGORY_IDS = new Set(CATEGORIES.map(([id]) => id));
export const categoryName = (id) => CATEGORIES.find(([c]) => c === id)?.[1] || '';
export const PAGE_SIZE = 12;
export const MAX_QUERY = 100;
export const MAX_HELD_TICKETS = 10;

const posInt = (v, fallback, max = 1e9) => (/^\d+$/.test(String(v ?? '')) && Number(v) >= 1 ? Math.min(Number(v), max) : fallback);

/** URL is the single source of truth. page is 1-based in the URL. */
export function parseDiscovery(params) {
  const raw = params.get('q') || '';
  const category = params.get('category') || '';
  return {
    q: raw.trim().slice(0, MAX_QUERY),
    qTooLong: raw.trim().length > MAX_QUERY,
    category: CATEGORY_IDS.has(category) ? category : '',
    page: posInt(params.get('page'), 1),
  };
}

export function buildDiscoveryParams(current, changes, { resetPage = false } = {}) {
  const next = new URLSearchParams(current);
  Object.entries(changes).forEach(([k, v]) => {
    if (v === '' || v == null || (k === 'page' && Number(v) <= 1)) next.delete(k); else next.set(k, String(v));
  });
  if (resetPage) next.delete('page');
  return next;
}

/** Card props from a server EventResponse. Price only when the server sent minPriceCents. */
export function cardProps(e, baseUrl = '') {
  return {
    title: e.name, startsAt: e.startsAt, endsAt: e.endsAt, venue: e.venue, status: e.status, salesStartAt: e.salesStartAt,
    category: categoryName(e.category) || undefined,
    bannerUrl: imageUrl(e.bannerUrl, 'thumbnail', baseUrl) || null,
    fromPriceCents: typeof e.minPriceCents === 'number' ? e.minPriceCents : null,
    to: `/events/${encodeURIComponent(e.eventId)}`,
  };
}

/** Sale window state from server dates. onSale => the buy panel may be used. */
export function saleWindow(event, now = Date.now()) {
  if (!event) return { key: 'unknown', onSale: false };
  if (event.status === 'CANCELLED') return { key: 'cancelled', label: 'Đã hủy', tone: 'danger', icon: 'ban', onSale: false };
  const ms = (v) => { const t = v ? Date.parse(v) : NaN; return Number.isFinite(t) ? t : null; };
  const end = ms(event.endsAt); const s = ms(event.salesStartAt); const e = ms(event.salesEndAt);
  if (event.status === 'COMPLETED' || (end !== null && end <= now)) return { key: 'ended', label: 'Đã kết thúc', tone: 'neutral', icon: 'clock', onSale: false };
  if (s !== null && now < s) return { key: 'upcoming', label: 'Sắp mở bán', tone: 'info', icon: 'clock', onSale: false, opensAt: event.salesStartAt };
  if (e !== null && now >= e) return { key: 'closed', label: 'Đã đóng bán', tone: 'warning', icon: 'ban', onSale: false };
  if (e !== null && e - now <= 72 * 3600 * 1000) return { key: 'closing', label: 'Sắp đóng bán', tone: 'warning', icon: 'clock', onSale: true, closesAt: event.salesEndAt };
  return { key: 'open', label: 'Đang mở bán', tone: 'success', icon: 'check', onSale: true };
}

const COUPON = {
  'unknown code': 'Mã giảm giá không tồn tại hoặc không hợp lệ.',
  'this coupon is no longer active': 'Mã giảm giá này đã bị vô hiệu hóa.',
  'this coupon does not apply to the selected ticket': 'Mã giảm giá không áp dụng cho loại vé đang chọn.',
  'this coupon is not valid yet': 'Mã giảm giá chưa đến thời gian có hiệu lực.',
  'this coupon has expired': 'Mã giảm giá đã hết hạn sử dụng.',
  'this coupon has been fully redeemed': 'Mã giảm giá đã hết lượt sử dụng.',
};

/** Maps a failed quote/reservation/waitlist call to { message, kind }. Server `message` is kept when it is already readable. */
export function describeFailure(failure) {
  const raw = failure?.response?.data?.message || failure?.message || '';
  const status = failure?.response?.status;
  const code = failure?.response?.data?.code;
  const prefix = 'Coupon cannot be used: ';
  if (code === 'COUPON_INVALID' || raw.startsWith(prefix)) {
    const reason = raw.startsWith(prefix) ? raw.slice(prefix.length).trim().toLowerCase() : '';
    return { kind: 'coupon', message: COUPON[reason] || (/[à-ỹ]/i.test(raw) ? raw : 'Mã giảm giá không hợp lệ.') };
  }
  if (/is not open for sales/i.test(raw)) return { kind: 'sales', message: 'Sự kiện hiện chưa mở bán vé, đã đóng bán hoặc đã kết thúc.' };
  if (status === 429) {
    if (/too many unpaid reservations|limit \d+/i.test(raw)) return { kind: 'hold', message: `Bạn đang giữ tối đa ${MAX_HELD_TICKETS} vé chưa thanh toán. Hãy hoàn tất hoặc hủy bớt đơn giữ chỗ rồi thử lại.` };
    return { kind: 'rate', message: 'Bạn thao tác quá nhanh. Vui lòng thử lại sau ít phút.' };
  }
  if (status === 403) return { kind: 'verify', message: 'Tài khoản cần xác minh email trước khi giữ vé hoặc vào danh sách chờ. Kiểm tra hộp thư của bạn rồi thử lại.' };
  if (status === 503) return { kind: 'busy', message: 'Hệ thống đang bận, đơn của bạn chưa được tạo. Vui lòng thử lại sau ít phút.' };
  if (status === 409) return { kind: 'conflict', message: raw || 'Thao tác không còn phù hợp với trạng thái hiện tại. Hãy tải lại trang.' };
  if (!failure?.response) return { kind: 'network', message: 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.' };
  return { kind: 'other', message: raw || 'Đã xảy ra lỗi. Vui lòng thử lại.' };
}

/** Quote sanity: totals must be consistent integers, otherwise the purchase stays disabled. */
export function validQuote(q) {
  return !!q && [q.grossCents, q.discountCents, q.totalCents].every((v) => Number.isSafeInteger(v) && v >= 0) && q.totalCents === q.grossCents - q.discountCents;
}

/** Max selectable units for a ticket type given bundle size, hold cap and (when not waitlisting) stock. */
export function maxUnits(tt) {
  const bundle = Math.max(1, tt?.bundleSize || 1);
  return Math.max(1, Math.floor(MAX_HELD_TICKETS / bundle));
}
export const isSoldOut = (tt) => (tt?.remaining ?? 0) < Math.max(1, tt?.bundleSize || 1);
