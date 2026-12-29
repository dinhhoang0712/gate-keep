// Buyer-facing payment presentation. The server's `statusDetail` is the only authority; browser return parameters and the
// provider's raw/internal messages (`failureReason`) are never shown to a buyer.

export const BUYER_DETAIL = {
  AWAITING_PAYMENT: { title: 'Đang chờ bạn thanh toán', tone: 'info', message: 'Hoàn tất thanh toán trên cổng VNPay. Hệ thống sẽ tự động xác nhận khi nhận được kết quả.' },
  UNDER_REVIEW: { title: 'Giao dịch đang được xác minh', tone: 'warning', message: 'Chưa có kết quả cuối cùng từ cổng thanh toán. Chỗ của bạn vẫn được giữ trong lúc hệ thống đối soát, vui lòng không thanh toán lại. Bạn có thể kiểm tra lại sau ít phút.' },
  PAID: { title: 'Thanh toán thành công', tone: 'success', message: 'Máy chủ đã xác nhận thanh toán. Vé sẽ sẵn sàng sau khi được phát hành.' },
  FAILED: { title: 'Thanh toán không thành công', tone: 'error', message: 'Giao dịch này không thành công. Bạn không bị trừ tiền cho giao dịch này. Bạn có thể quay lại sự kiện để đặt vé mới.' },
  REFUND_PENDING: { title: 'Giao dịch đang chờ hoàn tiền', tone: 'warning', message: 'Khoản thanh toán chưa thể dùng để phát hành vé và sẽ được hoàn lại theo quy trình hoàn tiền. Bạn không cần thanh toán lại.' },
  REFUND_PROCESSING: { title: 'Đang xử lý hoàn tiền', tone: 'warning', message: 'Yêu cầu hoàn tiền đang được xử lý và chờ cổng thanh toán xác nhận. Vé liên quan tạm thời không dùng được.' },
  REFUNDED: { title: 'Giao dịch đã được hoàn tiền', tone: 'success', message: 'Khoản thanh toán đã được hoàn lại. Vé liên quan không còn hiệu lực.' },
};

const FROM_STATUS = { PENDING: 'AWAITING_PAYMENT', COMPLETED: 'PAID', FAILED: 'FAILED', REFUND_REQUIRED: 'REFUND_PENDING', REFUNDED: 'REFUNDED' };

/** Server value when present and known; otherwise derived from the payment status (older servers). Unknown input never reads as success. */
export function buyerDetailKey(payment) {
  if (payment?.statusDetail && BUYER_DETAIL[payment.statusDetail]) return payment.statusDetail;
  return FROM_STATUS[payment?.status] || 'UNDER_REVIEW';
}

export const buyerDetail = (payment) => BUYER_DETAIL[buyerDetailKey(payment)];

/** Under review and refund states keep protecting the order: the buyer must not start a second payment. */
export const blocksNewPayment = (payment) => ['AWAITING_PAYMENT', 'UNDER_REVIEW', 'PAID', 'REFUND_PENDING', 'REFUND_PROCESSING', 'REFUNDED'].includes(buyerDetailKey(payment));

export const METHOD_LABELS = {
  VNPAY: 'VNPay (thẻ, QR, ngân hàng)',
  MOCK: 'Thanh toán mô phỏng (chỉ dùng để kiểm thử)',
  FREE: 'Miễn phí',
};
export const MOCK_NOTICE = 'Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật.';
export const methodLabel = (code) => METHOD_LABELS[code] || code || 'Chưa xác định';

/** Capabilities exactly as the server returned them; VNPay stays first (primary customer-facing method). */
export function normalizeMethods(capabilities) {
  const methods = Array.isArray(capabilities?.methods) ? capabilities.methods.filter((m) => m && (m.code === 'VNPAY' || m.code === 'MOCK')) : [];
  return methods.sort((a, b) => (a.code === b.code ? 0 : a.code === 'VNPAY' ? -1 : 1));
}

/** A friendly message for a failed create-payment call; never the raw server text. */
export function createPaymentMessage(failure) {
  const status = failure?.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403) return 'Tài khoản của bạn không được dùng phương thức thanh toán này.';
  if (status === 404) return 'Không tìm thấy đơn đặt chỗ của bạn.';
  if (status === 409) return 'Phương thức thanh toán này hiện không khả dụng hoặc đơn đã có giao dịch khác. Hãy kiểm tra lại giao dịch trước khi thử tiếp.';
  if (status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau ít giây.';
  if (status === 400) return 'Yêu cầu thanh toán không hợp lệ. Vui lòng tải lại trang và thử lại.';
  return 'Chưa xác nhận được thanh toán. Kiểm tra lại giao dịch trước khi đặt vé khác.';
}
