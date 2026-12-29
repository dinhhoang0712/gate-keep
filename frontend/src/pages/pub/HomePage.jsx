import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Button, EmptyState, ErrorState, Icon } from '../../components/ui';
import { PageSection } from '../../components/ui/extra';
import EventGrid, { EventGridSkeleton } from './EventGrid';
import CategoryLinks from './CategoryLinks';
import useEventList from './useEventList';
import { MAX_QUERY } from './pubLogic';
import { useOnlineStatus } from '../../hooks';

const STEPS = [
  ['search', 'Chọn sự kiện', 'Tìm theo tên, địa điểm hoặc danh mục.'],
  ['ticket', 'Giữ vé', 'Chọn loại vé và số lượng; tổng tiền do hệ thống tính trước khi bạn giữ chỗ.'],
  ['scan', 'Nhận vé QR', 'Sau khi thanh toán thử nghiệm, vé có mã QR nằm trong mục Vé của tôi.'],
];

export default function HomePage() {
  const navigate = useNavigate();
  const online = useOnlineStatus();
  const [q, setQ] = useState('');
  const { events, loading, error, retry } = useEventList({ q: '', category: '', page: 0, size: 8 });
  const submit = (e) => { e.preventDefault(); const term = q.trim().slice(0, MAX_QUERY); navigate(term ? `/events?q=${encodeURIComponent(term)}` : '/events'); };
  return (
    <div className="grid gap-12 pb-6">
      <section aria-labelledby="home-h1" className="relative -mx-4 -mt-6 overflow-hidden border-b border-ink-200 bg-brand-50 px-4 py-10 sm:-mx-6 sm:px-6 sm:py-12 lg:-mx-8 lg:px-8 lg:py-14">
        <div aria-hidden="true" className="pointer-events-none absolute -right-16 -top-10 hidden h-72 w-72 rotate-12 rounded-3xl border-2 border-dashed border-brand-200 md:block" />
        <div aria-hidden="true" className="pointer-events-none absolute -right-4 bottom-4 hidden h-40 w-40 -rotate-6 rounded-3xl bg-accent-200 opacity-60 md:block" />
        <div className="relative mx-auto grid max-w-3xl gap-6 md:mx-0 md:max-w-2xl">
          <p className="text-sm font-semibold uppercase tracking-widest text-brand-800">Gate-Keep</p>
          <h1 id="home-h1" className="text-4xl font-bold leading-tight text-ink-950 sm:text-5xl">Tìm sự kiện và giữ vé của bạn</h1>
          <p className="max-w-xl text-lg text-ink-700">Vé có mã QR, kiểm tra tại cổng và vẫn dùng được khi mạng chập chờn.</p>
          <form role="search" onSubmit={submit} className="flex flex-col gap-3 sm:flex-row">
            <div className="relative min-w-0 flex-1">
              <label htmlFor="home-q" className="sr-only">Tìm theo tên hoặc địa điểm</label>
              <Icon name="search" size={20} className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 text-ink-500" />
              <input id="home-q" type="search" value={q} maxLength={MAX_QUERY} onChange={(e) => setQ(e.target.value)} placeholder="Tìm theo tên hoặc địa điểm"
                className="min-h-13 w-full rounded-lg border-[1.5px] border-ink-300 bg-surface pl-12 pr-4 text-base text-ink-900 shadow-card placeholder:text-ink-500 hover:border-ink-400 focus-visible:border-brand-500 focus-visible:outline-none focus-visible:ring-4 focus-visible:ring-brand-100" />
            </div>
            <Button type="submit" size="lg" icon="search">Tìm kiếm</Button>
          </form>
          <div className="grid gap-2"><p className="text-sm font-semibold text-ink-800">Danh mục</p><CategoryLinks /></div>
        </div>
      </section>

      <PageSection title="Sự kiện sắp diễn ra" actions={<Link to="/events" className="inline-flex min-h-11 items-center gap-1 font-semibold text-brand-700 hover:underline">Xem tất cả<Icon name="arrowRight" size={16} /></Link>}>
        {loading ? <EventGridSkeleton />
          : error ? <ErrorState title="Không tải được danh sách sự kiện" description={online ? 'Máy chủ chưa phản hồi. Thử lại sau giây lát.' : 'Bạn đang ngoại tuyến. Kết nối lại rồi thử lại.'} onRetry={retry} />
          : events.length === 0 ? <EmptyState icon="calendar" title="Hiện chưa có sự kiện nào đang mở" description="Quay lại sau nhé." />
          : <EventGrid events={events} />}
      </PageSection>

      <section aria-labelledby="how-h" className="rounded-2xl border border-ink-200 bg-surface p-6 shadow-card sm:p-8">
        <h2 id="how-h" className="mb-6 text-2xl font-bold text-ink-950">Cách mua vé</h2>
        <ol className="grid gap-6 md:grid-cols-3">
          {STEPS.map(([icon, title, text], i) => (
            <li key={title} className="flex gap-4">
              <span className="grid size-11 shrink-0 place-items-center rounded-full bg-brand-50 text-brand-800"><Icon name={icon} size={22} /></span>
              <div><h3 className="text-base font-bold text-ink-950"><span className="num-display text-brand-700">{i + 1}. </span>{title}</h3><p className="mt-1 text-sm text-ink-600">{text}</p></div>
            </li>
          ))}
        </ol>
        <p className="mt-6 border-t border-dashed border-ink-300 pt-4 text-sm text-ink-600">Hệ thống đang dùng <strong className="font-semibold text-ink-800">thanh toán thử nghiệm</strong>, không thu tiền thật. <Link to="/policies/tickets" className="font-semibold text-brand-700 underline-offset-2 hover:underline">Xem chính sách vé</Link></p>
      </section>
    </div>
  );
}
