import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { getEvent, listTicketTypes } from '../api/events';
import type { EventSummary, TicketType } from '../api/types';
import { CouponsTab } from '../components/manage/CouponsTab';
import { DevicesTab } from '../components/manage/DevicesTab';
import { GuestsTab } from '../components/manage/GuestsTab';
import { LiveTab } from '../components/manage/LiveTab';
import { OverviewTab } from '../components/manage/OverviewTab';
import { ReportTab } from '../components/manage/ReportTab';
import { TicketTypesTab } from '../components/manage/TicketTypesTab';

type Tab = 'overview' | 'tickets' | 'coupons' | 'guests' | 'devices' | 'live' | 'report';

const TABS: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Details' },
  { id: 'tickets', label: 'Ticket types' },
  { id: 'coupons', label: 'Coupons' },
  { id: 'guests', label: 'Guest list' },
  { id: 'devices', label: 'Devices' },
  { id: 'live', label: 'Check-in live' },
  { id: 'report', label: 'Reports' },
];

export function ManageEventPage() {
  const { eventId = '' } = useParams();
  const [event, setEvent] = useState<EventSummary | null>(null);
  const [ticketTypes, setTicketTypes] = useState<TicketType[]>([]);
  const [tab, setTab] = useState<Tab>('overview');
  const [error, setError] = useState<string | null>(null);

  const reload = useCallback(() => {
    Promise.all([getEvent(eventId), listTicketTypes(eventId)])
      .then(([e, t]) => {
        setEvent(e);
        setTicketTypes(t);
      })
      .catch((e: Error) => setError(e.message));
  }, [eventId]);

  useEffect(reload, [reload]);

  if (error) return <div className="page-status error">{error}</div>;
  if (!event) return <div className="page-status">Loading...</div>;

  return (
    <section>
      <p>
        <Link to="/manage">&larr; All events</Link>
      </p>
      <h1>
        {event.name} <span className={`badge ${event.status === 'PUBLISHED' ? 'badge-ok' : event.status === 'DRAFT' ? 'badge-warn' : ''}`}>{event.status}</span>
      </h1>
      <div className="tabs" role="tablist">
        {TABS.map((t) => (
          <button key={t.id} type="button" role="tab" aria-selected={tab === t.id} className={`tab ${tab === t.id ? 'active' : ''}`} onClick={() => setTab(t.id)}>
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'overview' && <OverviewTab event={event} onChanged={setEvent} />}
      {tab === 'tickets' && <TicketTypesTab event={event} ticketTypes={ticketTypes} onChanged={reload} />}
      {tab === 'coupons' && <CouponsTab eventId={eventId} ticketTypes={ticketTypes} />}
      {tab === 'guests' && <GuestsTab eventId={eventId} ticketTypes={ticketTypes} onChanged={reload} />}
      {tab === 'devices' && <DevicesTab eventId={eventId} />}
      {tab === 'live' && <LiveTab eventId={eventId} />}
      {tab === 'report' && <ReportTab eventId={eventId} />}
    </section>
  );
}
