import { useId } from 'react';
import { Alert, Badge, ErrorState, Icon, Skeleton } from '../../components/ui';
import { cx } from '../../components/ui/cx';
import { actorName, SEV_MARK, fmtNum, iconName, isKnownAction, outcomeMeta, reasonLabel, resourceNoun, severityMeta, targetName } from './model';

/** Renders sentence segments as text nodes (never HTML), names in bold. */
export function Sentence({ parts, className }) {
  return <span className={className}>{parts.map((p, i) => (p.b ? <strong key={i} className="font-semibold text-ink-950">{p.t}</strong> : <span key={i}>{p.t}</span>))}</span>;
}

const SEV_TONE = { info: 'neutral', notice: 'info', warning: 'warning', critical: 'danger' };

/** Outcome + severity as ONE badge (icon + text, never colour only): "Cảnh báo · Bị từ chối". */
export function ResultBadge({ severity, outcome, always = false }) {
  const o = outcomeMeta(outcome), s = severityMeta(severity);
  if (outcome === 'SUCCESS' && severity === 'info' && !always) return null;
  const tone = outcome === 'FAILURE' ? 'warning' : outcome === 'DENIED' ? 'danger' : outcome === 'SUCCESS' ? (severity === 'info' ? 'success' : SEV_TONE[severity]) : 'info';
  const text = outcome === 'SUCCESS' ? (severity === 'info' ? o.label : `${s.label} · ${o.label}`) : severity === 'info' ? o.label : `${s.label} · ${o.label}`;
  return <Badge tone={tone} icon={iconName(o.icon)}>{text}</Badge>;
}

export function SeverityMark({ severity, icon, size = 'md' }) {
  return <span title={severityMeta(severity).label} className={cx('grid shrink-0 place-items-center rounded-full', SEV_MARK[severity], size === 'md' ? 'size-9' : 'size-8')}><Icon name={icon} size={size === 'md' ? 18 : 16} /><span className="sr-only">{severityMeta(severity).label}</span></span>;
}

export function Chip({ icon, children, className, mono }) {
  return <span className={cx('inline-flex max-w-full items-center gap-1 rounded-full border border-ink-200 bg-surface px-2 py-0.5 text-xs text-ink-800', mono && 'font-mono', className)}>{icon && <Icon name={icon} size={13} className="shrink-0 text-ink-500" />}<span className="min-w-0 truncate">{children}</span></span>;
}

export function ActorChip({ e }) {
  const t = e.actor?.type;
  const icon = t === 'SYSTEM' ? 'dot' : t === 'UNAUTHENTICATED' ? 'lock' : t === 'DEVICE' ? 'scan' : 'user';
  return <Chip icon={icon}>{actorName(e)}</Chip>;
}
const RES_ICON = { TICKET: 'ticket', EVENT: 'calendar', USER: 'user', DEVICE: 'scan', PAYMENT: 'wallet', RESERVATION: 'ticket', ADMISSION: 'scan' };
export function TargetChip({ e }) {
  return <Chip icon={RES_ICON[e.resource?.type] || 'menu'}>{`${resourceNoun(e.resource?.type)} ${targetName(e)}`}</Chip>;
}
export function ReasonChip({ code }) {
  return code ? <Chip icon="info" className="border-dashed">{reasonLabel(code)}</Chip> : null;
}

/** Raw code, secondary. Unknown codes are flagged (the catalog is a copy; PROPOSED_API #10 would sync it). */
export function RawCode({ action, className }) {
  return <code title={isKnownAction(action) ? 'Mã gốc' : 'Mã chưa có trong từ điển'} className={cx('break-all font-mono text-[0.6875rem] text-ink-500', className)}>{action}{!isKnownAction(action) && ' · chưa có trong từ điển'}</code>;
}

/** Page-level failure with meaning: 401 / 403 / 423 / network / server. Never reveals structure. */
export function PageError({ error, onRetry, title }) {
  if (!error) return null;
  if (error.kind === 'filter') return <Alert tone="warning" title="Bộ lọc chưa hợp lệ">{error.message}</Alert>;
  if (error.kind === 'denied') return <ErrorState title="Chỉ quản trị viên được xem Trung tâm audit" description={error.message} />;
  if (error.kind === 'locked') return <ErrorState title="Tài khoản đang bị khóa" description={error.message} />;
  if (error.kind === 'expired') return <ErrorState title="Phiên đăng nhập đã hết hạn" description={error.message} onRetry={() => window.location.assign('/login')} />;
  if (error.code === 'SELF_AUDIT_UNAVAILABLE') return <ErrorState title="Hệ thống từ chối trả dữ liệu" description={error.message} onRetry={onRetry} />;
  return <ErrorState title={title || 'Chưa tải được dữ liệu'} description={[error.message, error.code && `Mã lỗi: ${error.code}`].filter(Boolean).join(' · ')} onRetry={onRetry} />;
}

export function RowsSkeleton({ rows = 6 }) {
  return (
    <div role="status" aria-label="Đang tải" className="divide-y divide-ink-100 rounded-xl border border-ink-200 bg-surface">
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="flex items-center gap-3 p-4"><Skeleton className="h-9 w-9 shrink-0 rounded-full" /><div className="grid flex-1 gap-2"><Skeleton className="h-4 w-3/4" /><Skeleton className="h-3 w-1/3" /></div></div>
      ))}
    </div>
  );
}

/**
 * Stacked columns (success / system failure / denied). Hand-written accessible SVG: role="img" + text summary + data-table fallback;
 * colour is never the only signal (legend with words and totals, tooltip per column).
 */
const STACK = [
  { key: 'SUCCESS', label: 'Thành công', cls: 'fill-success-600', dot: 'bg-success-600' },
  { key: 'FAILURE', label: 'Thất bại', cls: 'fill-warning-600', dot: 'bg-warning-600' },
  { key: 'DENIED', label: 'Bị từ chối', cls: 'fill-danger-600', dot: 'bg-danger-600' },
];
export function StackedBars({ series, title, unitLabel = 'bản ghi', height = 220 }) {
  const uid = useId();
  const W = 640, M = { l: 40, r: 8, t: 10, b: 26 };
  const max = Math.max(1, ...series.map((s) => s.total));
  const nice = (() => { const p = 10 ** Math.floor(Math.log10(max)); const n = max / p; return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * p; })();
  const ih = height - M.t - M.b, iw = W - M.l - M.r;
  const slot = iw / Math.max(1, series.length);
  const bw = Math.min(40, Math.max(3, slot * 0.7));
  const y = (v) => M.t + ih - (v / nice) * ih;
  const every = Math.ceil(series.length / 8);
  const totals = STACK.map((s) => [s.label, series.reduce((a, b) => a + (b[s.key] || 0), 0)]);
  const summary = `${title}: ${series.length} mốc, tổng ${fmtNum(series.reduce((a, b) => a + b.total, 0))} ${unitLabel}. ${totals.map(([l, n]) => `${l} ${fmtNum(n)}`).join(', ')}.`;
  return (
    <figure className="m-0">
      <svg viewBox={`0 0 ${W} ${height}`} role="img" aria-label={summary} className="h-auto w-full">
        {[0, 0.25, 0.5, 0.75, 1].map((f) => (
          <g key={f}><line x1={M.l} x2={W - M.r} y1={y(nice * f)} y2={y(nice * f)} className="stroke-ink-200" strokeWidth="1" />
            <text x={M.l - 6} y={y(nice * f) + 4} textAnchor="end" className="fill-ink-600 text-[11px]">{fmtNum(Math.round(nice * f))}</text></g>
        ))}
        {series.map((s, i) => {
          const x = M.l + slot * i + (slot - bw) / 2;
          let acc = 0;
          return (
            <g key={s.t}>
              <title>{`${s.full}: ${fmtNum(s.total)} ${unitLabel}. ${STACK.map((k) => `${k.label} ${fmtNum(s[k.key] || 0)}`).join(', ')}`}</title>
              <rect x={M.l + slot * i} y={M.t} width={slot} height={ih} fill="transparent" />
              {STACK.map((k) => {
                const v = s[k.key] || 0;
                if (!v) return null;
                const top = y(acc + v), h = y(acc) - top;
                acc += v;
                return <rect key={k.key} x={x} y={top} width={bw} height={Math.max(1, h)} className={k.cls} rx="1.5" />;
              })}
              {i % every === 0 && <text x={x + bw / 2} y={height - 8} textAnchor="middle" className="fill-ink-600 text-[11px]">{s.label}</text>}
            </g>
          );
        })}
      </svg>
      <figcaption className="mt-2 flex flex-wrap gap-x-5 gap-y-1 text-sm text-ink-700">
        {STACK.map((k, i) => <span key={k.key} className="inline-flex items-center gap-1.5"><span aria-hidden="true" className={cx('inline-block size-3 rounded-sm', k.dot)} />{k.label}: <strong className="tabular-nums">{fmtNum(totals[i][1])}</strong></span>)}
      </figcaption>
      <details className="mt-2 text-sm">
        <summary className="cursor-pointer font-semibold text-brand-700">Xem dạng bảng</summary>
        <div className="mt-2 max-h-60 overflow-auto rounded-md border border-ink-200">
          <table className="w-full text-left text-sm" aria-describedby={`${uid}-d`}>
            <caption id={`${uid}-d`} className="sr-only">{summary}</caption>
            <thead className="sticky top-0 bg-ink-100"><tr><th scope="col" className="px-3 py-1.5">Mốc</th>{STACK.map((k) => <th key={k.key} scope="col" className="px-3 py-1.5 text-right">{k.label}</th>)}</tr></thead>
            <tbody>{series.map((s) => <tr key={s.t} className="border-t border-ink-100"><th scope="row" className="px-3 py-1 font-normal">{s.full}</th>{STACK.map((k) => <td key={k.key} className="px-3 py-1 text-right tabular-nums">{fmtNum(s[k.key] || 0)}</td>)}</tr>)}</tbody>
          </table>
        </div>
      </details>
    </figure>
  );
}

/** Horizontal bar list: label (Vietnamese) + raw code secondary + value. Each row can be a link target (onPick). */
export function BarList({ rows, onPick, valueLabel = 'bản ghi' }) {
  const max = Math.max(1, ...rows.map((r) => r.n));
  return (
    <ol className="grid gap-1.5">
      {rows.map((r) => {
        const body = (
          <>
            <span className="min-w-0"><span className="block truncate text-sm font-semibold text-ink-900">{r.label}</span>{r.code && <RawCode action={r.code} className="block" />}</span>
            <span aria-hidden="true" className="h-2.5 rounded-full bg-ink-100"><span className="block h-full rounded-full bg-brand-600" style={{ width: `${Math.max(3, (r.n / max) * 100)}%` }} /></span>
            <span className="w-12 text-right text-sm font-semibold tabular-nums text-ink-900">{fmtNum(r.n)}<span className="sr-only"> {valueLabel}</span></span>
          </>
        );
        const cls = 'grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)_auto] items-center gap-3 rounded-md px-2 py-1.5 text-left sm:grid-cols-[minmax(0,13rem)_minmax(0,1fr)_auto]';
        return <li key={r.key}>{onPick ? <button type="button" onClick={() => onPick(r)} className={cx(cls, 'w-full min-h-11 hover:bg-brand-50')}>{body}</button> : <div className={cls}>{body}</div>}</li>;
      })}
    </ol>
  );
}

