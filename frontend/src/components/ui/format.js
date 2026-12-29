// Pure presentation helpers shared by Money, DateTime, StatusChip and the shells (unit-tested, no React).
export const DISPLAY_TIME_ZONE = 'Asia/Ho_Chi_Minh';
const NBSP = ' ';

const numberFormat = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });

/**
 * DEC-M11: API money fields (priceCents, *Cents) are 1/100 of a dong. Display = value / 100,
 * formatted by this single function: "1.250.000 ₫". Zero is "Miễn phí" ONLY when freeLabel is requested
 * (free ticket types); otherwise "0 ₫". Invalid input => '' (never a made-up number).
 */
export function formatMoney(cents, { freeLabel = false } = {}) {
  if (cents === null || cents === undefined || cents === '') return '';
  const value = Number(cents);
  if (!Number.isFinite(value)) return '';
  const vnd = value / 100;
  if (vnd === 0 && freeLabel) return 'Miễn phí';
  return `${numberFormat.format(vnd)}${NBSP}₫`;
}

function toDate(value) {
  if (value === null || value === undefined || value === '') return null;
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

function parts(date, options) {
  const out = {};
  for (const part of new Intl.DateTimeFormat('vi-VN', { timeZone: DISPLAY_TIME_ZONE, hourCycle: 'h23', ...options }).formatToParts(date)) out[part.type] = part.value;
  return out;
}

/** "01/12/2030" in Asia/Ho_Chi_Minh. */
export function formatDate(value) {
  const date = toDate(value);
  if (!date) return '';
  const p = parts(date, { day: '2-digit', month: '2-digit', year: 'numeric' });
  return `${p.day}/${p.month}/${p.year}`;
}

/** "18:00" in Asia/Ho_Chi_Minh. */
export function formatTime(value) {
  const date = toDate(value);
  if (!date) return '';
  const p = parts(date, { hour: '2-digit', minute: '2-digit' });
  return `${p.hour}:${p.minute}`;
}

/** Wireframe convention (phase-03 §5): "18:00, 01/12/2030". UTC ISO-8601 in, ICT out. */
export function formatDateTime(value) {
  const date = toDate(value);
  return date ? `${formatTime(date)}, ${formatDate(date)}` : '';
}

export function formatDateRange(start, end) {
  const a = toDate(start);
  const b = toDate(end);
  if (!a) return '';
  if (!b) return formatDateTime(a);
  return formatDate(a) === formatDate(b)
    ? `${formatTime(a)} – ${formatTime(b)}, ${formatDate(a)}`
    : `${formatDateTime(a)} – ${formatDateTime(b)}`;
}

/** Tones map 1:1 to the semantic tokens; `icon` names exist in icons.jsx so status is never colour-only. */
export const TONES = ['neutral', 'brand', 'success', 'warning', 'danger', 'info'];

const s = (label, tone, icon) => ({ label, tone, icon });

// Phase-03 §5 label table. Offline outcomes are ALWAYS provisional wording (no "Đã vào" for local decisions).
export const STATUS_MAP = {
  event: {
    DRAFT: s('Nháp', 'neutral', 'edit'), PUBLISHED: s('Đang mở bán', 'success', 'dot'),
    CANCELLED: s('Đã hủy', 'danger', 'ban'), ENDED: s('Đã kết thúc', 'neutral', 'clock'),
    COMPLETED: s('Đã kết thúc', 'neutral', 'clock'),
  },
  ticket: {
    RESERVED: s('Đang giữ chỗ', 'warning', 'clock'), ISSUED: s('Hợp lệ', 'success', 'check'),
    VOID: s('Đã vô hiệu', 'danger', 'ban'), REFUNDED: s('Đã hoàn tiền', 'info', 'undo'),
    TRANSFERRED: s('Đã chuyển nhượng', 'info', 'swap'), CANCELLED: s('Đã hủy', 'danger', 'ban'),
  },
  payment: {
    AWAITING_PAYMENT: s('Chờ thanh toán', 'warning', 'clock'), UNDER_REVIEW: s('Đang đối soát', 'warning', 'alert'),
    PAID: s('Đã thanh toán', 'success', 'check'), FAILED: s('Thất bại', 'danger', 'x'),
    REFUND_PENDING: s('Chờ hoàn tiền', 'warning', 'clock'), REFUND_PROCESSING: s('Đang hoàn tiền', 'info', 'clock'),
    REFUNDED: s('Đã hoàn tiền', 'info', 'undo'),
  },
  waitlist: {
    WAITING: s('Đang chờ', 'neutral', 'clock'), OFFERED: s('Có lời mời', 'brand', 'star'),
    CONVERTED: s('Đã đặt chỗ', 'success', 'check'), EXPIRED: s('Hết hạn', 'neutral', 'ban'), CANCELLED: s('Đã hủy', 'neutral', 'ban'),
  },
  email: {
    PENDING: s('Đang chờ', 'neutral', 'clock'), SENT: s('Đã gửi', 'success', 'check'), FAILED: s('Gửi lỗi', 'danger', 'x'),
    UNKNOWN: s('Chưa rõ', 'neutral', 'help'), SKIPPED: s('Bỏ qua', 'neutral', 'minus'),
  },
  device: {
    ACTIVE: s('Đang hoạt động', 'success', 'check'), REVOKED: s('Đã thu hồi', 'danger', 'ban'),
  },
  account: {
    ACTIVE: s('Hoạt động', 'success', 'check'), LOCKED: s('Đã khóa', 'danger', 'lock'),
  },
  checkin: {
    ACCEPTED: s('Máy chủ xác nhận: cho vào', 'success', 'check'),
    PROVISIONAL_ADMIT: s('Tạm thời: cho vào', 'warning', 'clock'),
    PROVISIONAL_DENY: s('Tạm thời: từ chối', 'warning', 'alert'),
  },
};

/** Never throws; unknown values degrade to a neutral chip that shows the raw code (admin-debuggable). */
export function statusInfo(domain, value) {
  const hit = STATUS_MAP[domain]?.[value];
  if (hit) return hit;
  return { label: value ? String(value) : 'Không xác định', tone: 'neutral', icon: 'help' };
}
