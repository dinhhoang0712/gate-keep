import { useMemo, useState } from 'react';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, Modal, PageHeader, Pagination, Select, Skeleton, Table } from '../../components/ui';
import { BarChart, CopyField, SearchSelect, StatCard } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import { devicesApi, offlineApi } from './api';
import { settleCounts } from './counts';
import { DESIGNATION_SHORT, DESIGNATION_STATE, RESOLUTION, label } from './labels';
import { ListSkeleton, LoadError, Mono } from './common';
import { useRemote, useUrlFilters } from './hooks';
import { CODE_TEXT, offlineError } from './helpers';
import { DesignationDrawer, StateChip } from './offlineParts';

const SIZE = 10;
const STATES = Object.keys(DESIGNATION_STATE);

function Create({ open, onClose, events, devices, onCreated }) {
  const [eventId, setEventId] = useState('');
  const [deviceId, setDeviceId] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const eligible = devices.filter((d) => d.status === 'ACTIVE' && (!d.eventId || d.eventId === eventId));
  const reset = () => { setEventId(''); setDeviceId(''); setError(''); };
  const close = () => { if (!busy) { reset(); onClose(); } };
  const submit = async (e) => {
    e.preventDefault();
    if (!eventId || !deviceId || busy) return;
    setBusy(true); setError('');
    try { const d = await offlineApi.create({ eventId, deviceId }); reset(); onCreated(d); } catch (err) { setError(offlineError(err)); } finally { setBusy(false); }
  };
  return (
    <Modal open={open} onClose={close} dismissible={!busy} title="Chỉ định thiết bị quét offline" description="Một thiết bị chỉ được quét offline cho đúng một sự kiện, sau khi bạn kích hoạt."
      footer={<><Button variant="secondary" onClick={close} disabled={busy}>Hủy</Button><Button type="submit" form="designate-form" loading={busy} loadingLabel="Đang tạo" disabled={!eventId || !deviceId}>Chỉ định</Button></>}>
      <form id="designate-form" onSubmit={submit} className="grid min-h-[22rem] content-start gap-4">
        <SearchSelect label="Sự kiện" required value={eventId} onChange={(v) => { setEventId(v); setDeviceId(''); }} placeholder="Gõ để tìm sự kiện…" help="Chỉ sự kiện đang mở bán đủ điều kiện."
          options={events.filter((ev) => ev.status === 'PUBLISHED').map((ev) => ({ value: ev.eventId, label: ev.name }))} />
        <SearchSelect label="Thiết bị" required value={deviceId} onChange={setDeviceId} placeholder={eventId ? 'Gõ để tìm thiết bị…' : 'Chọn sự kiện trước'}
          options={eligible.map((d) => ({ value: d.deviceId, label: `${d.label}${d.eventId ? '' : ' (mọi sự kiện)'}` }))}
          help={eventId && !eligible.length ? 'Không có thiết bị hoạt động phù hợp. Thêm thiết bị ở mục Thiết bị cổng.' : undefined} />
        <Alert tone="info">Kết quả quét offline luôn là <strong>tạm thời</strong> cho đến khi thiết bị đồng bộ và máy chủ xác nhận.</Alert>
        {error && <Alert tone="danger" title="Chưa chỉ định được">{error}</Alert>}
      </form>
    </Modal>
  );
}

function BundleKeys() {
  const { data, loading, error, reload } = useRemote((signal) => offlineApi.bundleKeys(signal), []);
  return (
    <Card>
      <CardHeader title="Khóa xác minh gói offline" description="Đối chiếu vân tay qua kênh khác trước khi nhập vào thiết bị. Thiết bị không tin khóa nằm trong gói." />
      {loading && !data ? <Skeleton lines={2} /> : error ? (
        error.code === 'OFFLINE_BUNDLE_NOT_CONFIGURED' || error.code === 'OFFLINE_GATE_DISABLED'
          ? <Alert tone="warning" title="Chưa có khóa">{CODE_TEXT[error.code]}</Alert> : <LoadError error={error} onRetry={reload} title="Không tải được khóa" />
      ) : !data?.length ? <EmptyState icon="lock" title="Chưa có khóa" /> : (
        <div className="grid gap-3">
          {data.length > 1 && data.every((k) => k.jwk) && (
            <CopyField label="Tất cả khóa công khai (JSON mảng JWK)" value={JSON.stringify(data.map((k) => k.jwk))} />
          )}
          <ul className="grid grid-cols-[minmax(0,1fr)] gap-3">{data.map((k) => (
            <li key={k.kid} className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border border-ink-200 p-3">
              <p className="flex flex-wrap items-center gap-2"><Mono>{k.kid}</Mono>{k.current ? <Badge tone="success" icon="check">Hiện hành</Badge> : <Badge tone="neutral" icon="clock">Đang rút</Badge>}</p>
              {k.jwk && <CopyField label="Khóa công khai (JWK)" value={JSON.stringify(k.jwk)} />}
              <CopyField label="Vân tay SHA-256" value={k.fingerprint} />
            </li>))}</ul>
        </div>
      )}
    </Card>
  );
}

export default function AdminOfflineAuthority() {
  const { values, page, set, reset, active } = useUrlFilters({ eventId: '', status: '' });
  const [creating, setCreating] = useState(false);
  const [open, setOpen] = useState(null);
  const [notice, setNotice] = useState('');
  const counts = useRemote(async (signal) => {
    const [all, ...rows] = await Promise.allSettled([offlineApi.list({ size: 1 }, signal), ...STATES.map((s) => offlineApi.list({ status: s, size: 1 }, signal))]);
    return settleCounts(STATES, rows, all.status === 'fulfilled' ? all.value.totalElements ?? null : null);
  }, []);
  const countMap = counts.data?.counts;
  const events = useRemote((signal) => devicesApi.events(signal), []);
  const devices = useRemote((signal) => devicesApi.list(signal), []);
  const list = useRemote((signal) => offlineApi.list({ eventId: values.eventId, status: values.status, page: page - 1, size: SIZE }, signal), [values.eventId, values.status, page]);
  const eventList = useMemo(() => (Array.isArray(events.data) ? events.data : events.data?.content || []), [events.data]);
  const deviceList = useMemo(() => (Array.isArray(devices.data) ? devices.data : []), [devices.data]);
  const eventName = (id) => eventList.find((e) => e.eventId === id)?.name || `Sự kiện ${String(id).slice(0, 8)}…`;
  const deviceName = (id) => deviceList.find((x) => x.deviceId === id)?.label || `Thiết bị ${String(id).slice(0, 8)}…`;
  const items = list.data?.content || [];
  const total = list.data?.totalElements ?? 0;
  const refreshAll = () => { list.reload(); counts.reload(); };
  const columns = [
    { key: 'dev', header: 'Thiết bị', primary: true, render: (r) => <button type="button" onClick={() => setOpen(r)} className="text-left font-semibold text-brand-700 underline-offset-2 hover:underline">{deviceName(r.deviceId)}<span className="block text-xs font-normal text-ink-600">{eventName(r.eventId)}</span></button> },
    { key: 'state', header: 'Trạng thái', render: (r) => <StateChip value={r.state} /> },
    { key: 'epoch', header: 'Epoch', align: 'right', render: (r) => r.epoch },
    { key: 'res', header: 'Kết quả đóng', render: (r) => (r.state === 'CLOSED' && r.resolution ? label(RESOLUTION, r.resolution) : '–') },
    { key: 'granted', header: 'Chỉ định lúc', render: (r) => formatDateTime(r.grantedAt) },
    { key: 'changed', header: 'Đổi trạng thái', render: (r) => formatDateTime(r.stateChangedAt) },
    { key: 'a', header: 'Thao tác', render: (r) => <Button size="sm" variant="secondary" onClick={() => setOpen(r)}>Quản lý</Button> },
  ];
  const chart = countMap && STATES.every((s) => countMap[s] !== null) ? STATES.map((s) => ({ label: DESIGNATION_SHORT[s], value: countMap[s] })) : [];
  return (
    <>
      <PageHeader title="Authority quét offline" description="Chỉ định thiết bị được quét khi mất mạng, quản lý vòng đời và rà soát kết quả." breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Authority offline' }]}
        actions={<Button icon="plus" onClick={() => setCreating(true)}>Chỉ định thiết bị</Button>} />
      <Alert tone="warning" title="Kết quả offline luôn là tạm thời" className="mb-4">Quét offline chỉ được ghi nhận chính thức sau khi thiết bị đồng bộ và máy chủ xác nhận. Thu hồi, hết hạn hay đóng không chứng minh vé chưa được dùng.</Alert>
      {notice && <Alert tone="success" className="mb-4">{notice}</Alert>}
      <div className="mb-6 grid grid-cols-2 gap-3 lg:grid-cols-5">
        {STATES.map((s) => <StatCard key={s} label={DESIGNATION_STATE[s]} value={countMap?.[s] ?? '–'} loading={counts.loading && !counts.data} />)}
      </div>
      <div className="grid gap-6">
        <div className="grid gap-4">
          <div className="flex flex-wrap items-end gap-3 rounded-xl border border-ink-200 bg-surface p-3">
            <SearchSelect label="Sự kiện" className="min-w-0 basis-full flex-1 sm:basis-60" value={values.eventId} onChange={(v) => set({ eventId: v })} placeholder="Mọi sự kiện (gõ để tìm)" options={eventList.map((ev) => ({ value: ev.eventId, label: ev.name }))} />
            <Select label="Trạng thái" wrapperClassName="min-w-36 flex-1" value={values.status} onChange={(e) => set({ status: e.target.value })} placeholder="Mọi trạng thái" options={STATES.map((s) => ({ value: s, label: DESIGNATION_STATE[s] }))} />
            {active > 0 && <Button variant="ghost" onClick={reset}>Xóa bộ lọc</Button>}
            <p role="status" className="ml-auto text-sm text-ink-600">{list.loading ? 'Đang tải…' : `${total} designation`}</p>
          </div>
          {list.loading && !list.data ? <ListSkeleton /> : list.error ? <LoadError error={{ ...list.error, code: list.error.status === 405 ? null : list.error.code, message: list.error.status === 405 ? CODE_TEXT.METHOD_NOT_ALLOWED : CODE_TEXT[list.error.code] || list.error.message }} onRetry={list.reload} /> : (
            <>
              <Table caption="Danh sách designation offline" columns={columns} rows={items} getRowKey={(r) => r.designationId} busy={list.loading}
                empty={<EmptyState icon="wifiOff" title={active ? 'Không có designation phù hợp' : 'Chưa có designation nào'} description={active ? undefined : 'Chỉ định một thiết bị để cho phép quét khi mất mạng.'} />} />
              {total > SIZE && <Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => set({ page: p })} />}
            </>
          )}
        </div>
        {chart.length > 0 && <Card><CardHeader title="Designation theo trạng thái" /><BarChart title="Số designation theo trạng thái" data={chart} unit="designation" height={180} /></Card>}
        <BundleKeys />
      </div>
      <Create open={creating} onClose={() => setCreating(false)} events={eventList} devices={deviceList}
        onCreated={(d) => { setCreating(false); setNotice('Đã chỉ định thiết bị. Hãy kích hoạt để cho phép quét offline.'); refreshAll(); setOpen(d); }} />
      {open && <DesignationDrawer key={open.designationId} designation={open} eventName={eventName(open.eventId)} deviceName={deviceName(open.deviceId)} onClose={() => setOpen(null)} onChanged={refreshAll} />}
    </>
  );
}
