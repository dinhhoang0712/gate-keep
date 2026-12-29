import { useMemo } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Button, EmptyState, ErrorState, PageHeader, Pagination, Tabs } from '../../components/ui';
import { useAuth } from '../../contexts/useAuth';
import { ticketService } from '../../services/ticketService';
import { isEmailNotVerifiedError, isUpcoming, sortTickets } from './ticketModel';
import useResource from './useResource';
import VerifyEmailGate from '../auth/VerifyEmailGate';
import { StaleNotice, TicketCardSkeletons, TicketListCard } from './shared';
import useNow from './useNow';

const PAGE_SIZE = 9;

export default function TicketsListPage() {
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const tab = params.get('tab') === 'past' ? 'past' : 'upcoming';
  const page = Math.max(1, Number(params.get('page')) || 1);
  const now = useNow(60000);
  const { data, loading, error, reload, updatedAt, stale } = useResource('my-tickets', () => ticketService.getAllMyTickets());
  const navigate = useNavigate();

  const groups = useMemo(() => {
    const all = Array.isArray(data) ? data : [];
    return { upcoming: sortTickets(all.filter((t) => isUpcoming(t, now)), true), past: sortTickets(all.filter((t) => !isUpcoming(t, now)), false) };
  }, [data, now]);
  const list = groups[tab];
  const shown = list.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);
  const setView = (next) => setParams(next);

  const explore = <Button icon="search" onClick={() => navigate('/events')}>Khám phá sự kiện</Button>;
  const panel = (
    <div className="mt-5">
      {shown.length > 0 ? (
        <>
          <ul className="grid gap-4 md:grid-cols-2 xl:grid-cols-3" aria-label={tab === 'upcoming' ? 'Vé sắp tới' : 'Vé đã qua hoặc không còn hiệu lực'}>
            {shown.map((t) => <li key={t.ticketId} className="min-w-0"><TicketListCard ticket={t} now={now} /></li>)}
          </ul>
          {list.length > PAGE_SIZE && (
            <div className="mt-6"><Pagination page={page} pageSize={PAGE_SIZE} total={list.length} onPageChange={(p) => setView({ tab, page: String(p) })} label="Phân trang vé" /></div>
          )}
        </>
      ) : tab === 'upcoming' ? (
        <EmptyState icon="ticket" title="Bạn chưa có vé sắp tới" description="Vé còn hiệu lực cho các sự kiện chưa diễn ra sẽ hiện ở đây." action={explore} />
      ) : (
        <EmptyState icon="clock" title="Chưa có vé đã qua hoặc không còn hiệu lực" description="Vé của sự kiện đã kết thúc, đã hủy hoặc đã chuyển nhượng sẽ nằm ở tab này." />
      )}
    </div>
  );

  return (
    <div>
      <PageHeader title="Vé của tôi" description="Mở mã QR để vào cổng, chuyển nhượng hoặc gửi lại email vé."
        breadcrumb={[{ label: 'Tài khoản', to: '/me' }, { label: 'Vé của tôi' }]} />
      <StaleNotice updatedAt={updatedAt} error={stale ? error : null} onRetry={reload} />
      {loading ? <TicketCardSkeletons />
        : error && data == null && isEmailNotVerifiedError(error, user)
          ? <VerifyEmailGate force action="xem vé và mã QR" onVerified={reload} />
          : error && data == null ? <ErrorState title="Không tải được danh sách vé" description={error?.response?.status === 401 ? 'Phiên đăng nhập đã hết hạn.' : error.message} onRetry={reload} />
          : (
            <Tabs label="Lọc vé" value={tab} onChange={(id) => setView({ tab: id })}
              tabs={[{ id: 'upcoming', label: 'Sắp tới', count: groups.upcoming.length, panel }, { id: 'past', label: 'Đã qua / hết hiệu lực', count: groups.past.length, panel }]} />
          )}
    </div>
  );
}
