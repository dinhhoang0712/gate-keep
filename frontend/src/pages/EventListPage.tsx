import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { listEvents } from '../api/events';
import type { EventSummary } from '../api/types';
import { formatDateTime } from '../utils/format';

export function EventListPage() {
  const [events, setEvents] = useState<EventSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState('');
  const [applied, setApplied] = useState('');

  useEffect(() => {
    let cancelled = false;
    listEvents(applied)
      .then((list) => !cancelled && setEvents(list))
      .catch((e: Error) => !cancelled && setError(e.message));
    return () => {
      cancelled = true;
    };
  }, [applied]);

  function search(e: FormEvent) {
    e.preventDefault();
    setEvents(null);
    setApplied(query.trim());
  }

  return (
    <section>
      <h1>Upcoming events</h1>
      <form onSubmit={search} className="search-bar" role="search">
        <input
          type="search"
          placeholder="Search by name or venue"
          aria-label="Search events"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
        <button type="submit">Search</button>
      </form>
      {error && <div className="page-status error">{error}</div>}
      {!events && !error && <div className="page-status">Loading events...</div>}
      {events && events.length === 0 && <p>{applied ? `No events match "${applied}".` : 'No events yet.'}</p>}
      <ul className="card-list event-grid">
        {events?.map((event) => (
          <li key={event.eventId} className="card event-card">
            {event.bannerUrl && <img className="event-banner" src={event.bannerUrl} alt="" loading="lazy" />}
            <h2>
              <Link to={`/events/${event.eventId}`}>{event.name}</Link>
            </h2>
            <p className="muted">{event.venue ?? 'Venue TBA'}</p>
            <p>{formatDateTime(event.startsAt)}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}
