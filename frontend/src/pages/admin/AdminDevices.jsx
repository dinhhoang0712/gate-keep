import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from '../../contexts/useAuth';
import { Alert, Badge, Button, EmptyState, Input, Modal, PageHeader, Pagination, Select, StatusChip, Table } from '../../components/ui';
import { ConfirmDialog, CopyField, FilterBar, StatCard } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { devicesApi, errorInfo } from './api';
import { ListSkeleton, LoadError, Mono } from './common';
import { useRemote, useUrlFilters } from './hooks';

const SIZE = 10;
const norm = (v) => String(v ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/gi, 'd').toLowerCase();

function CreateDevice({ open, onClose, events, onCreated }) {
  const [label, setLabel] = useState('');
  const [eventId, setEventId] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [created, setCreated] = useState(null);
  const [saved, setSaved] = useState(false);
  const trimmed = label.trim();
  const problem = !trimmed ? 'Cần đặt tên thiết bị.' : trimmed.length > 255 ? 'Tối đa 255 ký tự.' : '';
  const [touched, setTouched] = useState(false);
  const reset = () => { setLabel(''); setEventId(''); setError(null); setCreated(null); setSaved(false); setTouched(false); };
  const close = () => { if (busy) return; if (created && !saved) return; reset(); onClose(); };
  const submit = async (e) => {
    e.preventDefault(); setTouched(true);
    if (problem || busy) return;
    setBusy(true); setError(null);
    try { const d = await devicesApi.create({ label: trimmed, eventId: eventId || null }); setCreated(d); onCreated(); } catch (err) { setError(errorInfo(err)); } finally { setBusy(false); }
  };
  return (
    <Modal open={open} onClose={close} dismissible={!busy && (!created || saved)} title={created ? 'Đã tạo thiết bị' : 'Thêm thiết bị cổng'}
      description={created ? undefined : 'Thiết bị dùng khóa riêng để quét vé. Khóa chỉ hiện một lần sau khi tạo.'}
      footer={created
        ? <Button onClick={() => { reset(); onClose(); }} disabled={!saved}>Xong</Button>
        : <><Button variant="secondary" onClick={close} disabled={busy}>Hủy</Button><Button type="submit" form="device-form" loading={busy} loadingLabel="Đang tạo">Tạo thiết bị</Button></>}>
      {created ? (
        <div className="grid gap-4">
          <Alert tone="warning" title="Sao chép khóa ngay">Khóa này sẽ không hiển thị lại. Nếu mất, hãy thu hồi thiết bị và tạo thiết bị mới.</Alert>
          <CopyField label="Khóa thiết bị" value={created.apiKey} />
          <label className="flex min-h-11 items-center gap-3 text-sm font-medium text-ink-900"><input type="checkbox" className="size-5 accent-brand-600" checked={saved} onChange={(e) => setSaved(e.target.checked)} />Tôi đã lưu khóa ở nơi an toàn</label>
        </div>
      ) : (
        <form id="device-form" onSubmit={submit} className="grid gap-4" noValidate>
          <Input label="Tên thiết bị" required value={label} onChange={(e) => setLabel(e.target.value)} onBlur={() => setTouched(true)} error={touched ? problem : ''} maxLength={255} placeholder="Ví dụ: Cổng A - máy 1" />
          <Select label="Phạm vi" value={eventId} onChange={(e) => setEventId(e.target.value)} help="Thiết bị gắn sự kiện chỉ quét được vé của sự kiện đó." options={[{ value: '', label: 'Mọi sự kiện (chỉ Quản trị viên)' }, ...events.map((ev) => ({ value: ev.eventId, label: ev.name }))]} />
          {error && <Alert tone="danger" title="Chưa tạo được thiết bị">{error.message}{error.code ? ` (Mã lỗi: ${error.code})` : ''}</Alert>}
        </form>
      )}
    </Modal>
  );
}

function OrganizerHint() {
  const { data, loading, error, reload } = useRemote((signal) => devicesApi.events(signal), []);
  const list = Array.isArray(data) ? data : data?.content || [];
  return (
    <>
      <PageHeader title="Thiết bị cổng" description="Thiết bị được quản lý theo từng sự kiện của bạn." />
      {loading && !data ? <ListSkeleton /> : error ? <LoadError error={error} onRetry={reload} /> : !list.length ? <EmptyState icon="calendar" title="Bạn chưa có sự kiện" description="Tạo sự kiện trước, sau đó thêm thiết bị cho sự kiện đó." /> : (
        <ul className="grid gap-2">{list.map((ev) => <li key={ev.eventId}><Link to={`/manage/events/${ev.eventId}/devices`} className="flex min-h-11 items-center justify-between rounded-lg border border-ink-200 bg-surface px-4 py-3 font-semibold text-brand-700 hover:border-brand-400">{ev.name}<span aria-hidden="true">›</span></Link></li>)}</ul>
      )}
    </>
  );
}

export default function AdminDevices() {
  const { user } = useAuth();
  if (!user?.roles?.includes('ADMIN')) return <OrganizerHint />;
  return <AdminDevicesAll />;
}

function AdminDevicesAll() {
  const { values, page, set, reset, active } = useUrlFilters({ q: '', status: '', scope: '' });
  const [creating, setCreating] = useState(false);
  const [revoking, setRevoking] = useState(null);
  const [revokeError, setRevokeError] = useState('');
  const [notice, setNotice] = useState('');
  const devices = useRemote((signal) => devicesApi.list(signal), []);
  const events = useRemote((signal) => devicesApi.events(signal), []);
  const eventList = useMemo(() => (Array.isArray(events.data) ? events.data : events.data?.content || []), [events.data]);
  const nameOf = (id) => (id ? eventList.find((e) => e.eventId === id)?.name || `Sự kiện ${id.slice(0, 8)}…` : 'Mọi sự kiện');
  const all = useMemo(() => (Array.isArray(devices.data) ? devices.data : []), [devices.data]);
  const filtered = useMemo(() => {
    const s = norm(values.q.trim());
    return all.filter((d) => (!values.status || d.status === values.status) && (!values.scope || (values.scope === 'event') === !!d.eventId)
      && (!s || norm(`${d.label} ${d.deviceId} ${nameOf(d.eventId)}`).includes(s)));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [all, values.q, values.status, values.scope, eventList]);
  const visible = filtered.slice((page - 1) * SIZE, page * SIZE);
  const activeCount = all.filter((d) => d.status === 'ACTIVE').length;
  const columns = [
    { key: 'label', header: 'Thiết bị', primary: true, render: (d) => <span><span className="font-semibold text-ink-900">{d.label}</span><span className="block"><Mono>{d.deviceId}</Mono></span></span> },
    { key: 'scope', header: 'Phạm vi', render: (d) => (d.eventId ? nameOf(d.eventId) : <Badge tone="brand" icon="calendar">Mọi sự kiện</Badge>) },
    { key: 'status', header: 'Trạng thái', render: (d) => <StatusChip domain="device" value={d.status} /> },
    { key: 'seen', header: 'Kết nối gần nhất', render: (d) => (d.lastSeenAt ? formatDateTime(d.lastSeenAt) : <span className="text-ink-600">Chưa từng kết nối</span>) },
    { key: 'created', header: 'Tạo lúc', render: (d) => formatDateTime(d.createdAt) },
    { key: 'actions', header: 'Thao tác', render: (d) => (d.status === 'ACTIVE' ? <Button size="sm" variant="danger" icon="ban" onClick={() => { setRevokeError(''); setRevoking(d); }}>Thu hồi</Button> : <span className="text-sm text-ink-600">Đã thu hồi {formatDateTime(d.revokedAt)}</span>) },
  ];
  return (
    <>
      <PageHeader title="Thiết bị cổng" description="Mọi thiết bị quét vé trên hệ thống. Thu hồi là vĩnh viễn; thiết bị bị thu hồi không quét được nữa." breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Thiết bị cổng' }]}
        actions={<Button icon="plus" onClick={() => setCreating(true)}>Thêm thiết bị</Button>} />
      {notice && <Alert tone="success" className="mb-4">{notice}</Alert>}
      <div className="mb-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatCard label="Tổng thiết bị" value={all.length} icon="device" loading={devices.loading && !devices.data} />
        <StatCard label="Đang hoạt động" value={activeCount} icon="check" loading={devices.loading && !devices.data} />
        <StatCard label="Đã thu hồi" value={all.length - activeCount} icon="ban" loading={devices.loading && !devices.data} />
        <StatCard label="Chưa từng kết nối" value={all.filter((d) => !d.lastSeenAt && d.status === 'ACTIVE').length} icon="clock" loading={devices.loading && !devices.data} />
      </div>
      <div className="grid gap-4">
        <FilterBar search={values.q} onSearch={(q) => set({ q })} placeholder="Tìm theo tên, mã thiết bị hoặc sự kiện" searchLabel="Tìm thiết bị" onReset={active ? reset : undefined} summary={devices.loading ? 'Đang tải…' : `${filtered.length} thiết bị${active ? ' phù hợp bộ lọc' : ''}`}>
          <Select label="Trạng thái" wrapperClassName="min-w-36 flex-1" value={values.status} onChange={(e) => set({ status: e.target.value })} placeholder="Tất cả" options={[{ value: 'ACTIVE', label: 'Đang hoạt động' }, { value: 'REVOKED', label: 'Đã thu hồi' }]} />
          <Select label="Phạm vi" wrapperClassName="min-w-36 flex-1" value={values.scope} onChange={(e) => set({ scope: e.target.value })} placeholder="Tất cả" options={[{ value: 'global', label: 'Mọi sự kiện' }, { value: 'event', label: 'Một sự kiện' }]} />
        </FilterBar>
        {devices.loading && !devices.data ? <ListSkeleton /> : devices.error ? <LoadError error={devices.error} onRetry={devices.reload} /> : (
          <>
            <Table caption="Danh sách thiết bị cổng" columns={columns} rows={visible} getRowKey={(d) => d.deviceId}
              empty={<EmptyState icon="device" title={active ? 'Không có thiết bị phù hợp' : 'Chưa có thiết bị'} description={active ? 'Thử bỏ bớt bộ lọc.' : 'Thêm thiết bị để bắt đầu quét vé tại cổng.'} />} />
            {filtered.length > SIZE && <Pagination page={page} pageSize={SIZE} total={filtered.length} onPageChange={(p) => set({ page: p })} />}
          </>
        )}
      </div>
      <CreateDevice open={creating} onClose={() => setCreating(false)} events={eventList} onCreated={devices.reload} />
      <ConfirmDialog open={!!revoking} onClose={() => setRevoking(null)} title="Thu hồi thiết bị này?" confirmLabel="Thu hồi vĩnh viễn" error={revokeError}
        description={revoking && `${revoking.label} · ${nameOf(revoking.eventId)}`}
        consequences={['Thiết bị không thể quét vé nữa, không thể khôi phục.', 'Quét offline chưa đồng bộ của thiết bị này cần được rà soát riêng.', 'Cần tạo thiết bị mới nếu muốn tiếp tục dùng.']}
        onConfirm={async () => {
          try { await devicesApi.revoke(revoking.deviceId); setNotice(`Đã thu hồi thiết bị "${revoking.label}".`); setRevoking(null); devices.reload(); } catch (e) { setRevokeError(errorInfo(e).message); }
        }} />
    </>
  );
}
