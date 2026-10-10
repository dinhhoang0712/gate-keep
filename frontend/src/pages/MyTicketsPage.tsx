import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { leaveWaitlist, listMyTickets, listMyWaitlist, resendTicket, transferTicket } from '../api/tickets';
import type { Page, Ticket, WaitlistEntry } from '../api/types';
import { Pagination } from '../components/Pagination';
import { QrImage } from '../components/QrImage';
import { formatDateTime } from '../utils/format';

/** Tickets live on the server and belong to the logged-in account, so this works from any device. */
export function MyTicketsPage() {
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<Ticket> | null>(null);
  const [waitlist, setWaitlist] = useState<WaitlistEntry[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [transferring, setTransferring] = useState<string | null>(null);
  const [toEmail, setToEmail] = useState('');
  const [toName, setToName] = useState('');

  const load = useCallback(() => {
    listMyTickets(page)
      .then(setData)
      .catch((e: Error) => setError(e.message));
    listMyWaitlist().then(setWaitlist).catch(() => setWaitlist([]));
  }, [page]);

  useEffect(load, [load]);

  async function handleResend(ticket: Ticket) {
    setNotice(null);
    setError(null);
    try {
      await resendTicket(ticket.ticketId);
      setNotice(`Ticket emailed to ${ticket.holderEmail ?? 'the holder'}.`);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function handleTransfer(e: FormEvent, ticket: Ticket) {
    e.preventDefault();
    setNotice(null);
    setError(null);
    try {
      await transferTicket(ticket.ticketId, toEmail, toName || undefined);
      setNotice(`Ticket transferred to ${toEmail}. The old QR code no longer works and they have been emailed a new one.`);
      setTransferring(null);
      setToEmail('');
      setToName('');
      load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  async function handleLeave(entry: WaitlistEntry) {
    setError(null);
    try {
      await leaveWaitlist(entry.entryId);
      load();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  if (error && !data) return <div className="page-status error">{error}</div>;
  if (!data) return <div className="page-status">Loading...</div>;

  const liveWaitlist = waitlist.filter((w) => w.status === 'WAITING' || w.status === 'OFFERED');

  return (
    <section>
      <h1>My tickets</h1>
      {notice && <p className="success-text">{notice}</p>}
      {error && <p className="error">{error}</p>}

      {liveWaitlist.length > 0 && (
        <>
          <h2>Waiting list</h2>
          <ul className="card-list">
            {liveWaitlist.map((w) => (
              <li key={w.entryId} className="card">
                <p>
                  {w.quantity} ticket(s) - <span className={`badge ${w.status === 'OFFERED' ? 'badge-ok' : ''}`}>{w.status}</span>
                </p>
                {w.status === 'OFFERED' && w.reservationId && (
                  <p>
                    Tickets are held for you - <Link to={`/checkout/${w.reservationId}`}>complete your purchase</Link> before the hold expires.
                  </p>
                )}
                <button type="button" className="button-outline" onClick={() => handleLeave(w)}>
                  {w.status === 'OFFERED' ? 'Decline offer' : 'Leave the list'}
                </button>
              </li>
            ))}
          </ul>
        </>
      )}

      {data.content.length === 0 && <p>You have no tickets yet.</p>}
      <ul className="card-list">
        {data.content.map((t) => (
          <li key={t.ticketId} className="card">
            <p>
              <strong>{t.holderName}</strong> - <span className={`badge ${t.status === 'ISSUED' ? 'badge-ok' : ''}`}>{t.status}</span>
              {t.statusReason ? ` (${t.statusReason})` : ''}
              {t.source === 'GUEST' && <span className="badge"> guest</span>}
              {t.maxEntries > 1 && <span className="badge"> {t.maxEntries} entries</span>}
            </p>
            {t.status === 'RESERVED' && t.reservationExpiresAt && (
              <p>
                Hold expires {formatDateTime(t.reservationExpiresAt)} - <Link to={`/checkout/${t.reservationId}`}>pay now</Link>
              </p>
            )}
            {t.status === 'ISSUED' && t.qrPayload && (
              <>
                <QrImage payload={t.qrPayload} size={200} />
                <p className="row-actions">
                  <button type="button" className="button-outline" onClick={() => handleResend(t)}>
                    Email this ticket again
                  </button>
                  <button type="button" className="button-outline" onClick={() => setTransferring(transferring === t.ticketId ? null : t.ticketId)}>
                    Transfer
                  </button>
                </p>
                {transferring === t.ticketId && (
                  <form className="form" onSubmit={(e) => handleTransfer(e, t)}>
                    <p className="muted">
                      The recipient gets a new ticket by email and this QR code stops working. This cannot be undone, and is not possible once the ticket
                      has been scanned or shortly before the event.
                    </p>
                    <label>
                      Recipient's account email
                      <input type="email" required value={toEmail} onChange={(e) => setToEmail(e.target.value)} />
                    </label>
                    <label>
                      Their name (optional)
                      <input value={toName} onChange={(e) => setToName(e.target.value)} />
                    </label>
                    <button type="submit">Transfer ticket</button>
                  </form>
                )}
              </>
            )}
          </li>
        ))}
      </ul>
      <Pagination page={data.number} totalPages={data.totalPages} onPageChange={setPage} />
    </section>
  );
}
