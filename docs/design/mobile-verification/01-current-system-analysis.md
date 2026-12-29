# 01 — Current System Analysis (QR check-in on a real phone)

Scope: research only. Evidence = current working tree (HEAD `2dcaea9` plus uncommitted B14/B15 work, **not modified**) and the running Dev stack, read on 2026-12-18. Older reports were used only as pointers.

## 1. What already exists (reusable)

| Capability | Where (verified in code) | Notes |
|---|---|---|
| Camera scan | `frontend/src/pages/CheckinPage/CameraScanner.jsx` | `getUserMedia` + `jsQR` on a 200 ms canvas loop; `facingMode: ideal environment`; camera picker, torch, image upload, manual/wedge fallback; maps `NotAllowed/NotFound/NotReadable/Overconstrained`; stops tracks on stop/unmount; `isSecureContext` guard disables the button with a message. |
| Offline engine | `frontend/src/offline/*` (queue, syncCore, trustBundle, authority, clockPolicy, tabGuard, offlineSession) | IndexedDB `gate-keep-offline`; Web Locks single-scanner role with DEGRADED fallback. |
| PWA | `frontend/checkinPwa.js`, `public/checkin.webmanifest` | SW `checkin-sw.js` generated at build; precaches shell + assets; `/checkin` navigation falls back to cache. Registered **only when `import.meta.env.PROD`** (`Checkin.jsx:30`). |
| NGINX + headers | `frontend/nginx.conf`, `security-headers.inc` | `Permissions-Policy: camera=(self)`, CSP `default-src 'self'`, `/internal/` → 404, `/checkin-sw.js` no-cache + `Service-Worker-Allowed: /`. |
| LAN HTTPS demo (B07) | `scripts/scanner-lan-cert.ps1`, `scanner-lan-start.ps1`, `vite.config.js` (`SCANNER_LAN=1`), `docs/design/batch-07/scanner-lan-https-demo-vi.md` | openssl private CA (14 days, SAN = LAN IP), keys outside repo, Vite dev server over HTTPS. |

## 2. What is missing

| ID | Gap | Class | Evidence |
|---|---|---|---|
| G-01 | Default Docker frontend is **HTTP only** on `0.0.0.0:5173`; no TLS anywhere in compose. A phone on `http://<ip>:5173` has `isSecureContext=false` → no camera, no SW. | Dev infra | `docker-compose.yml:437-454`, `nginx.conf` `listen 8080` |
| G-02 | Default image bakes `VITE_*_SERVICE_URL=http://localhost:5173`. On a phone `localhost` is the phone itself and an HTTPS page would hit mixed content. **Confirmed**: the served bundle contains `localhost:5173` ×2. The code falls back to `localhost:8091` when the variable is empty, so the value must be `/` (relative), not empty. | Dev infra / build arg | `Dockerfile:14-17`, `checkinService.js:4`, `offlineApi.js:2`; evidence `poc-route-matrix.txt` |
| G-03 | B07 LAN mode exposes Vite **dev** server: SW is not registered (PROD-only) so **PWA/offline cannot be verified**; and its proxy regex `^/api/checkin(/device/(session|records))?$` omits `/api/checkin/offline/{authority,bundle,lease,sync}`, so **offline preparation/sync fail** in that mode. | Dev infra | `vite.config.js:22-27`, `offlineApi.js:15-18` |
| G-04 | No `visibilitychange`/`pagehide`/Wake Lock handling in the check-in code (grep: none). After background/lock the camera stream is ended by the browser and the scanner shows a running state with a dead video. Unknown on real devices. | Production code (candidate) | grep `visibilitychange|wakeLock` in `frontend/src` → no match in check-in |
| G-05 | No `navigator.storage.persist()` request (grep: none). Queue durability against browser eviction (notably Safari not installed to Home Screen) is unverified. | Production code (candidate) | grep `persist` → no match |
| G-06 | Manifest has a single SVG icon, no PNG 192/512 and no `apple-touch-icon` evidence. Installability / Home Screen icon on Android & iOS unverified. | Production code (candidate) | `checkin.webmanifest` |
| G-07 | Running Dev containers `identity-service`/`ticketing-platform` publish `0.0.0.0:8087/8091` although `docker-compose.yml` defaults to `127.0.0.1`. Reachable by any LAN device. | Dev environment (stale container) | `docker ps` 2026-12-18; compose header comment |
| G-08 | Hardware assertions still open: A7-0090 (real camera), A7-0094 (second physical device on LAN) – `batch-07/26-…` §27; B08 matrix "Android Chrome / iOS Safari / PWA on a phone: NOT_EXECUTED" – `batch-08/40-…`. The dangling `test:hardware:browser` script was already removed. | Evidence | docs cited |

## 3. Limits by origin

* **Browser (unavoidable)**: camera requires a secure context (HTTPS or `localhost`); SW requires the same and a trusted certificate (a click-through certificate error does not give a working SW); iOS needs the CA *and* "full trust"; iOS/Android may stop camera in background; Safari storage eviction rules; torch support varies (`getCapabilities().torch`).
* **Production code**: G-04, G-05, G-06 only – none blocks a first hardware run; all are *hypotheses to confirm* (MV tests 9–10).
* **Development infrastructure only**: G-01, G-02, G-03, G-07.

## 4. Conclusion

No native app is needed. The PWA is sufficient provided the phone loads a **production build over trusted HTTPS with relative API URLs** and a gateway that forwards the 7 check-in routes. This is an infrastructure gap (G-01..G-03), not a business-code gap. Business contracts (provisional vs authoritative admission, idempotency) are untouched.
