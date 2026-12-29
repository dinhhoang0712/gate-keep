// Wave route fragment (orgB). Tabs render inside the shared EventWorkspaceLayout through a pathless layout route (WorkspaceFrame).
import { lazy, Suspense } from "react";
import { Route } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";
import { WorkspaceFrame } from "../../pages/EventOps/workspace";

const Overview = lazy(() => import("../../pages/EventOps/OverviewPage"));
const Devices = lazy(() => import("../../pages/EventOps/DevicesPage"));
const Live = lazy(() => import("../../pages/EventOps/LivePage"));
const Admissions = lazy(() => import("../../pages/EventOps/AdmissionsPage"));
const Reports = lazy(() => import("../../pages/EventOps/ReportsPage"));

const page = (Page) => <Suspense fallback={<p role="status">Đang mở…</p>}><Page /></Suspense>;
const ROLES = ['ADMIN', 'ORGANIZER'];

export const groups = [{
  shell: 'organizer',
  routes: [
    <Route key="ops-frame" element={<PrivateRoute roles={ROLES}><WorkspaceFrame /></PrivateRoute>}>
      <Route path="/manage/events/:eventId/overview" element={page(Overview)} />
      <Route path="/manage/events/:eventId/devices" element={page(Devices)} />
      <Route path="/manage/events/:eventId/live" element={page(Live)} />
      <Route path="/manage/events/:eventId/admissions" element={page(Admissions)} />
      <Route path="/manage/events/:eventId/reports" element={page(Reports)} />
    </Route>,
  ],
  legacyRoutes: [],
}];
