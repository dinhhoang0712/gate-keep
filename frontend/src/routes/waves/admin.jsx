// Wave `admin` (WP-W-ADMIN): system overview, events, users, payments + financial cases, gate devices, offline authority.
// Audit (/admin/audit) belongs to the audit wave. Page code lives in src/pages/admin/.
import { lazy, Suspense } from "react";
import { Route } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";

const AdminOverview = lazy(() => import("../../pages/admin/AdminOverview"));
const AdminEvents = lazy(() => import("../../pages/admin/AdminEvents"));
const AdminUsers = lazy(() => import("../../pages/admin/AdminUsers"));
const AdminUserDetail = lazy(() => import("../../pages/admin/AdminUserDetail"));
const AdminPayments = lazy(() => import("../../pages/admin/AdminPayments"));
const AdminPaymentDetail = lazy(() => import("../../pages/admin/AdminPaymentDetail"));
const AdminDevices = lazy(() => import("../../pages/admin/AdminDevices"));
const AdminOfflineAuthority = lazy(() => import("../../pages/admin/AdminOfflineAuthority"));

const page = (Component, roles = ['ADMIN']) => (
  <PrivateRoute roles={roles}>
    <Suspense fallback={<p role="status" className="p-6 text-ink-600">Đang mở trang quản trị…</p>}><Component /></Suspense>
  </PrivateRoute>
);

export const groups = [{
  shell: 'admin',
  routes: [
    <Route key="overview" path="/admin" element={page(AdminOverview)} />,
    <Route key="events" path="/admin/events" element={page(AdminEvents)} />,
    <Route key="users" path="/admin/users" element={page(AdminUsers)} />,
    <Route key="user" path="/admin/users/:id" element={page(AdminUserDetail)} />,
    <Route key="payments" path="/admin/payments" element={page(AdminPayments)} />,
    <Route key="payment" path="/admin/payments/:paymentId" element={page(AdminPaymentDetail)} />,
    <Route key="devices" path="/admin/devices" element={page(AdminDevices, ['ADMIN', 'ORGANIZER'])} />,
    <Route key="offline" path="/admin/offline-authority" element={page(AdminOfflineAuthority)} />,
  ],
  legacyRoutes: [],
}];
