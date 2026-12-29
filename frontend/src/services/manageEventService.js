import axiosClient from './axiosClient'

const TIMEOUT = 15000

export function managementError(error) {
  const status = error.response?.status
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
  if (status === 403) return 'Bạn cần quyền Ban tổ chức hoặc Quản trị viên để quản lý sự kiện.'
  if (status === 404) return 'Sự kiện không tồn tại hoặc không thuộc quyền quản lý của bạn.'
  if (status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.'
  if (status === 503) return 'Dịch vụ lưu trữ ảnh đang tạm thời không khả dụng. Vui lòng thử lại sau ít phút.'
  if (status === 413) return 'Ảnh bìa tối đa 5 MB. Vui lòng chọn ảnh nhỏ hơn.'
  return error.response?.data?.message || error.message || 'Không thể kết nối máy chủ. Vui lòng thử lại.'
}

export const manageEventService = {
  uploadBanner: async (file, onProgress) => {
    const body = new FormData(); body.append('file', file);
    const data = await axiosClient.post('/api/manage/event-images', body, {
      headers: { 'Content-Type': 'multipart/form-data' }, timeout: TIMEOUT,
      onUploadProgress: (e) => { if (onProgress && e.total) onProgress(Math.min(100, Math.round((e.loaded / e.total) * 100))); },
    });
    if (!/^\/api\/event-images\/[0-9a-f-]{36}$/i.test(data?.url)) throw new Error('Máy chủ chưa trả đường dẫn ảnh hợp lệ.');
    return data.url; // stable application path; the backend accepts HTTPS URLs or this path, and the UI resolves it per environment
  },
  analytics: (id, days, signal) => axiosClient.get(`/api/manage/events/${encodeURIComponent(id)}/analytics`, { params: { days, timezone: Intl.DateTimeFormat().resolvedOptions().timeZone }, signal, timeout: TIMEOUT }),
  /** Server-side filtered page: { content, page, size, totalElements, totalPages }. */
  listPage: ({ q, status, category, page = 0, size = 10 }, signal) => axiosClient.get('/api/manage/events', { params: { q: q || undefined, status: status || undefined, category: category || undefined, page, size }, signal, timeout: TIMEOUT }),
  list: (signal) => axiosClient.get('/api/manage/events', { signal, timeout: TIMEOUT }),
  create: (body) => axiosClient.post('/api/event', body, { timeout: TIMEOUT }),
  update: (id, body) => axiosClient.patch(`/api/event/${encodeURIComponent(id)}`, body, { timeout: TIMEOUT }),
  ticketTypes: (id, signal) => axiosClient.get(`/api/event/${encodeURIComponent(id)}/ticket-types`, { signal, timeout: TIMEOUT }),
  detail: (id, signal) => axiosClient.get(`/api/event/${encodeURIComponent(id)}`, { signal, timeout: TIMEOUT }),
  report: (id, signal) => axiosClient.get(`/api/manage/events/${encodeURIComponent(id)}/report`, { signal, timeout: TIMEOUT }),
  createTicketType: (id, body) => axiosClient.post(`/api/event/${encodeURIComponent(id)}/ticket-types`, body, { timeout: TIMEOUT }),
  coupons: (id, signal) => axiosClient.get(`/api/manage/events/${encodeURIComponent(id)}/coupons`, { signal, timeout: TIMEOUT }),
  createCoupon: (id, body) => axiosClient.post(`/api/manage/events/${encodeURIComponent(id)}/coupons`, body, { timeout: TIMEOUT }),
  setCouponActive: (id, couponId, active) => axiosClient.patch(`/api/manage/events/${encodeURIComponent(id)}/coupons/${encodeURIComponent(couponId)}`, { active }, { timeout: TIMEOUT }),
  inviteGuests: (id, body) => axiosClient.post(`/api/manage/events/${encodeURIComponent(id)}/guests`, body, { timeout: TIMEOUT }),
  tickets: (id, page, signal) => axiosClient.get(`/api/event/${encodeURIComponent(id)}/tickets`, { params: { page, size: 20 }, signal, timeout: TIMEOUT }),
  updateTicketStatus: (id, body) => axiosClient.patch(`/api/ticket/${encodeURIComponent(id)}/status`, body, { timeout: TIMEOUT }),
  devices: (id, signal) => axiosClient.get('/api/checkin/devices', { params: { eventId: id }, signal, timeout: TIMEOUT }),
  createDevice: (id, label) => axiosClient.post('/api/checkin/devices', { eventId: id, label }, { timeout: TIMEOUT }),
  revokeDevice: (id) => axiosClient.patch(`/api/checkin/devices/${encodeURIComponent(id)}/revoke`, {}, { timeout: TIMEOUT }),
  checkinStats: (id, signal) => axiosClient.get(`/api/checkin/events/${encodeURIComponent(id)}/stats`, { signal, timeout: TIMEOUT }),
  timeline: (id, bucketMinutes, signal) => axiosClient.get(`/api/checkin/events/${encodeURIComponent(id)}/timeline`, { params: { bucketMinutes }, signal, timeout: TIMEOUT }),
  exportCsv: (id, kind) => {
    if (!['attendees', 'payments'].includes(kind)) throw new Error('Loại báo cáo không hợp lệ.');
    return axiosClient.get(`/api/manage/events/${encodeURIComponent(id)}/${kind}.csv`, { responseType: 'blob', timeout: TIMEOUT });
  },
}
