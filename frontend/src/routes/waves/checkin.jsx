// Wave route fragment (check-in). `/checkin` is a single route; modes (scan / history / offline) are internal state. `/scanner` is an alias.
import { lazy, Suspense } from "react";
import { Route } from "react-router-dom";

const Checkin = lazy(() => import("../../pages/CheckinPage/Checkin"));
const page = <Suspense fallback={<p role="status" className="text-gate-muted">Đang mở màn soát vé…</p>}><Checkin /></Suspense>;

export const groups = [{
  shell: 'gate',
  routes: [
    <Route key="checkin" path="/checkin" element={page} />,
    <Route key="scanner" path="/scanner" element={page} />,
  ],
  legacyRoutes: [],
}];
