import { useState } from 'react';
import { Badge, Card, CardHeader, EmptyState, Pagination, Select, StatusChip, Table } from '../../components/ui';
import { DateTime } from '../../components/ui';
import { opsApi } from './opsApi';
import useLoad from './useLoad';
import { DataState } from './common';

const EMAIL_TYPES = { TICKET_ISSUED: 'Vé đã phát hành', TICKET_RESEND: 'Gửi lại vé', TICKET_VOIDED: 'Vé bị vô hiệu', WAITLIST_OFFERED: 'Lời mời danh sách chờ', EVENT_CANCELLED: 'Sự kiện bị hủy' };
const STATUSES = ['PENDING', 'SENT', 'FAILED', 'UNKNOWN', 'SKIPPED'];

/** ORG-09 / T68: read-only delivery status. Recipient is masked by the server. No retry action for organizers (GAP-23). */
export default function EmailStatusPanel({ eventId, size = 10 }) {
  const [status, setStatus] = useState(''), [type, setType] = useState(''), [page, setPage] = useState(1);
  const res = useLoad((signal) => opsApi.notifications(eventId, { status: status || undefined, type: type || undefined, page: page - 1, size }, signal), [eventId, status, type, page, size]);
  const columns = [
    { key: 'type', header: 'Loại', primary: true, render: (r) => EMAIL_TYPES[r.type] || r.type },
    { key: 'recipient', header: 'Người nhận (đã che)', render: (r) => <span className="font-mono text-xs">{r.recipient}</span> },
    { key: 'status', header: 'Trạng thái', render: (r) => <StatusChip domain="email" value={r.status} /> },
    { key: 'attempts', header: 'Số lần thử', align: 'right', render: (r) => r.attempts },
    { key: 'next', header: 'Lần thử kế', render: (r) => (r.nextAttemptAt ? <DateTime value={r.nextAttemptAt} /> : '—') },
    { key: 'err', header: 'Mã lỗi', render: (r) => (r.lastErrorCode ? <code className="text-xs">({r.lastErrorCode})</code> : '—') },
    { key: 'created', header: 'Tạo lúc', render: (r) => <DateTime value={r.createdAt} /> },
    { key: 'sent', header: 'Gửi lúc', render: (r) => (r.sentAt ? <DateTime value={r.sentAt} /> : '—') },
  ];
  return (
    <Card>
      <CardHeader title="Trạng thái email" description="Chỉ đọc. “Đã gửi” nghĩa là nhà cung cấp email đã nhận yêu cầu, chưa chắc thư đã vào hộp thư." actions={<Badge tone="info" icon="info">Hợp đồng chưa chốt</Badge>} />
      <div className="mb-4 grid gap-3 sm:grid-cols-2">
        <Select label="Trạng thái" value={status} onChange={(e) => { setStatus(e.target.value); setPage(1); }} placeholder="Tất cả" options={STATUSES.map((s) => ({ value: s, label: { PENDING: 'Đang chờ', SENT: 'Đã gửi', FAILED: 'Gửi lỗi', UNKNOWN: 'Chưa rõ', SKIPPED: 'Bỏ qua' }[s] }))} />
        <Select label="Loại" value={type} onChange={(e) => { setType(e.target.value); setPage(1); }} placeholder="Tất cả" options={Object.entries(EMAIL_TYPES).map(([value, label]) => ({ value, label }))} />
      </div>
      <DataState res={res} unsupported={{ title: 'Trạng thái email', gap: 'T68 / ORG-09 (GAP-23)', note: 'Máy chủ hiện tại chưa cung cấp danh sách email theo sự kiện (V27 chưa áp dụng).' }}>
        {(data) => (
          <>
            <Table caption="Danh sách email của sự kiện" columns={columns} rows={data.items} getRowKey={(r) => r.deliveryId} busy={res.loading}
              empty={<EmptyState icon="info" title="Chưa có email nào" description="Chưa có email nào cho sự kiện này khớp bộ lọc." />} />
            {data.items.length > 0 && <div className="mt-4"><Pagination page={page} pageSize={size} total={data.total} onPageChange={setPage} /></div>}
            <p className="mt-3 text-xs text-ink-600">Trạng thái “Chưa rõ” = không xác định được kết quả sau khi hết lần thử. Organizer không có thao tác gửi lại hay khắc phục.</p>
          </>
        )}
      </DataState>
    </Card>
  );
}
