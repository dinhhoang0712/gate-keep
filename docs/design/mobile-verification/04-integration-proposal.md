# 04 — Integration Proposal

> **SUPERSEDED BY AS-BUILT (2026-12-18, session close):** the separate `mobile-gateway` + `mobile-frontend` containers and `compose.mobile.yml` described below were replaced at the Owner's request by **one `frontend` container**: `frontend/nginx.conf` gets one optional `include /etc/nginx/mobile.d/*.conf;`; `docker/mobile/mobile-https.conf` (TLS listener 8443 + exact-path allow-list, `Origin` stripped on the check-in routes) and `docker/mobile/compose.mobile.override.yml` (host `443`→`8443` + two read-only mounts) are applied only by `scripts/mobile/mobile-up.ps1`. `docker-compose.yml` default `VITE_*_SERVICE_URL` is `/` (same-origin), `.env.example` updated. See `docs/qa/mobile-verification/handoff-session-mobile.md`. The text below is the original proposal, kept for history.

> **Status 2026-12-18 (after advisor approval):** items 1, 2, 4 are implemented as **new files only** — `docker/mobile/compose.mobile.yml`, `docker/mobile/gateway.conf`, `docker/mobile/probe/*`, `scripts/mobile/{mobile-cert,mobile-up,mobile-down}.ps1`, `mobile-verify.mjs`, `mobile-prepare.mjs`. Item 3 (`.env.example`) is **not** applied (the override uses `${VAR:-default}`; needs B15 ownership). Items 5–7 not applied. No existing tracked file was modified. File ownership of `docker/mobile/` and `scripts/mobile/` is assumed by being new paths; CLAUDE MASTER to confirm.

## Architecture

```
Phone (Wi-Fi/hotspot) ──HTTPS 8443──► mobile-gateway (NGINX, TLS, allow-list)
                                         └─► frontend image built with VITE_*_SERVICE_URL=/  (same-origin)
                                                └─► existing frontend nginx → ticketing-platform (/api/checkin*, JWKS)
```
Only the gateway publishes a host port (LAN IP:8443). Backend, DB, Kafka, audit stay as they are. Identical to the validated PoC (`docs/design/mobile-verification/poc/tls-gateway.conf`).

## Proposed changes (all need file ownership from CLAUDE MASTER; coordinate with SESSION-B15 because 1–3 touch Docker/NGINX/env)

| # | File | Change |
|---|---|---|
| 1 | `docker/mobile/compose.mobile.yml` (new override, profile-free: only used with `-f`) | `mobile-frontend` (build `./frontend`, args `VITE_USER_SERVICE_URL=/`, `VITE_TICKETING_SERVICE_URL=/`, no host port) + `mobile-gateway` (nginx-unprivileged, `${MOBILE_BIND_ADDRESS}:${MOBILE_HTTPS_PORT:-8443}:8443`, read-only mounts of the 2 cert files + conf). Main `docker-compose.yml` untouched. |
| 2 | `docker/mobile/gateway.conf` | Promote PoC conf (add `/healthz`). |
| 3 | `.env.example` | `MOBILE_BIND_ADDRESS=127.0.0.1` (placeholder; set LAN IP to open), `MOBILE_HTTPS_PORT=8443`, `MOBILE_TLS_DIR=` (outside repo). No secrets. |
| 4 | `scripts/mobile/` (`mobile-cert.ps1`, `mobile-up.ps1`, `mobile-down.ps1`) | Wrap/extend `scanner-lan-cert.ps1`: detect LAN IP, add Name Constraints, print QR/URL, check Windows profile is Private, optional firewall rule scoped to Private+LAN subnet and removed by `mobile-down`. Cleanup: stop containers, remove image, optionally delete cert dir. |
| 5 | `docs/design/batch-07/scanner-lan-https-demo-vi.md` | Mark Vite-LAN mode as "online-only, no PWA" (G-03) and point to the new guide. |
| 6 | `frontend` (**only if hardware tests confirm**) | G-04 visibility/pagehide camera restart; G-05 `navigator.storage.persist()`; G-06 PNG icons + `apple-touch-icon`. Each a separate small WP, decided after MV tests 9–10. |
| 7 | Running Dev containers | Recreate with loopback API bind (S-03) — Owner/B15. |

No API route, DTO, migration or event name changes. Backend gap: **none found**.

## Windows setup (what the Owner installs)
Nothing new: Docker Desktop (present), Git for Windows' openssl (present). Android debugging fallback: Android platform-tools (`adb`) — optional, not installed.

## Phone guidance
See `05-mobile-setup-guide.md` (Android, iOS, multi-device demo, cleanup).

## Acceptance criteria (INT-AC)
1. `docker compose -f docker-compose.yml -f docker/mobile/compose.mobile.yml config --quiet` OK; `docker compose --env-file .env.example config --quiet` unchanged.
2. From a phone: padlock, no warning; `isSecureContext=true`; camera (rear) opens; SW `activated` and controlling; IndexedDB writes; no request to `localhost`/`http:`.
3. Non-check-in routes return 404 at the gateway (route matrix reproduced).
4. Fresh clone: cert script + `mobile-up` work without editing code; `mobile-down` leaves no container/port/firewall rule.
5. Hardware plan (qa/mobile-verification) executed with evidence → status MOBILE_HARDWARE_VERIFIED_PENDING_ACCEPTANCE.

## Rollback / cleanup
`mobile-down` (containers, image, firewall rule), delete `%USERPROFILE%\.gate-keep-dev-tls`, remove CA profile from phones. Nothing persists in the main stack.

## Decisions requested
D-M1 approve ownership of items 1–5; D-M2 who recreates Dev containers (S-03); D-M3 is a public tunnel ever acceptable for the lecturer demo (default: no); D-M4 phone models/OS available (drives iOS vs Android scope).
