# SESSION-MOBILE — close-out and handoff to CLAUDE MASTER / BATCH-15

Date: 2026-12-18 · Branch `feat/batch-14-hardening` · Nothing is committed or pushed; every new file is untracked.
Status word: **`MOBILE_HARDWARE_VERIFICATION_READY`**. `MOBILE_HARDWARE_VERIFIED_PENDING_ACCEPTANCE` is **not** claimed (no platform has MV-00…MV-20 all passed). BATCH-07, BATCH-08 and BATCH-15 acceptance is untouched and not self-approved.

## 1. What was verified on real hardware
Only **iPhone Safari 26.6.1, tab (E1)**, event `MV-2026-12-18c Mobile check-in`, address `https://192.168.0.105:8443` (old topology). Full table: `evidence/results-iphone-safari-tab-2026-12-18.md`.

| Result | Tests |
|---|---|
| PASS | MV-00 pre-flight, MV-05 offline prepare, MV-08 persistent queue (5 queued → 5 in one sync batch) |
| PARTIAL | MV-01 camera, MV-02 QR validity, MV-03 online scan (1 of 3), MV-06 connectivity loss (mobile data not proven off), MV-07 provisional admission, MV-12 recovery (server side only), MV-20 CA (install only) |
| NOT_EXECUTED | MV-04, MV-09, MV-10, MV-11, MV-13…MV-19 |

Also measured (probe `/mv-probe/`, real devices): Safari tab PASS, Chrome iOS (CriOS 159) PASS after enabling the Chrome camera permission, Zalo in-app browser has camera but **no Service Worker** (unsupported). Desktop Chromium/Firefox/WebKit-for-Windows are automated probe-level only and never fill a phone row.
Not run: E2 (Home Screen app), E3 app-level scans, real desktop browsers E6/E7, **Android E4/E5 = `DEFERRED_HARDWARE`** (never PASS without a device).
The Owner said "tôi đã test ok rồi" after group 2; recorded as an Owner report, **no per-case evidence, not counted as PASS**. The scans were **not repeated** after the topology change below.

One real defect found by hardware and fixed: **F-01** — browsers send `Origin` on POST and the backend CORS list rejected it (403); fixed by stripping `Origin` on the check-in routes in the phone listener. No backend/CORS change. Other findings F-02…F-09 and candidate gaps G-04…G-06/R-01: `evidence/findings-log.md`.

## 2. As-built topology (changed at the Owner's request during the session)
```
PC     ── http://localhost:5173 ─────────────┐ (unchanged)
Phone  ── https://<LAN-IP>/checkin (443) ────┴─► Dev `frontend` container  (one container, one NGINX, one build)
             └ host 443 → container 8443: TLS + exact-path allow-list + Origin stripped on check-in routes
                 └ proxies to the frontend's own 127.0.0.1:8080 → existing /api proxies → ticketing-platform
```
No separate gateway/frontend containers exist any more. The HTTPS listener is **optional**: `frontend/nginx.conf` ends with `include /etc/nginx/mobile.d/*.conf;` which matches nothing unless `mobile-up.ps1` mounted the folder (verified: `nginx -t` OK both ways, so plain `docker compose up` is unaffected).
Allow-listed on the phone port: `/api/checkin`, `/device/session|records`, `/offline/authority|bundle|lease|sync`, JWKS, static files, `/mv-probe/`. Everything else under `/api/`, `/internal/`, `/actuator/` → 404 there (26/26 checks on `https://192.168.0.105`, 2026-12-18).

## 3. Everything this session added or changed
**New (untracked):** `docker/mobile/{mobile-https.conf, compose.mobile.override.yml, probe/{index.html,probe.js,sw.js}}` · `scripts/mobile/{mobile-cert.ps1, mobile-up.ps1, mobile-down.ps1, mobile-verify.mjs, mobile-prepare.mjs, mobile-prepare.ps1, mobile-start.mjs}` · `docs/design/mobile-verification/01…09, poc/` · `docs/qa/mobile-verification/**` (this folder).
**Edited in shared / B15-owned files (additive, uncommitted, B15 has uncommitted edits in the same files — please review the diff):**
* `docker-compose.yml` — frontend build-arg defaults `VITE_*_SERVICE_URL` `http://localhost:5173` → `/` (+ comment). A `mobile-gateway` service was added and later removed again; net change is only these defaults.
* `.env.example` — `VITE_*` default `/` with an explanatory comment.
* `frontend/nginx.conf` — one `include` line + comment at the end.
* **The Owner's own `.env`** — lines `VITE_USER_SERVICE_URL`/`VITE_TICKETING_SERVICE_URL` set to `/` (otherwise they override the compose default). Done with the Owner's approval. The temporary backup copy of `.env` was deleted at close.
No change to API routes, DTOs, DB schema, migrations, auth, event names or backend CORS. No production source code was changed.
**Dev actions performed with the Owner's approval:** recreated the `frontend` container (new image, tag `:local`, bundle with relative URLs) — twice; removed the session's own test containers/image. Backend, Postgres and volumes were not touched. `docker compose up --no-deps frontend` also created an empty volume `reliable-event-ticketing_kafka-data` (see limitations).

## 4. Operational runbook (now BATCH-15's)
| Action | Command |
|---|---|
| Open phones (LAN) | `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-up.ps1 -Lan [-AcknowledgeExposedBackend]` — reuses the CA/server cert while valid, checks health, `.env` VITE values, Private network profile and a free port, recreates `frontend` with the HTTPS port, runs 26 checks |
| Close phones | `scripts\mobile\mobile-down.ps1 [-RemoveCertificates]` — recreates `frontend` without the port (a plain `docker compose up -d` also drops it) |
| Test data (additive, API only) | `mobile-prepare.ps1` (dry-run) → `apply --owner-authorized`; `validate`, `status`, `sheet`, `admin <action> <device>`, `cleanup --owner-authorized` (revoke + close, deletes nothing). Needs ADMIN credentials entered in the hidden prompt, never in chat/evidence |
| Phone guides | `docs/design/mobile-verification/05-mobile-setup-guide-vi.md` (full), `07-iphone-quick-steps-vi.md`, `08-android-quick-steps-vi.md`, `09-certificate-and-cleanup-vi.md`, `06-browser-compatibility.md` |
Guide rules that are now standard: CA is installed **from Safari** (Chrome iOS cannot install profiles) and must be fully trusted under Settings → General → About → Certificate Trust Settings; Chrome iOS also needs Settings → Chrome → Camera; Android installs the CA as a user CA (not hardware-verified); `adb reverse` + `http://localhost:<port>` is the Android fallback; in-app browsers (Zalo) are unsupported.

## 5. Open obligations moved to BATCH-15 / CLAUDE MASTER
1. **Backend ports on the LAN (F-06, S-03):** recreate `identity-service` and `ticketing-platform` from the current compose (`API_BIND_ADDRESS` loopback). Until then `mobile-up.ps1 -Lan` needs `-AcknowledgeExposedBackend` (used once, Owner on a Private Wi-Fi). See `handoff-backend-ports.md`.
2. **Review the shared-file diff** in §3 and decide whether the `VITE=/` default, the `include` line and `docker/mobile/**` + `scripts/mobile/**` ownership belong to B15; commit or discard. Nothing was committed by this session.
3. **Pending Owner decision — test-data deletion (NOT executed):** the Owner chose a hard SQL delete of 10 events (`MV-2026-12-18c Mobile check-in`/`Other event`, `Dataset v5.0 - ticket lifecycle A/B (cancelled)`, `dbg`, the five "Cổng A–E" events). A transaction dry-run (rolled back) showed: 10 events, 163 tickets, 10 ticket types, 16 check-in records, 11 devices, 5 designations/snapshots, 15 observations, 132 notification deliveries, 2 view rows; 60 events would remain; all FKs satisfied. A `pg_dump` backup (1.4 MB, 301 TOC entries) and the SQL are in `.local/runtime/backup/` (git-ignored). The Owner had **not** given the final confirmation. The "Cổng A–E" events may be B08/B15 demo data — confirm before deleting; the immutable audit service DB keeps its own rows.
4. **Test devices and offline authority for `MV-2026-12-18c` are still ACTIVE** with live keys (kept in `.local/runtime/mobile/mobile-test-data.private.json`, git-ignored). End of use: `mobile-prepare.ps1 cleanup --owner-authorized` (or the deletion in item 3), then remove the CA profile from the phones.
5. **Certificate:** CA and server cert expire **2026-12-27** and are tied to IP `192.168.0.105` (renewal procedure in `09-…`; DHCP reservation recommended).
6. **Empty `kafka-data` volume (F-07):** confirm it is intended; the running broker uses a different volume.
7. **Hardware tests still to run** (everything NOT_EXECUTED/PARTIAL in §1, plus E2, E3, E6/E7, Android) and a re-run of the offline/sync cases on `https://<IP>` (443).
8. Candidate hardening for B15's scope, none confirmed: F-04 (show "server unreachable" instead of "online" on cellular without LAN access), G-04/G-05/G-06/R-01.

## 6. Known limitations (accepted for the Dev demo)
* Offline results are **provisional** until the device syncs; there is **no global duplicate prevention while devices are fully offline** — two offline phones can both admit one ticket; the conflict appears only at sync (MV-14 not executed).
* HTTPS needs a private CA installed on every phone; certificate is IP-bound and short-lived (14 days).
* All phones share one rate-limit bucket on the frontend's 8080 listener (10 req/s, burst 30) (F-08).
* The device key is held in memory only: reloading the scanner page requires pasting it again.
* iOS never granted `storage.persist()`; IndexedDB survived a 188 s close/reopen at probe level, long-term eviction is unmeasured (24 h / 7 days).
* A `docker compose up -d` after `mobile-up.ps1` recreates `frontend` without the phone port.
* Docker Desktop hides real client IPs (all LAN clients appear as `172.20.0.1`); devices were identified by User-Agent.

## 7. Proposed register updates for BATCH-07 / BATCH-08 (NOT applied — acceptance registers are the TL's)
No BATCH-07/08 CSV/JSON file was edited, to avoid self-approval. Proposed wording for CLAUDE MASTER:
| Register row | Proposed update |
|---|---|
| B08 `F8-10`, `OI-B08-06`, `XB-B08-14` (HTTPS for phones; `D-B08-11`) | Delivered as an optional HTTPS listener in the Dev `frontend` container (this document, §2). Verified: 26/26 checks; iPhone Safari online + offline prepare + 5-item offline sync end to end (E1, partial). **Not** a production TLS decision — D-B08-11 for non-Dev environments stays open. Suggest `DELIVERED_DEV_PARTIAL_EVIDENCE` pending TL |
| B08 `OI-B08-10` (iOS storage eviction/persist, Web Locks "assumptions, not measured") | Measured on iOS 26.6.1 Safari and CriOS 159: Web Locks present; `storage.persist()` not granted; IndexedDB marker survived close/reopen (188 s). Long-term eviction still unmeasured → `PARTIALLY_MEASURED` |
| B08 `XB-B08-12` (mobile reuse of the certificate/sync contract) | Confirmed by the E1 run: pinned-key prepare, lease, bundle and sync worked unchanged against the frozen contract; no contract change required |
| B07 (online scanner on a real phone) | MV-03 PARTIAL on E1 (1 of 3 online scans; server record `ACCEPTED`, entry 1); MV-04 duplicate and MV-13 idempotency still to run |
| Cross-batch (new) | F-01 (browser `Origin` vs backend CORS) — any future HTTPS/hostname front door must strip or allow the origin for the check-in routes |
Evidence for these rows: `evidence/results-iphone-safari-tab-2026-12-18.md`, `evidence/findings-log.md`, `evidence/probe-iphone-*.md`, `evidence/mobile-verify-lan-result.json` (26/26, old address), `platform-test-matrix.md`.

## 8. Cleanup done at close
Deleted this session's transient private images (`key-iphone-safari.png`, `ticket-valid-01.png`) and the temporary `.env` copy. Kept in git-ignored `.local/runtime/` (contain device keys/QRs; B15 decides when to delete): `mobile/mobile-test-data.private.json`, `mobile/mobile-sheet.private.html`, `mobile/offline-kit.html`, `mobile/archive-existing-event/`, `backup/`.
The earlier CA-download helper (`mobile-start.mjs`) was stopped (not running). No tunnel was ever opened; no full regression was run.
