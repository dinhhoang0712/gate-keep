import { createContext, useContext } from 'react';

/**
 * EventWorkspace contract (WP-W-ORGA, consumed by orgB tabs):
 *   const { event, report, reload, loading, error, can } = useEventWorkspace();
 *   event   : EventResponse from GET /api/event/{id} (eventId,name,venue,description,bannerUrl,status,category,startsAt,endsAt,salesStartAt,salesEndAt) | null
 *   report  : GET /api/manage/events/{id}/report (also the management-access proof) | null
 *   reload  : () => Promise<void>   re-fetch event + report (call after a mutation)
 *   loading : true until the first load settles; error : { status, message } | null
 *   can     : { edit, publish, cancel, sell, invite, voidTicket } booleans derived from status/time
 * Tabs render only when `event` is present (the layout shows skeleton/error/permission states itself).
 */
export const EventWorkspaceContext = createContext(null);

export function useEventWorkspace() {
  const value = useContext(EventWorkspaceContext);
  if (!value) throw new Error('useEventWorkspace() must be used inside <EventWorkspaceLayout>.');
  return value;
}
