import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { syncOnlinePayment } from '../api/payment';
import { listMyTickets } from '../api/tickets';
import type { PaymentRequestResult, Ticket } from '../api/types';
import { QrImage } from '../components/QrImage';
import { formatVnd } from '../utils/format';

const POLL_MS = 2000;
const MAX_POLLS = 20;

/**
 * Where the provider sends the buyer back to. Nothing in the query string is believed: the page
 * only takes the order reference from it and asks OUR server, which asks the provider (signed),
 * what really happened. The IPN may already have settled it, or may arrive a moment later - so
 * keep asking briefly instead of showing a verdict we do not have.
 */
export function PaymentResultPage() {
  const [params] = useSearchParams();
  const txnRef = params.get('vnp_TxnRef');
  const [payment, setPayment] = useState<PaymentRequestResult | null>(null);
  const [tickets, setTickets] = useState<Ticket[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [gaveUp, setGaveUp] = useState(false);

  useEffect(() => {
    if (!txnRef) return;
    let cancelled = false;
    (async () => {
      for (let attempt = 0; attempt < MAX_POLLS && !cancelled; attempt++) {
        try {
          const result = await syncOnlinePayment(txnRef);
          if (cancelled) return;
          setPayment(result);
          if (result.status === 'COMPLETED') {
            // Issuing is asynchronous (payment outbox -> Kafka -> catalog): wait for the QR too.
            const page = await listMyTickets(0, 50);
            const mine = page.content.filter((t) => t.reservationId === result.reservationId);
            if (mine.length > 0 && mine.every((t) => t.status === 'ISSUED')) {
              setTickets(mine);
              return;
            }
          } else if (result.status !== 'PENDING') {
            return; // FAILED / REFUND_REQUIRED / REFUNDED: final
          }
        } catch (e) {
          if (cancelled) return;
          setError((e as Error).message);
          return;
        }
        await new Promise((r) => setTimeout(r, POLL_MS));
      }
      if (!cancelled) setGaveUp(true);
    })();
    return () => {
      cancelled = true;
    };
  }, [txnRef]);

  if (!txnRef) {
    return (
      <div className="page-status">
        Nothing to show here. <Link to="/">Browse events</Link>
      </div>
    );
  }
  if (error) return <p className="error">{error}</p>;

  if (tickets.length > 0) {
    return (
      <section>
        <h1>Payment complete</h1>
        <p>Paid {payment ? formatVnd(payment.amountCents) : ''}. Present these QR codes at check-in (also emailed to you).</p>
        {tickets.map((t) => (
          <div key={t.ticketId} className="card">
            <p>{t.holderName}</p>
            {t.qrPayload && <QrImage payload={t.qrPayload} />}
          </div>
        ))}
      </section>
    );
  }

  if (payment?.status === 'FAILED') {
    return (
      <section>
        <h1>Payment not completed</h1>
        <p className="error">No money was taken and the reservation was released.</p>
        <Link to="/">Back to events</Link>
      </section>
    );
  }
  if (payment?.status === 'REFUND_REQUIRED' || payment?.status === 'REFUNDED') {
    return (
      <section>
        <h1>Payment refunded</h1>
        <p>The reservation had lapsed, so your payment is being returned to you automatically.</p>
        <Link to="/">Back to events</Link>
      </section>
    );
  }

  return (
    <section>
      <h1>Confirming your payment...</h1>
      <p>
        {gaveUp
          ? 'This is taking longer than usual. Your tickets will appear under My Tickets as soon as the bank confirms.'
          : 'Waiting for the bank to confirm. Please do not close this page.'}
      </p>
      {gaveUp && <Link to="/my-tickets">My tickets</Link>}
    </section>
  );
}
