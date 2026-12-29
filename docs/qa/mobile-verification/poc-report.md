# PoC Report — Local HTTPS gateway (run 2026-12-18)

Setup: production frontend image built from the current working tree (HEAD `2dcaea9` + uncommitted B14/B15 files, unmodified) with `VITE_USER_SERVICE_URL=/` and `VITE_TICKETING_SERVICE_URL=/`; `mvp-poc-frontend` + `mvp-poc-tls` (NGINX TLS, `docs/design/mobile-verification/poc/tls-gateway.conf`) attached to the existing compose network; the TLS port bound to `127.0.0.1:8443` only; existing B07 certificate (SAN `192.168.0.105`, valid to 2026-12-27) mounted read-only. No Dev data written (only `GET session` with an invalid key). B15's `b15-*` stack and the main compose were not touched. All PoC containers/image removed afterwards.

**Classification: DESKTOP_PROXY evidence. It validates configuration, not phones.** Every phone-specific claim below remains NOT_EXECUTED.

| Check | Result | Evidence | Valid for phone? |
|---|---|---|---|
| TLS chain trusted via SAN IP | PASS (`curl --cacert`) | `poc-route-matrix.txt` | config only |
| Untrusted without CA (negative control) | PASS (`SEC_E_UNTRUSTED_ROOT`) | same | config only |
| `isSecureContext` on `https://192.168.0.105:8443` | true | `poc-browser-result.json` | NO (headless Chromium, SPKI-pinned exception) |
| Rear-camera request | `getUserMedia` OK on **fake** device | same | NO |
| Service Worker | `activated`, scope `/`, controlling page | same | NO |
| Offline reload of `/checkin` | shell served from cache | same | NO |
| IndexedDB | open/delete OK | same | NO |
| API reaches backend | `/api/checkin/device/session` invalid key → 401 | route matrix | yes (gateway) |
| Allow-list | `/api/user`, `/api/admin/audit/x`, `/api/payment/requests`, `/api/events`, `/api/checkin/devices`, `/actuator/health`, `/internal/x` → 404; `/api/checkin/offline/sync` GET → 405 (reaches backend); JWKS 200 | route matrix | yes |
| Mixed content / localhost | 0 requests to `localhost`/`http:`/off-origin of 11 | result json | yes (same build) |
| Default image (control) | bundle contains `localhost:5173` ×2 → unusable from a phone | route matrix | confirms G-02 |

Not covered / limits: real certificate trust on Android/iOS, real camera and QR decode, SW on a phone, LAN reachability from another device and the Windows Firewall inbound path (port bound to loopback), hotspot/AP isolation, real QR decoding of a signed ticket, any write path (online/offline admission). Fallback PoC D (`adb reverse`): **BLOCKED_HARDWARE** (no `adb`, no device). Console errors in the JSON are the two deliberate probes (401, 404).

Reproduce: `docs/design/mobile-verification/05-mobile-setup-guide-vi.md` §A, then `node evidence/poc-browser.mjs <spki-base64>` (script needs Playwright from `frontend/node_modules` and a local Chromium).
