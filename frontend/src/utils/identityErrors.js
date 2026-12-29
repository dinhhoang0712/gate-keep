// Normalizes Identity-service failures into Vietnamese UI messages (the backend returns English text).
// Never exposes raw server text for the statuses below; validation details (400) are mapped by the callers.
const GENERIC = {
  400: 'Dữ liệu gửi lên không hợp lệ. Vui lòng kiểm tra lại.',
  401: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.',
  403: 'Bạn không có quyền thực hiện thao tác này.',
  404: 'Không tìm thấy dữ liệu yêu cầu.',
  409: 'Thao tác xung đột với trạng thái hiện tại của hệ thống.',
  423: 'Tài khoản đã bị khóa do đăng nhập sai quá nhiều lần hoặc bị quản trị viên khóa.',
  429: 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.',
  503: 'Dịch vụ xác thực tạm thời không khả dụng. Vui lòng thử lại sau.',
};

export function retryAfterSeconds(error) {
  const raw = error?.response?.headers?.['retry-after'];
  const seconds = Number.parseInt(raw, 10);
  return Number.isFinite(seconds) && seconds > 0 ? seconds : null;
}

export function formatWait(seconds) {
  if (seconds >= 120) return `${Math.ceil(seconds / 60)} phút`;
  return `${seconds} giây`;
}

/** @param overrides per-status messages for the calling screen, e.g. { 401: 'Email hoặc mật khẩu không chính xác.' } */
export function describeIdentityError(error, overrides = {}) {
  const status = error?.response?.status;
  if (!status) return overrides.network || 'Không thể kết nối tới máy chủ. Vui lòng kiểm tra kết nối và thử lại.';
  let message = overrides[status] ?? GENERIC[status];
  if (!message) return 'Đã có lỗi xảy ra. Vui lòng thử lại sau.';
  if (status === 429) {
    const wait = retryAfterSeconds(error);
    if (wait) message = `${message} (khoảng ${formatWait(wait)}).`.replace('sau. (', 'sau (');
  }
  return message;
}
