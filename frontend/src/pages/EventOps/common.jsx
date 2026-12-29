import { Alert, Badge, ErrorState, Skeleton } from '../../components/ui';
import { OUTCOME_LABELS } from '../../services/admissionHistoryService';import { OUTCOME_TONE, hhmm } from './fmt';

export function OutcomeBadge({ outcome }) {
  const [tone, icon] = OUTCOME_TONE[outcome] || ['danger', 'x'];
  return <Badge tone={tone} icon={icon}>{OUTCOME_LABELS[outcome] || outcome}</Badge>;
}

/** Honest "not supported here" block. `gap` is the register id; nothing is faked. */
export function Unsupported({ title, gap, children }) {
  return (
    <Alert tone="info" title={`${title} — chưa hỗ trợ trên môi trường này`}>
      {children}
      <p className="mt-1 text-xs text-ink-600">Mã theo dõi: {gap}. Hệ thống không hiển thị số liệu thay thế.</p>
    </Alert>
  );
}

/**
 * Standard async states for one resource `res` (from useLoad). `unsupported` = { title, gap, note } turns 404/405/501 into the honest block.
 * Children render with the data; stale data stays visible while a background refresh fails.
 */
export function DataState({ res, unsupported, skeleton = 3, children, isEmpty, empty }) {
  if (res.loading && !res.data) return <Skeleton lines={skeleton} />;
  if (res.error && !res.data) {
    const { kind, message } = res.error;
    if (unsupported && ['notfound', 'unsupported'].includes(kind)) return <Unsupported title={unsupported.title} gap={unsupported.gap}>{unsupported.note}</Unsupported>;
    if (kind === 'forbidden') return <Alert tone="warning" title="Không có quyền">{message}</Alert>;
    return <ErrorState description={message} onRetry={res.reload} />;
  }
  if (isEmpty?.(res.data)) return empty;
  return children(res.data);
}

export function StaleBanner({ res, label = 'Dữ liệu' }) {
  if (!res.error || !res.data) return null;
  return (
    <Alert tone="warning" title={`Không cập nhật được${res.updatedAt ? ` từ ${hhmm(res.updatedAt)}` : ''}`}
      action={<button type="button" onClick={res.reload} className="min-h-11 rounded-md px-3 text-sm font-semibold text-brand-700 underline">Thử lại</button>}>
      {label} bên dưới là lần tải gần nhất, có thể đã cũ. {res.error.message}
    </Alert>
  );
}
