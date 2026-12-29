// Wave `audit` (WP-W-AUDIT): Audit Center, ADMIN only (DEC-C03). Page code lives in src/pages/AdminAudit/.
// MASTER: add `import * as audit from "./waves/audit"` and `audit` to WAVES in AppRoutes.jsx (SHARED_CHANGE_REQUEST).
import { lazy, Suspense } from "react";
import { Navigate, Route, useLocation } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";

const AuditCenter = lazy(() => import("../../pages/AdminAudit/AuditCenter"));
const OverviewTab = lazy(() => import("../../pages/AdminAudit/OverviewTab"));
const LogTab = lazy(() => import("../../pages/AdminAudit/LogTab"));
const TraceTab = lazy(() => import("../../pages/AdminAudit/TraceTab"));
const ReconTab = lazy(() => import("../../pages/AdminAudit/ReconTab"));
const ExportTab = lazy(() => import("../../pages/AdminAudit/ExportTab"));

const wait = (node) => <Suspense fallback={<p role="status" className="p-6 text-ink-600">Đang mở Trung tâm audit…</p>}>{node}</Suspense>;
const KeepSearch = ({ to }) => { const { search, hash } = useLocation(); return <Navigate replace to={{ pathname: to, search, hash }} />; };

export const groups = [{
  shell: 'admin',
  routes: [
    <Route key="audit" path="/admin/audit" element={<PrivateRoute roles={['ADMIN']}>{wait(<AuditCenter />)}</PrivateRoute>}>
      <Route index element={<KeepSearch to="/admin/audit/overview" />} />
      <Route path="overview" element={wait(<OverviewTab />)} />
      <Route path="events" element={wait(<LogTab />)}>
        <Route path=":eventId" element={null} />
      </Route>
      <Route path="trace" element={wait(<TraceTab />)} />
      <Route path="trace/:correlationId" element={wait(<TraceTab />)} />
      <Route path="reconciliation" element={wait(<ReconTab />)} />
      <Route path="ingestion" element={wait(<ReconTab forcedView="failures" />)} />
      <Route path="export" element={wait(<ExportTab />)} />
      <Route path="*" element={<KeepSearch to="/admin/audit/overview" />} />
    </Route>,
  ],
  legacyRoutes: [],
}];
