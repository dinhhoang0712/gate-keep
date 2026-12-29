import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Button, EmptyState, ErrorState, PageHeader, Skeleton } from '../../components/ui';
import { ticketService } from '../../services/ticketService';
import { StaleNotice } from './shared';
import useNow from './useNow';
import { WaitlistCard } from './WaitlistParts';
import { waitlistGroups } from './ticketModel';
import useResource from './useResource';

const asList = (r) => (Array.isArray(r) ? r : r?.content ?? []);

export default function WaitlistPage() {
  const navigate = useNavigate();
  const now = useNow(15000);
  const { data, loading, error, reload, mutate, updatedAt, stale } = useResource('my-waitlist', async () => asList(await ticketService.getMyWaitlist()));
  const [showEnded, setShowEnded] = useState(false);
  const groups = useMemo(() => waitlistGroups(data, now), [data, now]);
  const remove = (id) => mutate((l) => (l || []).filter((e) => e.entryId !== id));
  const total = (data || []).length;

  const section = (title, items, id) => items.length > 0 && (
    <section aria-labelledby={id} className="mt-6">
      <h2 id={id} className="mb-3 text-lg font-semibold text-ink-950">{title} <span className="text-sm font-normal text-ink-600">({items.length})</span></h2>
      <ul className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">{items.map((e) => <li key={e.entryId} className="min-w-0"><WaitlistCard entry={e} now={now} onChanged={remove} /></li>)}</ul>
    </section>
  );

  return (
    <div>
      <PageHeader title="Danh sách chờ" description="Khi sự kiện hết vé, bạn có thể chờ vé trả lại. Có lời mời thì thanh toán trước khi hết hạn."
        breadcrumb={[{ label: 'Tài khoản', to: '/me' }, { label: 'Danh sách chờ' }]} />
      <StaleNotice updatedAt={updatedAt} error={stale ? error : null} onRetry={reload} />
      {loading ? <div role="status" aria-busy="true" className="grid gap-4 md:grid-cols-2"><span className="sr-only">Đang tải danh sách chờ</span><Skeleton className="h-40 rounded-xl" /><Skeleton className="h-40 rounded-xl" /></div>
        : error && data == null ? <ErrorState title="Không tải được danh sách chờ" description={error.message} onRetry={reload} />
          : total === 0 ? <EmptyState icon="clock" title="Bạn chưa ở trong danh sách chờ nào" description="Khi sự kiện hết vé, bạn có thể vào danh sách chờ ngay trên trang sự kiện." action={<Button icon="search" onClick={() => navigate('/events')}>Khám phá sự kiện</Button>} />
            : (
              <>
                {section('Lời mời đang chờ bạn', groups.offers, 'wl-offers')}
                {section('Đang chờ vé', groups.waiting, 'wl-waiting')}
                {groups.ended.length > 0 && (
                  <section aria-labelledby="wl-ended" className="mt-8">
                    <h2 id="wl-ended" className="mb-3 text-lg font-semibold text-ink-950">Đã kết thúc <span className="text-sm font-normal text-ink-600">({groups.ended.length})</span></h2>
                    <Button variant="secondary" size="sm" aria-expanded={showEnded} onClick={() => setShowEnded((v) => !v)}>{showEnded ? 'Thu gọn' : 'Hiện các mục đã kết thúc'}</Button>
                    {showEnded && <ul className="mt-4 grid gap-4 md:grid-cols-2 xl:grid-cols-3">{groups.ended.map((e) => <li key={e.entryId} className="min-w-0"><WaitlistCard entry={e} now={now} onChanged={remove} /></li>)}</ul>}
                  </section>
                )}
              </>
            )}
    </div>
  );
}
