import { useState, type FormEvent } from 'react';
import { inviteGuests, type GuestInput } from '../../api/manage';
import type { TicketType } from '../../api/types';

/** One guest per line: "Name, email". */
function parseGuests(text: string): { guests: GuestInput[]; bad: string[] } {
  const guests: GuestInput[] = [];
  const bad: string[] = [];
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (!line) continue;
    const idx = line.lastIndexOf(',');
    const name = idx > 0 ? line.slice(0, idx).trim() : '';
    const email = idx > 0 ? line.slice(idx + 1).trim() : '';
    if (name && /^\S+@\S+\.\S+$/.test(email)) guests.push({ name, email });
    else bad.push(line);
  }
  return { guests, bad };
}

export function GuestsTab({ eventId, ticketTypes, onChanged }: { eventId: string; ticketTypes: TicketType[]; onChanged: () => void }) {
  const [ticketTypeId, setTicketTypeId] = useState(ticketTypes[0]?.ticketTypeId ?? '');
  const [text, setText] = useState('');
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function send(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setMessage(null);
    const { guests, bad } = parseGuests(text);
    if (bad.length) {
      setError(`Fix these lines (use "Name, email"): ${bad.slice(0, 3).join(' | ')}${bad.length > 3 ? ' ...' : ''}`);
      return;
    }
    if (guests.length === 0) {
      setError('Add at least one guest.');
      return;
    }
    setBusy(true);
    try {
      const issued = await inviteGuests(eventId, ticketTypeId, guests);
      setMessage(`Issued ${issued.length} free ticket(s) - each guest was emailed their QR code.`);
      setText('');
      onChanged();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  if (ticketTypes.length === 0) return <p>Create a ticket type first.</p>;

  return (
    <form onSubmit={send} className="form wide-form">
      <p className="muted">
        Complimentary tickets for press, sponsors or VIPs: no payment, they count against the ticket type's quota, and each guest is emailed a QR code
        (and sees it under My tickets when they sign in with that email). All or nothing - if the quota cannot cover the whole list, nothing is issued.
      </p>
      <label>
        Ticket type
        <select value={ticketTypeId} onChange={(e) => setTicketTypeId(e.target.value)}>
          {ticketTypes.map((t) => <option key={t.ticketTypeId} value={t.ticketTypeId}>{t.name} ({t.remaining} left)</option>)}
        </select>
      </label>
      <label>
        Guests, one per line as "Name, email" (up to 200)
        <textarea rows={8} value={text} onChange={(e) => setText(e.target.value)} placeholder={'Nguyen Van A, a@example.com\nTran Thi B, b@example.com'} />
      </label>
      <button type="submit" disabled={busy}>{busy ? 'Issuing...' : 'Issue guest tickets'}</button>
      {message && <p className="success-text">{message}</p>}
      {error && <p className="error">{error}</p>}
    </form>
  );
}
