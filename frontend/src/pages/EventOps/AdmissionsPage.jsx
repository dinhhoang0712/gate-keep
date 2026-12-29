import { useSearchParams } from 'react-router-dom';
import { Button, Card, DateTime, EmptyState, Pagination, Select, Table } from '../../components/ui';
import { DataToolbar, DateTimeField } from '../../components/ui/extra';
import { fromLocalInputValue } from '../../components/ui/extraLogic';
import { OUTCOME_LABELS } from '../../services/admissionHistoryService';
import { opsApi } from './opsApi';
import useLoad from './useLoad';
import { DataState, OutcomeBadge, StaleBanner } from './common';
import { num } from './fmt';
import { EventGate } from './workspace';

const SIZE = 20;

export default function AdmissionsPage() {
  return <EventGate>{(event) => <Inner event={event} />}</EventGate>;
}

function Inner({ event }) {
  const id = event.eventId;
  const [sp, setSp] = useSearchParams();
  const f = { outcome: sp.get('outcome') || '', deviceId: sp.get('deviceId') || '', from: sp.get('from') || '', to: sp.get('to') || '' };
  const page = Math.max(1, Number(sp.get('page')) || 1);
  const set = (patch) => setSp((old) => { const n = new URLSearchParams(old); Object.entries({ page: '', ...patch }).forEach(([k, v]) => (v ? n.set(k, v) : n.delete(k))); return n; }, { replace: true });
  const invalidRange = f.from && f.to && f.to < f.from;
  const devices = useLoad((s) => opsApi.devices(id, s), [id]);
  const res = useLoad((s) => (invalidRange ? Promise.resolve({ items: [], total: 0 }) : opsApi.records(id, {
    page: page - 1, size: SIZE, outcome: f.outcome || undefined, deviceId: f.deviceId || undefined,
    from: f.from ? fromLocalInputValue(f.from) : undefined, to: f.to ? fromLocalInputValue(f.to) : undefined,
  }, s)), [id, f.outcome, f.deviceId, f.from, f.to, page]);
  const active = Boolean(f.outcome || f.deviceId || f.from || f.to);
  const columns = [
    { key: 'time', header: 'Thời gian', primary: true, render: (r) => <DateTime value={r.serverReceivedAt} /> },
    { key: 'outcome', header: 'Kết quả', render: (r) => <OutcomeBadge outcome={r.outcome} /> },
    { key: 'device', header: 'Thiết bị', render: (r) => r.deviceLabel || '—' },
    { key: 'entry', header: 'Lượt vào', align: 'right', render: (r) => (r.entryNo ?? '—') },
    { key: 'ticket', header: 'Vé', render: (r) => (r.ticketId ? <code className="text-xs">…{String(r.ticketId).slice(-8)}</code> : '—') },
    { key: 'detail', header: 'Chi tiết kỹ thuật', render: (r) => <span className="text-xs text-ink-600">{r.detail || '—'}</span> },
  ];
  return (
    <div className="flex flex-col gap-4">
      <h2 className="sr-only">Lịch sử vào cổng</h2>
      <p className="text-sm text-ink-600">Các lượt thiết bị đã gửi lên máy chủ. Gửi lại cùng một yêu cầu không được tính thêm. Không hiển thị nội dung QR hay thông tin người giữ vé. Kết quả ngoại tuyến chỉ xuất hiện sau khi đồng bộ.</p>
      <Card>
        <div role="group" aria-label="Bộ lọc lịch sử" className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Select label="Kết quả" value={f.outcome} onChange={(e) => set({ outcome: e.target.value })} placeholder="Tất cả kết quả" options={Object.entries(OUTCOME_LABELS).map(([value, label]) => ({ value, label }))} />
          <Select label="Thiết bị" value={f.deviceId} onChange={(e) => set({ deviceId: e.target.value })} placeholder="Tất cả thiết bị" options={(devices.data || []).map((d) => ({ value: d.deviceId, label: d.label }))} help={devices.error ? 'Không tải được danh sách thiết bị.' : undefined} />
          <DateTimeField label="Từ" value={f.from} onChange={(v) => set({ from: v })} />
          <DateTimeField label="Đến" value={f.to} onChange={(v) => set({ to: v })} error={invalidRange ? 'Giờ kết thúc phải sau giờ bắt đầu.' : undefined} />
        </div>
      </Card>
      <DataToolbar total={res.data ? `${num(res.data.total)} lượt` : undefined} actions={<><Button variant="ghost" icon="refresh" onClick={res.reload}>Làm mới</Button>{active && <Button variant="secondary" onClick={() => setSp({}, { replace: true })}>Xóa bộ lọc</Button>}</>}>
        <span className="text-sm text-ink-600">{active ? 'Đang lọc' : 'Tất cả lượt gửi'}</span>
      </DataToolbar>
      <StaleBanner res={res} label="Lịch sử" />
      <DataState res={res} skeleton={5}>
        {(data) => (
          <>
            <Table caption="Lịch sử soát vé của sự kiện" columns={columns} rows={data.items} getRowKey={(r) => r.id} busy={res.loading}
              empty={<EmptyState icon="scan" title={active ? 'Không có lượt nào khớp' : 'Chưa có lượt soát vé nào'} description={active ? 'Thử nới bộ lọc hoặc xóa bộ lọc.' : 'Lượt quét sẽ hiện ở đây khi thiết bị bắt đầu gửi lên máy chủ.'} action={active ? <Button variant="secondary" onClick={() => setSp({}, { replace: true })}>Xóa bộ lọc</Button> : undefined} />} />
            {data.items.length > 0 && <Pagination page={page} pageSize={SIZE} total={data.total} onPageChange={(p) => set({ page: String(p) })} />}
          </>
        )}
      </DataState>
    </div>
  );
}
