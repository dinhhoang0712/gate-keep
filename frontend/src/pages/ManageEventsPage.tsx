import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { createEvent, listManageableEvents } from '../api/events';
import type { EventSummary } from '../api/types';
import { useAuth } from '../context/AuthContext';
import { formatDateTime } from '../utils/format';

/** The management console's home: the events you can manage (all of them for an ADMIN) and a form for a new one. */
export function ManageEventsPage() {
  const { isAdmin } = useAuth();
  const navigate = useNavigate();
  const [events, setEvents] = useState<EventSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [name, setName] = useState('');
  const [venue, setVenue] = useState('');
  const [description, setDescription] = useState('');
  const [bannerUrl, setBannerUrl] = useState('');
  const [startsAt, setStartsAt] = useState('');
  const [endsAt, setEndsAt] = useState('');
  const [draft, setDraft] = useState(true);

  useEffect(() => {
    listManageableEvents()
      .then(setEvents)
      .catch((e: Error) => setError(e.message));
  }, []);

  async function handleCreate(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      const created = await createEvent({
        name,
        venue: venue || undefined,
        description: description || undefined,
        bannerUrl: bannerUrl || undefined,
        startsAt: new Date(startsAt).toISOString(),
        endsAt: new Date(endsAt).toISOString(),
        status: draft ? 'DRAFT' : 'PUBLISHED',
      });
      navigate(`/manage/events/${created.eventId}`);
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <section>
      <h1>{isAdmin ? 'All events' : 'My events'}</h1>
      <p>
        <button type="button" onClick={() => setCreating((v) => !v)}>
          {creating ? 'Cancel' : 'New event'}
        </button>
      </p>

      {creating && (
        <form onSubmit={handleCreate} className="form">
          <label>Name <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={255} /></label>
          <label>Venue <input value={venue} onChange={(e) => setVenue(e.target.value)} maxLength={255} /></label>
          <label>Description <textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={4} maxLength={5000} /></label>
          <label>Banner image URL <input type="url" value={bannerUrl} onChange={(e) => setBannerUrl(e.target.value)} placeholder="https://..." /></label>
          <label>Starts <input type="datetime-local" value={startsAt} onChange={(e) => setStartsAt(e.target.value)} required /></label>
          <label>Ends <input type="datetime-local" value={endsAt} onChange={(e) => setEndsAt(e.target.value)} required /></label>
          <label className="check">
            <input type="checkbox" checked={draft} onChange={(e) => setDraft(e.target.checked)} /> Save as draft (hidden until you publish it)
          </label>
          <button type="submit">Create event</button>
        </form>
      )}

      {error && <p className="error">{error}</p>}
      {!events && !error && <div className="page-status">Loading...</div>}
      {events && events.length === 0 && <p>No events yet - create your first one.</p>}
      <ul className="card-list">
        {events?.map((ev) => (
          <li key={ev.eventId} className="card">
            <h2>
              <Link to={`/manage/events/${ev.eventId}`}>{ev.name}</Link>{' '}
              <span className={`badge ${ev.status === 'PUBLISHED' ? 'badge-ok' : ev.status === 'DRAFT' ? 'badge-warn' : ''}`}>{ev.status}</span>
            </h2>
            <p className="muted">
              {ev.venue ?? 'Venue TBA'} - {formatDateTime(ev.startsAt)}
            </p>
          </li>
        ))}
      </ul>
    </section>
  );
}
