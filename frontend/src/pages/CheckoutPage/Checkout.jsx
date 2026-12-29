import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import Header from '../../components/layout/Header';
import Footer from '../../components/layout/Footer';
import { eventService } from '../../services/eventService';
import { paymentService, validatePayment } from '../../services/paymentService';
import { buyerDetail, createPaymentMessage, methodLabel, MOCK_NOTICE, normalizeMethods } from '../../utils/paymentPresentation';
import { ticketService } from '../../services/ticketService';
import { formatCents } from '../../utils/eventPresentation';

const money = cents => formatCents(cents);
const dateTime = value => value ? new Date(value).toLocaleString('vi-VN') : 'Chưa xác định';
const countdown = seconds => `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`;

export default function Checkout() {
  const { id } = useParams();
  const location = useLocation(), navigate = useNavigate();
  const reservationId = location.state?.reservationId || id;
  const idsKey = JSON.stringify(location.state?.tickets?.map(ticket => ticket.ticketId) || []);
  const [attempt, setAttempt] = useState(0), [resource, setResource] = useState(null);
  const [now, setNow] = useState(Date.now), [paying, setPaying] = useState(false), [payError, setPayError] = useState('');
  const [cancelling, setCancelling] = useState(false), [cancelError, setCancelError] = useState('');
  const [methods, setMethods] = useState(null), [method, setMethod] = useState('');
  const locked = useRef(false), paymentController = useRef(null), prevTimeLeft = useRef(null);
  const key = `${reservationId}:${idsKey}:${attempt}`;
  useEffect(() => {
    const controller = new AbortController(), signal = controller.signal;
    async function load() {
      try {
        const reservation = await ticketService.getReservation(reservationId, { signal, ticketIds: JSON.parse(idsKey) });
        const lookupPayment = async () => {
          try {
            return { payment: validatePayment(await paymentService.getPaymentByReservation(reservationId, { signal }), reservationId), error: '' };
          } catch (failure) {
            if (failure.response?.status === 404) return { payment: null, error: '' };
            return { payment: null, error: failure.message || 'Không kiểm tra được trạng thái giao dịch.' };
          }
        };
        // The server decides validity: its clock (serverTime) corrects the countdown, never this device's clock.
        const lookupDetail = async () => {
          const requestedAt = Date.now();
          try {
            const detail = await ticketService.getReservationDetail(reservationId, { signal });
            const receivedAt = Date.now(), serverMs = Date.parse(detail?.serverTime);
            return { detail, clockOffsetMs: Number.isFinite(serverMs) ? serverMs - Math.round((requestedAt + receivedAt) / 2) : 0 };
          } catch { return { detail: null, clockOffsetMs: 0 }; } // advisory only: fall back to the ticket data
        };
        const [event, types, paymentState, detailState] = await Promise.all([
          eventService.getEventById(reservation.eventId, { signal }).catch(() => null),
          eventService.getTicketTypesByEventId(reservation.eventId, { signal }).catch(() => []),
          lookupPayment(),
          lookupDetail(),
        ]);
        if (!signal.aborted) setResource({ key, reservation, event, types, payment: paymentState.payment, paymentLookupError: paymentState.error, detail: detailState.detail, clockOffsetMs: detailState.clockOffsetMs });
      } catch (failure) {
        if (!signal.aborted) setResource({ key, error: failure.message || 'Không tải được đơn đặt chỗ.' });
      }
    }
    void load(); return () => controller.abort();
  }, [reservationId, idsKey, key]);
  // The methods this account may start are decided by the server; the client only chooses among them.
  useEffect(() => {
    const controller = new AbortController();
    paymentService.getCapabilities({ signal: controller.signal })
      .then((capabilities) => { if (!controller.signal.aborted) { const list = normalizeMethods(capabilities); setMethods(list); setMethod((value) => (list.some((m) => m.code === value) ? value : list[0]?.code || '')); } })
      .catch(() => { if (!controller.signal.aborted) setMethods(null); }); // unknown: the server still validates whatever is sent
    return () => controller.abort();
  }, [attempt]);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => { clearInterval(timer); paymentController.current?.abort(); };
  }, []);
  const current = resource?.key === key ? resource : null;
  const reservation = current?.reservation;
  const tickets = useMemo(() => reservation?.tickets || [], [reservation]);
  const event = current?.event;
  const reserved = tickets.length > 0 && tickets.every(ticket => ticket.status === 'RESERVED');
  const issued = tickets.length > 0 && tickets.every(ticket => ticket.status === 'ISSUED');
  const cancelled = tickets.length > 0 && tickets.every(ticket => ticket.status === 'CANCELLED');
  const detail = current?.detail || null;
  const ticketDeadline = Math.min(...tickets.map(ticket => Date.parse(ticket.reservationExpiresAt)));
  const deadline = detail?.expiresAt && Number.isFinite(Date.parse(detail.expiresAt)) ? Date.parse(detail.expiresAt) : ticketDeadline;
  const serverNow = now + (current?.clockOffsetMs || 0);
  const timeLeft = Number.isFinite(deadline) ? Math.max(0, Math.ceil((deadline - serverNow) / 1000)) : 0;
  const payment = current?.payment || null;
  const paymentLookupError = current?.paymentLookupError || '';
  const pendingPayment = payment?.status === 'PENDING';
  const failedPayment = payment?.status === 'FAILED';
  const completedPayment = payment?.status === 'COMPLETED';
  const expiredWithoutPayment = reserved && timeLeft === 0 && !payment && !paymentLookupError;
  const noMethodAvailable = Array.isArray(methods) && methods.length === 0 && !payment && reservation?.totalCents > 0;
  const canPay = reserved && !noMethodAvailable && !paymentLookupError && !failedPayment && !completedPayment && (timeLeft > 0 || (pendingPayment && timeLeft > 0));
  const discountCents = location.state?.amountCents === reservation?.totalCents && Number.isSafeInteger(location.state?.discountCents) && location.state.discountCents >= 0 ? location.state.discountCents : null;
  useEffect(() => {
    if (!current || current.error) {
      prevTimeLeft.current = null;
      return;
    }
    const previous = prevTimeLeft.current;
    prevTimeLeft.current = timeLeft;
    if (reserved && Number.isFinite(deadline) && previous !== null && previous > 0 && timeLeft === 0) {
      setAttempt(value => value + 1);
    }
  }, [current, reserved, deadline, timeLeft]);
  // Keep the server clock and the advisory flags fresh without reloading the page: when the tab becomes visible again
  // (a sleeping laptop drifts), then every 60 seconds while the hold is open. Detail is advisory; failures are ignored.
  useEffect(() => {
    if (!reserved) return undefined;
    let stopped = false;
    const resync = async () => {
      const requestedAt = Date.now();
      try {
        const fresh = await ticketService.getReservationDetail(reservationId);
        const receivedAt = Date.now(), serverMs = Date.parse(fresh?.serverTime);
        if (stopped || !Number.isFinite(serverMs)) return;
        setResource(r => (r && r.key === key ? { ...r, detail: fresh, clockOffsetMs: serverMs - Math.round((requestedAt + receivedAt) / 2) } : r));
      } catch { /* advisory */ }
    };
    const onVisible = () => { if (document.visibilityState === 'visible') void resync(); };
    document.addEventListener('visibilitychange', onVisible);
    const timer = setInterval(resync, 60000);
    return () => { stopped = true; document.removeEventListener('visibilitychange', onVisible); clearInterval(timer); };
  }, [reserved, reservationId, key]);
  useEffect(() => {
    if (!completedPayment) return;
    const params = new URLSearchParams({ reservationId });
    if (payment?.txnRef) params.set('vnp_TxnRef', payment.txnRef);
    navigate(`/payment/result?${params}`, { replace: true, state: { reservationId, payment, tickets, eventName: event?.name, venue: event?.venue } });
  }, [completedPayment, payment, reservationId, navigate, tickets, event]);
  async function handleCancel() {
    if (cancelling || !detail?.canCancel) return;
    if (!window.confirm('Hủy giữ chỗ này? Các vé đang giữ sẽ được trả lại cho người khác.')) return;
    setCancelling(true); setCancelError('');
    try {
      await ticketService.cancelReservation(reservationId);
      setAttempt(value => value + 1); // reload: the server's answer decides what is shown, nothing is released client-side
    } catch (failure) {
      const status = failure.response?.status;
      if (status === 409) setAttempt(value => value + 1); // the hold changed elsewhere: re-read the server state
      setCancelError(status === 409 ? 'Đơn này đang được thanh toán hoặc đã hoàn tất nên không thể hủy.'
        : status === 503 ? 'Hệ thống đang bận, vui lòng thử lại sau giây lát.'
        : failure.message || 'Không hủy được giữ chỗ.');
      setAttempt(value => value + 1);
    } finally { setCancelling(false); }
  }
  async function handlePayment() {
    if (locked.current || !canPay) return;
    locked.current = true; setPaying(true); setPayError('');
    const controller = new AbortController(); paymentController.current = controller;
    try {
      const chosen = !payment && reservation?.totalCents > 0 && method ? method : null;
      const result = validatePayment(await paymentService.createPaymentRequest(reservationId, null, { signal: controller.signal, method: chosen }), reservationId);
      if (controller.signal.aborted) return;
      const state = { reservationId, payment: result, tickets, eventName: event?.name, venue: event?.venue, expiresAt: Number.isFinite(deadline) ? new Date(deadline).toISOString() : null };
      if (result.status === 'PENDING' && result.paymentUrl && result.txnRef) navigate('/payment-gateway', { state: { ...state, ...result, quantity: tickets.length } });
      else {
        const params = new URLSearchParams({ reservationId });
        if (result.txnRef) params.set('vnp_TxnRef', result.txnRef);
        navigate(`/payment/result?${params}`, { state });
      }
    } catch (failure) {
      if (!controller.signal.aborted) setPayError(createPaymentMessage(failure));
    } finally { locked.current = false; if (!controller.signal.aborted) setPaying(false); }
  }
  return <div className="min-h-screen bg-[#F8FAFC] text-slate-800 flex flex-col"><Header />
    <main className="max-w-7xl w-full mx-auto px-4 sm:px-6 py-8 flex-1 space-y-6">
      <nav className="text-sm text-slate-500"><Link to="/home">Trang chủ</Link> / Thanh toán đơn đặt chỗ</nav>
      <h1 className="text-3xl font-extrabold">Thanh toán đơn đặt chỗ</h1>
      {!current ? <p role="status">Đang tải đơn đặt chỗ…</p> : current.error ? <section className="bg-white rounded-3xl p-6 space-y-4">
        <h2 className="text-xl font-bold">Không tải được đơn đặt chỗ</h2><p role="alert">{current.error}</p>
        <button onClick={() => setAttempt(value => value + 1)} className="text-indigo-600 underline">Thử lại</button> · <Link to="/my-tickets">Vé của tôi</Link>
      </section> : <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        <div className="lg:col-span-7 space-y-6">
          <section className="bg-white rounded-3xl border border-slate-100 p-6 space-y-3">
            {event?.bannerUrl && <img src={event.bannerUrl} alt="" className="w-full max-h-56 object-cover rounded-2xl" />}
            <h2 className="text-xl font-bold">{event?.name || 'Đơn đặt chỗ của bạn'}</h2>
            {event && <p>{event.venue} · {dateTime(event.startsAt)}</p>}
            <p className="text-sm break-all">Mã đặt chỗ: <strong>{reservationId}</strong></p>
            <ul className="space-y-3">{tickets.map(ticket => <li key={ticket.ticketId} className="border-t border-slate-100 pt-3 text-sm">
              <strong>{current.types.find(type => type.ticketTypeId === ticket.ticketTypeId)?.name || 'Vé tham dự'}</strong>
              <p>{ticket.holderName} · {ticket.holderEmail}</p><p>{money(ticket.priceCents)} · {ticket.status}</p>
            </li>)}</ul>
          </section>
          {paymentLookupError && <section role="alert" className="rounded-2xl p-5 border bg-rose-50 border-rose-200 space-y-3">
            <h2 className="font-bold text-rose-900">Không kiểm tra được trạng thái giao dịch</h2>
            <p className="text-sm text-rose-800">{paymentLookupError}</p>
            <button onClick={() => setAttempt(value => value + 1)} className="px-4 py-2 rounded-xl bg-rose-700 text-white text-sm font-bold" type="button">Thử lại</button>
          </section>}
          {reserved && !paymentLookupError && !failedPayment && (
            pendingPayment && timeLeft === 0 ? (
              <section role="status" className="rounded-2xl p-5 border bg-amber-50 border-amber-200 space-y-2">
                <h2 className="font-bold">{buyerDetail(payment).title}</h2>
                <p className="text-sm">{buyerDetail(payment).message}</p>
              </section>
            ) : expiredWithoutPayment ? (
              <section className="rounded-2xl p-5 border bg-amber-50 border-amber-200 space-y-2">
                <h2 className="font-bold">Đã hết thời gian giữ chỗ</h2>
                <p className="text-sm">Thời gian giữ chỗ cho đơn này đã kết thúc và chưa ghi nhận giao dịch thanh toán. Bạn có thể quay lại sự kiện để đặt vé mới.</p>
              </section>
            ) : (
              <section className={`rounded-2xl p-5 border ${timeLeft > 0 ? 'bg-rose-50 border-rose-200' : 'bg-amber-50 border-amber-200'}`}>
                <h2 className="font-bold">{pendingPayment ? buyerDetail(payment).title : 'Thời gian giữ chỗ còn lại'}</h2>
                <p className="text-2xl font-bold font-mono" aria-label="Thời gian giữ chỗ">{countdown(timeLeft)}</p>
                <p className="text-sm">{pendingPayment ? buyerDetail(payment).message : `Hoàn tất trước ${dateTime(new Date(deadline).toISOString())}.`}</p>
              </section>
            )
          )}
          {(failedPayment || cancelled) && <section role="alert" className="rounded-2xl p-5 border bg-rose-50 border-rose-200 space-y-2">
            <h2 className="font-bold text-rose-900">{cancelled ? 'Đơn đã bị hủy' : 'Giao dịch thanh toán không thành công'}</h2>
            <p className="text-sm text-rose-800">{cancelled ? 'Đơn đặt chỗ này đã bị hủy.' : buyerDetail(payment).message}</p>
          </section>}
          {!reserved && !cancelled && !failedPayment && <p role="status">{issued ? 'Vé đã được phát hành. Bạn có thể xem QR tại Vé của tôi.' : 'Đơn này không còn ở trạng thái chờ thanh toán. Hãy kiểm tra vé và giao dịch hiện tại.'}</p>}
          {cancelError && <p role="alert" className="bg-rose-50 text-rose-800 rounded-2xl p-4">{cancelError}</p>}
          {detail?.status === 'AWAITING_ISSUANCE' && <p role="status" className="bg-amber-50 text-amber-900 rounded-2xl p-4">Đã nhận thanh toán, vé đang được phát hành. Đơn này không thể hủy.</p>}
          {detail?.status === 'REFUND_REQUIRED_UNRELEASED' && <p role="status" className="bg-amber-50 text-amber-900 rounded-2xl p-4">Sự kiện không thể thực hiện đơn này. Khoản đã thanh toán sẽ được hoàn lại theo quy trình hoàn tiền.</p>}
          {noMethodAvailable && reserved && <p role="status" className="bg-amber-50 text-amber-900 rounded-2xl p-4">Hiện chưa có phương thức thanh toán khả dụng. Chỗ của bạn vẫn được giữ trong thời gian còn lại; vui lòng thử lại sau.</p>}
          {canPay && !payment && reservation?.totalCents > 0 && Array.isArray(methods) && methods.length > 1 && <fieldset className="rounded-2xl border border-slate-200 p-4 space-y-2" disabled={paying}>
            <legend className="px-2 text-sm font-bold">Phương thức thanh toán</legend>
            {methods.map((m) => <label key={m.code} className="flex items-center gap-3 text-sm"><input type="radio" name="payment-method" value={m.code} checked={method === m.code} onChange={() => setMethod(m.code)} />{methodLabel(m.code)}{m.purpose === 'TEST' && <span className="text-xs text-amber-700">(kiểm thử)</span>}</label>)}
          </fieldset>}
          {canPay && !payment && reservation?.totalCents > 0 && Array.isArray(methods) && methods.length === 1 && <p className="text-sm text-slate-600">Phương thức thanh toán: <strong>{methodLabel(methods[0].code)}</strong></p>}
          {canPay && !payment && reservation?.totalCents > 0 && method === 'MOCK' && <p role="note" data-testid="mock-payment-notice" className="rounded-2xl border border-amber-300 bg-amber-50 text-amber-900 p-4 text-sm font-semibold">{MOCK_NOTICE}</p>}
          {payError && <p role="alert" className="bg-rose-50 text-rose-800 rounded-2xl p-4">{payError}</p>}
          <div className="flex flex-wrap gap-4 items-center"><Link to="/my-tickets" className="px-5 py-3 bg-white border rounded-xl">Vé của tôi</Link>
            {reserved && pendingPayment && timeLeft === 0 && (
              <Link
                to={`/payment/result?${new URLSearchParams(payment?.txnRef ? { vnp_TxnRef: payment.txnRef, reservationId } : { reservationId })}`}
                className="px-6 py-3 rounded-xl bg-indigo-600 text-white font-bold"
              >
                Kiểm tra trạng thái
              </Link>
            )}
            {(expiredWithoutPayment || failedPayment || cancelled) && reservation?.eventId && (
              <Link to={`/events/${encodeURIComponent(reservation.eventId)}`} className="px-6 py-3 rounded-xl bg-indigo-600 text-white font-bold">
                Quay lại sự kiện để đặt vé
              </Link>
            )}
            {detail?.canCancel && !pendingPayment && <button onClick={handleCancel} disabled={cancelling || paying} type="button" className="px-5 py-3 bg-white border border-rose-300 text-rose-700 rounded-xl font-semibold disabled:opacity-50">
              {cancelling ? 'Đang hủy…' : 'Hủy giữ chỗ'}
            </button>}
            {canPay && <button onClick={handlePayment} disabled={paying} className="px-6 py-3 rounded-xl bg-indigo-600 text-white font-bold disabled:opacity-50">
              {paying ? 'Đang xử lý…' : pendingPayment ? 'Tiếp tục giao dịch hiện tại' : reservation.totalCents === 0 ? 'Xác nhận (miễn phí)' : `Thanh toán ngay (${money(reservation.totalCents)})`}
            </button>}
          </div>
        </div>
        <aside className="lg:col-span-5 bg-white rounded-3xl border border-slate-100 p-6 space-y-4"><h2 className="text-lg font-bold">Tóm tắt đơn hàng</h2>
          <p>Số lượng: <strong>{tickets.length} vé</strong></p>
          {discountCents > 0 && <p>Đã giảm: <strong>{money(discountCents)}</strong></p>}
          <p>Tổng thanh toán: <strong className="text-2xl text-indigo-600">{money(reservation.totalCents)}</strong></p>
          <p className="text-sm text-slate-500">Số tiền đã được chốt khi đặt chỗ. Vé chỉ có QR sau khi máy chủ xác nhận phát hành.</p>
        </aside>
      </div>}
    </main><Footer /></div>;
}
