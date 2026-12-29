import { EventCard } from '../../components/ui/extra';
import { Skeleton } from '../../components/ui';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { cardProps } from './pubLogic';

export const GRID = 'grid gap-5 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4';

export function EventGridSkeleton({ count = 8 }) {
  return (
    <div className={GRID} aria-busy="true" role="status">
      <span className="sr-only">Đang tải sự kiện</span>
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="overflow-hidden rounded-xl border border-ink-200 bg-surface shadow-card" aria-hidden="true">
          <Skeleton className="aspect-video w-full rounded-none" />
          <div className="grid gap-3 p-4"><Skeleton className="h-5 w-4/5" /><Skeleton className="h-4 w-3/5" /><Skeleton className="h-4 w-2/5" /></div>
        </div>
      ))}
    </div>
  );
}

export default function EventGrid({ events }) {
  return (
    <ul className={GRID}>
      {events.map((e) => <li key={e.eventId} className="flex"><EventCard className="w-full" {...cardProps(e, TICKETING_SERVICE_URL)} /></li>)}
    </ul>
  );
}
