// Pure helpers for the customer ticket pages (no React, unit-tested with node --test).

/** Vietnamese explanation per server `unavailableReasonCode` (CUS-03). Server flags stay the authority. */
export const REASON_TEXT = {
  NOT_ISSUED: 'Vé chưa được phát hành.',
  TRANSFERRED: 'Vé đã chuyển nhượng cho người khác.',
  CANCELLED: 'Vé đã bị hủy.',
  VOIDED: 'Vé đã bị vô hiệu hóa.',
  REFUNDED: 'Vé đã được hoàn tiền.',
  EVENT_CANCELLED: 'Sự kiện đã bị hủy.',
  REFUND_IN_PROGRESS: 'Vé đang trong quá trình hoàn tiền.',
  ALREADY_USED: 'Vé đã được sử dụng để vào cổng.',
  USAGE_UNCERTAIN: 'Chưa thể chuyển nhượng hoặc hoàn tiền: sự kiện đã có cổng soát vé nên hệ thống chưa chứng minh được vé chưa dùng (lượt quét ngoại tuyến có thể chưa được đồng bộ). Hãy liên hệ ban tổ chức.',
  TRANSFER_CLOSED: 'Đã quá hạn chuyển nhượng vé này.',
  TRANSFER_LIMIT: 'Vé đã đạt số lần chuyển nhượng tối đa.',
  TRANSFERS_DISABLED: 'Sự kiện không cho phép chuyển nhượng vé.',
  SELF_TRANSFER: 'Không thể chuyển nhượng vé cho chính bạn.',
  TRANSFER_NOT_ALLOWED: 'Không thể chuyển nhượng vé này.',
};
const TRANSFER_REASONS = new Set(['TRANSFER_CLOSED', 'TRANSFER_LIMIT', 'TRANSFERS_DISABLED', 'TRANSFER_NOT_ALLOWED']);
/** Reasons that block only the transfer while the QR is still shown. */
const TRANSFER_ONLY_BLOCKS = new Set([...TRANSFER_REASONS, 'ALREADY_USED', 'USAGE_UNCERTAIN']);

export function reasonText(code) { return code ? (REASON_TEXT[code] ?? null) : null; }
/** The reason explains why the QR is hidden (not merely why transfer is closed). */
export function qrReasonText(ticket) {
  const code = ticket?.unavailableReasonCode;
  if (!code || TRANSFER_REASONS.has(code)) return null;
  return reasonText(code);
}
export function transferReasonText(ticket) {
  const code = ticket?.unavailableReasonCode;
  return code && TRANSFER_ONLY_BLOCKS.has(code) ? reasonText(code) : null;
}

const ms = (v) => { const t = v ? Date.parse(v) : NaN; return Number.isNaN(t) ? null : t; };

/** Is the event over (by server data only)? Falls back to the ticket validity window when event info is missing. */
export function isPast(ticket, now = Date.now()) {
  const end = ms(ticket?.event?.endsAt) ?? ms(ticket?.event?.startsAt) ?? ms(ticket?.validUntil);
  return end != null && end < now;
}

/** Key into TICKET_STATES (ui/extraLogic). Visual state only; actions use the server flags. */
export function ticketVisualState(ticket, now = Date.now()) {
  const reason = ticket?.unavailableReasonCode;
  switch (ticket?.status) {
    case 'USED': return 'USED';
    case 'TRANSFERRED': return 'TRANSFERRED';
    case 'CANCELLED': case 'VOID': case 'REFUNDED': return 'CANCELLED';
    default: break;
  }
  if (reason === 'ALREADY_USED') return 'USED';
  if (reason === 'REFUND_IN_PROGRESS') return 'REFUND_PROTECTED';
  if (reason === 'EVENT_CANCELLED' || ticket?.event?.status === 'CANCELLED') return 'CANCELLED';
  // The server flag wins: a ticket the server still lets you display is not shown as expired.
  if (ticket?.status === 'ISSUED' && ticket?.canDisplayQr !== true && isPast(ticket, now)) return 'EXPIRED';
  return 'ISSUED';
}

/** "Sắp tới" = still usable and the event has not ended (CUS-02). */
export function isUpcoming(ticket, now = Date.now()) { return ticketVisualState(ticket, now) === 'ISSUED'; }

export function shortId(id) { return id ? String(id).replace(/-/g, '').slice(0, 8).toUpperCase() : '—'; }

export function eventTitle(ticket) { return ticket?.event?.name || `Sự kiện ${shortId(ticket?.eventId)}`; }

/** Sort: upcoming by event start ascending; others by start descending. Same start: the most recently issued ticket first. */
export function sortTickets(list, upcoming) {
  const start = (t) => ms(t.event?.startsAt) ?? ms(t.validFrom) ?? 0;
  const issued = (t) => ms(t.issuedAt) ?? 0;
  return [...list].sort((a, b) => (upcoming ? start(a) - start(b) : start(b) - start(a)) || issued(b) - issued(a));
}

export const WAITLIST_ACTIVE = new Set(['WAITING', 'OFFERED']);
export function waitlistGroups(entries, now = Date.now()) {
  const list = Array.isArray(entries) ? entries : [];
  const live = (e) => WAITLIST_ACTIVE.has(e.status) && !(e.status === 'OFFERED' && ms(e.offerExpiresAt) != null && ms(e.offerExpiresAt) <= now);
  return {
    offers: list.filter((e) => e.status === 'OFFERED' && live(e)),
    waiting: list.filter((e) => e.status === 'WAITING'),
    ended: list.filter((e) => !live(e) && e.status !== 'WAITING'),
  };
}

export const TRANSFER_ERRORS = {
  SELF_TRANSFER: 'Không thể chuyển nhượng vé cho chính bạn.',
  TRANSFER_LIMIT: 'Vé đã đạt số lần chuyển nhượng tối đa.',
  TRANSFER_CLOSED: 'Đã quá hạn chuyển nhượng vé.',
  TRANSFERS_DISABLED: 'Sự kiện không cho phép chuyển nhượng.',
  NOT_ISSUED: 'Chỉ có thể chuyển nhượng vé đã phát hành.',
  EVENT_CANCELLED: 'Sự kiện đã bị hủy nên không thể chuyển nhượng.',
  ALREADY_USED: 'Vé đã được dùng để vào cổng.',
  USAGE_UNCERTAIN: REASON_TEXT.USAGE_UNCERTAIN,
  REFUND_IN_PROGRESS: 'Vé đang hoàn tiền nên không thể thao tác.',
};

export function isEmailNotVerifiedError(err, user = null) {
  if (err?.response?.status !== 403) return false;
  const code = err?.response?.data?.code;
  const msg = String(err?.response?.data?.message || '');
  if (code === 'EMAIL_NOT_VERIFIED' || /verif|xác minh/i.test(msg)) return true;
  if (user?.emailVerified === true) return false;
  return true;
}

/** Server message first (it is authoritative); known `code` gives a clearer sentence. */
export function apiErrorText(err, fallback = 'Có lỗi xảy ra. Vui lòng thử lại.', user = null) {
  const code = err?.response?.data?.code;
  if (isEmailNotVerifiedError(err, user)) return 'Cần xác minh email của tài khoản trước. Vào Hồ sơ để gửi lại email xác minh.';
  if (err?.response?.status === 403) return err?.response?.data?.message || 'Bạn không có quyền thực hiện thao tác này.';
  if (err?.response?.status === 429) return 'Bạn thao tác quá nhanh. Hãy chờ một lúc rồi thử lại.';
  if (!err?.response && (err?.code === 'ERR_NETWORK' || err?.message === 'Network Error')) return 'Không có kết nối mạng. Hãy thử lại khi đã có mạng.';
  return (code && TRANSFER_ERRORS[code]) || err?.response?.data?.message || err?.message || fallback;
}
export function apiErrorCode(err) { return err?.response?.data?.code || null; }
export function isEmail(v) { return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(String(v || '').trim()); }
