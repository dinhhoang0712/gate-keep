import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { Alert, Button, Card, ErrorState, PageHeader, Skeleton, Money, DateTime, Icon } from '../../components/ui';
import { Countdown, StepIndicator, ConfirmDialog, KeyValueList } from '../../components/ui/extra';
import { eventService } from '../../services/eventService';
import { ticketService } from '../../services/ticketService';
import { paymentService, validatePayment } from '../../services/paymentService';
import { createPaymentMessage, normalizeMethods, MOCK_NOTICE, methodLabel } from '../../utils/paymentPresentation';
import { EventMini, Totals } from './OrderSummary';
import { STEPS } from './steps';
import { POLL_STATUSES, apiError, clockOffset, orderInfo } from './buyLogic';

const MAX_POLLS = 40;

export default function CheckoutPage() {
  const { id: reservationId } = useParams();
  const location = useLocation(), navigate = useNavigate();
  const [state, setState] = useState({ loading: true });
  const [n, setN] = useState(0);
  const [methods, setMethods] = useState(null); // null = unknown/loading, [] = none
  const [method, setMethod] = useState('');
  const [paying, setPaying] = useState(false);
  const [payError, setPayError] = useState('');
  const [confirmCancel, setConfirmCancel] = useState(false);
  const [cancelError, setCancelError] = useState('');
  const lock = useRef(false);
  const polls = useRef(0);
  const reload = useCallback(() => setN((v) => v + 1), []);

  useEffect(() => {
    const c = new AbortController();
    (async () => {
      const t0 = Date.now();
      try {
        const detail = await ticketService.getReservationDetail(reservationId, { signal: c.signal });
        const offset = clockOffset(detail?.serverTime, t0, Date.now());
        const event = await eventService.getEventById(detail.eventId, { signal: c.signal }).catch(() => null);
        if (!c.signal.aborted) setState((s) => ({ detail, offset, event, eventLoaded: true, lastGood: s.lastGood }));
      } catch (f) {
        if (c.signal.aborted) return;
        const e = apiError(f);
        setState({ error: e.status === 404 ? 'notfound' : e.status === 403 ? 'forbidden' : 'load', message: e.message });
      }
    })();
    return () => c.abort();
  }, [reservationId, n]);

  const detail = state.detail;
  const status = detail?.status;
  const canPay = Boolean(detail?.canPay);

  useEffect(() => {
    if (!canPay) return undefined;
    const c = new AbortController();
    paymentService.getCapabilities({ signal: c.signal }).then((cap) => {
      if (c.signal.aborted) return;
      const list = normalizeMethods(cap);
      setMethods(list); setMethod((v) => (list.some((m) => m.code === v) ? v : list[0]?.code || ''));
    }).catch(() => { if (!c.signal.aborted) setMethods(undefined); });
    return () => c.abort();
  }, [canPay, n]);

  // Poll the server while a payment is in flight / tickets are being issued. A redirect is never proof.
  useEffect(() => {
    if (status === 'FULFILLED') { navigate(`/payment/result?reservationId=${encodeURIComponent(reservationId)}`, { replace: true }); return undefined; }
    if (!POLL_STATUSES.has(status)) { polls.current = 0; return undefined; }
    if (polls.current >= MAX_POLLS) return undefined;
    const t = setTimeout(() => { polls.current += 1; reload(); }, 3000);
    return () => clearTimeout(t);
  }, [status, n, navigate, reload, reservationId]);

  async function pay() {
    if (lock.current || !canPay) return;
    lock.current = true; setPaying(true); setPayError('');
    try {
      const free = detail.totalCents === 0;
      const r = validatePayment(await paymentService.createPaymentRequest(reservationId, null, { method: free ? null : method || null }), reservationId);
      if (r.status === 'PENDING' && r.paymentUrl && r.txnRef) navigate('/payment-gateway', { state: { reservationId, paymentUrl: r.paymentUrl, txnRef: r.txnRef, amountCents: r.amountCents, eventName: state.event?.name, expiresAt: detail.expiresAt } });
      else navigate(`/payment/result?reservationId=${encodeURIComponent(reservationId)}`, { state: { reservationId } });
    } catch (f) {
      setPayError(createPaymentMessage(f));
      if (apiError(f).status === 409) reload();
    } finally { lock.current = false; setPaying(false); }
  }

  async function cancel() {
    setCancelError('');
    try { await ticketService.cancelReservation(reservationId); setConfirmCancel(false); reload(); }
    catch (f) {
      const e = apiError(f);
      setCancelError(e.status === 409 ? 'Đơn đang được thanh toán hoặc đã hoàn tất nên không thể hủy.' : e.status === 503 ? 'Hệ thống đang bận, thử lại sau giây lát.' : e.message || 'Không hủy được giữ chỗ.');
      if (e.status === 409) reload();
      throw f; // keep the dialog open and show the error inside it
    }
  }

  const header = <><PageHeader title="Thanh toán" breadcrumb={[{ label: 'Sự kiện', to: '/events' }, { label: 'Thanh toán' }]} /><StepIndicator className="my-5" steps={STEPS} current="pay" /></>;
  if (state.loading) return <Frame>{header}<Skeleton lines={8} label="Đang tải đơn đặt chỗ" /></Frame>;
  if (state.error === 'notfound' || state.error === 'forbidden') return (
    <Frame>{header}<Card><ErrorState title="Không tìm thấy đơn đặt chỗ" description="Đơn không tồn tại hoặc không thuộc tài khoản của bạn." /><div className="mt-3 flex gap-3"><Link className="font-semibold text-brand-700 underline" to="/me/tickets">Vé của tôi</Link><Link className="font-semibold text-brand-700 underline" to="/events">Xem sự kiện</Link></div></Card></Frame>);
  if (state.error) return <Frame>{header}<ErrorState title="Không tải được đơn đặt chỗ" description={state.message || 'Kiểm tra kết nối rồi thử lại.'} onRetry={() => { setState({ loading: true }); reload(); }} /></Frame>;

  const info = orderInfo(status);
  const held = status === 'HELD';
  const inFlight = status === 'PAYMENT_PENDING' || status === 'AWAITING_ISSUANCE';
  const discount = location.state?.totalCents === detail.totalCents && Number.isSafeInteger(location.state?.discountCents) ? location.state.discountCents : 0;
  const noMethod = canPay && detail.totalCents > 0 && Array.isArray(methods) && methods.length === 0;
  const eventLink = detail.eventId ? `/events/${encodeURIComponent(detail.eventId)}` : '/events';
  const free = detail.totalCents === 0;

  return (
    <Frame>
      {header}
      <div className="grid items-start gap-6 lg:grid-cols-[1fr_22rem]">
        <div className="space-y-5">
          {(held || inFlight) && detail.expiresAt && (
            <Countdown expiresAt={detail.expiresAt} serverNow={detail.serverTime} frozen={inFlight} onExpire={reload}
              expiredAction={<Link className="font-semibold text-brand-700 underline" to={eventLink}>Chọn vé lại</Link>} />
          )}
          <Alert tone={info.tone === 'neutral' ? 'info' : info.tone} title={info.title}>{info.text}</Alert>
          {status === 'FULFILLED' && <Alert tone="success" title="Đang chuyển tới kết quả…" />}
          <Card><h2 className="mb-3 text-lg font-bold text-ink-950">Đơn của bạn</h2>
            <EventMini event={state.event} loading={!state.eventLoaded} />
            <div className="mt-4"><KeyValueList layout="inline" items={[
              { label: 'Mã đặt chỗ', value: reservationId, mono: true },
              { label: 'Số vé', value: detail.physicalTicketCount },
              { label: 'Giữ đến', value: detail.expiresAt ? <DateTime value={detail.expiresAt} /> : null },
            ]} /></div>
          </Card>

          {canPay && !free && (
            <Card><fieldset disabled={paying}><legend className="mb-3 text-lg font-bold text-ink-950">Phương thức thanh toán</legend>
              {methods === null ? <Skeleton lines={2} label="Đang tải phương thức" />
                : methods === undefined ? <Alert tone="warning" title="Chưa tải được phương thức thanh toán" action={<Button size="sm" variant="secondary" onClick={reload}>Thử lại</Button>}>Máy chủ vẫn kiểm tra lại khi bạn thanh toán.</Alert>
                  : noMethod ? <Alert tone="warning" title="Chưa có phương thức thanh toán khả dụng">Chỗ của bạn vẫn được giữ trong thời gian còn lại. Vui lòng thử lại sau.</Alert>
                    : <div className="space-y-2">{methods.map((m) => (
                      <label key={m.code} className={`flex min-h-11 cursor-pointer items-start gap-3 rounded-xl border-2 p-3 ${method === m.code ? 'border-brand-600 bg-brand-50' : 'border-ink-200'}`}>
                        <input type="radio" name="pay-method" className="mt-1 size-5 accent-brand-600" checked={method === m.code} onChange={() => setMethod(m.code)} />
                        <span><span className="block font-semibold text-ink-950">{m.code === 'MOCK' ? 'Thanh toán thử nghiệm' : methodLabel(m.code)}</span>
                          {m.code === 'MOCK' && <span className="block text-sm text-ink-700">{MOCK_NOTICE}</span>}</span>
                      </label>))}</div>}
            </fieldset></Card>
          )}
          {canPay && free && <Alert tone="info" title="Đơn miễn phí">Không cần thanh toán. Xác nhận để nhận vé.</Alert>}
          {payError && <Alert tone="danger" title="Chưa thanh toán được" action={<Button size="sm" variant="secondary" onClick={reload}>Kiểm tra lại đơn</Button>}>{payError}</Alert>}
          {cancelError && !confirmCancel && <Alert tone="danger" title="Không hủy được">{cancelError}</Alert>}

          <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="flex flex-wrap gap-3">
              {detail.canCancel && <Button variant="secondary" onClick={() => { setCancelError(''); setConfirmCancel(true); }} disabled={paying}>Hủy giữ chỗ</Button>}
              {!held && <Link to={eventLink} className="inline-flex min-h-11 items-center font-semibold text-brand-700 underline">Về trang sự kiện</Link>}
              {(inFlight || status === 'REFUND_REQUIRED_UNRELEASED') && <Link to={`/payment/result?reservationId=${encodeURIComponent(reservationId)}`} className="inline-flex min-h-11 items-center font-semibold text-brand-700 underline">Xem kết quả thanh toán</Link>}
            </div>
            {canPay && <Button size="lg" loading={paying} loadingLabel="Đang xử lý…" disabled={!free && (methods === null || noMethod)} onClick={pay} icon="wallet" className="sm:min-w-64">
              {free ? 'Xác nhận (miễn phí)' : <>Thanh toán <Money cents={detail.totalCents} /></>}</Button>}
          </div>
        </div>

        <aside className="lg:sticky lg:top-24">
          <Card raised><h2 className="mb-3 text-lg font-bold text-ink-950">Tóm tắt</h2>
            <Totals totalCents={detail.totalCents} discountCents={discount} grossCents={discount > 0 ? detail.totalCents + discount : null} quantity={detail.quantity} />
            <p className="mt-3 text-xs text-ink-600"><Icon name="lock" size={12} className="mr-1 inline" />Số tiền do máy chủ chốt khi giữ chỗ. Vé chỉ có QR sau khi máy chủ xác nhận phát hành.</p>
          </Card>
        </aside>
      </div>
      <ConfirmDialog open={confirmCancel} onClose={() => setConfirmCancel(false)} onConfirm={cancel} title="Hủy giữ chỗ?" tone="danger" confirmLabel="Hủy giữ chỗ" cancelLabel="Giữ lại"
        description="Các vé đang giữ sẽ được trả lại cho người khác." consequences={['Bạn phải chọn vé lại nếu muốn mua.', 'Chưa có khoản tiền nào bị trừ.']} error={cancelError} />
    </Frame>
  );
}

function Frame({ children }) { return <div className="mx-auto w-full max-w-5xl px-4 py-6 sm:py-8">{children}</div>; }
