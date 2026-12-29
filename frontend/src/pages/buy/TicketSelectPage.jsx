import { useCallback, useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { ErrorState, PageHeader, Skeleton, Card } from '../../components/ui';
import { StepIndicator } from '../../components/ui/extra';
import { eventService } from '../../services/eventService';
import PurchasePanel from './PurchasePanel';
import { EventMini } from './OrderSummary';
import { STEPS } from './steps';

/** /checkout/new/:eventId - standalone ticket selection (the public event page may also mount PurchasePanel). */
export default function TicketSelectPage() {
  const { eventId } = useParams();
  const [state, setState] = useState({ loading: true });
  const [n, setN] = useState(0);
  const reload = useCallback(() => { setState({ loading: true }); setN((v) => v + 1); }, []);
  useEffect(() => {
    const c = new AbortController();
    Promise.all([eventService.getEventById(eventId, { signal: c.signal }), eventService.getTicketTypesByEventId(eventId, { signal: c.signal })])
      .then(([event, types]) => { if (!c.signal.aborted) setState({ event, types: Array.isArray(types) ? types : [] }); })
      .catch((f) => { if (!c.signal.aborted) setState({ error: f?.response?.status === 404 ? 'Không tìm thấy sự kiện.' : 'Không tải được sự kiện.' }); });
    return () => c.abort();
  }, [eventId, n]);
  const open = state.event ? state.event.status === 'PUBLISHED' : true;
  return (
    <div className="mx-auto w-full max-w-3xl px-4 py-6 sm:py-8">
      <PageHeader title="Chọn vé" breadcrumb={[{ label: 'Sự kiện', to: '/events' }, { label: state.event?.name || 'Chọn vé' }]} />
      <StepIndicator className="my-5" steps={STEPS} current="select" />
      {state.loading ? <Skeleton lines={6} label="Đang tải loại vé" />
        : state.error ? <ErrorState title={state.error} onRetry={reload} />
          : <div className="space-y-6"><Card><EventMini event={state.event} /></Card><PurchasePanel stickyBottom="tabbar" eventId={eventId} ticketTypes={state.types} eventOpen={open} /></div>}
    </div>
  );
}
