import { useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import { Alert, Button, EmptyState, ErrorState, PageHeader, Skeleton } from '../../components/ui';
import { BarChart, SectionHeader, StatCard } from '../../components/ui/extra';
import { useAuth } from '../../contexts/useAuth';
import { ticketService } from '../../services/ticketService';
import { userService } from '../../services/userService';
import { StaleNotice, TicketCardSkeletons, TicketListCard } from './shared';
import useNow from './useNow';
import { WaitlistCard } from './WaitlistParts';
import { TICKET_STATES } from '../../components/ui/extraLogic';
import { isEmailNotVerifiedError, isUpcoming, sortTickets, ticketVisualState, waitlistGroups } from './ticketModel';
import useResource from './useResource';
import VerifyEmailGate from '../auth/VerifyEmailGate';

const asList = (r) => (Array.isArray(r) ? r : r?.content ?? []);

export default function AccountOverviewPage() {
  const navigate = useNavigate();
  const { user: authUser } = useAuth();
  const now = useNow(60000);
  const profile = useResource('me-profile', () => userService.getProfile());
  const tickets = useResource('my-tickets', () => ticketService.getAllMyTickets());
  const waitlist = useResource('my-waitlist', async () => asList(await ticketService.getMyWaitlist()));

  const upcoming = useMemo(() => sortTickets((tickets.data || []).filter((t) => isUpcoming(t, now)), true), [tickets.data, now]);
  const wl = useMemo(() => waitlistGroups(waitlist.data, now), [waitlist.data, now]);
  const byState = useMemo(() => {
    const m = new Map();
    for (const t of tickets.data || []) { const label = TICKET_STATES[ticketVisualState(t, now)].label; m.set(label, (m.get(label) || 0) + 1); }
    return [...m].map(([label, value]) => ({ label, value }));
  }, [tickets.data, now]);

  const name = profile.data?.fullName || authUser?.fullName || authUser?.email;
  const currentUser = profile.data || authUser;
  const verified = profile.data?.emailVerified;
  const ticketsNeedVerify = Boolean(tickets.error && tickets.data == null && isEmailNotVerifiedError(tickets.error, currentUser));
  const nothing = tickets.data && waitlist.data && tickets.data.length === 0 && wl.offers.length + wl.waiting.length === 0;
  const anyStale = tickets.stale || waitlist.stale;

  return (
    <div className="grid gap-8">
      <PageHeader title={name ? `Xin chào, ${name}` : 'Tài khoản của tôi'} description="Việc cần làm ngay: vé sắp tới, lời mời từ danh sách chờ và trạng thái tài khoản." />
      <StaleNotice updatedAt={tickets.updatedAt} error={anyStale ? (tickets.error || waitlist.error) : null} onRetry={() => { tickets.reload(); waitlist.reload(); }} />
      {profile.data && verified === false && !ticketsNeedVerify && (
        <Alert tone="warning" title="Email của bạn chưa được xác minh" action={<Button size="sm" variant="secondary" onClick={() => navigate('/me/profile')}>Xác minh email</Button>}>
          Bạn cần xác minh email để mua vé và vào danh sách chờ.
        </Alert>
      )}

      <section aria-labelledby="ov-stats" className="-mt-3">
        <h2 id="ov-stats" className="sr-only">Tóm tắt</h2>
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <StatCard label="Vé sắp tới" icon="ticket" value={tickets.loading ? '…' : ticketsNeedVerify ? '–' : upcoming.length} loading={tickets.loading} hint={tickets.data ? `${tickets.data.length} vé tổng cộng` : undefined} />
          <StatCard label="Lời mời đang chờ" icon="star" value={waitlist.loading ? '…' : wl.offers.length} loading={waitlist.loading} />
          <StatCard label="Đang trong hàng chờ" icon="clock" value={waitlist.loading ? '…' : wl.waiting.length} loading={waitlist.loading} />
          <StatCard label="Sự kiện sắp tới gần nhất" icon="calendar" loading={tickets.loading}
            value={upcoming[0]?.event?.startsAt ? new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date(upcoming[0].event.startsAt)) : '–'}
            hint={upcoming[0]?.event?.name} />
        </div>
      </section>

      {nothing && <EmptyState icon="ticket" title="Bạn chưa có vé nào" description="Khám phá sự kiện để mua vé; vé và lời mời sẽ hiện ở đây." action={<Button icon="search" onClick={() => navigate('/events')}>Khám phá sự kiện</Button>} />}

      {(waitlist.loading || wl.offers.length > 0) && (
        <section aria-labelledby="ov-offers">
          <SectionHeader id="ov-offers" title={`Lời mời đang chờ${wl.offers.length ? ` (${wl.offers.length})` : ''}`} />
          {waitlist.loading ? <Skeleton className="h-32 w-full rounded-xl" />
            : <ul className="grid gap-4 md:grid-cols-2">{wl.offers.map((e) => <li key={e.entryId} className="min-w-0"><WaitlistCard entry={e} now={now} onChanged={() => waitlist.reload()} /></li>)}</ul>}
        </section>
      )}
      {waitlist.error && waitlist.data == null && <ErrorState title="Không tải được danh sách chờ" description={waitlist.error.message} onRetry={waitlist.reload} />}

      <section aria-labelledby="ov-upcoming">
        <SectionHeader id="ov-upcoming" title="Vé sắp tới" actions={<Button variant="ghost" size="sm" iconRight="arrowRight" onClick={() => navigate('/me/tickets')}>Xem tất cả</Button>} />
        {tickets.loading ? <TicketCardSkeletons count={3} />
          : ticketsNeedVerify ? <VerifyEmailGate force action="xem vé và mã QR" onVerified={() => { profile.reload(); tickets.reload(); }} />
          : tickets.error && tickets.data == null ? <ErrorState title="Không tải được vé" description={tickets.error.message} onRetry={tickets.reload} />
            : upcoming.length === 0 ? (!nothing && <EmptyState icon="ticket" title="Bạn chưa có vé sắp tới" action={<Button icon="search" onClick={() => navigate('/events')}>Khám phá sự kiện</Button>} />)
              : <ul className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">{upcoming.slice(0, 3).map((t) => <li key={t.ticketId} className="min-w-0"><TicketListCard ticket={t} now={now} /></li>)}</ul>}
      </section>

      {byState.length > 0 && (
        <section aria-labelledby="ov-chart">
          <SectionHeader id="ov-chart" title="Vé của bạn theo trạng thái" description="Số vé trong tài khoản, nhóm theo trạng thái hiện tại." />
          <div className="rounded-xl border border-ink-200 bg-surface p-4 shadow-card">
            <BarChart title="Số vé theo trạng thái" data={byState} height={200} unit="vé" />
          </div>
        </section>
      )}

      <p className="text-sm text-ink-600">Danh sách chờ: {waitlist.data ? `${wl.offers.length + wl.waiting.length} mục đang hoạt động` : '…'}. <Button variant="ghost" size="sm" onClick={() => navigate('/me/waitlist')}>Mở danh sách chờ</Button></p>
    </div>
  );
}
