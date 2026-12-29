import { userClient } from './axiosClient';
import { describeIdentityError } from '../utils/identityErrors';

const TIMEOUT = 15000;

export function adminUserError(error) {
  // Only locally authored messages (e.g. the "server did not confirm" check) have no HTTP response; keep those.
  if (error?.response === undefined && error?.code === undefined && error?.message) return error.message;
  return describeIdentityError(error, {
    401: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.',
    403: 'Bạn cần quyền Quản trị viên để quản lý người dùng.',
    404: 'Người dùng không còn tồn tại. Vui lòng tải lại danh sách.',
    409: 'Không thể thực hiện: hệ thống phải luôn còn ít nhất một quản trị viên (ADMIN) đang hoạt động.',
    400: 'Yêu cầu không hợp lệ. Vui lòng tải lại danh sách và thử lại.',
  });
}

export const adminUserService = {
  // The existing API supports pagination only. Load every page before calculating
  // global filters and totals; never present a single API page as the whole dataset.
  async list(signal) {
    const users = new Map();
    let page = 0, totalPages;
    do {
      const data = await userClient.get('/api/user/admin/users', {
        params: { page, size: 100 }, signal, timeout: TIMEOUT,
      });
      for (const user of data.content) users.set(user.id, user);
      totalPages = data.totalPages;
      page += 1;
    } while (page < totalPages);
    return [...users.values()];
  },
  detail: (id, signal) => userClient.get(`/api/user/admin/users/${encodeURIComponent(id)}`, { signal, timeout: TIMEOUT }),
  status: (id, status) => userClient.patch(`/api/user/admin/users/${encodeURIComponent(id)}/status`, { status }, { timeout: TIMEOUT }),
  roles: (id, roles) => userClient.patch(`/api/user/admin/users/${encodeURIComponent(id)}/roles`, { roles }, { timeout: TIMEOUT }),
};
