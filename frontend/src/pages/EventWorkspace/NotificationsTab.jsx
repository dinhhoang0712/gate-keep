import { useState } from 'react';
import { Alert, DateTime, EmptyState, ErrorState, Pagination, Select, Skeleton, StatusChip, Table } from '../../components/ui';
import { SectionHeader } from '../../components/ui/extra';
import { api } from './workspaceApi';
import { useAsync } from './useAsync';
import { useEventWorkspace } from './workspaceContext';

const SIZE = 20;
const STATUS = [['PENDING', 'Đang chờ'], ['SENT', 'Đã gửi'], ['FAILED', 'Gửi lỗi'], ['UNKNOWN', 'Chưa rõ'], ['SKIPPED', 'Bỏ qua']];
const TYPES = [['TICKET_ISSUED', 'Phát hành vé'], ['TICKET_RESEND', 'Gửi lại vé'], ['TICKET_VOIDED', 'Vé bị vô hiệu'], ['WAITLIST_OFFERED', 'Mời từ danh sách chờ'], ['EVENT_CANCELLED', 'Sự kiện bị hủy']];
const typeLabel = (v) => TYPES.find(([k]) => k === v)?.[1] || v;

/** Email delivery status per event (T68). Recipients arrive masked from the server; nothing is unmasked here. */
export default function NotificationsTab() {
  const { event } = useEventWorkspace();
  const [status, setStatus] = useState(''); const [type, setType] = useState(''); const [page, setPage] = useState(1);
  const res = useAsync((s) => api.notifications(event.eventId, { status, type, page: page - 1, size: SIZE }, s), [event.eventId, status, type, page]);
  const items = res.data?.items || [];
  const columns = [
    { key: 'type', header: 'Loại email', primary: true, render: (n) => typeLabel(n.type) },
    { key: 'to', header: 'Người nhận', render: (n) => <span className="font-mono text-xs">{n.recipient}</span> },
    { key: 'status', header: 'Trạng thái', render: (n) => <StatusChip domain="email" value={n.status} /> },
    { key: 'attempts', header: 'Số lần thử', align: 'right', render: (n) => n.attempts },
    { key: 'when', header: 'Thời điểm', render: (n) => (n.sentAt ? <>Gửi <DateTime value={n.sentAt} /></> : n.nextAttemptAt ? <>Thử lại <DateTime value={n.nextAttemptAt} /></> : <DateTime value={n.createdAt} />) },
    { key: 'err', header: 'Mã lỗi', render: (n) => n.lastErrorCode || '–' },
  ];
  return (
    <div className="space-y-4">
      <SectionHeader title="Thông báo email" description="Trạng thái gửi email vé, vô hiệu hóa và hủy sự kiện. Địa chỉ người nhận được che một phần." />
      <div className="grid gap-3 sm:grid-cols-2 sm:max-w-xl">
        <Select label="Trạng thái" value={status} onChange={(e) => { setStatus(e.target.value); setPage(1); }} placeholder="Tất cả" options={STATUS.map(([value, label]) => ({ value, label }))} />
        <Select label="Loại email" value={type} onChange={(e) => { setType(e.target.value); setPage(1); }} placeholder="Tất cả" options={TYPES.map(([value, label]) => ({ value, label }))} />
      </div>
      <div aria-live="polite">
        {res.loading && !res.data && <Skeleton lines={5} label="Đang tải trạng thái email" />}
        {res.error && (res.error.status === 404
          ? <Alert tone="info" title="Chưa hỗ trợ">Máy chủ này chưa cung cấp trạng thái thông báo (T68).</Alert>
          : <ErrorState description={res.error.message} onRetry={res.reload} />)}
        {res.data && (items.length === 0
          ? <EmptyState icon="info" title="Chưa có email nào" description={status || type ? 'Không có email khớp bộ lọc.' : 'Email sẽ xuất hiện khi có vé được phát hành hoặc gửi lại.'} />
          : <Table caption="Trạng thái email" columns={columns} rows={items} getRowKey={(n) => n.deliveryId} busy={res.loading} />)}
      </div>
      {res.data && res.data.total > 0 && <Pagination page={page} pageSize={SIZE} total={res.data.total} onPageChange={setPage} />}
    </div>
  );
}
