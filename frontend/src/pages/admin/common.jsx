import { Badge, ErrorState, Skeleton } from '../../components/ui';

export function ListSkeleton({ rows = 5 }) {
  return (
    <div role="status" aria-label="Đang tải" className="grid gap-2 rounded-xl border border-ink-200 bg-surface p-4">
      {Array.from({ length: rows }, (_, i) => <Skeleton key={i} className="h-10 w-full" />)}
    </div>
  );
}

export function LoadError({ error, onRetry, title }) {
  if (error?.status === 403) return <ErrorState title="Không đủ quyền" description="Tài khoản của bạn không có quyền xem mục này. Chỉ Quản trị viên được truy cập khu vực quản trị." />;
  return <ErrorState title={title || 'Không tải được dữ liệu'} description={[error?.message, error?.code && `Mã lỗi: ${error.code}`].filter(Boolean).join(' · ') || undefined} onRetry={onRetry} />;
}

export function Mono({ children }) {
  return <span className="break-all font-mono text-xs text-ink-700">{children}</span>;
}

/** Status chip with icon + text from a [tone, icon] table. */
export function ToneChip({ table, labels, value }) {
  const [tone, icon] = table[value] || ['neutral', 'help'];
  return <Badge tone={tone} icon={icon}>{labels[value] || value || 'Không xác định'}</Badge>;
}

