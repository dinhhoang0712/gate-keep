# Wave Brief — Gate-Keep frontend rebuild (MASTER, 2026-12-17)

Owner's directive: the current UI is not good enough. **Rebuild the whole frontend**: beautiful, professional, consistent, complete — every capability the backend already has must be reachable and usable from the UI. Quality over speed; each wave is reviewed several times.

> **Phạm vi: WEB only (DEC-M13).** Không làm app mobile native; không đụng thư mục `mobile/`. "Mobile" trong tài liệu này = giao diện web responsive/PWA trên trình duyệt điện thoại (360px).

## 1. Read first (in this order, only what you need)
1. `CLAUDE.md`, `AGENTS.md`.
2. `docs/design/batch-13/phase-04/design-system.md` (tokens, components, shells, how to migrate a page) and the gallery in DEV: `/__design`.
3. Your wireframe file(s) in `docs/design/batch-13/phase-03/` (screens, states, API field mapping, a11y) + `06-gaps-and-open-questions.md`.
4. `docs/api/ticketing-platform.md` / `identily-service.md` (the API is the contract; code under `backend/` is the source of truth when docs disagree — see `coordination/readiness-register.md`), `coordination/api-contract-register.md`, `coordination/backend-gap-register.md`.
5. `docs/project-control/DECISION_REGISTER.md` (DEC-M11 price = cents/100, MOCK/FREE only, audit = ADMIN only, offline = PROVISIONAL, keep IndexedDB keys).

## 2. Quality bar (a page is not done until all are true)
- Uses ONLY `src/components/ui/*`, tokens from `src/index.css`, and the shells. No hand-made one-off buttons/inputs/colors/shadows; no new color values. Icons from `ui/Icon`.
- Real hierarchy: one `h1`, clear primary action, consistent spacing, generous whitespace, event imagery from `bannerUrl` via the existing image component (graceful placeholder when absent — never fake photos).
- Vietnamese copy, natural and concise; no filler, no invented statistics/testimonials/partner logos.
- Every data view has loading (skeleton), empty, error (with retry), permission-denied and, where relevant, offline states. Status is never colour-only (icon + text).
- Server is the source of truth: show server-computed quotes, server statuses, server error `message`/`code`; never treat a redirect as payment success; MOCK/FREE labelled "Thanh toán thử nghiệm".
- Responsive 360 → 1440: no horizontal page scroll, touch targets ≥ 44px on mobile, tables become cards/scroll containers deliberately. Keyboard + visible focus + labelled controls + aria-live for async results. Contrast stays AA (use tokens).
- Remove the old per-page Header/Footer when you move a page to the new shell; move its `<Route>` from `legacyRoutes` to `routes` in YOUR wave file.
- Show only what the user may see (role/ownership). Do not hardcode business data; unsupported things are hidden or shown as "chưa hỗ trợ" with the GAP id — never faked.

## 3. File ownership and rules (violations break other workers)
- Read-only for everyone: `src/components/ui/**`, `src/components/layout/**`, `src/index.css`, `src/routes/AppRoutes.jsx`, `package.json`, `package-lock.json`, other waves' files. Need a change there? Do NOT edit; list it under `SHARED_CHANGE_REQUESTS` in your report (or build a page-local component inside your own folder).
- Routes: edit only your own `src/routes/waves/<wave>.jsx`.
- No new npm dependencies (charts etc.: hand-written accessible SVG inside your folder).
- Do NOT run `npm run build` or `npm ci` (shared `dist/`/`node_modules`). Run `npx eslint <your paths>`, your own unit tests with `node --test <files>`, and Playwright with YOUR OWN config/port/output dir (below).
- Do NOT edit `backend/`, registers, `docs/api`. Backend problems → `BACKEND_FINDINGS` in your report (class + evidence); do not mock them away.
- Never git commit/push/stash/reset. Never print secrets/tokens. Never run Docker mutations. Never send real email.

## 4. Running and looking at your work
- Vite dev server from `frontend/`: `npx vite --port <YOUR_PORT> --strictPort`, proxy to the Dev backend that already runs B09–B11 (`b13u`): see `vite.config.*` (`SCANNER_API_TARGET`); the Dev NGINX is `http://localhost:5173` (`/api/*`). Stop only the process you started.
- Accounts: Dev has seeded accounts. Discover them READ-ONLY (`docker exec postgres psql -U postgres -d identity_service -Atc "select ..."` — look at the `users`/role tables; `admin@ticketing.local` exists) and read passwords at runtime from `D:/Dev/project-secrets/dev-auth3.env` (`SEED_USER_PASSWORD`, `SEED_ORGANIZER_PASSWORD`, `SEED_ADMIN_PASSWORD`) inside your script; never print or write them. If a role has no usable account, report it — do not create/modify Dev users yourself, do not touch Dev data except through normal UI/API calls a user would make (a few test purchases/registrations are acceptable; no destructive actions).
- Playwright: use the repo's `msedge` channel (bundled Chromium mismatches). Your own config `playwright.<wave>.config.mjs`, screenshots to `frontend/test-results/<wave>/`, ports below. **Look at every screenshot** (Read the PNG), critique spacing/alignment/contrast/overflow/hierarchy/empty-states, fix, repeat — at least 3 iterations for each primary screen, desktop 1280 and mobile 360.

| Wave | Port | Playwright dir |
|---|---|---|
| pub | 5181 | test-results/pub |
| auth | 5182 | test-results/auth |
| buy | 5183 | test-results/buy |
| tickets | 5184 | test-results/tickets |
| orgA | 5185 | test-results/orgA |
| orgB | 5186 | test-results/orgB |
| admin | 5187 | test-results/admin |
| checkin | 5188 | test-results/checkin |
| audit | 5189 | test-results/audit |

## 5. Report format (≤ 250 words, no code, no raw logs)
`STATUS` (per screen: DONE / PARTIAL / BLOCKED) · `FILES` (summarized) · `API_USED` (endpoints) · `BACKEND_FINDINGS` · `SHARED_CHANGE_REQUESTS` · `VERIFIED` (lint, unit, Playwright counts, screenshot paths, iterations done) · `NOT_VERIFIED` · `OPEN_QUESTIONS`. Do not claim visual verification you did not do.

## 6. Owner requirements added 2026-12-17 (apply to every wave)
1. **Wire EVERY API.** The Owner wants every backend capability usable from the UI. Your wave must cover every non-N/A endpoint assigned to it in `phase-05/feature-coverage-matrix.md` (request fields, validation, all response states, error `code`/`message`, pagination/sort/filter parameters, Idempotency-Key where the API offers it). In your report list endpoints covered vs not covered and why. A capability that exists in the API but is hidden in the UI counts as a defect.
2. **Charts and analysis where they make data easier to grasp** (overview/report/dashboard screens): use `BarChart/LineChart/Sparkline/DonutRatio` from `ui/extra` (hand-written accessible SVG; each chart has a text summary + data-table fallback; no chart libraries). Prefer a small number of meaningful charts over decoration; always label units; never chart simulated numbers as real (DEC-C02: real vs simulated revenue stay separate).
3. **Propose missing APIs.** If the UI needs data/operations the backend lacks (aggregations, filters, lists, bulk actions, search), do not fake or over-fetch: write them under `PROPOSED_API` in your report (method, path, params, response shape, role, why, which screen). MASTER approves additive/backward-compatible ones and a backend worker implements them; until then show an honest "chưa hỗ trợ" state.
4. **Audit Center = flagship (wave `audit`, owns `src/pages/AdminAudit/**`, `src/services/auditService.js`, `src/routes/waves/audit.jsx`).** Must be very beautiful, instantly understandable and easy to operate for a non-engineer admin: (a) overview first — volume over time, outcomes/failure rate, top actions, top actors, ingestion/reconciliation health at a glance; (b) human-readable event names ("Vé bị quét trùng" with the raw code `checkin.scan.duplicate` shown secondarily), humanised actor/target, relative+absolute time; (c) fast filtering: quick chips (Hôm nay, 24h, 7 ngày, Lỗi, Từ chối, Cần xem xét), saved/shareable filters in the URL, combobox for actor/action/event, date range; (d) result list with severity/outcome markers (icon+text), column chooser or density toggle, sticky header, keyboard navigation (j/k, Enter to open); (e) right-hand detail sheet: summary sentence, key facts, related items, redacted-payload JSON viewer with copy, and a **trace/timeline** view following correlation/trace ids across services; (f) clear read-only guarantees and PII handling as the API returns it; (g) export and replay flows with explicit confirmation dialogs showing what will happen, progress, and result; (h) reconciliation and ingestion-failure/review pages with status chips, counts, and guided actions. Admin-only (DEC-C03). Use real audit-service endpoints (see matrix: 13 endpoints) — study their DTOs in `backend/audit-service` before designing screens.
5. Wave `admin` therefore EXCLUDES audit endpoints (users, devices, payments & financial cases, offline authority lifecycle, admin events, notification admin if any, system overview with charts).

## 7. Route map and ownership (DEC-M18) — canonical paths, no deviation
Keep existing paths working and add the new ones; old paths become `<Navigate replace>` aliases that preserve query/hash. Each route is created ONLY by the wave listed.
| Wave | Routes (new = ★) |
|---|---|
| pub | `/` (home), ★`/events` (discovery; alias `/home`→`/events` keeping query), `/events/:eventId` (aliases `/event/:eventId`), ★`/policies/tickets`, `*` not-found |
| auth | `/login`, `/register`, `/forgot-password`, `/reset-password`, `/verify-email`, ★`/me/profile` (alias `/profile`) |
| buy | `/checkout/:id`, `/payment-gateway`, `/payment-result` + `/payment/result` |
| tickets | ★`/me` (overview), ★`/me/tickets` (alias `/my-tickets`), ★`/me/tickets/:ticketId`, ★`/me/waitlist` |
| orgA | `/manage`, ★`/manage/events/new`, `/manage/events/:eventId` (redirect → `overview`), ★`.../settings`, `.../ticket-types`, `.../coupons`, `.../guests`, `.../tickets`, `.../notifications`; owns `src/pages/EventWorkspace/EventWorkspaceLayout.jsx` |
| orgB | ★`/manage/events/:eventId/overview`, `.../devices`, `.../live`, `.../admissions` (existing `/manage/events/:eventId/admissions` keeps working), `.../reports`; they render INSIDE `EventWorkspaceLayout` |
| admin | ★`/admin` (overview with charts), ★`/admin/events`, `/admin/users` + ★`/admin/users/:id`, `/admin/payments` + ★`/admin/payments/:paymentId` (+ financial cases), `/admin/devices`, ★`/admin/offline-authority` |
| audit | ★`/admin/audit` (+ nested `overview`, `events`, `events/:id`, `trace/:correlationId`, `reconciliation`, `ingestion`, `export`) |
| checkin | `/checkin` (alias `/scanner`) — a single route, modes are internal state |

**EventWorkspaceLayout contract** (orgA builds it FIRST; orgB mounts into it): props `{ eventId }` plus `<Outlet/>` for the active tab; fetches the event once (`GET /api/event/{id}` or the manage variant), exposes `useEventWorkspace()` → `{ event, reload, loading, error, can }`; header = banner thumb + name + status chip + primary actions; tab groups by stage — Chuẩn bị (Tổng quan, Cài đặt, Loại vé), Bán hàng (Coupon, Khách mời, Vé đã bán, Thông báo), Ngày diễn ra (Thiết bị, Trực tiếp, Lịch sử vào cổng), Sau sự kiện (Báo cáo); keyboard-accessible tablist that collapses into a select on 360px. orgB develops against a local test wrapper and must not edit orgA's folder.
Navigation items live in `navigation.js` (MASTER-owned); ask for changes in `SHARED_CHANGE_REQUESTS`.
**Dark mobile drawer** for organizer/admin shells: MASTER will add via an additive Overlay prop — do not work around it.
