import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Badge, Button, Drawer, EmptyState, PageHeader, Pagination, Select, Skeleton, Table } from '../../components/ui';
import { FilterBar } from '../../components/ui/extra';
import { formatDateRange, formatDateTime } from '../../components/ui/format';
import { KeyValueList } from '../../components/ui';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { imageUrl } from '../../utils/eventPresentation';
import { eventsApi } from './api';
import { CATEGORY, EVENT_STATUS, EVENT_TONE } from './labels';
import { ListSkeleton, LoadError, ToneChip } from './common';
import { useRemote, useUrlFilters } from './hooks';
import { money } from './helpers';

const SIZE = 10;

function Banner({ url }) {
  const src = imageUrl(url, 'thumbnail', TICKETING_SERVICE_URL);
  const [brokenSrc, setBrokenSrc] = useState(null);
  return src && brokenSrc !== src
    ? <img src={src} alt="" loading="lazy" onError={() => setBrokenSrc(src)} className="size-12 shrink-0 rounded-md border border-ink-200 object-cover" />
    : <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-md border border-ink-200 bg-brand-50 text-brand-700"><span className="text-lg font-bold">E</span></span>;
}

function EventDrawer({ event, onClose }) {
  const detail = useRemote((signal) => eventsApi.get(event.eventId, signal), [event.eventId]);
  const types = useRemote((signal) => eventsApi.ticketTypes(event.eventId, signal), [event.eventId]);
  const e = detail.data || event;
  return (
    <Drawer open onClose={onClose} title={event.name} description={e.venue || 'Chưa có địa điểm'}
      footer={<><Button variant="secondary" onClick={onClose}>Đóng</Button><Link to={`/manage/events/${event.eventId}/overview`} className="inline-flex min-h-11 items-center rounded-md bg-brand-600 px-4 text-sm font-semibold text-white hover:bg-brand-700">Mở trang quản lý</Link></>}>
      <div className="grid gap-5">
        <KeyValueList items={[
          { label: 'Trạng thái', value: <ToneChip table={EVENT_TONE} labels={EVENT_STATUS} value={e.status} /> },
          { label: 'Thời gian', value: formatDateRange(e.startsAt, e.endsAt) },
          { label: 'Danh mục', value: CATEGORY[e.category] || e.category },
          { label: 'Mở bán', value: e.salesStartAt ? formatDateRange(e.salesStartAt, e.salesEndAt) : 'Không giới hạn' },
          { label: 'Giá từ (còn chỗ)', value: detail.loading ? '…' : e.minPriceCents == null ? 'Chưa có loại vé còn chỗ' : money(e.minPriceCents) },
          { label: 'Hủy lúc', value: e.cancelledAt ? `${formatDateTime(e.cancelledAt)}${e.cancelReason ? ` - ${e.cancelReason}` : ''}` : null, hidden: !e.cancelledAt },
          { label: 'Mã sự kiện', value: e.eventId, mono: true },
        ]} />
        <section aria-labelledby="ae-types"><h3 id="ae-types" className="mb-2 text-sm font-bold text-ink-900">Loại vé</h3>
          {types.loading ? <Skeleton lines={3} /> : types.error ? <LoadError error={types.error} onRetry={types.reload} title="Không tải được loại vé" /> : !types.data?.length ? <p className="text-sm text-ink-600">Sự kiện chưa có loại vé.</p> : (
            <ul className="divide-y divide-ink-100 rounded-lg border border-ink-200">
              {types.data.map((t) => (
                <li key={t.ticketTypeId} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2.5 text-sm">
                  <span className="font-semibold text-ink-900">{t.name}{t.bundleSize > 1 && <Badge tone="brand" className="ml-2">Combo {t.bundleSize}</Badge>}</span>
                  <span className="tabular-nums text-ink-700">{money(t.priceCents)} · còn {t.remaining}/{t.quota}</span>
                </li>
              ))}
            </ul>)}
        </section>
      </div>
    </Drawer>
  );
}

export default function AdminEvents() {
  const { values, page, set, reset, active } = useUrlFilters({ q: '', status: '', category: '', sort: '' });
  const [selected, setSelected] = useState(null);
  const { data, loading, error, reload } = useRemote((signal) => eventsApi.list({ q: values.q.trim(), status: values.status, category: values.category, sort: values.sort, page: page - 1, size: SIZE }, signal), [values.q, values.status, values.category, values.sort, page]);
  const items = data?.content || [];
  const total = data?.totalElements ?? 0;
  const columns = [
    { key: 'name', header: 'Sự kiện', primary: true, render: (ev) => (
      <span className="flex items-center gap-3"><Banner url={ev.bannerUrl} /><span className="min-w-0">
        <button type="button" onClick={() => setSelected(ev)} className="text-left font-semibold text-brand-700 underline-offset-2 hover:underline">{ev.name}</button>
        <span className="block text-sm font-normal text-ink-600">{ev.venue || 'Chưa có địa điểm'}</span></span></span>) },
    { key: 'when', header: 'Thời gian', render: (ev) => formatDateRange(ev.startsAt, ev.endsAt) },
    { key: 'status', header: 'Trạng thái', render: (ev) => <ToneChip table={EVENT_TONE} labels={EVENT_STATUS} value={ev.status} /> },
    { key: 'category', header: 'Danh mục', render: (ev) => CATEGORY[ev.category] || ev.category || '–' },
    { key: 'actions', header: 'Thao tác', render: (ev) => <span className="flex flex-wrap gap-2">
      <Button size="sm" variant="secondary" onClick={() => setSelected(ev)}>Chi tiết</Button>
      <Link to={`/manage/events/${ev.eventId}/overview`} className="inline-flex min-h-9 items-center rounded-md px-3 text-sm font-semibold text-brand-700 hover:bg-brand-50">Quản lý</Link></span> },
  ];
  return (
    <>
      <PageHeader title="Tất cả sự kiện" description="Mọi sự kiện trên hệ thống, kể cả bản nháp và đã hủy. Mở trang quản lý để chỉnh sửa." breadcrumb={[{ label: 'Quản trị', to: '/admin' }, { label: 'Sự kiện' }]} />
      <div className="grid gap-4">
        <FilterBar search={values.q} onSearch={(q) => set({ q })} placeholder="Tìm theo tên hoặc địa điểm" searchLabel="Tìm sự kiện" onReset={active ? reset : undefined} summary={loading ? 'Đang tải…' : `${total} sự kiện${active ? ' phù hợp bộ lọc' : ''}`}>
          <Select label="Trạng thái" wrapperClassName="min-w-36 flex-1" value={values.status} onChange={(e) => set({ status: e.target.value })} placeholder="Mọi trạng thái" options={['DRAFT', 'PUBLISHED', 'CANCELLED', 'COMPLETED'].map((v) => ({ value: v, label: EVENT_STATUS[v] }))} />
          <Select label="Sắp xếp" wrapperClassName="min-w-36 flex-1" value={values.sort} onChange={(e) => set({ sort: e.target.value })} placeholder="Mới tạo trước" options={[{ value: 'start', label: 'Ngày diễn ra: xa nhất trước' }, { value: 'start_asc', label: 'Ngày diễn ra: gần nhất trước' }]} />
          <Select label="Danh mục" wrapperClassName="min-w-36 flex-1" value={values.category} onChange={(e) => set({ category: e.target.value })} placeholder="Mọi danh mục" options={Object.entries(CATEGORY).map(([value, label]) => ({ value, label }))} />
        </FilterBar>
        {loading && !data ? <ListSkeleton /> : error ? <LoadError error={error} onRetry={reload} /> : (
          <>
            <Table caption="Danh sách sự kiện" columns={columns} rows={items} getRowKey={(ev) => ev.eventId} busy={loading}
              empty={<EmptyState icon="calendar" title={active ? 'Không có sự kiện phù hợp' : 'Chưa có sự kiện'} description={active ? 'Thử đổi từ khóa hoặc bỏ bớt bộ lọc.' : undefined} />} />
            {total > SIZE && <Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => set({ page: p })} />}
          </>
        )}
      </div>
      {selected && <EventDrawer event={selected} onClose={() => setSelected(null)} />}
    </>
  );
}
