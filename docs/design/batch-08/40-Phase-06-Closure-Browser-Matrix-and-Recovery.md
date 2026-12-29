# BATCH-08 Phase 06 — closure: supported-browser matrix, limitations, operational recovery

## 1. Browser matrix (desktop automation only; NOT device evidence)
| Engine (Playwright 1.64.1) | Live E2E LIVE-1..4 (real stack) | Mock-route scanner spec | PoC (IndexedDB, locks, clock, SW G-0..G-6) | Verdict |
|---|---|---|---|---|
| Chromium / Edge | 4/4 | 5/5 | pass (incl. CDP quota B-10) | VERIFIED (desktop) |
| Firefox | 4/4 | 5/5 | pass (B-10 CDP skipped; portable B-10b pass) | VERIFIED (desktop) |
| WebKit (desktop engine) | 4/4 after F8-24 fix | 5/5 | pass (G-1..G-6 pass; B-10 skipped, B-10b pass) | VERIFIED (desktop engine only) |
| Android Chrome / iOS Safari / PWA on a phone | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | HARDWARE-DEPENDENT, unverified |

Offline admission is enabled only when the page passes the device preflight (IndexedDB, Web Crypto, clock calibration, Web Locks or the explicit DEGRADED mode). Elsewhere the scanner stays online-only. No physical iOS/Android support is claimed.
Hardware-dependent and still open: camera decoding, background/foreground suspension of a PWA, storage eviction under real device pressure, iOS service-worker update timing, wall-clock changes on a phone, HTTPS provisioning (D-B08-11).

## 2. F8-24 root cause (WebKit)
Product defect (fixed): the offline scan branch of `Checkin.jsx` awaited the IndexedDB write without the `processing`/`busy` guard, so a second scan could start while the first was persisting and the first completion erased the second payload from the input. The queue itself was already transactional (no duplicate seq, no double local entry). WebKit's slower IndexedDB exposed it; the harness' stale `data-outcome` assertion widened the window. Fix: the offline branch holds the same guard as an online scan.

## 3. F8-25 (Docker build) — evidence
`npm ci` inside `docker run` (13 s) and a minimal Dockerfile (21-24 s) succeed; registry reachable from a container (HTTP 200). The unmodified `frontend/Dockerfile` stalled at `npm ci` in four earlier attempts (two while other builds ran, two on a quiet host) and then built in 15 s from a clean cache. Classification: intermittent builder stall, NOT a registry or Dockerfile defect, root cause NOT established. The final E2E artifact is the image built by the unmodified Dockerfile (provenance: `docker build` of frontend/Dockerfile, ARGs pointing at the isolated NGINX origin). The earlier Phase 05 run used a host-built bundle and is not reproducible-build evidence.

## 4. Operational recovery procedures
- **Scanner lost its page/browser**: the queue is in IndexedDB; reopen the scanner page, reconnect the device key, prepare offline (online) and the queue syncs. Nothing is sent automatically while offline.
- **Device lost/stolen before sync**: revoke the device (`PATCH /api/checkin/devices/{id}/revoke`), revoke the authority, export the queue from the device if recoverable and import it with `recovery-import` (administrator); items are stored RECOVERED_FOR_REVIEW and are never admissions. Close with E2 (cessation). An AE-OFF-012 event is recorded once per distinct import.
- **Authority expired/ended while offline**: late delivery up to the boundary is re-decided by the engine; later claims are NOT_AUTHORIZED / AFTER_AUTHORITY. A sync never revives an authority; designate a new one.
- **Kafka or Audit Service outage**: synchronisation and admissions continue; audit facts wait in the Ticketing source ledger (or the topic) and are delivered after recovery exactly once (live OUT-1/OUT-2). If the ledger itself cannot be written the offline call fails and the device retries the same batch (OUT-3a/3b).
- **Bundle key rotation**: see doc 39 section 2.

## 5. Deployment profile
`ticketing.checkin.offline.audit-enabled` defaults to true (mandatory AE-OFF audit). A deployment profile must provide: the external bundle signing key (path + kid), retiring public keys during rotation, and the shared audit-contract build that carries the AE-OFF delta. V24..V26 are NOT applied to shared Development by this work.

## 6. Stale script correction (TL final ruling §2)
`npm run test:hardware:browser` pointed at `tests/hardware-checkin.spec.mjs`, which no longer exists in the repository (the 2026-11-06 QA report cites it as 6/6, but that file is not present and was not re-run). The dangling script entry was removed from `frontend/package.json`; no hardware result was created or restated. Physical scanner, camera and Android/iOS verification stay a **deferred hardware obligation**.
