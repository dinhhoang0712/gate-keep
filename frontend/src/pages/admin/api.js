// Page-local API layer for the admin wave. Every call returns the response body (axios interceptors unwrap `data`).
import axiosClient, { userClient } from '../../services/axiosClient';

const T = 20000;
const clean = (params = {}) => Object.fromEntries(Object.entries(params).filter(([, v]) => v !== '' && v !== null && v !== undefined && v !== false));
const id = encodeURIComponent;

const STATUS_TEXT = {
  400: 'Dữ liệu chưa hợp lệ. Hãy kiểm tra lại các trường.',
  401: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
  403: 'Bạn không có quyền thực hiện thao tác này.',
  404: 'Không tìm thấy dữ liệu yêu cầu.',
  409: 'Thao tác xung đột với trạng thái hiện tại. Hãy tải lại rồi thử lại.',
  429: 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.',
  503: 'Dịch vụ tạm thời không khả dụng. Vui lòng thử lại sau.',
};

/** Server `code`/`message` are kept (support needs them); the visible sentence stays Vietnamese. */
export function errorInfo(error) {
  const status = error?.response?.status;
  const data = error?.response?.data || {};
  const code = data.code || data.error || null;
  const serverMessage = typeof data.message === 'string' ? data.message : '';
  const isVietnamese = /[À-ỹ]/.test(serverMessage);
  let message;
  if (!status) message = error?.code === 'ERR_CANCELED' ? '' : (error?.message && !error.response && error.code === undefined ? error.message : 'Không thể kết nối máy chủ. Kiểm tra kết nối rồi thử lại.');
  else message = (isVietnamese ? serverMessage : STATUS_TEXT[status]) || serverMessage || 'Đã có lỗi xảy ra. Vui lòng thử lại sau.';
  return { status, code, message, serverMessage: isVietnamese ? '' : serverMessage };
}
export const errorText = (error) => errorInfo(error).message;
export const isAborted = (error) => error?.code === 'ERR_CANCELED' || error?.name === 'CanceledError';
export { totalOf } from './counts';

export const usersApi = {
  list: (params, signal) => userClient.get('/api/user/admin/users', { params: clean(params), signal, timeout: T }),
  get: (userId, signal) => userClient.get(`/api/user/admin/users/${id(userId)}`, { signal, timeout: T }),
  setStatus: (userId, status) => userClient.patch(`/api/user/admin/users/${id(userId)}/status`, { status }, { timeout: T }),
  setRoles: (userId, roles) => userClient.patch(`/api/user/admin/users/${id(userId)}/roles`, { roles }, { timeout: T }),
};

/** True when every row satisfies the requested role/status/q (older identity-service builds ignore these filters and return everyone). */
export const userFilterHonored = (rows = [], { q, role, status } = {}) => rows.every((u) => (!role || u.roles?.includes(role)) && (!status || u.status === status)
  && (!q || `${u.email} ${u.fullName}`.toLowerCase().includes(q.toLowerCase())));

export const eventsApi = {
  list: (params, signal) => axiosClient.get('/api/manage/events', { params: clean({ page: 0, size: 10, ...params }), signal, timeout: T }),
  get: (eventId, signal) => axiosClient.get(`/api/event/${id(eventId)}`, { signal, timeout: T }),
  ticketTypes: (eventId, signal) => axiosClient.get(`/api/event/${id(eventId)}/ticket-types`, { signal, timeout: T }),
};

export const paymentsApi = {
  list: (params, signal) => axiosClient.get('/api/admin/payments', { params: clean({ page: 0, size: 10, ...params }), signal, timeout: T }),
  get: (paymentId, signal) => axiosClient.get(`/api/admin/payments/${id(paymentId)}`, { signal, timeout: T }),
  byReservation: (reservationId, signal) => axiosClient.get(`/api/admin/payments/by-reservation/${id(reservationId)}`, { signal, timeout: T }),
  providerEvents: (paymentId, signal) => axiosClient.get(`/api/admin/payments/${id(paymentId)}/provider-events`, { signal, timeout: T }),
  casesOf: (paymentId, signal) => axiosClient.get(`/api/admin/payments/${id(paymentId)}/financial-cases`, { signal, timeout: T }),
  refund: (paymentId, reason) => axiosClient.post(`/api/payment/requests/${id(paymentId)}/refund`, { reason: reason.trim() }, { timeout: T }),
  cases: (params, signal) => axiosClient.get('/api/admin/payments/financial-cases', { params: clean({ page: 0, size: 10, ...params }), signal, timeout: T }),
  caseDetail: (caseId, signal) => axiosClient.get(`/api/admin/payments/financial-cases/${id(caseId)}`, { signal, timeout: T }),
  acknowledge: (caseId, reason) => axiosClient.post(`/api/admin/payments/financial-cases/${id(caseId)}/acknowledge`, reason?.trim() ? { reason: reason.trim() } : {}, { timeout: T }),
  disposition: (caseId, body) => axiosClient.post(`/api/admin/payments/financial-cases/${id(caseId)}/dispositions`, clean(body), { timeout: T }),
};

export const devicesApi = {
  list: (signal) => axiosClient.get('/api/checkin/devices', { signal, timeout: T }),
  events: (signal) => axiosClient.get('/api/manage/events', { params: { page: 0, size: 100 }, signal, timeout: T }),
  create: (body) => axiosClient.post('/api/checkin/devices', clean(body), { timeout: T }),
  revoke: (deviceId) => axiosClient.patch(`/api/checkin/devices/${id(deviceId)}/revoke`, {}, { timeout: T }),
};

const OFF = '/api/checkin/offline/designations';
export const offlineApi = {
  list: (params, signal) => axiosClient.get(OFF, { params: clean({ page: 0, size: 10, ...params }), signal, timeout: T }),
  create: (body) => axiosClient.post(OFF, body, { timeout: T }),
  activate: (designationId) => axiosClient.post(`${OFF}/${id(designationId)}/activate`, {}, { timeout: T }),
  snapshot: (designationId) => axiosClient.post(`${OFF}/${id(designationId)}/snapshot`, {}, { timeout: T }),
  revoke: (designationId) => axiosClient.post(`${OFF}/${id(designationId)}/revoke`, {}, { timeout: T }),
  expire: (designationId) => axiosClient.post(`${OFF}/${id(designationId)}/expire`, {}, { timeout: T }),
  close: (designationId, body) => axiosClient.post(`${OFF}/${id(designationId)}/close`, body, { timeout: T }),
  recoveryImport: (designationId, items) => axiosClient.post(`${OFF}/${id(designationId)}/recovery-import`, { items }, { timeout: T }),
  review: (designationId, signal) => axiosClient.get(`${OFF}/${id(designationId)}/review`, { signal, timeout: T }),
  bundleKeys: (signal) => axiosClient.get(`${OFF}/bundle-keys`, { signal, timeout: T }),
};
