// Pure helpers of the organizer dashboard (unit-tested in tests/organizerDashboard.test.mjs). No React, no network.

export const DASHBOARD_DAYS = [7, 30, 90];

/** Change against the previous window of the same length, in the shape StatCard's `delta` prop takes; undefined when both are zero. */
export function compareDelta(current, previous, days) {
  const cur = Number(current) || 0, prev = Number(previous) || 0;
  if (cur === 0 && prev === 0) return undefined;
  const label = `so với ${days} ngày trước`;
  if (prev === 0) return { direction: 'up', text: `Mới, chưa có ở kỳ trước` };
  const pct = Math.round(((cur - prev) / Math.abs(prev)) * 100);
  if (pct === 0) return { direction: 'flat', text: `Không đổi ${label}` };
  return { direction: pct > 0 ? 'up' : 'down', text: `${pct > 0 ? '+' : ''}${pct}% ${label}` };
}

/** attended / eligible as a whole percent, or null when nothing was eligible (never 0% of nothing). */
export function attendancePercent(attendance) {
  const eligible = Number(attendance?.eligible) || 0;
  if (eligible <= 0) return null;
  return Math.round(((Number(attendance?.attended) || 0) / eligible) * 100);
}

export const PHASES = {
  LIVE: { label: 'Đang diễn ra', tone: 'success', icon: 'dot' },
  UPCOMING: { label: 'Sắp diễn ra', tone: 'brand', icon: 'calendar' },
  DRAFT: { label: 'Nháp', tone: 'neutral', icon: 'edit' },
  ENDED: { label: 'Đã kết thúc', tone: 'neutral', icon: 'clock' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger', icon: 'ban' },
};
export const phaseInfo = (phase) => PHASES[phase] || { label: phase || 'Không rõ', tone: 'neutral', icon: 'help' };

export const SEVERITY = {
  HIGH: { label: 'Gấp', tone: 'danger', icon: 'alert' },
  MEDIUM: { label: 'Cần xem', tone: 'warning', icon: 'alert' },
  INFO: { label: 'Thông tin', tone: 'info', icon: 'info' },
};
export const severityInfo = (severity) => SEVERITY[severity] || SEVERITY.INFO;

const nf = new Intl.NumberFormat('vi-VN');

/** One "Cần chú ý" row -> { title, action, to }. `to` is the page of that event that fixes it. */
export function attentionView(item) {
  const base = `/manage/events/${encodeURIComponent(item.eventId)}`;
  const n = nf.format(item.count ?? 0);
  switch (item.kind) {
    case 'NO_TICKET_TYPES': return { title: 'Chưa có loại vé nào', action: 'Thêm loại vé', to: `${base}/ticket-types` };
    case 'DRAFT_STARTING_SOON': return { title: 'Vẫn là bản nháp nhưng sắp diễn ra', action: 'Mở thiết lập', to: `${base}/settings` };
    case 'NO_ACTIVE_DEVICE': return { title: 'Chưa có thiết bị soát vé đang hoạt động', action: 'Cấp thiết bị', to: `${base}/devices` };
    case 'REFUND_REQUIRED': return { title: `${n} khoản hoàn tiền cần xử lý`, action: 'Xem báo cáo', to: `${base}/reports` };
    case 'EMAIL_FAILED': return { title: `${n} email gửi lỗi hoặc chưa rõ kết quả`, action: 'Xem thông báo', to: `${base}/notifications` };
    case 'LOW_STOCK': return { title: `Loại vé “${item.ticketType}” sắp hết: còn ${nf.format(item.remaining ?? 0)}/${nf.format(item.quota ?? 0)}`, action: 'Xem loại vé', to: `${base}/ticket-types` };
    case 'SOLD_OUT': return { title: `Loại vé “${item.ticketType}” đã hết`, action: 'Xem loại vé', to: `${base}/ticket-types` };
    case 'LIVE_NOW': return { title: 'Đang diễn ra', action: 'Mở trang Trực tiếp', to: `${base}/live` };
    default: return { title: item.kind || 'Cần xem', action: 'Mở sự kiện', to: base };
  }
}

/** Sold share of the quota as a whole percent clamped to 0..100; null when the event has no quota yet. */
export function soldPercent(row) {
  const quota = Number(row?.quota) || 0;
  if (quota <= 0) return null;
  return Math.max(0, Math.min(100, Math.round(((Number(row?.issued) || 0) / quota) * 100)));
}

/** Width (0..100) of each top-event bar relative to the largest one. */
export function barWidths(topEvents) {
  const max = Math.max(0, ...(topEvents || []).map((t) => Number(t.netCents) || 0));
  return (topEvents || []).map((t) => (max > 0 ? Math.max(2, Math.round(((Number(t.netCents) || 0) / max) * 100)) : 0));
}
