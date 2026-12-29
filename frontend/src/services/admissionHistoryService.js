import axiosClient from './axiosClient';

export const OUTCOME_LABELS = {
  ACCEPTED: 'Cho vào', DUPLICATE: 'Đã dùng hết lượt', INVALID_SIGNATURE: 'QR không hợp lệ', WRONG_EVENT: 'Sai sự kiện', EXPIRED_WINDOW: 'Ngoài thời gian hiệu lực',
  TICKET_VOIDED: 'Vé không còn hiệu lực', EVENT_CANCELLED: 'Sự kiện đã hủy', EVENT_NOT_ACTIVE: 'Sự kiện chưa mở/đã kết thúc',
  DEVICE_NOT_FOUND: 'Thiết bị không hợp lệ', DEVICE_REVOKED: 'Thiết bị đã thu hồi',
};

export function historyQuery({ outcome = '', deviceId = '', from = '', to = '', page = 0, size = 20 } = {}) {
  const params = { page, size };
  if (outcome) params.outcome = outcome;
  if (deviceId) params.deviceId = deviceId;
  if (from) params.from = new Date(from).toISOString();
  if (to) params.to = new Date(to).toISOString();
  return params;
}

export function historyError(error) {
  const status = error.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403 || status === 404) return 'Sự kiện không tồn tại hoặc bạn không có quyền xem lịch sử soát vé.';
  if (status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.';
  return 'Không tải được lịch sử soát vé. Vui lòng thử lại.';
}

export const admissionHistoryService = {
  list: (eventId, filters, signal) => axiosClient.get(`/api/checkin/events/${encodeURIComponent(eventId)}/records`, { params: historyQuery(filters), signal, timeout: 15000 }),
};
