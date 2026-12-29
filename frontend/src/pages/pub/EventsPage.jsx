import { useCallback } from 'react';
import { useSearchParams } from 'react-router-dom';
import { Alert, Button, EmptyState, ErrorState, PageHeader, Pagination } from '../../components/ui';
import { FilterBar } from '../../components/ui/extra';
import EventGrid, { EventGridSkeleton } from './EventGrid';
import useEventList from './useEventList';
import { CATEGORIES, PAGE_SIZE, buildDiscoveryParams, categoryName, parseDiscovery } from './pubLogic';
import { useOnlineStatus } from '../../hooks';

export default function EventsPage() {
  const [params, setParams] = useSearchParams();
  const online = useOnlineStatus();
  const { q, qTooLong, category, page } = parseDiscovery(params);
  const { events, total, pages, loading, error, retry } = useEventList({ q, category, page: page - 1, size: PAGE_SIZE });
  const update = useCallback((changes, opts) => setParams((cur) => buildDiscoveryParams(cur, changes, opts)), [setParams]);
  const onSearch = useCallback((text) => update({ q: text.trim().slice(0, 100) }, { resetPage: true }), [update]);
  const chips = CATEGORIES.map(([id, label]) => ({ id, label, active: category === id }));
  const summary = loading ? 'Đang tải…' : error ? '' : `${total} sự kiện${q ? ` cho “${q}”` : ''}${category ? ` · ${categoryName(category)}` : ''}`;
  const filtered = !!(q || category);
  // A shared link may point past the last page: show a way back instead of an empty page.
  const pastEnd = !loading && !error && total > 0 && events.length === 0;

  return (
    <div className="grid gap-6 [&>header]:mb-0">
      <PageHeader title="Khám phá sự kiện" description="Các sự kiện đang mở công khai, sắp xếp theo ngày diễn ra gần nhất." breadcrumb={[{ label: 'Trang chủ', to: '/' }, { label: 'Khám phá' }]} />
      <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card sm:p-5">
        <FilterBar search={q} onSearch={onSearch} searchLabel="Tìm theo tên hoặc địa điểm" placeholder="Tìm theo tên hoặc địa điểm"
          chips={chips} onToggleChip={(id) => update({ category: category === id ? '' : id }, { resetPage: true })}
          onReset={() => setParams(new URLSearchParams())} summary={summary} />
        {qTooLong && <div className="mt-3"><Alert tone="warning" title="Từ khóa tối đa 100 ký tự.">Chúng tôi đã cắt bớt từ khóa để tìm kiếm.</Alert></div>}
      </div>
      {loading ? <EventGridSkeleton count={PAGE_SIZE} />
        : error ? <ErrorState title="Không tải được danh sách sự kiện" description={online ? (error?.response?.data?.message || 'Máy chủ chưa phản hồi. Thử lại sau giây lát.') : 'Bạn đang ngoại tuyến. Kết nối lại rồi thử lại.'} onRetry={retry} />
        : pastEnd ? <EmptyState icon="calendar" title="Trang này không còn sự kiện" description="Danh sách đã thay đổi kể từ khi liên kết được tạo." action={<Button onClick={() => update({ page: 1 })}>Về trang đầu</Button>} />
        : events.length === 0 ? (filtered
          ? <EmptyState title={q ? `Không có sự kiện khớp “${q}”` : 'Chưa có sự kiện trong danh mục này'} description="Thử từ khóa khác hoặc bỏ bớt bộ lọc." action={<Button variant="secondary" onClick={() => setParams(new URLSearchParams())}>Xóa bộ lọc</Button>} />
          : <EmptyState icon="calendar" title="Hiện chưa có sự kiện nào đang mở" description="Quay lại sau nhé." />)
        : <>
          <EventGrid events={events} />
          {total > PAGE_SIZE && <Pagination page={page} pageSize={PAGE_SIZE} total={total} onPageChange={(p) => { update({ page: p }); window.scrollTo({ top: 0 }); }} label="Phân trang sự kiện" />}
          <span className="sr-only" role="status">Trang {page} / {pages}</span>
        </>}
    </div>
  );
}
