# Final Research Report — Mobile hardware verification

**Status at session close: `MOBILE_HARDWARE_VERIFICATION_READY`** — tooling, documentation and a first real-device run (iPhone Safari tab, partial) exist; **`MOBILE_HARDWARE_VERIFIED_PENDING_ACCEPTANCE` is NOT claimed** because no platform has MV-00…MV-20 all passed with evidence (see `platform-test-matrix.md`). BATCH-07/08/15 acceptance is not touched.

## Answer
No native app needed. Use the existing PWA served as a **production build with relative API URLs behind a TLS gateway** (private CA, SAN = LAN IP, exact-path allow-list). Works offline-LAN/hotspot. Fallbacks: `adb reverse` (Android, solo), Tailscale Serve (remote/Internet participants). Public tunnel/cloud: not default, needs Owner approval.

## Key findings
1. **G-02 (confirmed)**: default Docker frontend embeds `localhost:5173`; unusable from a phone. Fix is a build arg `/` — no code change.
2. **G-03**: B07 Vite-LAN mode cannot verify PWA/offline (SW is PROD-only; offline routes not proxied).
3. **G-07**: running Dev API containers listen on `0.0.0.0:8087/8091` (compose default is loopback) — LAN-exposed.
4. Candidate production gaps to confirm on hardware, not assumed: background/lock camera restart (G-04), `storage.persist()` (G-05), PNG/Apple icons (G-06).
5. Backend/API/migration gap: none.

## Deliverables
`docs/design/mobile-verification/`: 01 analysis, 02 decision matrix, 03 security review, 04 integration proposal, 05 setup guide (vi), `poc/tls-gateway.conf`. `docs/qa/mobile-verification/`: `hardware-acceptance-plan.md` (MV-00..20, all NOT_EXECUTED), `poc-report.md`, `evidence/`.

## Side effects / state
**Superseded by `handoff-session-mobile.md`** — the research phase changed nothing; the implementation/hardware phases later changed shared files (`docker-compose.yml`, `.env.example`, `frontend/nginx.conf`, the Owner's `.env`) and recreated the Dev `frontend` container; all are listed there. No commit/push. No tunnel opened.

## Needs from Owner / CLAUDE MASTER
* Phones: which Android and iOS models/OS versions, and a time slot (blocks MV-00..20).
* D-M1..D-M4 in `04-integration-proposal.md` (file ownership; recreate Dev containers with loopback binds — S-03; tunnel policy; devices).
* Coordination with SESSION-B15 (Docker/NGINX/env) before any of items 1–4 of the proposal; not yet contacted — no direct channel from this session.
* Certificate expires 2026-12-27 and is tied to IP `192.168.0.105`.

## Execution status — 2026-12-18 (hardware acceptance phase; HISTORICAL snapshot, superseded by "Session close" below)
* Ready: gateway (24/24), probe, per-environment QR sheet generator, `validate`/`cleanup` (non-destructive), hidden-prompt credential wrapper, LAN gate on exposed backend ports, certificate/cleanup procedure (`09-…`), results template.
* **Not yet executed (waiting on Owner):** (1) ADMIN credential entry via `mobile-prepare.ps1` → no MV data exists yet on Dev (an earlier attempt with the `.env` seed password returned 401 before any write); (2) backend ports 8087/8091 still on `0.0.0.0` → `-Lan` refuses; handoff in `handoff-backend-ports.md`; (3) all iPhone tests (E1–E3), desktop real-browser runs (E6/E7): `NOT_EXECUTED`; Android E4/E5: `DEFERRED_HARDWARE`.
* Idempotence: verified locally — second `apply` stops on the private data file, missing `--owner-authorized` and missing credentials stop before any request. The server-side duplicate guard (existing `MV-<date>` events) and `validate` are implemented but **untested until the first authenticated run**.
* Status stays `MOBILE_HARDWARE_VERIFICATION_READY`; `MOBILE_HARDWARE_VERIFIED_PENDING_ACCEPTANCE` requires recorded phone evidence.

## Session close — 2026-12-18
Real-device evidence exists for iPhone Safari (tab) only: MV-00, MV-05, MV-08 PASS; MV-01/02/03/06/07/12/20 PARTIAL; the rest NOT_EXECUTED (`evidence/results-iphone-safari-tab-2026-12-18.md`). One real defect found and fixed by the real device (F-01, CORS `Origin` 403). Android, E2, E3 app-level and desktop real browsers were not run. Delivered topology: **one `frontend` container** (HTTP 5173 for the PC, HTTPS 443 for phones). All operational follow-ups, shared-file changes, limitations and open decisions are in `handoff-session-mobile.md` (owner: BATCH-15 via CLAUDE MASTER).
