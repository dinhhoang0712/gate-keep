import { useState } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import { createPaymentRequest } from '../api/payment';
import { getTicket } from '../api/tickets';
import type { PaymentRequestResult, Ticket } from '../api/types';
import { QrImage } from '../components/QrImage';
import { formatVnd } from '../utils/format';

interface CheckoutState {
  amountCents: number;
  discountCents?: number;
  tickets: Ticket[];
}

export function CheckoutPage() {
  const { reservationId = '' } = useParams();
  const { state } = useLocation() as { state: CheckoutState | null };
  const [payment, setPayment] = useState<PaymentRequestResult | null>(null);
  const [issued, setIssued] = useState<Ticket[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [paying, setPaying] = useState(false);

  async function pay(forceOutcome?: 'COMPLETED' | 'FAILED') {
    if (!state) return;
    setPaying(true);
    setError(null);
    try {
      const result = await createPaymentRequest({ reservationId, forceOutcome });
      setPayment(result);
      if (result.status === 'PENDING' && result.paymentUrl) {
        // Real provider: the buyer pays on its hosted page and comes back to /payment/result.
        window.location.assign(result.paymentUrl);
        return;
      }
      if (result.status === 'COMPLETED') await pollIssued(state.tickets);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setPaying(false);
    }
  }

  // The ticket flips RESERVED -> ISSUED asynchronously (payment outbox -> Kafka -> catalog), so
  // poll briefly instead of assuming the payment response means the QR already exists.
  async function pollIssued(tickets: Ticket[]) {
    for (let attempt = 0; attempt < 15; attempt++) {
      const fresh = await Promise.all(tickets.map((t) => getTicket(t.ticketId)));
      if (fresh.every((t) => t.status === 'ISSUED')) {
        setIssued(fresh);
        return;
      }
      await new Promise((r) => setTimeout(r, 1000));
    }
    setError('Payment succeeded but tickets are still being issued - check My Tickets in a moment.');
  }

  if (!state) {
    return (
      <div className="page-status">
        Nothing to pay for here. <Link to="/">Browse events</Link>
      </div>
    );
  }

  if (issued.length > 0) {
    return (
      <section>
        <h1>Payment complete</h1>
        <p>Present these QR codes at check-in (also emailed to you).</p>
        {issued.map((t) => (
          <div key={t.ticketId} className="card">
            <p>{t.holderName}</p>
            {t.qrPayload && <QrImage payload={t.qrPayload} />}
          </div>
        ))}
      </section>
    );
  }

  return (
    <section>
      <h1>Checkout</h1>
      <p>
        Total: {formatVnd(state.amountCents)}
        {state.discountCents ? ` (you save ${formatVnd(state.discountCents)})` : ''} - the amount charged is always computed by the server
        {payment ? `: ${formatVnd(payment.amountCents)}` : ''}
      </p>
      <p>Your reservation is held for a limited time; pay before it expires.</p>
      {payment?.status === 'FAILED' && <p className="error">Payment failed - the reservation was released.</p>}
      {error && <p className="error">{error}</p>}
      <button type="button" disabled={paying || payment !== null} onClick={() => pay()}>
        {paying ? 'Processing...' : state.amountCents === 0 ? 'Confirm (free)' : 'Pay now'}
      </button>{' '}
      <button type="button" className="button-outline" disabled={paying || payment !== null} onClick={() => pay('FAILED')}>
        Simulate failed payment
      </button>
    </section>
  );
}
