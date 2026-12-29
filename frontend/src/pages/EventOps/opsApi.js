import axiosClient from '../../services/axiosClient';

const T = 15000;
const e = encodeURIComponent;
const base = (id) => `/api/manage/events/${e(id)}`;

/** Maps an axios failure to { kind, status, code, message } so screens can tell "not supported here" from "failed". */
export function classify(error) {
  const status = error?.response?.status ?? 0;
  const body = error?.response?.data;
  const code = body?.code || '';
  const server = typeof body?.message === 'string' ? body.message : '';
  let kind = 'error';
  if (!status) kind = 'offline';
  else if (status === 401) kind = 'auth';
  else if (status === 403) kind = 'forbidden';
  else if (status === 404) kind = 'notfound';
  else if (status === 405 || status === 501) kind = 'unsupported';
  else if (status === 429) kind = 'rate';
  const message = {
    offline: 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.',
    auth: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
    forbidden: 'Bạn không có quyền xem nội dung này.',
    notfound: 'Không tìm thấy dữ liệu, hoặc sự kiện không thuộc quyền quản lý của bạn.',
    rate: 'Bạn thao tác quá nhanh. Vui lòng thử lại sau ít giây.',
  }[kind] || server || 'Có lỗi xảy ra. Vui lòng thử lại.';
  return { kind, status, code, message, serverMessage: server };
}

export const opsApi = {
  stats: (id, signal) => axiosClient.get(`/api/checkin/events/${e(id)}/stats`, { signal, timeout: T }),
  timeline: (id, bucketMinutes, signal) => axiosClient.get(`/api/checkin/events/${e(id)}/timeline`, { params: { bucketMinutes }, signal, timeout: T }),
  gateAnalytics: (id, signal) => axiosClient.get(`/api/checkin/events/${e(id)}/analytics`, { signal, timeout: T }),
  records: (id, params, signal) => axiosClient.get(`/api/checkin/events/${e(id)}/records`, { params, signal, timeout: T }),
  devices: (id, signal) => axiosClient.get('/api/checkin/devices', { params: { eventId: id }, signal, timeout: T }),
  createDevice: (eventId, label) => axiosClient.post('/api/checkin/devices', { eventId, label }, { timeout: T }),
  revokeDevice: (deviceId) => axiosClient.patch(`/api/checkin/devices/${e(deviceId)}/revoke`, {}, { timeout: T }),
  notifications: (id, params, signal) => axiosClient.get(`${base(id)}/notifications`, { params, signal, timeout: T }),
  report: (id, signal) => axiosClient.get(`${base(id)}/report`, { signal, timeout: T }),
  salesAnalytics: (id, days, compare, signal) => axiosClient.get(`${base(id)}/analytics`, { params: { days, compare, timezone: 'Asia/Ho_Chi_Minh' }, signal, timeout: T }),
  ticketTypes: (id, signal) => axiosClient.get(`/api/event/${e(id)}/ticket-types`, { signal, timeout: T }),
  csv: (id, kind) => axiosClient.get(`${base(id)}/${kind}.csv`, { responseType: 'blob', timeout: 30000 }),
};

export function saveBlob(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url; a.download = filename; document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
