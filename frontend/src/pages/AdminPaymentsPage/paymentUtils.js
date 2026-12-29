export const isUuid = (value) => /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
export const canRefund = (payment) => payment?.provider === 'VNPAY' && payment?.status === 'COMPLETED' && payment.amountCents > 0 && !['CLAIMED', 'SUBMITTING', 'UNCONFIRMED'].includes(payment.refundState);
export const REASON_MAX = 500;
export const reasonProblem = (value) => { const t = (value || '').trim(); return !t ? 'Cần nhập lý do hoàn tiền.' : t.length > REASON_MAX ? `Lý do tối đa ${REASON_MAX} ký tự.` : ''; };
export const money = (cents) => Number.isFinite(cents) ? new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', maximumFractionDigits: 2 }).format(cents / 100) : 'Chưa có dữ liệu';
export const dateTime = (value) => value && !Number.isNaN(Date.parse(value)) ? new Date(value).toLocaleString('vi-VN') : 'Chưa ghi nhận';
export const statusLabels = { PENDING: 'Đang chờ thanh toán', COMPLETED: 'Thanh toán thành công', FAILED: 'Thanh toán thất bại', REFUND_REQUIRED: 'Chờ hoàn tiền', REFUNDED: 'Đã hoàn tiền' };
export const environmentLabels = { VNPAY_SANDBOX: 'VNPay Sandbox', VNPAY_PRODUCTION: 'VNPay thật', MOCK_SIMULATED: 'Mô phỏng', FREE: 'Miễn phí', UNKNOWN_LEGACY: 'Chưa rõ (dữ liệu cũ)' };
export const refundStateLabels = { NONE: 'Chưa hoàn tiền', CLAIMED: 'Đã tiếp nhận yêu cầu', SUBMITTING: 'Đang gửi VNPay', UNCONFIRMED: 'Chờ VNPay xác nhận', CONFIRMED: 'Đã hoàn tiền', REJECTED: 'VNPay từ chối' };
export const reconciliationLabels = { NOT_REQUIRED: 'Không cần', SCHEDULED: 'Đã lên lịch', CLAIMED: 'Đang đối soát', UNRESOLVED: 'Chưa xác định', RESOLVED: 'Đã xong' };
export const caseTypeLabels = { UNRESOLVED_COLLECTION: 'Chưa xác định kết quả thu tiền', POSSIBLE_CAPTURE_AMBIGUOUS: 'Có thể đã bị trừ tiền', AMOUNT_MISMATCH_CAPTURED: 'Số tiền không khớp', REFUND_REQUIRED_OBLIGATION: 'Nghĩa vụ hoàn tiền', CAPTURE_ON_CANCELLED_EVENT_ISSUED: 'Sự kiện hủy, vé đã phát hành', REFUND_REJECTED: 'VNPay từ chối hoàn tiền', REFUND_UNCONFIRMED: 'Hoàn tiền chưa được xác nhận' };
export const caseStateLabels = { OPEN: 'Mới mở', ACKNOWLEDGED: 'Đã tiếp nhận', ACTION_RECORDED: 'Đã ghi hành động', CLOSED: 'Đã đóng' };
export const dispositionLabels = { RECORD_ACTION: 'Ghi nhận hành động', RECHECK_PROVIDER: 'Yêu cầu đối soát lại với VNPay', NON_FINANCIAL_CLOSE: 'Đóng (giao dịch mô phỏng, không có tiền thật)', EXTERNAL_REFUND_RECORDED: 'Ghi nhận hoàn tiền ngoài hệ thống', ACKNOWLEDGE: 'Tiếp nhận', SYSTEM_OPENED: 'Hệ thống mở case', AUTHORIZE_REFUND_RESUBMISSION: 'Cho phép gửi lại yêu cầu hoàn tiền' };
export const providerLabels = { VNPAY: 'VNPay', MOCK: 'Mock (mô phỏng)', FREE: 'Miễn phí' };

export const previewPayment = {
  paymentRequestId: '20251025-0000-4000-8000-000000000789',
  reservationId: '20251025-0000-4000-8000-000000000123',
  amountCents: 220000000, status: 'COMPLETED', provider: 'VNPAY',
  createdAt: '2025-10-25T08:40:00Z', completedAt: '2025-10-25T08:42:00Z',
  txnRef: 'EH202510251542', failureReason: null,
};

export function createPreviewService() {
  let payment = { ...previewPayment };
  return {
    lookup: async (id, _signal, kind = 'reservation') => {
      if (id.toLowerCase() !== (kind === 'payment' ? payment.paymentRequestId : payment.reservationId)) throw { response: { status: 404 } };
      return { ...payment };
    },
    refund: async (_id, reason) => { if (!reason || !reason.trim()) throw { response: { status: 400 } }; payment = { ...payment, status: 'REFUNDED' }; return { ...payment }; },
  };
}
