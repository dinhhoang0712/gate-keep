// Wave orgA: organizer event list/create + EventWorkspaceLayout (tabs settings..notifications). orgB mounts its own tabs
// (overview, devices, live, admissions, reports) INSIDE EventWorkspaceLayout from its own wave file.
import { lazy, Suspense } from "react";
import { Navigate, Route, useLocation, useParams } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";
import EventWorkspaceLayout from "../../pages/EventWorkspace/EventWorkspaceLayout";

const OrganizerDashboard = lazy(() => import("../../pages/EventWorkspace/OrganizerDashboard"));
const ManageEventsList = lazy(() => import("../../pages/EventWorkspace/ManageEventsList"));
const EventCreatePage = lazy(() => import("../../pages/EventWorkspace/EventCreatePage"));
const SettingsTab = lazy(() => import("../../pages/EventWorkspace/SettingsTab"));
const TicketTypesTab = lazy(() => import("../../pages/EventWorkspace/TicketTypesTab"));
const CouponsTab = lazy(() => import("../../pages/EventWorkspace/CouponsTab"));
const GuestsTab = lazy(() => import("../../pages/EventWorkspace/GuestsTab"));
const TicketsTab = lazy(() => import("../../pages/EventWorkspace/TicketsTab"));
const NotificationsTab = lazy(() => import("../../pages/EventWorkspace/NotificationsTab"));

const ROLES = ['ADMIN', 'ORGANIZER'];
const wrap = (el, label) => <PrivateRoute roles={ROLES}><Suspense fallback={<p role="status" className="p-6 text-ink-600">{label}</p>}>{el}</Suspense></PrivateRoute>;
function ToOverview() { const { eventId } = useParams(); const { search, hash } = useLocation(); return <Navigate replace to={`/manage/events/${encodeURIComponent(eventId)}/overview${search}${hash}`} />; }

export const groups = [{
  shell: 'organizer',
  routes: [
    <Route key="organizer-dashboard" path="/organizer" element={wrap(<OrganizerDashboard />, "Đang mở bảng điều khiển…")} />,
    <Route key="manage" path="/manage" element={wrap(<ManageEventsList />, "Đang mở danh sách sự kiện…")} />,
    <Route key="manage-new" path="/manage/events/new" element={wrap(<EventCreatePage />, "Đang mở biểu mẫu…")} />,
    <Route key="workspace" path="/manage/events/:eventId" element={<PrivateRoute roles={ROLES}><EventWorkspaceLayout /></PrivateRoute>}>
      <Route index element={<ToOverview />} />
      <Route path="settings" element={<Suspense fallback={null}><SettingsTab /></Suspense>} />
      <Route path="ticket-types" element={<Suspense fallback={null}><TicketTypesTab /></Suspense>} />
      <Route path="coupons" element={<Suspense fallback={null}><CouponsTab /></Suspense>} />
      <Route path="guests" element={<Suspense fallback={null}><GuestsTab /></Suspense>} />
      <Route path="tickets" element={<Suspense fallback={null}><TicketsTab /></Suspense>} />
      <Route path="notifications" element={<Suspense fallback={null}><NotificationsTab /></Suspense>} />
    </Route>,
  ],
  legacyRoutes: [],
}];
