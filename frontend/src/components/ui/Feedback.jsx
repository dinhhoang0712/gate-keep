import { cx } from './cx';
import Icon from './Icon';
import Button from './Button';

export function Skeleton({ className, lines, label = 'Đang tải' }) {
  if (lines) {
    return (
      <div aria-busy="true" role="status" className={cx('flex flex-col gap-2.5', className)}>
        <span className="sr-only">{label}</span>
        {Array.from({ length: lines }, (_, i) => <div key={i} className={cx('ui-skeleton h-4 rounded-md', i === lines - 1 && lines > 1 ? 'w-2/3' : 'w-full')} />)}
      </div>
    );
  }
  return <div aria-hidden="true" className={cx('ui-skeleton rounded-md', className ?? 'h-4 w-full')} />;
}

/** S-EMPTY: say WHY it is empty and offer one action. */
export function EmptyState({ icon = 'search', title, description, action, className }) {
  return (
    <div className={cx('flex flex-col items-center gap-3 rounded-xl border-[1.5px] border-dashed border-ink-300 bg-surface px-6 py-10 text-center', className)}>
      <span className="grid size-12 place-items-center rounded-full bg-brand-50 text-brand-700"><Icon name={icon} size={24} /></span>
      <h3 className="text-lg font-semibold text-ink-950">{title}</h3>
      {description && <p className="max-w-md text-sm text-ink-600">{description}</p>}
      {action}
    </div>
  );
}

/** S-ERR / S-5XX: inline block (not a toast), with retry and optional correlation id. */
export function ErrorState({ title = 'Không tải được nội dung', description = 'Kiểm tra kết nối rồi thử lại.', onRetry, correlationId, className }) {
  return (
    <div role="alert" className={cx('flex flex-col items-center gap-3 rounded-xl border border-danger-200 bg-danger-50 px-6 py-10 text-center', className)}>
      <span className="grid size-12 place-items-center rounded-full bg-white text-danger-600"><Icon name="alert" size={24} /></span>
      <h3 className="text-lg font-semibold text-danger-800">{title}</h3>
      <p className="max-w-md text-sm text-ink-700">{description}</p>
      {correlationId && <p className="text-xs text-ink-600">Mã tham chiếu: <code className="font-mono">{correlationId}</code></p>}
      {onRetry && <Button variant="secondary" icon="refresh" onClick={onRetry}>Thử lại</Button>}
    </div>
  );
}

const ALERT = {
  info: ['border-info-200 bg-info-50 text-info-800', 'info', 'Thông tin'],
  success: ['border-success-200 bg-success-50 text-success-800', 'check', 'Thành công'],
  warning: ['border-warning-200 bg-warning-50 text-warning-800', 'alert', 'Lưu ý'],
  danger: ['border-danger-200 bg-danger-50 text-danger-800', 'x', 'Lỗi'],
};
/** Inline message. Icon + visually-hidden severity prefix so meaning never relies on colour. */
export function Alert({ tone = 'info', title, children, action, className, live = tone === 'danger' ? 'alert' : 'status' }) {
  const [cls, icon, word] = ALERT[tone];
  return (
    <div role={live} className={cx('flex items-start gap-3 rounded-md border px-4 py-3.5', cls, className)}>
      <Icon name={icon} size={20} className="mt-0.5" />
      <div className="min-w-0 flex-1 text-sm">
        {title && <p className="font-bold"><span className="sr-only">{word}: </span>{title}</p>}
        {children && <div className={cx(title && 'mt-0.5', 'text-ink-800')}>{children}</div>}
      </div>
      {action}
    </div>
  );
}
