// Vietnamese labels for admin enums. Unknown values fall back to the raw code (never hidden).
export const label = (map, value) => map[value] || value || 'Chưa ghi nhận';

export const ROLE = { USER: 'Khách hàng', ORGANIZER: 'Nhà tổ chức', ADMIN: 'Quản trị viên' };
export const EVENT_STATUS = { DRAFT: 'Nháp', PUBLISHED: 'Đang mở bán', CANCELLED: 'Đã hủy', COMPLETED: 'Đã kết thúc' };
export const EVENT_TONE = { DRAFT: ['neutral', 'edit'], PUBLISHED: ['success', 'check'], CANCELLED: ['danger', 'ban'], COMPLETED: ['neutral', 'clock'] };
export const CATEGORY = { MUSIC: 'Âm nhạc', SPORTS: 'Thể thao', SEMINAR: 'Hội thảo', ARTS: 'Nghệ thuật', COMMUNITY: 'Cộng đồng', OTHER: 'Khác' };

export const PAY_STATUS = { PENDING: 'Đang chờ thanh toán', COMPLETED: 'Thanh toán thành công', FAILED: 'Thanh toán thất bại', REFUND_REQUIRED: 'Chờ hoàn tiền', REFUNDED: 'Đã hoàn tiền' };
export const PAY_STATUS_ICON = { PENDING: ['warning', 'clock'], COMPLETED: ['success', 'check'], FAILED: ['danger', 'x'], REFUND_REQUIRED: ['warning', 'alert'], REFUNDED: ['info', 'undo'] };
export const PROVIDER = { VNPAY: 'VNPay (lịch sử)', MOCK: 'Thanh toán thử nghiệm', FREE: 'Miễn phí' };
export const ENVIRONMENT = { VNPAY_SANDBOX: 'VNPay Sandbox', VNPAY_PRODUCTION: 'VNPay thật (lịch sử)', MOCK_SIMULATED: 'Thanh toán thử nghiệm', FREE: 'Miễn phí', UNKNOWN_LEGACY: 'Chưa rõ (dữ liệu cũ)' };
export const REFUND_STATE = { NONE: 'Chưa hoàn tiền', CLAIMED: 'Đã tiếp nhận yêu cầu', SUBMITTING: 'Đang gửi VNPay', UNCONFIRMED: 'Chờ VNPay xác nhận', CONFIRMED: 'Đã hoàn tiền', REJECTED: 'VNPay từ chối' };
export const RECONCILIATION = { NOT_REQUIRED: 'Không cần đối soát', SCHEDULED: 'Đã lên lịch', CLAIMED: 'Đang đối soát', UNRESOLVED: 'Chưa xác định', RESOLVED: 'Đã xong' };
export const CASE_TYPE = {
  UNRESOLVED_COLLECTION: 'Chưa xác định kết quả thu tiền', POSSIBLE_CAPTURE_AMBIGUOUS: 'Có thể đã bị trừ tiền', AMOUNT_MISMATCH_CAPTURED: 'Số tiền không khớp',
  REFUND_REQUIRED_OBLIGATION: 'Nghĩa vụ hoàn tiền', CAPTURE_ON_CANCELLED_EVENT_ISSUED: 'Sự kiện hủy, vé đã phát hành', REFUND_REJECTED: 'VNPay từ chối hoàn tiền', REFUND_UNCONFIRMED: 'Hoàn tiền chưa được xác nhận',
};
export const CASE_STATE = { OPEN: 'Mới mở', ACKNOWLEDGED: 'Đã tiếp nhận', ACTION_RECORDED: 'Đã ghi hành động', CLOSED: 'Đã đóng' };
export const CASE_STATE_TONE = { OPEN: ['danger', 'alert'], ACKNOWLEDGED: ['warning', 'check'], ACTION_RECORDED: ['info', 'edit'], CLOSED: ['neutral', 'check'] };
export const SEVERITY = { HIGH: 'Cao', MEDIUM: 'Trung bình' };
export const DISPOSITION = {
  RECORD_ACTION: 'Ghi nhận hành động', RECHECK_PROVIDER: 'Yêu cầu đối soát lại với nhà cung cấp', NON_FINANCIAL_CLOSE: 'Đóng (giao dịch thử nghiệm, không có tiền thật)',
  EXTERNAL_REFUND_RECORDED: 'Ghi nhận hoàn tiền ngoài hệ thống', ACKNOWLEDGE: 'Tiếp nhận', SYSTEM_OPENED: 'Hệ thống mở hồ sơ', AUTHORIZE_REFUND_RESUBMISSION: 'Cho phép gửi lại yêu cầu hoàn tiền',
};
export const DISPOSITION_HELP = {
  RECORD_ACTION: 'Ghi lại việc đã làm (ví dụ liên hệ nhà cung cấp). Không đóng hồ sơ.',
  RECHECK_PROVIDER: 'Yêu cầu hệ thống tra cứu lại với nhà cung cấp.',
  NON_FINANCIAL_CLOSE: 'Chỉ dùng cho giao dịch thử nghiệm: đóng hồ sơ vì không có tiền thật.',
  EXTERNAL_REFUND_RECORDED: 'Đã hoàn tiền ngoài hệ thống. Cần bằng chứng; hệ thống không tự đánh dấu "Đã hoàn tiền".',
};

export const DESIGNATION_STATE = { GRANTED: 'Đã chỉ định', ACTIVE: 'Đang hoạt động', REVOKED: 'Đã thu hồi', EXPIRED: 'Đã hết hạn', CLOSED: 'Đã đóng' };
export const DESIGNATION_TONE = { GRANTED: ['info', 'clock'], ACTIVE: ['success', 'check'], REVOKED: ['danger', 'ban'], EXPIRED: ['warning', 'clock'], CLOSED: ['neutral', 'lock'] };
export const RESOLUTION = { UNRESOLVED: 'Chưa giải quyết', RECONCILED: 'Đã đối chiếu (E1)', CESSATION: 'Chấm dứt bởi người vận hành (E2)' };
export const EVIDENCE = { E1: 'E1 - Đồng bộ đóng đã được xác nhận đủ', E2: 'E2 - Người vận hành chấm dứt (có tham chiếu)' };
export const LOCAL_DECISION = { PROVISIONAL_ADMIT: 'Tạm thời: cho vào', PROVISIONAL_DENY: 'Tạm thời: từ chối', NO_DECISION: 'Chưa có quyết định' };
export const SYNC_KIND = { ADMISSION: 'Quét vào cổng', OBSERVATION: 'Quan sát' };

export const DEVICE_SCOPE = { global: 'Mọi sự kiện', event: 'Một sự kiện' };

export const PAGE_SIZE = 10;

// Short labels for chart axes (long labels overlap at 360px).
export const PAY_STATUS_SHORT = { PENDING: 'Chờ TT', COMPLETED: 'Thành công', FAILED: 'Thất bại', REFUND_REQUIRED: 'Chờ hoàn', REFUNDED: 'Đã hoàn' };
export const DESIGNATION_SHORT = { GRANTED: 'Chỉ định', ACTIVE: 'Hoạt động', REVOKED: 'Thu hồi', EXPIRED: 'Hết hạn', CLOSED: 'Đã đóng' };
export const EVENT_SHORT = { DRAFT: 'Nháp', PUBLISHED: 'Mở bán', CANCELLED: 'Đã hủy', COMPLETED: 'Kết thúc' };
