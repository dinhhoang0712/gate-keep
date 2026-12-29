import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import { Alert, Button, Card, EmptyState, ErrorState, Icon, Money, PageHeader, Skeleton } from '../../components/ui';
import { StepIndicator, KeyValueList } from '../../components/ui/extra';
import { eventService } from '../../services/eventService';
import { ticketService } from '../../services/ticketService';
import { paymentService, validatePayment } from '../../services/paymentService';
import { buyerDetail, methodLabel } from '../../utils/paymentPresentation';
import { EventMini } from './OrderSummary';
import { STEPS } from './steps';
import { apiError, orderInfo, purchasedTicketsLink } from './buyLogic';

const MAX_POLLS = 20;

/** The page never trusts the URL: success is only what GET /api/reservations/{id} (+ payment record) says. */
export default function PaymentResultPage() {
  const [params] = useSearchParams(), location = useLocation();
  const txnRef = params.get('vnp_TxnRef') || params.get('txnRef') || '';
  const initialReservationId = params.get('reservationId') || location.state?.reservationId || '';
  const [snap, setSnap] = useState(null);
  const [error, setError] = useState('');
  const [n, setN] = useState(0);
  const [exhausted, setExhausted] = useState(false);
  const polls = useRef(0);
  const [event, setEvent] = useState(null);
  const [ticketsLink, setTicketsLink] = useState('/me/tickets');
  const recheck = useCallback(() => { polls.current = 0; setExhausted(false); setError(''); setN((v) => v + 1); }, []);

  useEffect(() => {
    if (!initialReservationId && !txnRef) return undefined;
    const c = new AbortController(); let timer;
    (async () => {
      try {
        let synced = null;
        if (txnRef) {
          try { synced = await paymentService.syncPaymentStatus(txnRef, { signal: c.signal }); }
          catch (f) { if (!initialReservationId) throw f; /* sync is best effort when reservationId is already known */ }
        }
        const resolvedReservationId = initialReservationId || synced?.reservationId || '';
        if (!resolvedReservationId) {
          if (!c.signal.aborted) setError('notfound');
          return;
        }
        const detail = await ticketService.getReservationDetail(resolvedReservationId, { signal: c.signal });
        let payment = null;
        try { payment = validatePayment(await paymentService.getPaymentByReservation(resolvedReservationId, { signal: c.signal }), resolvedReservationId); }
        catch (f) {
          const s = apiError(f).status;
          if (s !== 404 && s !== 403) throw f;
          if (synced) { try { payment = validatePayment(synced, resolvedReservationId); } catch { /* ignore invalid fallback */ } }
        }
        if (c.signal.aborted) return;
        setSnap({ reservationId: resolvedReservationId, detail, payment }); setError('');
        if (['PAYMENT_PENDING', 'AWAITING_ISSUANCE'].includes(detail.status) || payment?.status === 'PENDING') {
          if (++polls.current < MAX_POLLS) timer = setTimeout(() => setN((v) => v + 1), 2000); else setExhausted(true);
        }
      } catch (f) { if (!c.signal.aborted) { const e = apiError(f); setError(e.status === 404 ? 'notfound' : e.message || 'Chưa xác nhận được kết quả giao dịch.'); } }
    })();
    return () => { c.abort(); clearTimeout(timer); };
  }, [initialReservationId, txnRef, n]);

  const eventId = snap?.detail?.eventId;
  useEffect(() => {
    if (!eventId) return undefined;
    const c = new AbortController();
    eventService.getEventById(eventId, { signal: c.signal }).then((e) => { if (!c.signal.aborted) setEvent(e); }).catch(() => {});
    return () => c.abort();
  }, [eventId]);

  const fulfilledId = snap?.detail?.status === 'FULFILLED' ? snap.reservationId : '';
  useEffect(() => { // best effort: land inside the ticket just bought (a single ticket); any failure keeps the list link
    if (!fulfilledId) return undefined;
    const c = new AbortController();
    ticketService.getReservation(fulfilledId, { signal: c.signal }).then((r) => { if (!c.signal.aborted) setTicketsLink(purchasedTicketsLink(r.tickets)); }).catch(() => {});
    return () => c.abort();
  }, [fulfilledId]);

  const head = <><PageHeader title="Kết quả thanh toán" breadcrumb={[{ label: 'Sự kiện', to: '/events' }, { label: 'Kết quả' }]} /><StepIndicator className="my-5" steps={STEPS} current="result" /></>;
  const wrap = (c) => <div className="mx-auto w-full max-w-3xl px-4 py-6 sm:py-8">{head}{c}</div>;

  if (!initialReservationId && !txnRef) return wrap(<EmptyState icon="search" title="Chưa có giao dịch để tra cứu" description="Mở lại đơn từ “Vé của tôi” hoặc bắt đầu một đơn mới." action={<Link to="/me/tickets" className="font-semibold text-brand-700 underline">Vé của tôi</Link>} />);
  if (error === 'notfound') return wrap(<ErrorState title="Không tìm thấy đơn" description="Đơn không tồn tại hoặc không thuộc tài khoản của bạn." />);
  if (!snap) return error ? wrap(<ErrorState title="Chưa xác nhận được giao dịch" description={`${error} Chưa thể xác nhận trạng thái mới nhất; đừng thanh toán lại.`} onRetry={recheck} />) : wrap(<Skeleton lines={6} label="Đang đối soát với máy chủ" />);

  const { reservationId, detail, payment } = snap;
  let kind = detail.status; // server enum
  if (kind === 'HELD' && payment?.status === 'FAILED') kind = 'FAILED';
  if (kind === 'HELD' && !payment) kind = 'NOT_PAID';
  const pd = payment ? buyerDetail(payment) : null;
  const UI = {
    FULFILLED: { tone: 'success', icon: 'check', title: 'Thanh toán thành công, vé đã sẵn sàng', text: 'Máy chủ đã xác nhận và phát hành vé. Mỗi vé có một mã QR riêng trong “Vé của tôi”.' },
    FAILED: { tone: 'danger', icon: 'x', title: pd?.title || 'Thanh toán không thành công', text: pd?.message || 'Giao dịch không thành công. Bạn có thể đặt vé mới.' },
    NOT_PAID: { tone: 'info', icon: 'clock', title: 'Đơn chưa được thanh toán', text: 'Chỗ của bạn vẫn đang được giữ. Quay lại thanh toán trước khi hết giờ.' },
  }[kind] || orderInfo(kind);
  const pending = ['PAYMENT_PENDING', 'AWAITING_ISSUANCE'].includes(kind);
  const eventLink = eventId ? `/events/${encodeURIComponent(eventId)}` : '/events';
  return wrap(
    <div className="space-y-5">
      <Card raised className="text-center sm:text-left">
        <div className="flex flex-col items-center gap-4 sm:flex-row sm:items-start">
          <span className={`grid size-14 shrink-0 place-items-center rounded-full ${UI.tone === 'success' ? 'bg-success-50 text-success-800' : UI.tone === 'danger' ? 'bg-danger-50 text-danger-800' : UI.tone === 'warning' ? 'bg-warning-50 text-warning-800' : 'bg-info-50 text-info-800'}`}>
            <Icon name={UI.icon} size={28} className={pending ? 'animate-spin motion-reduce:animate-none' : ''} /></span>
          <div className="min-w-0"><h2 className="text-xl font-bold text-ink-950" role="status" aria-live="polite">{UI.title}</h2><p className="mt-1 text-ink-800">{UI.text}</p>
            {pending && !exhausted && <p className="mt-2 text-sm text-ink-700">Đang kiểm tra với máy chủ… Đừng đóng trang và không thanh toán lại.</p>}
            {exhausted && <p className="mt-2 text-sm text-warning-800">Vẫn chưa có kết quả cuối cùng. Bạn có thể kiểm tra lại sau ít phút.</p>}</div>
        </div>
      </Card>
      {error && <Alert tone="danger" title="Chưa cập nhật được trạng thái mới nhất">{error}</Alert>}
      <Card><EventMini event={event} loading={!event && Boolean(eventId)} />
        <div className="mt-4"><KeyValueList layout="inline" items={[
          { label: 'Mã đặt chỗ', value: reservationId, mono: true },
          { label: 'Số vé', value: detail.physicalTicketCount },
          { label: 'Số tiền', value: <Money cents={payment?.amountCents ?? detail.totalCents} free /> },
          { label: 'Phương thức', value: payment?.provider ? (payment.provider === 'MOCK' ? 'Thanh toán thử nghiệm' : methodLabel(payment.provider)) : null },
          { label: 'Mã giao dịch', value: payment?.txnRef, mono: true, hidden: !payment?.txnRef },
        ]} /></div></Card>
      <div className="flex flex-col gap-3 sm:flex-row">
        {kind === 'FULFILLED' && <Link to={ticketsLink} className="inline-flex min-h-11 items-center justify-center rounded-md bg-brand-600 px-5 font-semibold text-white hover:bg-brand-700">{ticketsLink === '/me/tickets' ? 'Xem vé của tôi' : 'Xem vé vừa mua'}</Link>}
        {kind === 'NOT_PAID' && <Link to={`/checkout/${encodeURIComponent(reservationId)}`} className="inline-flex min-h-11 items-center justify-center rounded-md bg-brand-600 px-5 font-semibold text-white hover:bg-brand-700">Quay lại thanh toán</Link>}
        {(pending || exhausted || error) && <Button variant="secondary" icon="refresh" onClick={recheck}>Kiểm tra lại trạng thái</Button>}
        {['FAILED', 'CANCELLED', 'EXPIRED_UNRELEASED'].includes(kind) && <Link to={eventLink} className="inline-flex min-h-11 items-center justify-center rounded-md bg-brand-600 px-5 font-semibold text-white hover:bg-brand-700">Đặt vé lại</Link>}
        <Link to={eventLink} className="inline-flex min-h-11 items-center justify-center font-semibold text-brand-700 underline">Về trang sự kiện</Link>
      </div>
    </div>);
}
