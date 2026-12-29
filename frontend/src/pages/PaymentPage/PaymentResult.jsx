import { useEffect, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import Header from '../../components/layout/Header';
import Footer from '../../components/layout/Footer';
import TicketQr from '../../components/tickets/TicketQr';
import { paymentService, validatePayment } from '../../services/paymentService';
import { ticketService } from '../../services/ticketService';
import { eventService } from '../../services/eventService';
import { formatCents } from '../../utils/eventPresentation';
import { BUYER_DETAIL, buyerDetail, buyerDetailKey, methodLabel } from '../../utils/paymentPresentation';

const money = cents => formatCents(cents);
const POLL_KEYS = new Set(['AWAITING_PAYMENT', 'UNDER_REVIEW', 'REFUND_PROCESSING']);

function Result({ txnRef, reservationId }) {
  const location = useLocation();
  const [snapshot, setSnapshot] = useState(null), [error, setError] = useState(''), [attempt, setAttempt] = useState(0);
  const [resending, setResending] = useState(null), [notice, setNotice] = useState('');
  useEffect(() => {
    if (!txnRef && !reservationId) return;
    const controller = new AbortController(), signal = controller.signal;
    let timer, polls = 0, eventInfo;
    async function load() {
      try {
        let payment = null, reservation = null, ticketError = '';
        if (txnRef) {
          payment = validatePayment(await paymentService.syncPaymentStatus(txnRef, { signal }), reservationId);
          if (payment.txnRef !== txnRef) throw new Error('Phản hồi không khớp mã giao dịch.');
        } else {
          try { payment = validatePayment(await paymentService.getPaymentByReservation(reservationId, { signal }), reservationId); }
          catch (failure) {
            // The read-only payment lookup is unavailable with the MOCK/FREE provider.
            // In that case only server-issued tickets can confirm fulfillment.
            if (failure.response?.status !== 404) throw failure;
          }
        }
        try {
          reservation = await ticketService.getReservation(payment?.reservationId || reservationId, { signal });
          if (!eventInfo) eventInfo = await eventService.getEventById(reservation.eventId, { signal }).catch(() => null);
        } catch (failure) {
          if (!payment) throw failure;
          ticketError = failure.message || 'Chưa tải được vé.';
        }
        const tickets = reservation?.tickets || [];
        const issued = tickets.length > 0 && tickets.every(ticket => ticket.status === 'ISSUED' && ticket.qrPayload);
        const status = payment?.status || (issued ? 'COMPLETED' : tickets.length && tickets.every(ticket => ticket.status === 'CANCELLED') ? 'FAILED' : tickets.length && tickets.every(ticket => ticket.status === 'REFUNDED') ? 'REFUNDED' : 'PENDING');
        if (signal.aborted) return;
        const detailKey = payment ? buyerDetailKey(payment) : status === 'COMPLETED' ? 'PAID' : status === 'FAILED' ? 'FAILED' : status === 'REFUNDED' ? 'REFUNDED' : 'AWAITING_PAYMENT';
        setSnapshot({ payment, reservation, status, detailKey, tickets, issued, event: eventInfo, ticketError }); setError('');
        if (++polls < 10 && (POLL_KEYS.has(detailKey) || (status === 'COMPLETED' && !issued))) timer = setTimeout(load, 1500);
      } catch (failure) {
        if (!signal.aborted) setError(failure.message || 'Chưa xác nhận được kết quả giao dịch.');
      }
    }
    void load();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [txnRef, reservationId, attempt]);

  async function resend(ticketId) {
    if (resending) return;
    setResending(ticketId); setNotice('');
    try { await ticketService.resendTicketEmail(ticketId); setNotice('Đã yêu cầu gửi lại email vé.'); }
    catch (failure) { setNotice(failure.message || 'Chưa gửi lại được email vé.'); }
    finally { setResending(null); }
  }
  const empty = !txnRef && !reservationId;
  const payment = snapshot?.payment, reservation = snapshot?.reservation;
  const status = snapshot?.status;
  const amount = payment?.amountCents ?? reservation?.totalCents;
  const title = empty ? 'Chưa có giao dịch để tra cứu' : !snapshot ? error ? 'Chưa xác nhận được giao dịch' : 'Đang kiểm tra giao dịch…' : !payment && status === 'COMPLETED' ? 'Vé đã được phát hành' : (BUYER_DETAIL[snapshot.detailKey] || buyerDetail(payment)).title;
  return <div className="min-h-screen bg-[#F8FAFC] text-slate-800 flex flex-col"><Header />
    <main className="max-w-7xl w-full mx-auto px-4 sm:px-6 py-8 flex-1 space-y-6">
      <nav className="text-sm text-slate-500"><Link to="/home">Trang chủ</Link> / Kết quả thanh toán</nav>
      <section className="bg-white rounded-3xl border border-slate-100 p-6 space-y-4">
        <h1 className="text-2xl sm:text-3xl font-extrabold">{title}</h1>
        {!empty && !snapshot && !error && <p role="status">Đang đối soát với máy chủ…</p>}
        {error && <p role="alert" className="text-rose-700">{error} Chưa thể xác nhận trạng thái mới nhất.</p>}
        {snapshot && <>
          <p role="status">{status === 'COMPLETED' ? snapshot.issued ? 'Vé đã sẵn sàng: máy chủ đã phát hành vé và mã QR. Mỗi QR tương ứng một vé.' : 'Đang phát hành vé: máy chủ đã xác nhận thanh toán, vui lòng đợi trong giây lát hoặc kiểm tra lại trạng thái.' : (BUYER_DETAIL[snapshot.detailKey] || buyerDetail(payment)).message}</p>
          <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-sm break-words">
            <div><dt>Mã đặt chỗ</dt><dd>{payment?.reservationId || reservationId}</dd></div>
            {payment?.paymentRequestId && <div><dt>Mã thanh toán</dt><dd>{payment.paymentRequestId}</dd></div>}
            <div><dt>Trạng thái</dt><dd>{(BUYER_DETAIL[snapshot.detailKey] || buyerDetail(payment)).title}{status === 'COMPLETED' ? ` (${snapshot.issued ? 'Vé đã sẵn sàng' : 'Đang phát hành vé'})` : ''}</dd></div>
            {amount != null && <div><dt>Số tiền</dt><dd className="text-2xl font-bold text-indigo-600">{money(amount)}</dd></div>}
            {payment?.provider && <div><dt>Phương thức thanh toán</dt><dd>{methodLabel(payment.provider)}</dd></div>}
            {payment?.completedAt && <div><dt>Thời gian thanh toán</dt><dd>{new Date(payment.completedAt).toLocaleString('vi-VN')}</dd></div>}
          </dl>
          {snapshot.ticketError && <p role="alert">{snapshot.ticketError}</p>}
        </>}
        <div className="flex flex-wrap gap-4 items-center">
          {!empty && <button onClick={() => setAttempt(value => value + 1)} className="px-5 py-3 bg-indigo-600 text-white rounded-xl">Kiểm tra lại trạng thái</button>}
          <Link to="/my-tickets" className="text-indigo-700 underline">Vé của tôi</Link>
          <Link to="/login" state={{ from: location.pathname + location.search }} className="text-indigo-700 underline">Đăng nhập lại</Link>
        </div>
      </section>
      {notice && <p role="status">{notice}</p>}
      {status === 'COMPLETED' && snapshot.tickets.length > 0 && <section className="grid grid-cols-1 md:grid-cols-2 gap-6" aria-label="Vé điện tử">
        {snapshot.tickets.map(ticket => <article key={ticket.ticketId} className="bg-white border border-slate-100 rounded-3xl p-6 space-y-4">
          <h2 className="text-lg font-bold">{snapshot.event?.name || 'Vé của bạn'}</h2>
          <p>{ticket.holderName} · {ticket.status === 'ISSUED' ? 'Đã phát hành' : ticket.status}</p><p className="text-xs break-all">Mã vé: {ticket.ticketId}</p>
          <TicketQr ticket={ticket} size={256} />
          {ticket.status === 'ISSUED' && <button disabled={Boolean(resending)} onClick={() => resend(ticket.ticketId)} className="text-indigo-700 underline">{resending === ticket.ticketId ? 'Đang gửi…' : 'Gửi lại email vé'}</button>}
        </article>)}
      </section>}
    </main><Footer /></div>;
}

export default function PaymentResult() {
  const [params] = useSearchParams(), location = useLocation();
  const txnRef = params.get('vnp_TxnRef') || '';
  const reservationId = params.get('reservationId') || location.state?.reservationId || location.state?.payment?.reservationId || '';
  return <Result key={`${txnRef}:${reservationId}`} txnRef={txnRef} reservationId={reservationId} />;
}
