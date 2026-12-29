import { useCallback, useMemo, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router-dom';
import { Badge, Icon, PageHeader, Tooltip } from '../../components/ui';
import { cx } from '../../components/ui/cx';
import { auditService } from '../../services/auditService';
import { AuditContext, useRemote } from './hooks';
import { attentionOf, fmtNum, hm, relTime } from './model';
import { PageError } from './parts';

const TABS = [
  { to: '/admin/audit/overview', label: 'Tổng quan', icon: 'home', match: ['/admin/audit/overview'] },
  { to: '/admin/audit/events', label: 'Nhật ký', icon: 'menu', match: ['/admin/audit/events'] },
  { to: '/admin/audit/trace', label: 'Truy vết', icon: 'arrowRight', match: ['/admin/audit/trace'] },
  { to: '/admin/audit/reconciliation', label: 'Đối soát & tiếp nhận', icon: 'refresh', match: ['/admin/audit/reconciliation', '/admin/audit/ingestion'], badge: true },
  { to: '/admin/audit/export', label: 'Xuất & phát lại', icon: 'copy', match: ['/admin/audit/export'] },
];

export default function AuditCenter() {
  const { pathname } = useLocation();
  const [reported, setReported] = useState(null);
  const statusReq = useRemote((signal) => auditService.reconStatus(signal), []);
  const reportAsOf = useCallback((a) => setReported(a), []);
  const asOf = reported || statusReq.data?.asOf || null;
  const attention = attentionOf(statusReq.data);
  const ctx = useMemo(() => ({ asOf, reportAsOf, status: statusReq }), [asOf, reportAsOf, statusReq]);
  const fatal = statusReq.error && ['denied', 'locked', 'expired'].includes(statusReq.error.kind) ? statusReq.error : null;

  return (
    <AuditContext.Provider value={ctx}>
      <PageHeader
        title="Trung tâm audit"
        description="Ai đã làm gì, khi nào, và hệ thống có ghi đủ không. Chỉ đọc: không bản ghi nào sửa hay xóa được."
        breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Trung tâm audit' }]}
        status={asOf?.queriedAt && (
          <Tooltip text="Thời điểm máy chủ trả dữ liệu. Đây là độ tươi, không phải cam kết nhật ký đã đầy đủ (completeness luôn NOT_ASSERTED).">
            <span data-testid="asof" tabIndex={0} className="inline-flex items-center gap-1.5 rounded-full border border-ink-200 bg-surface px-3 py-1 text-xs font-medium text-ink-700">
              <Icon name="clock" size={14} className="text-success-600" />Dữ liệu tới {hm(asOf.queriedAt)} · {relTime(asOf.queriedAt)}
            </span>
          </Tooltip>
        )}
      />
      <nav aria-label="Các mục của Trung tâm audit" className="sticky top-0 z-20 -mx-4 mb-6 border-b border-ink-200 bg-ink-50/95 px-4 backdrop-blur sm:-mx-6 sm:px-6 lg:-mx-8 lg:px-8">
        <ul className="relative -mb-px flex gap-1 overflow-x-auto">
          {TABS.map((t) => {
            const active = t.match.some((m) => pathname.startsWith(m));
            return (
              <li key={t.to} className="shrink-0">
                <NavLink to={t.to} aria-current={active ? 'page' : undefined}
                  className={cx('inline-flex min-h-12 items-center gap-2 border-b-[3px] px-3.5 text-sm font-semibold transition-colors', active ? 'border-brand-600 text-brand-800' : 'border-transparent text-ink-600 hover:text-ink-900')}>
                  <Icon name={t.icon} size={16} />{t.label}
                  {t.badge && attention?.total > 0 && <Badge tone="danger"><span aria-hidden="true">{attention.total > 99 ? '99+' : fmtNum(attention.total)}</span><span className="sr-only">{attention.total} mục cần chú ý</span></Badge>}
                </NavLink>
              </li>
            );
          })}
        </ul>
      </nav>
      {fatal ? <PageError error={fatal} onRetry={statusReq.reload} /> : <Outlet />}
    </AuditContext.Provider>
  );
}
