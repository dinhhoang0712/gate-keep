import axiosClient from './axiosClient';

const TIMEOUT = 15000;

export function deviceError(error) {
  const status = error.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403) return 'Bạn không có quyền quản lý thiết bị này. Thiết bị toàn hệ thống chỉ dành cho Quản trị viên.';
  if (status === 404) return 'Thiết bị hoặc sự kiện không tồn tại, hoặc bạn không có quyền quản lý.';
  if (status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.';
  return error.response?.data?.message || error.message || 'Không thể kết nối máy chủ. Vui lòng thử lại.';
}

export const adminDeviceService = {
  list: (signal) => axiosClient.get('/api/checkin/devices', { signal, timeout: TIMEOUT }),
  // ORGANIZER: only devices of events they manage (the backend refuses the unscoped list and not-yours events).
  listManaged: async (signal) => {
    const events = await axiosClient.get('/api/manage/events', { signal, timeout: TIMEOUT });
    const lists = await Promise.all(events.filter((item) => item.status !== 'CANCELLED').map((item) =>
      axiosClient.get('/api/checkin/devices', { params: { eventId: item.eventId }, signal, timeout: TIMEOUT })));
    return lists.flat();
  },
  events: (signal) => axiosClient.get('/api/manage/events', { signal, timeout: TIMEOUT }),
  create: (body) => axiosClient.post('/api/checkin/devices', body, { timeout: TIMEOUT }),
  revoke: (id) => axiosClient.patch(`/api/checkin/devices/${encodeURIComponent(id)}/revoke`, {}, { timeout: TIMEOUT }),
};
