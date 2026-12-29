import axiosClient from '../../services/axiosClient';

const T = 15000;
const e = encodeURIComponent;

/** Error -> { status, code, message } with Vietnamese fallbacks; the server message wins when present. */
export function apiError(error) {
  const status = error?.response?.status;
  const data = error?.response?.data;
  const fallback = {
    401: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn không có quyền thực hiện thao tác này.',
    404: 'Không tìm thấy dữ liệu, hoặc sự kiện không thuộc quyền quản lý của bạn.',
    409: 'Dữ liệu đã thay đổi hoặc xung đột. Hãy tải lại rồi thử lại.',
    413: 'Ảnh bìa tối đa 5 MB.',
    429: 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.',
    503: 'Dịch vụ tạm thời không khả dụng. Vui lòng thử lại sau ít phút.',
  }[status];
  const message = (typeof data?.message === 'string' && data.message) || fallback || (error?.code === 'ERR_CANCELED' ? '' : 'Không thể kết nối máy chủ. Kiểm tra mạng rồi thử lại.');
  return { status: status ?? 0, code: data?.code, message, canceled: error?.code === 'ERR_CANCELED' };
}

export const api = {
  eventPage: ({ q, status, category, sort, page = 0, size = 10 }, signal) => axiosClient.get('/api/manage/events', { params: { q: q || undefined, status: status || undefined, category: category || undefined, sort: sort || undefined, page, size }, signal, timeout: T }),
  detail: (id, signal) => axiosClient.get(`/api/event/${e(id)}`, { signal, timeout: T }),
  report: (id, signal) => axiosClient.get(`/api/manage/events/${e(id)}/report`, { signal, timeout: T }),
  createEvent: (body) => axiosClient.post('/api/event', body, { timeout: T }),
  updateEvent: (id, body) => axiosClient.patch(`/api/event/${e(id)}`, body, { timeout: T }),
  uploadBanner: async (file, onProgress) => {
    const body = new FormData(); body.append('file', file);
    const data = await axiosClient.post('/api/manage/event-images', body, {
      headers: { 'Content-Type': 'multipart/form-data' }, timeout: 30000,
      onUploadProgress: (ev) => { if (onProgress && ev.total) onProgress(Math.min(100, Math.round((ev.loaded / ev.total) * 100))); },
    });
    if (!/^\/api\/event-images\/[0-9a-f-]{36}$/i.test(data?.url || '')) throw new Error('Máy chủ chưa trả đường dẫn ảnh hợp lệ.');
    return data.url;
  },
  dashboard: (days, signal) => axiosClient.get('/api/manage/dashboard', { params: { days, timezone: Intl.DateTimeFormat().resolvedOptions().timeZone }, signal, timeout: T }),
  analytics: (id, days, signal) => axiosClient.get(`/api/manage/events/${e(id)}/analytics`, { params: { days, timezone: Intl.DateTimeFormat().resolvedOptions().timeZone }, signal, timeout: T }),
  ticketTypes: (id, signal) => axiosClient.get(`/api/event/${e(id)}/ticket-types`, { signal, timeout: T }),
  createTicketType: (id, body) => axiosClient.post(`/api/event/${e(id)}/ticket-types`, body, { timeout: T }),
  adjustTicketTypeQuota: (id, ticketTypeId, body) => axiosClient.patch(`/api/event/${e(id)}/ticket-types/${e(ticketTypeId)}/quota`, body, { timeout: T }),
  coupons: (id, signal) => axiosClient.get(`/api/manage/events/${e(id)}/coupons`, { signal, timeout: T }),
  createCoupon: (id, body) => axiosClient.post(`/api/manage/events/${e(id)}/coupons`, body, { timeout: T }),
  setCouponActive: (id, couponId, active) => axiosClient.patch(`/api/manage/events/${e(id)}/coupons/${e(couponId)}`, { active }, { timeout: T }),
  inviteGuests: (id, body, idempotencyKey) => axiosClient.post(`/api/manage/events/${e(id)}/guests`, body, { headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined, timeout: 30000 }),
  tickets: (id, page, size, signal) => axiosClient.get(`/api/event/${e(id)}/tickets`, { params: { page, size }, signal, timeout: T }),
  setTicketStatus: (ticketId, body) => axiosClient.patch(`/api/ticket/${e(ticketId)}/status`, body, { timeout: T }),
  notifications: (id, { status, type, page = 0, size = 20 }, signal) => axiosClient.get(`/api/manage/events/${e(id)}/notifications`, { params: { status: status || undefined, type: type || undefined, page, size }, signal, timeout: T }),
};
