// Pure helpers for the buy wave (no React). The server decides; the client only translates its answers.
export const MAX_HELD_TICKETS = 10; // physical tickets one account may hold unpaid at once (server rule)

export function apiError(failure) {
  const r = failure?.response;
  return { status: r?.status ?? 0, code: r?.data?.code || '', message: r?.data?.message || (r ? '' : failure?.message) || '', network: !r };
}

const COUPON_REASONS = {
  'unknown code': 'Mã giảm giá không tồn tại.',
  'this coupon is no longer active': 'Mã giảm giá này đã bị vô hiệu hóa.',
  'this coupon does not apply to the selected ticket': 'Mã giảm giá không áp dụng cho loại vé đang chọn.',
  'this coupon is not valid yet': 'Mã giảm giá chưa đến thời gian có hiệu lực.',
  'this coupon has expired': 'Mã giảm giá đã hết hạn.',
  'this coupon has been fully redeemed': 'Mã giảm giá đã hết lượt sử dụng.',
};

/** A 400 COUPON_INVALID is a coupon problem (not a failed quote). Returns the Vietnamese text or null. */
export function couponProblem(failure) {
  const e = apiError(failure);
  if (e.code !== 'COUPON_INVALID' && !/^Coupon cannot be used/i.test(e.message)) return null;
  const reason = e.message.replace(/^Coupon cannot be used:\s*/i, '').trim().toLowerCase();
  return COUPON_REASONS[reason] || 'Mã giảm giá không hợp lệ.';
}

export function quoteMessage(failure) {
  const e = apiError(failure);
  if (e.network) return 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.';
  if (/not open for sales/i.test(e.message)) return 'Sự kiện chưa mở bán, đã đóng bán hoặc đã kết thúc.';
  if (e.status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau ít giây.';
  if (e.status === 404) return 'Loại vé này không còn tồn tại.';
  return e.message || 'Chưa lấy được báo giá từ máy chủ.';
}

/** Reservation / waitlist errors. `verify` = email not verified (403). */
export function reserveMessage(failure, waitlist = false) {
  const e = apiError(failure);
  const out = { text: '', verify: false, soldOut: false, login: false };
  if (e.network) out.text = 'Không kết nối được máy chủ. Đơn chưa được tạo, hãy kiểm tra mạng rồi thử lại.';
  else if (e.status === 401) { out.login = true; out.text = 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'; }
  else if (e.status === 403) { out.verify = true; out.text = 'Tài khoản chưa xác minh email nên chưa thể đặt vé. Hãy xác minh email rồi thử lại.'; }
  else if (e.status === 429) out.text = /too many unpaid|limit \d+/i.test(e.message)
    ? `Bạn đang giữ tối đa ${MAX_HELD_TICKETS} vé chưa thanh toán. Hãy thanh toán hoặc hủy đơn đang giữ trước khi đặt thêm.`
    : 'Bạn thao tác quá nhanh. Vui lòng thử lại sau ít giây.';
  else if (e.status === 409) { out.soldOut = !waitlist; out.text = e.message || (waitlist ? 'Bạn đã có trong danh sách chờ của loại vé này.' : 'Loại vé vừa hết hoặc không đủ số lượng. Bạn có thể vào danh sách chờ.'); }
  else if (e.status === 503) out.text = 'Hệ thống đang bận, đơn chưa được tạo. Vui lòng thử lại sau ít phút.';
  else if (couponProblem(failure)) out.text = couponProblem(failure);
  else out.text = e.message || 'Không thực hiện được. Vui lòng thử lại.';
  return out;
}

/** Server-clock offset so the countdown follows the server, not this device. */
export function clockOffset(serverTime, requestedAt, receivedAt) {
  const s = Date.parse(serverTime);
  return Number.isFinite(s) ? s - Math.round((requestedAt + receivedAt) / 2) : 0;
}

/** Order status (server enum) -> buyer wording + tone. Unknown never reads as success. */
export const ORDER = {
  HELD: { tone: 'info', icon: 'clock', title: 'Đang giữ chỗ cho bạn', text: 'Hoàn tất thanh toán trước khi hết giờ để giữ vé.' },
  PAYMENT_PENDING: { tone: 'warning', icon: 'refresh', title: 'Thanh toán đang được xử lý', text: 'Chưa có kết quả cuối cùng. Đừng thanh toán lại; chỗ của bạn vẫn được giữ.' },
  AWAITING_ISSUANCE: { tone: 'info', icon: 'refresh', title: 'Đã nhận thanh toán, đang phát hành vé', text: 'Vé sẽ xuất hiện trong "Vé của tôi" sau ít giây. Đơn này không thể hủy.' },
  FULFILLED: { tone: 'success', icon: 'check', title: 'Vé đã được phát hành', text: 'Mã QR của từng vé có trong "Vé của tôi".' },
  CANCELLED: { tone: 'neutral', icon: 'ban', title: 'Đơn đã bị hủy', text: 'Chỗ giữ đã được trả lại. Bạn có thể đặt vé mới.' },
  EXPIRED_UNRELEASED: { tone: 'warning', icon: 'clock', title: 'Đã hết thời gian giữ chỗ', text: 'Chỗ sẽ được trả lại cho người khác. Hãy quay lại sự kiện để đặt vé mới.' },
  REFUND_REQUIRED_UNRELEASED: { tone: 'warning', icon: 'alert', title: 'Đơn cần hoàn tiền', text: 'Đơn không thể thực hiện. Khoản đã thanh toán sẽ được hoàn lại theo quy trình hoàn tiền; bạn không cần thanh toán lại.' },
};
export const orderInfo = (status) => ORDER[status] || { tone: 'neutral', icon: 'info', title: 'Đơn đang được kiểm tra', text: 'Chưa xác định được trạng thái đơn. Hãy tải lại.' };
export const POLL_STATUSES = new Set(['PAYMENT_PENDING', 'AWAITING_ISSUANCE']);

export function newKey() { return globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(16).slice(2)}`; }

/** Where "Xem vé của tôi" goes after a paid order: straight into the ticket when the order has exactly one, else the list. */
export function purchasedTicketsLink(tickets) {
  const issued = (tickets || []).filter((x) => x?.ticketId && (!x.status || x.status === 'ISSUED'));
  return issued.length === 1 ? `/me/tickets/${encodeURIComponent(issued[0].ticketId)}` : '/me/tickets';
}
