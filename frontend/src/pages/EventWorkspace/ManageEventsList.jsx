import { useMemo } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Badge, Button, EmptyState, ErrorState, PageHeader, Pagination, Select, Skeleton, Table } from '../../components/ui';
import { FilterBar, StatCard } from '../../components/ui/extra';
import { formatDateTime } from '../../components/ui/format';
import EventImage from '../../components/events/EventImage';
import { categories, categoryLabel } from '../../components/events/eventFields';
import { api } from './workspaceApi';
import { eventStatus } from './workspaceUtils';
import { useAsync } from './useAsync';

const SIZE = 10;
const STATUSES = ['PUBLISHED', 'DRAFT', 'COMPLETED', 'CANCELLED'];

export default function ManageEventsList() {
  const [params, setParams] = useSearchParams();
  const q = params.get('q') || '', status = params.get('status') || '', category = params.get('category') || '', sort = params.get('sort') || '';
  const page = Math.max(1, Number(params.get('page')) || 1);
  const patch = (changes) => setParams((p) => { const n = new URLSearchParams(p); Object.entries(changes).forEach(([k, v]) => (v ? n.set(k, v) : n.delete(k))); if (!('page' in changes)) n.delete('page'); return n; }, { replace: true });

  const list = useAsync((signal) => api.eventPage({ q, status, category, sort, page: page - 1, size: SIZE }, signal), [q, status, category, sort, page]);
  // Summary: one size-1 query per status, so the numbers are server totals (not the current page).
  const counts = useAsync(async (signal) => {
    const pages = await Promise.all(STATUSES.map((s) => api.eventPage({ status: s, size: 1 }, signal)));
    return Object.fromEntries(STATUSES.map((s, i) => [s, pages[i].totalElements ?? 0]));
  }, []);

  const total = list.data?.totalElements ?? 0;
  const rows = list.data?.content ?? [];
  const filtered = Boolean(q || status || category || sort);
  const columns = useMemo(() => [
    { key: 'name', header: 'Sự kiện', primary: true, render: (e) => (
      <Link to={`/manage/events/${encodeURIComponent(e.eventId)}`} className="flex min-w-0 items-center gap-3 font-semibold text-ink-900 hover:text-brand-800">
        <EventImage bannerUrl={e.bannerUrl} variant="thumbnail" className="aspect-video w-20 shrink-0 rounded-md object-cover max-md:hidden" />
        <span className="min-w-0 break-words">{e.name}<span className="block text-xs font-normal text-ink-500">{categoryLabel(e.category)}</span></span>
      </Link>) },
    { key: 'status', header: 'Trạng thái', render: (e) => <Badge tone={eventStatus(e.status).tone} icon={eventStatus(e.status).icon}>{eventStatus(e.status).label}</Badge> },
    { key: 'startsAt', header: 'Bắt đầu', render: (e) => formatDateTime(e.startsAt) },
    { key: 'venue', header: 'Địa điểm', render: (e) => e.venue || '–' },
    { key: 'actions', header: 'Mở', align: 'right', render: (e) => <Link to={`/manage/events/${encodeURIComponent(e.eventId)}`} className="inline-flex min-h-11 items-center font-semibold text-brand-700 hover:underline">Quản lý</Link> },
  ], []);

  return (
    <div className="mx-auto w-full max-w-7xl">
      <PageHeader title="Sự kiện của tôi" description="Tạo, mở bán và theo dõi các sự kiện bạn tổ chức." actions={<Link to="/manage/events/new" className="inline-flex min-h-11 items-center gap-2 rounded-md bg-brand-600 px-5 text-sm font-semibold text-white hover:bg-brand-700">Tạo sự kiện</Link>} />
      <section aria-label="Tóm tắt" className="mb-6 grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatCard label="Đang mở bán" icon="dot" value={counts.data?.PUBLISHED ?? '–'} loading={counts.loading && !counts.data} />
        <StatCard label="Bản nháp" icon="edit" value={counts.data?.DRAFT ?? '–'} loading={counts.loading && !counts.data} />
        <StatCard label="Đã kết thúc" icon="clock" value={counts.data?.COMPLETED ?? '–'} loading={counts.loading && !counts.data} />
        <StatCard label="Đã hủy" icon="ban" value={counts.data?.CANCELLED ?? '–'} loading={counts.loading && !counts.data} />
      </section>
      {counts.error && <p className="mb-4 text-sm text-ink-600" role="status">Không tải được số liệu tóm tắt: {counts.error.message}</p>}

      <FilterBar search={q} onSearch={(v) => patch({ q: v })} placeholder="Tìm theo tên hoặc địa điểm" searchLabel="Tìm sự kiện"
        chips={STATUSES.map((s) => ({ id: s, label: eventStatus(s).label, active: status === s }))} onToggleChip={(id) => patch({ status: status === id ? '' : id })}
        onReset={filtered ? () => setParams({}, { replace: true }) : undefined} summary={list.data ? `${total} sự kiện` : undefined}>
        <Select label="Sắp xếp" value={sort} onChange={(e) => patch({ sort: e.target.value })} placeholder="Mới tạo trước" options={[{ value: 'start', label: 'Ngày diễn ra: xa nhất trước' }, { value: 'start_asc', label: 'Ngày diễn ra: gần nhất trước' }]} wrapperClassName="min-w-48" />
        <Select label="Danh mục" value={category} onChange={(e) => patch({ category: e.target.value })} placeholder="Tất cả danh mục" options={categories.map(([value, label]) => ({ value, label }))} wrapperClassName="min-w-48" />
      </FilterBar>

      <div className="mt-4" aria-live="polite">
        {list.loading && !list.data && <Skeleton lines={6} label="Đang tải danh sách sự kiện" />}
        {list.error && <ErrorState title={list.error.status === 403 ? 'Bạn không có quyền xem danh sách này' : 'Không tải được danh sách sự kiện'} description={list.error.message} onRetry={list.reload} />}
        {list.data && !list.error && (rows.length === 0
          ? <EmptyState icon="calendar" title={filtered ? 'Không có sự kiện phù hợp' : 'Bạn chưa có sự kiện nào'} description={filtered ? 'Thử bỏ bớt bộ lọc hoặc đổi từ khóa.' : 'Tạo sự kiện đầu tiên, thêm loại vé và xuất bản để bắt đầu bán.'}
            action={filtered ? <Button variant="secondary" onClick={() => setParams({}, { replace: true })}>Xóa bộ lọc</Button> : <Link to="/manage/events/new" className="inline-flex min-h-11 items-center rounded-md bg-brand-600 px-5 text-sm font-semibold text-white">Tạo sự kiện</Link>} />
          : <><Table caption="Danh sách sự kiện" columns={columns} rows={rows} getRowKey={(e) => e.eventId} busy={list.loading} />
            <div className="mt-4"><Pagination page={page} pageSize={SIZE} total={total} onPageChange={(p) => patch({ page: String(p) })} /></div></>)}
      </div>
    </div>
  );
}
