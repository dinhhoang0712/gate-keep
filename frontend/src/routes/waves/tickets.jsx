// Wave route fragment. `groups`: one entry per shell. `routes` = pages already migrated to the new shell
// (shell WITHOUT legacy); `legacyRoutes` = pages that still draw their own header/footer (shell WITH legacy).
// Move a route from legacyRoutes to routes when its page is migrated. Paths must be unique across ALL wave files.
import { Navigate, Route, useLocation } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";
import AccountOverviewPage from "../../pages/tickets/AccountOverviewPage";
import TicketsListPage from "../../pages/tickets/TicketsListPage";
import TicketDetailPage from "../../pages/tickets/TicketDetailPage";
import WaitlistPage from "../../pages/tickets/WaitlistPage";

// Old path -> canonical path, keeping query and hash.
function Alias({ to }) {
  const { search, hash } = useLocation();
  return <Navigate to={`${to}${search}${hash}`} replace />;
}
const guard = (page) => <PrivateRoute>{page}</PrivateRoute>;

export const groups = [{
  shell: 'customer',
  routes: [
    <Route key="me" path="/me" element={guard(<AccountOverviewPage />)} />,
    <Route key="me-tickets" path="/me/tickets" element={guard(<TicketsListPage />)} />,
    <Route key="me-ticket" path="/me/tickets/:ticketId" element={guard(<TicketDetailPage />)} />,
    <Route key="me-waitlist" path="/me/waitlist" element={guard(<WaitlistPage />)} />,
    <Route key="my-tickets" path="/my-tickets" element={<Alias to="/me/tickets" />} />,
  ],
  legacyRoutes: [],
}];
