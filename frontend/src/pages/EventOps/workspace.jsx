import { useParams } from 'react-router-dom';
import { Skeleton } from '../../components/ui';
import EventWorkspaceLayout from '../EventWorkspace/EventWorkspaceLayout';
import { useEventWorkspace } from '../EventWorkspace/workspaceContext';

/** Pathless layout route element for all orgB routes: the shared EventWorkspaceLayout (orgA) renders the tab <Outlet/>. */
export function WorkspaceFrame() {
  const { eventId } = useParams();
  return <EventWorkspaceLayout eventId={eventId} />;
}

/** Tab body wrapper. The layout owns the load/error/permission states; tabs only render once `event` exists. */
export function EventGate({ children }) {
  const { event } = useEventWorkspace();
  if (!event) return <Skeleton lines={4} />;
  return children(event);
}
