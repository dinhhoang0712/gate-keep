import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Alert, Badge, Button, ErrorState, Icon, PageHeader, Skeleton } from '../../components/ui';
import { DateTime } from '../../components/ui';
import { formatDateRange } from '../../components/ui/format';
import { eventService } from '../../services/eventService';
import Banner from './Banner';
import PurchaseArea from './PurchaseArea';
import recordView from './recordView';
import { categoryName, saleWindow } from './pubLogic';
import { useOnlineStatus } from '../../hooks';

function Meta({ icon, label, children }) {
  return (
    <div className="flex items-start gap-3">
      <span className="grid size-10 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-800"><Icon name={icon} size={20} /></span>
      <div className="min-w-0"><dt className="text-xs font-semibold uppercase tracking-wide text-ink-600">{label}</dt><dd className="break-words text-base font-medium text-ink-900">{children}</dd></div>
    </div>
  );
}

function DetailSkeleton() {
  return (
    <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_26rem]" aria-busy="true" role="status">
      <span className="sr-only">Đang tải sự kiện</span>
      <div className="grid gap-5"><Skeleton className="aspect-video w-full rounded-2xl" /><Skeleton className="h-9 w-3/4" /><Skeleton lines={3} /></div>
      <Skeleton className="h-96 rounded-xl" />
    </div>
  );
}

export default function EventDetailPage() {
  const { eventId } = useParams();
  const online = useOnlineStatus();
  const [state, setState] = useState({ id: null, event: null, notFound: false, error: null });
  const [tt, setTt] = useState({ id: null, list: [], error: '' });
  const [attempt, setAttempt] = useState(0);
  const [ttAttempt, setTtAttempt] = useState(0);
  const [expanded, setExpanded] = useState(false);
  const viewed = useRef(null);
  const loadKey = `${eventId}#${attempt}`;

  useEffect(() => {
    const ctl = new AbortController();
    eventService.getEventById(eventId, { signal: ctl.signal }).then((event) => {
      if (ctl.signal.aborted) return;
      setState({ id: loadKey, event, notFound: false, error: null });
      if (event.status === 'PUBLISHED' && viewed.current !== eventId) { viewed.current = eventId; recordView(eventId).catch(() => { viewed.current = null; }); }
    }).catch((err) => { if (!ctl.signal.aborted) setState({ id: loadKey, event: null, notFound: err?.response?.status === 404, error: err }); });
    return () => ctl.abort();
  }, [eventId, loadKey]);

  useEffect(() => {
    const ctl = new AbortController();
    const key = `${eventId}#${ttAttempt}`;
    eventService.getTicketTypesByEventId(eventId, { signal: ctl.signal })
      .then((list) => { if (!ctl.signal.aborted) setTt({ id: key, list: list || [], error: '' }); })
      .catch((err) => { if (!ctl.signal.aborted) setTt({ id: key, list: [], error: err?.response?.data?.message || 'Không tải được loại vé.' }); });
    return () => ctl.abort();
  }, [eventId, ttAttempt]);
  const reloadTypes = useCallback(() => setTtAttempt((n) => n + 1), []);

  const { event, notFound, error } = state;
  const loading = state.id !== loadKey;
  const crumbs = [{ label: 'Khám phá', to: '/events' }, { label: event?.name || 'Sự kiện' }];

  if (loading) return <DetailSkeleton />;
  if (notFound || (!event && !error)) {
    return <ErrorState title="Không tìm thấy sự kiện" description="Sự kiện không tồn tại, chưa được công bố hoặc đã kết thúc." onRetry={undefined} action={<Link to="/events"><Button>Khám phá sự kiện khác</Button></Link>} />;
  }
  if (error) return <ErrorState title="Không tải được sự kiện" description={online ? (error?.response?.data?.message || 'Máy chủ chưa phản hồi. Thử lại sau giây lát.') : 'Bạn đang ngoại tuyến. Kết nối lại rồi thử lại.'} onRetry={() => setAttempt((n) => n + 1)} />;

  const sale = saleWindow(event);
  const cancelled = sale.key === 'cancelled';
  const long = (event.description || '').length > 280;
  return (
    <div className="grid gap-6 pb-24 lg:pb-0 [&>header]:mb-0">
      <PageHeader title={event.name} breadcrumb={crumbs} status={<div className="flex flex-wrap items-center gap-2">
        <Badge tone={sale.tone || 'neutral'} icon={sale.icon}>{sale.label || 'Đang mở'}</Badge>
        {categoryName(event.category) && <Badge tone="brand">{categoryName(event.category)}</Badge>}
      </div>} />
      <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1fr)_26rem]">
        <div className="grid min-w-0 gap-6">
          <Banner bannerUrl={event.bannerUrl} dim={cancelled || sale.key === 'ended'} />
          {cancelled && <Alert tone="danger" title="Sự kiện đã bị hủy">{event.cancelReason ? `Lý do: ${event.cancelReason}` : 'Ban tổ chức đã hủy sự kiện này.'}{event.cancelledAt && <> · <DateTime value={event.cancelledAt} /></>}</Alert>}
          <dl className="grid gap-4 rounded-xl border border-ink-200 bg-surface p-5 shadow-card sm:grid-cols-2">
            <Meta icon="calendar" label="Thời gian">{formatDateRange(event.startsAt, event.endsAt)}</Meta>
            <Meta icon="home" label="Địa điểm">{event.venue || 'Chưa cập nhật'}</Meta>
            {(event.salesStartAt || event.salesEndAt) && <Meta icon="ticket" label="Mở bán vé">
              {event.salesStartAt && <>Từ <DateTime value={event.salesStartAt} /></>}{event.salesStartAt && event.salesEndAt && <br />}{event.salesEndAt && <>Đến <DateTime value={event.salesEndAt} /></>}
            </Meta>}
          </dl>
          <section aria-labelledby="desc-h" className="grid gap-3">
            <h2 id="desc-h" className="text-2xl font-bold text-ink-950">Giới thiệu</h2>
            {event.description
              ? <><p id="desc-body" className={`whitespace-pre-line break-words text-base leading-relaxed text-ink-700 ${long && !expanded ? 'line-clamp-6' : ''}`}>{event.description}</p>
                {long && <Button variant="ghost" size="sm" className="justify-self-start" aria-expanded={expanded} aria-controls="desc-body" onClick={() => setExpanded((v) => !v)}>{expanded ? 'Thu gọn' : 'Xem thêm'}</Button>}</>
              : <p className="text-ink-600">Ban tổ chức chưa thêm phần giới thiệu.</p>}
          </section>
          <p className="text-sm text-ink-600"><Link to="/policies/tickets" className="font-semibold text-brand-700 underline-offset-2 hover:underline">Chính sách vé và hoàn tiền</Link></p>
        </div>
        <PurchaseArea key={eventId} eventId={eventId} sale={sale} ticketTypes={tt.id === `${eventId}#${ttAttempt}` ? tt.list : []}
          loading={tt.id !== `${eventId}#${ttAttempt}`} error={tt.error} onReload={reloadTypes} />
      </div>
    </div>
  );
}
