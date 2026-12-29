// Tab groups by stage (wave-brief §7). `path` is relative to /manage/events/:eventId. */
export const WORKSPACE_TABS = [
  { group: 'Chuẩn bị', items: [{ path: 'overview', label: 'Tổng quan', icon: 'home' }, { path: 'settings', label: 'Cài đặt', icon: 'edit' }, { path: 'ticket-types', label: 'Loại vé', icon: 'ticket' }] },
  { group: 'Bán hàng', items: [{ path: 'coupons', label: 'Coupon', icon: 'star' }, { path: 'guests', label: 'Khách mời', icon: 'users' }, { path: 'tickets', label: 'Vé đã bán', icon: 'ticket' }, { path: 'notifications', label: 'Thông báo', icon: 'info' }] },
  { group: 'Ngày diễn ra', items: [{ path: 'devices', label: 'Thiết bị', icon: 'device' }, { path: 'live', label: 'Trực tiếp', icon: 'dot' }, { path: 'admissions', label: 'Lịch sử vào cổng', icon: 'scan' }] },
  { group: 'Sau sự kiện', items: [{ path: 'reports', label: 'Báo cáo', icon: 'wallet' }] },
];
