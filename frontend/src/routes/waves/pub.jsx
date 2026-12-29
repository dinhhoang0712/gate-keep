// Wave PUB: public website. Home, discovery, event detail, ticket policies, not-found (PublicShell, new chrome).
import { lazy, Suspense } from "react";
import { Navigate, Route, useLocation, useParams } from "react-router-dom";

const HomePage = lazy(() => import("../../pages/pub/HomePage"));
const EventsPage = lazy(() => import("../../pages/pub/EventsPage"));
const EventDetailPage = lazy(() => import("../../pages/pub/EventDetailPage"));
const PoliciesPage = lazy(() => import("../../pages/pub/PoliciesPage"));
const NotFoundPage = lazy(() => import("../../pages/pub/NotFoundPage"));

const Lazy = ({ children }) => <Suspense fallback={<p role="status" className="py-16 text-center text-ink-600">Đang tải…</p>}>{children}</Suspense>;
// Old paths keep working: query string and hash are preserved.
function Alias({ to }) {
  const { search, hash } = useLocation();
  const params = useParams();
  return <Navigate replace to={{ pathname: typeof to === "function" ? to(params) : to, search, hash }} />;
}

export const groups = [{
  shell: 'public',
  routes: [
    <Route key="home" path="/" element={<Lazy><HomePage /></Lazy>} />,
    <Route key="events" path="/events" element={<Lazy><EventsPage /></Lazy>} />,
    <Route key="home-alias" path="/home" element={<Alias to="/events" />} />,
    <Route key="event" path="/events/:eventId" element={<Lazy><EventDetailPage /></Lazy>} />,
    <Route key="event-alias" path="/event/:eventId" element={<Alias to={({ eventId }) => `/events/${encodeURIComponent(eventId)}`} />} />,
    <Route key="policies" path="/policies/tickets" element={<Lazy><PoliciesPage /></Lazy>} />,
    <Route key="not-found" path="*" element={<Lazy><NotFoundPage /></Lazy>} />,
  ],
  legacyRoutes: [],
}];
