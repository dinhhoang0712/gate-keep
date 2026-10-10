import { useState, type FormEvent } from 'react';
import { updateEvent } from '../../api/events';
import type { EventSummary } from '../../api/types';

function toLocalInput(iso: string): string {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

export function OverviewTab({ event, onChanged }: { event: EventSummary; onChanged: (e: EventSummary) => void }) {
  const [name, setName] = useState(event.name);
  const [venue, setVenue] = useState(event.venue ?? '');
  const [description, setDescription] = useState(event.description ?? '');
  const [bannerUrl, setBannerUrl] = useState(event.bannerUrl ?? '');
  const [startsAt, setStartsAt] = useState(toLocalInput(event.startsAt));
  const [endsAt, setEndsAt] = useState(toLocalInput(event.endsAt));
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function save(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      onChanged(
        await updateEvent(event.eventId, {
          name,
          venue,
          description,
          bannerUrl,
          startsAt: new Date(startsAt).toISOString(),
          endsAt: new Date(endsAt).toISOString(),
        }),
      );
      setMessage('Saved.');
    } catch (err) {
      setError((err as Error).message);
    }
  }

  async function setStatus(status: 'PUBLISHED' | 'CANCELLED') {
    if (status === 'CANCELLED' && !window.confirm('Cancel this event? Sales stop immediately and this cannot be undone.')) return;
    setError(null);
    setMessage(null);
    try {
      onChanged(await updateEvent(event.eventId, { status }));
      setMessage(status === 'PUBLISHED' ? 'Published - the event is now public.' : 'Event cancelled.');
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <div>
      <p className="row-actions">
        {event.status === 'DRAFT' && <button type="button" onClick={() => setStatus('PUBLISHED')}>Publish</button>}
        {(event.status === 'DRAFT' || event.status === 'PUBLISHED') && (
          <button type="button" className="button-outline" onClick={() => setStatus('CANCELLED')}>Cancel event</button>
        )}
        {event.status !== 'DRAFT' && <a href={`/events/${event.eventId}`}>View public page</a>}
      </p>
      <form onSubmit={save} className="form">
        <label>Name <input value={name} onChange={(e) => setName(e.target.value)} required /></label>
        <label>Venue <input value={venue} onChange={(e) => setVenue(e.target.value)} /></label>
        <label>Description <textarea rows={5} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
        <label>Banner image URL <input type="url" value={bannerUrl} onChange={(e) => setBannerUrl(e.target.value)} /></label>
        <label>Starts <input type="datetime-local" value={startsAt} onChange={(e) => setStartsAt(e.target.value)} required /></label>
        <label>Ends <input type="datetime-local" value={endsAt} onChange={(e) => setEndsAt(e.target.value)} required /></label>
        <button type="submit">Save changes</button>
      </form>
      {message && <p className="success-text">{message}</p>}
      {error && <p className="error">{error}</p>}
    </div>
  );
}
