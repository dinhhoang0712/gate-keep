import { useState, type FormEvent } from 'react';
import { createTicketType } from '../../api/events';
import type { EventSummary, TicketType } from '../../api/types';
import { formatVnd } from '../../utils/format';

export function TicketTypesTab({ event, ticketTypes, onChanged }: { event: EventSummary; ticketTypes: TicketType[]; onChanged: () => void }) {
  const [name, setName] = useState('General Admission');
  const [priceVnd, setPriceVnd] = useState(100000);
  const [quota, setQuota] = useState(100);
  const [maxEntries, setMaxEntries] = useState(1);
  const [bundleSize, setBundleSize] = useState(1);
  const [error, setError] = useState<string | null>(null);

  async function add(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      // Valid from now until the event ends: this is the check-in window signed into each ticket's QR.
      await createTicketType(event.eventId, {
        name,
        priceCents: Math.round(priceVnd * 100), // the API counts 1/100 of a dong, like VNPay
        quota,
        validFrom: new Date().toISOString(),
        validUntil: event.endsAt,
        maxEntries,
        bundleSize,
      });
      onChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <div>
      <table className="table">
        <thead>
          <tr><th>Name</th><th>Price</th><th>Sold / held / quota</th><th>Entries</th><th>Pack</th></tr>
        </thead>
        <tbody>
          {ticketTypes.map((t) => (
            <tr key={t.ticketTypeId}>
              <td>{t.name}</td>
              <td>{formatVnd(t.priceCents)}</td>
              <td>{t.issuedCount} / {t.quota - t.issuedCount - t.remaining} / {t.quota}</td>
              <td>{t.maxEntries}</td>
              <td>{t.bundleSize > 1 ? `${t.bundleSize} tickets` : '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {ticketTypes.length === 0 && <p>No ticket types yet - add one below before selling.</p>}

      <h2>Add a ticket type</h2>
      <form onSubmit={add} className="form">
        <label>Name <input value={name} onChange={(e) => setName(e.target.value)} required /></label>
        <label>Price (VND) <input type="number" min={0} value={priceVnd} onChange={(e) => setPriceVnd(Number(e.target.value))} /></label>
        <label>Quota (tickets) <input type="number" min={1} value={quota} onChange={(e) => setQuota(Number(e.target.value))} /></label>
        <label>
          Entries per ticket (2 = a two-day pass)
          <input type="number" min={1} max={50} value={maxEntries} onChange={(e) => setMaxEntries(Number(e.target.value))} />
        </label>
        <label>
          Tickets per pack (4 = a group pack sold at the price above)
          <input type="number" min={1} max={20} value={bundleSize} onChange={(e) => setBundleSize(Number(e.target.value))} />
        </label>
        <button type="submit">Add ticket type</button>
      </form>
      {error && <p className="error">{error}</p>}
    </div>
  );
}
