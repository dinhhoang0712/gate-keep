import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { getEvent, listTicketTypes } from '../api/events';
import { joinWaitlist, quoteTickets, reserveTickets } from '../api/tickets';
import type { EventSummary, PriceQuote, TicketType } from '../api/types';
import { formatDateTime, formatVnd } from '../utils/format';

function describeType(t: TicketType): string {
  const parts: string[] = [];
  if (t.bundleSize > 1) parts.push(`pack of ${t.bundleSize}`);
  if (t.maxEntries > 1) parts.push(`${t.maxEntries} entries`);
  return parts.length ? ` - ${parts.join(', ')}` : '';
}

export function EventDetailPage() {
  const { eventId = '' } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const { user, isAuthenticated } = useAuth();
  const [event, setEvent] = useState<EventSummary | null>(null);
  const [ticketTypes, setTicketTypes] = useState<TicketType[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [selected, setSelected] = useState<string>('');
  const [quantity, setQuantity] = useState(1);
  const [holderName, setHolderName] = useState(user?.fullName ?? '');
  const [holderEmail, setHolderEmail] = useState(user?.email ?? '');
  const [coupon, setCoupon] = useState('');
  const [appliedCoupon, setAppliedCoupon] = useState('');
  const [quote, setQuote] = useState<PriceQuote | null>(null);
  const [couponError, setCouponError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (user) {
      setHolderName((v) => v || user.fullName || '');
      setHolderEmail((v) => v || user.email);
    }
  }, [user]);

  useEffect(() => {
    Promise.all([getEvent(eventId), listTicketTypes(eventId)])
      .then(([e, tts]) => {
        setEvent(e);
        setTicketTypes(tts);
        const firstAvailable = tts.find((t) => t.remaining > 0) ?? tts[0];
        if (firstAvailable) setSelected(firstAvailable.ticketTypeId);
      })
      .catch((e: Error) => setError(e.message));
  }, [eventId]);

  const type = ticketTypes.find((t) => t.ticketTypeId === selected);
  const ticketCount = (type?.bundleSize ?? 1) * quantity;
  const soldOut = type !== undefined && type.remaining < ticketCount;

  // Keep the shown total honest: ask the server what this selection costs (it owns the price and the coupon rules).
  const refreshQuote = useCallback(() => {
    if (!selected) return;
    quoteTickets(selected, quantity, appliedCoupon || undefined)
      .then((q) => {
        setQuote(q);
        setCouponError(null);
      })
      .catch((e: Error) => {
        setQuote(null);
        setCouponError(e.message);
      });
  }, [selected, quantity, appliedCoupon]);

  useEffect(refreshQuote, [refreshQuote]);

  async function handleReserve(submitEvent: FormEvent) {
    submitEvent.preventDefault();
    setSubmitting(true);
    setError(null);
    try {
      const reservation = await reserveTickets(selected, {
        quantity,
        holderName,
        holderEmail,
        couponCode: appliedCoupon || undefined,
      });
      navigate(`/checkout/${reservation.reservationId}`, {
        state: { amountCents: reservation.totalCents, discountCents: reservation.discountCents, tickets: reservation.tickets },
      });
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleWaitlist() {
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      await joinWaitlist(selected, { quantity, holderName, holderEmail });
      setNotice("You're on the waiting list. We will email you if tickets become available - you'll have a few minutes to pay.");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSubmitting(false);
    }
  }

  if (!event) return <div className="page-status">{error ?? 'Loading...'}</div>;

  return (
    <section>
      {event.bannerUrl && <img className="event-banner wide" src={event.bannerUrl} alt="" />}
      <h1>{event.name}</h1>
      {event.status !== 'PUBLISHED' && <p className="badge badge-warn">{event.status} - not visible to the public</p>}
      <p>
        {event.venue ?? 'Venue TBA'} - {formatDateTime(event.startsAt)}
      </p>
      {event.description && <p className="description">{event.description}</p>}

      {!isAuthenticated && (
        <p>
          <Link to="/login" state={{ from: location }}>Log in</Link> or <Link to="/register">sign up</Link> to buy tickets - they are kept
          in your account.
        </p>
      )}

      <form onSubmit={handleReserve} className="form">
        <label>
          Ticket type
          <select value={selected} onChange={(e) => setSelected(e.target.value)} required>
            {ticketTypes.map((t) => (
              <option key={t.ticketTypeId} value={t.ticketTypeId}>
                {t.name} - {formatVnd(t.priceCents)}{describeType(t)} ({t.remaining > 0 ? `${t.remaining} left` : 'sold out'})
              </option>
            ))}
          </select>
        </label>
        <label>
          Quantity{type && type.bundleSize > 1 ? ` (packs of ${type.bundleSize})` : ''}
          <input type="number" min={1} max={10} value={quantity} onChange={(e) => setQuantity(Math.max(1, Number(e.target.value)))} />
        </label>
        <label>
          Ticket holder name
          <input value={holderName} onChange={(e) => setHolderName(e.target.value)} required />
        </label>
        <label>
          Holder email (the ticket is sent here - use someone else's to gift it)
          <input type="email" value={holderEmail} onChange={(e) => setHolderEmail(e.target.value)} required />
        </label>

        <div className="coupon-row">
          <label>
            Discount code
            <input value={coupon} onChange={(e) => setCoupon(e.target.value)} placeholder="optional" maxLength={40} />
          </label>
          <button type="button" className="button-outline" onClick={() => setAppliedCoupon(coupon.trim())}>
            Apply
          </button>
        </div>
        {couponError && appliedCoupon && <p className="error">{couponError}</p>}

        {quote && !soldOut && (
          <div className="card quote" aria-live="polite">
            <p>
              {quote.ticketCount} ticket(s): {formatVnd(quote.grossCents)}
            </p>
            {quote.discountCents > 0 && (
              <p className="success-text">
                Code {quote.couponCode}: -{formatVnd(quote.discountCents)}
              </p>
            )}
            <p>
              <strong>Total: {formatVnd(quote.totalCents)}</strong>
            </p>
          </div>
        )}

        {error && <p className="error">{error}</p>}
        {notice && <p className="success-text">{notice}</p>}

        {soldOut ? (
          <>
            <p className="badge badge-warn">Not enough tickets left for this selection.</p>
            <button type="button" disabled={submitting || !isAuthenticated} onClick={handleWaitlist}>
              {submitting ? 'Joining...' : 'Join the waiting list'}
            </button>
          </>
        ) : (
          <button type="submit" disabled={submitting || ticketTypes.length === 0 || !isAuthenticated || (!!appliedCoupon && !quote)}>
            {submitting ? 'Reserving...' : quote && quote.totalCents === 0 ? 'Reserve (free)' : 'Reserve & pay'}
          </button>
        )}
      </form>
    </section>
  );
}
