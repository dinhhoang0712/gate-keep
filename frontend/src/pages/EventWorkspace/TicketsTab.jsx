import { useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Alert, Badge, Button, DateTime, EmptyState, ErrorState, Modal, Pagination, Skeleton, StatusChip, Table, Textarea, useToast } from '../../components/ui';
import { FilterBar, SectionHeader } from '../../components/ui/extra';
import { api, apiError } from './workspaceApi';
import { useAsync } from './useAsync';
import { useEventWorkspace } from './workspaceContext';
import SalesAnalytics from './SalesAnalytics';
import { foldText } from '../../components/ui/extra';

const SIZE = 20;
const FILTERS = [['ISSUED', 'Hợp lệ'], ['VOID', 'Đã vô hiệu'], ['REFUNDED', 'Đã hoàn tiền'], ['TRANSFERRED', 'Đã chuyển nhượng'], ['RESERVED', 'Đang giữ chỗ']];

function VoidModal({ ticket, onClose, onDone }) {
  const [reason, setReason] = useState(''); const [busy, setBusy] = useState(false); const [error, setError] = useState('');
  async function run(e) {
    e.preventDefault();
    if (!reason.trim()) { setError('Nhập lý do vô hiệu hóa.'); return; }
    setBusy(true); setError('');
    try { await api.setTicketStatus(ticket.ticketId, { status: 'VOID', reason: reason.trim() }); await onDone(); } catch (err) { setError(apiError(err).message); } finally { setBusy(false); }
  }
  return <Modal open onClose={busy ? undefined : onClose} title="Vô hiệu hóa vé?" description="Vé sẽ không còn dùng để vào cổng và không thể khôi phục. Hoàn tiền (nếu có) xử lý riêng ở khu quản trị thanh toán."
    footer={<><Button variant="secondary" onClick={onClose} disabled={busy}>Giữ vé</Button><Button variant="danger" type="submit" form="void-form" loading={busy} loadingLabel="Đang xử lý…">Vô hiệu hóa</Button></>}>
    <form id="void-form" onSubmit={run} noValidate className="space-y-3">
      <p className="text-sm text-ink-700">Vé của <strong>{ticket.holderName || ticket.holderEmail || 'khách'}</strong> · <span className="font-mono text-xs">{ticket.ticketId.slice(0, 8)}</span></p>
      <Textarea label="Lý do" required rows={3} maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} help="Tối đa 500 ký tự; được ghi vào nhật ký." />
      {error && <Alert tone="danger">{error}</Alert>}
    </form>
  </Modal>;
}

export default function TicketsTab() {
  const { event, can, reload } = useEventWorkspace();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const page = Math.max(1, Number(params.get('page')) || 1);
  const [q, setQ] = useState(''); const [statuses, setStatuses] = useState([]); const [target, setTarget] = useState(null);
  const list = useAsync((s) => api.tickets(event.eventId, page - 1, SIZE, s), [event.eventId, page]);
  const types = useAsync((s) => api.ticketTypes(event.eventId, s), [event.eventId]);
  const typeName = (id) => types.data?.find((t) => t.ticketTypeId === id)?.name || 'Loại vé';
  const all = useMemo(() => list.data?.content || [], [list.data]);
  const rows = useMemo(() => all.filter((t) => (!statuses.length || statuses.includes(t.status))
    && (!q || foldText(`${t.holderName} ${t.holderEmail} ${t.ticketId}`).includes(foldText(q)))), [all, q, statuses]);
  const filtered = Boolean(q || statuses.length);
  const columns = [
    { key: 'holder', header: 'Người giữ vé', primary: true, render: (t) => <span className="break-words">{t.holderName || '–'}<span className="block text-xs font-normal text-ink-500">{t.holderEmail}</span></span> },
    { key: 'type', header: 'Loại vé', render: (t) => typeName(t.ticketTypeId) },
    { key: 'status', header: 'Trạng thái', render: (t) => <StatusChip domain="ticket" value={t.status} /> },
    { key: 'issued', header: 'Phát hành', render: (t) => (t.issuedAt ? <DateTime value={t.issuedAt} /> : '–') },
    { key: 'owner', header: 'Nguồn', render: (t) => (t.ownerEmail ? 'Mua vé' : <Badge tone="info" icon="star">Vé mời</Badge>) },
    { key: 'id', header: 'Mã vé', render: (t) => <span className="font-mono text-xs">{t.ticketId.slice(0, 8)}</span> },
    { key: 'act', header: 'Thao tác', align: 'right', render: (t) => (t.status === 'ISSUED' && can.voidTicket ? <Button size="sm" variant="secondary" onClick={() => setTarget(t)}>Vô hiệu hóa</Button> : '–') },
  ];
  return (
    <div className="space-y-8">
      <SalesAnalytics eventId={event.eventId} />
      <section aria-labelledby="ticket-list" className="space-y-4">
        <SectionHeader id="ticket-list" title="Danh sách vé" description="Tìm và lọc chỉ áp dụng cho các vé trong trang đang xem." />
        <FilterBar search={q} onSearch={setQ} placeholder="Tên, email hoặc mã vé" searchLabel="Tìm trong trang này"
          chips={FILTERS.map(([id, label]) => ({ id, label, active: statuses.includes(id) }))} onToggleChip={(id) => setStatuses((s) => (s.includes(id) ? s.filter((x) => x !== id) : [...s, id]))}
          onReset={filtered ? () => { setQ(''); setStatuses([]); } : undefined} summary={list.data ? `${rows.length} / ${all.length} vé trong trang · tổng ${list.data.totalElements}` : undefined} />
        <div aria-live="polite">
          {list.loading && !list.data && <Skeleton lines={6} label="Đang tải danh sách vé" />}
          {list.error && <ErrorState description={list.error.message} onRetry={list.reload} />}
          {list.data && (rows.length === 0
            ? <EmptyState icon="ticket" title={filtered ? 'Không có vé phù hợp trong trang này' : 'Chưa có vé nào'} description={filtered ? 'Bỏ bớt bộ lọc hoặc sang trang khác.' : 'Vé sẽ xuất hiện khi khách mua hoặc bạn phát vé mời.'} />
            : <Table caption="Vé của sự kiện" columns={columns} rows={rows} getRowKey={(t) => t.ticketId} busy={list.loading} />)}
        </div>
        {list.data && list.data.totalElements > 0 && <Pagination page={page} pageSize={SIZE} total={list.data.totalElements ?? 0} onPageChange={(p) => setParams({ page: String(p) })} />}
      </section>
      {target && <VoidModal ticket={target} onClose={() => setTarget(null)} onDone={async () => { setTarget(null); toast({ tone: 'success', title: 'Đã vô hiệu hóa vé' }); list.reload(); reload(); }} />}
    </div>
  );
}
