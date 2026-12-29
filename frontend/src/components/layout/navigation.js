// Role-aware navigation model (phase-02/03 §2 and phase-02/04). Pure data: shells render it, tests assert it.
// FINAL information architecture (MASTER, 2026-12-17; phase-02/02 sitemap). Routes ship wave by wave; the scanner (/checkin) is
// intentionally absent from every shell menu (gate devices open /checkin by URL). Audit is ADMIN-only (DEC-C03).
const has = (user, role) => Array.isArray(user?.roles) && user.roles.includes(role);

const ITEMS = {
  public: [
    { to: '/events', label: 'Khám phá', icon: 'search' },
    { to: '/policies/tickets', label: 'Chính sách vé', icon: 'info' },
  ],
  customer: [
    { to: '/events', label: 'Khám phá', icon: 'search' },
    { to: '/me/tickets', label: 'Vé của tôi', icon: 'ticket', needsAuth: true },
    { to: '/me/waitlist', label: 'Danh sách chờ', icon: 'clock', needsAuth: true },
    { to: '/me/profile', label: 'Tài khoản', icon: 'user', needsAuth: true },
  ],
  organizer: [
    { to: '/organizer', label: 'Bảng điều khiển', icon: 'home', roles: ['ORGANIZER', 'ADMIN'], group: 'Tổng quan', end: true },
    { to: '/manage', label: 'Sự kiện của tôi', icon: 'calendar', roles: ['ORGANIZER', 'ADMIN'], group: 'Sự kiện' },
    { to: '/manage/events/new', label: 'Tạo sự kiện', icon: 'plus', roles: ['ORGANIZER', 'ADMIN'], group: 'Sự kiện' },
    { to: '/admin/devices', label: 'Thiết bị cổng', icon: 'device', roles: ['ORGANIZER', 'ADMIN'], group: 'Ngày diễn ra' },
  ],
  admin: [
    { to: '/admin', label: 'Tổng quan', icon: 'home', roles: ['ADMIN'], group: 'Tổng quan', end: true },
    { to: '/admin/events', label: 'Tất cả sự kiện', icon: 'calendar', roles: ['ADMIN'], group: 'Sự kiện' },
    { to: '/admin/users', label: 'Người dùng', icon: 'users', roles: ['ADMIN'], group: 'Tài khoản' },
    { to: '/admin/payments', label: 'Thanh toán', icon: 'wallet', roles: ['ADMIN'], group: 'Tài chính' },
    { to: '/admin/devices', label: 'Thiết bị cổng', icon: 'device', roles: ['ADMIN'], group: 'Vận hành cổng' },
    { to: '/admin/offline-authority', label: 'Authority offline', icon: 'wifiOff', roles: ['ADMIN'], group: 'Vận hành cổng' },
    { to: '/admin/audit', label: 'Nhật ký audit', icon: 'shield', roles: ['ADMIN'], group: 'Truy vết' },
  ],
};

export function navigationFor(variant, user) {
  return (ITEMS[variant] ?? []).filter((item) => (
    (!item.needsAuth || (Array.isArray(user?.roles) && user.roles.length > 0))
    && (!item.roles || item.roles.some((role) => has(user, role)))));
}

const SPACES = [
  { key: 'customer', label: 'Khách hàng', to: '/me/tickets', roles: ['CUSTOMER', 'ORGANIZER', 'ADMIN'] },
  { key: 'organizer', label: 'Nhà tổ chức', to: '/organizer', roles: ['ORGANIZER', 'ADMIN'] },
  { key: 'admin', label: 'Quản trị', to: '/admin/users', roles: ['ADMIN'] },
];

/** Workspace switcher entries the signed-in roles may open. */
export function spacesFor(user) {
  return SPACES.filter((space) => space.roles.some((role) => has(user, role)));
}
