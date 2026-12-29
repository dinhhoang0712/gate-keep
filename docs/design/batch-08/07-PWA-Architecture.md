# 07 - Web-first Offline Scanner (PWA) Architecture (PROPOSAL; no dependency added)

Existing assets (SOURCE): React 19 + Vite 8 SPA (`frontend/package.json`), jsQR, custom Vite plugin `checkinPwa.js` (emits `/checkin-sw.js`), `public/checkin.webmanifest` (`scope: /checkin`). No Workbox, no `idb`. **Design uses only platform APIs** (Service Worker, Cache Storage, IndexedDB, Web Locks, WebCrypto, StorageManager) - no new dependency.

## Scanner-specific scope
- Keep route `/checkin` (route contract); register the Service Worker with an explicit `{ scope: '/checkin' }` so the SW never controls buyer/admin routes (today the registration passes no scope, so the SW scope is `/`; its fetch handler is narrow but it still sits in front of the whole origin - F8-09). Scope `/checkin` is a string prefix: it also matches `/checkin-sw.js`, `/checkin-icon.svg`, `/checkin.webmanifest`, which is what is wanted.
- Only requests the SW *needs* are handled; anything else falls through to the network untouched.

## Caching rules
| Request | Strategy |
|---|---|
| Navigation `/checkin` | network-first with **3 s timeout** then cached shell (today: no timeout, so a captive/slow network blocks cold start) |
| Hashed build assets (js/css/fonts) needed by the scanner route | cache-first from a versioned cache `gate-keep-gate-<buildhash>` |
| `/checkin-icon.svg`, `/checkin.webmanifest` | cache-first |
| **Any `/api/*`, JWKS, other-origin, non-GET** | **never cached by the SW** (no private API response caching). JWKS/certificate/snapshot are fetched by application code and stored in IndexedDB under explicit rules (doc 08) |
Precache scope: today the plugin precaches *every* js/css in the bundle (the whole SPA). Proposal: precache the entry + chunks reachable from the `/checkin` route only (needs a Rollup manifest filter in the plugin; if not feasible, keep full precache and state the size). Decision D-B08-10.

## Versioning and update behaviour
- Cache name = hash of the precache list (existing approach, keep). Old `gate-keep-gate-*` caches are deleted on `activate` (existing).
- **No automatic `skipWaiting`/reload**: a gate tablet keeps one tab open for hours; an update must never replace code under a live queue. New SW waits; the page shows "Có bản cập nhật" and applies it only when (a) no scan is in progress and (b) the queue is persisted (updating never touches IndexedDB). Applying = message `SKIP_WAITING` then reload.
- IndexedDB schema upgrades run in `onupgradeneeded`, additive/idempotent; a newer schema opened by an older tab is blocked (`onversionchange` closes the connection and asks the tab to reload).
- Manifest `start_url` `/checkin` stays; icon is SVG only (`purpose any`); installable PNG icons for Android/iOS are a P3 polish item.

## Secure-context requirements (F8-10)
Service workers, `crypto.subtle`, camera and `navigator.storage.persist()` require HTTPS (or `localhost`). The compose stack serves HTTP :8080. A phone on `http://<LAN-IP>` cannot run the offline scanner at all. BATCH-07 WIP (untracked, not accepted) adds opt-in dev-only scripts `scripts/scanner-lan-cert.ps1` / `scanner-lan-start.ps1` (local CA outside the repo, Vite **dev** server over TLS, proxy limited to `POST /api/checkin`, `GET /api/checkin/device/session|records`). That helps B07 phone demos but is not sufficient for B08: the service worker is registered only in production builds, and `/batch`, provisioning and sync are not proxied (DEP-21). Required for the physical-phone plan: TLS termination for the frontend (decision D-B08-11; not a code change inside this batch's scope without approval - touches Docker/nginx contract).

## Offline availability
- App shell + scanner code offline via SW cache after **one** online visit to `/checkin`.
- Provisioning (certificate + snapshot) must happen online *before* connectivity loss; the UI shows readiness ("Sẵn sàng offline" / "Chưa chuẩn bị") and never starts in an unprovisioned offline state.

## Device session handling
- The device API key stays **memory-only** (BATCH-07 decision, `Checkin.jsx` `keyRef`, `purgeLegacyStoredKey`). It is *not* persisted by this design. Consequences: after a browser restart the operator must re-enter the key to upload (the queue and the certificate are persisted and offline scanning can continue without the key; syncing cannot).
- Any option that persists a credential (encrypted API key, session token, device-bound key pair) needs Technical Lead approval: D-B08-05 / D-B08-07. Not implemented, not assumed.

## Recovery after browser restart
On start: open IndexedDB -> read `meta` -> verify certificate -> rebuild in-memory counters from `scans` -> show queue size and last sync. No record is dropped when the certificate is unreadable; the app enters "chỉ đồng bộ" mode (no new provisional scans) and keeps the queue.

## Browser storage limits
- `navigator.storage.persist()` requested after provisioning; `estimate()` shown in the status panel; refuse new provisional scans when free quota < configurable floor (default 5 MB) - QuotaExceeded is a hard stop, never a silent skip (TC-B08-S24).
- Safari/WebKit may evict script-written storage for sites not used for ~7 days unless installed to the Home Screen; therefore the UX forbids carrying an unsynchronised queue for days and the physical-phone plan verifies behaviour per browser (not asserted here as measured).
- Private browsing: IndexedDB may be unavailable or ephemeral => provisioning refused (`STORAGE_UNAVAILABLE`).

## Test/dev implications
`checkinPwa` runs only on `vite build`; Playwright offline tests must use `vite preview` (build output) not `vite dev` (SW not registered in dev: `Checkin.jsx` registers only when `import.meta.env.PROD`).
