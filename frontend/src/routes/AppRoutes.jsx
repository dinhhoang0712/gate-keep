import { cloneElement, lazy, Suspense } from "react";
import { Routes, Route } from "react-router-dom";
import { AppShell, AuthShell, GateShell, PublicShell } from "../components/layout";
import * as pub from "./waves/pub";
import * as auth from "./waves/auth";
import * as buy from "./waves/buy";
import * as tickets from "./waves/tickets";
import * as orgA from "./waves/orgA";
import * as orgB from "./waves/orgB";
import * as admin from "./waves/admin";
import * as checkin from "./waves/checkin";
import * as audit from "./waves/audit";

const DesignGallery = import.meta.env.DEV ? lazy(() => import("./DesignGallery")) : null;
const DesignGalleryExtra = import.meta.env.DEV ? lazy(() => import("./DesignGalleryExtra")) : null;

// One owner per wave file (src/routes/waves). AppRoutes only composes: per shell, one layout route with every wave's
// migrated `routes` and one sibling layout route (shell with `legacy`) with every wave's `legacyRoutes`.
const WAVES = { pub, auth, buy, tickets, orgA, orgB, admin, checkin, audit };
const SHELLS = {
  public: (legacy) => <PublicShell legacy={legacy} />,
  auth: (legacy) => <AuthShell legacy={legacy} />,
  customer: (legacy) => <AppShell variant="customer" legacy={legacy} />,
  organizer: (legacy) => <AppShell variant="organizer" legacy={legacy} />,
  admin: (legacy) => <AppShell variant="admin" legacy={legacy} />,
  gate: (legacy) => <GateShell legacy={legacy} />,
};

function collect(shell, field) {
  return Object.entries(WAVES).flatMap(([wave, mod]) => mod.groups
    .filter((g) => g.shell === shell)
    .flatMap((g) => g[field].map((r) => cloneElement(r, { key: `${wave}:${r.key}` }))));
}

const layouts = Object.keys(SHELLS).flatMap((shell) => [false, true].map((legacy) => ({ shell, legacy, children: collect(shell, legacy ? 'legacyRoutes' : 'routes') })))
  .filter((l) => l.children.length > 0);

export default function AppRoutes() {
  return (
    <Routes>
      {import.meta.env.DEV && <Route path="/__design/*" element={<Suspense fallback={<p role="status">Đang mở thư viện thiết kế…</p>}><DesignGallery /></Suspense>} />}
      {import.meta.env.DEV && <Route path="/__design-extra" element={<Suspense fallback={null}><DesignGalleryExtra /></Suspense>} />}
      {layouts.map(({ shell, legacy, children }) => <Route key={`${shell}-${legacy}`} element={SHELLS[shell](legacy)}>{children}</Route>)}
    </Routes>
  );
}
