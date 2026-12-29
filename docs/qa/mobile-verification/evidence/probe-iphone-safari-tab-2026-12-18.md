# Probe result — iPhone, Safari 26.6.1 (tab) — 2026-12-18 16:20–16:23 (UTC+7)  [HW: physical device, Owner-operated]

UA: `Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.6.1 Mobile/15E148 Safari/604.1` (the OS token is frozen by Safari; the real version is the Safari 26.6.1 / iOS 26.6.1 seen on the CA download).
Network: Wi-Fi `TP-Link_DF18` → `https://192.168.0.105:8443/mv-probe/` through the mobile gateway, project CA installed + fully trusted by the Owner. Gateway access log (server side) shows the same device calling `/api/checkin/device/session` 401, `/api/user` 404, `/.well-known/jwks.json` 200, `/checkin.webmanifest` 200.

| Check | Result |
|---|---|
| Padlock / `isSecureContext` | OK |
| Service Worker API; probe SW registered (scope `/mv-probe/`) | OK |
| IndexedDB open/delete; marker written | OK (persistence across a full browser close: **not yet tested**) |
| Web Crypto SHA-256 and RSASSA-PKCS1-v1_5 (RS256) | OK |
| `crypto.randomUUID`, Web Locks, `AbortSignal.timeout`, `createImageBitmap`, Wake Lock | OK |
| Rear camera (`facingMode: environment`) | OK — `facing=environment 1280x720`, label present; 7 cameras enumerated |
| Torch capability | **OK — supported** (hypothesis "not supported on iOS" was wrong) |
| Vibration, `BarcodeDetector`, Notification | MISSING (not used / optional; Notification absent in a tab is expected on iOS) |
| `storage.persist()` | not granted; `persisted()=false`; quota 39 GB |
| Same-origin API 401 / admin API 404 / JWKS 200 / manifest 200 | OK |
| Camera lifecycle (screen lock ≈12 s) | track MUTED at +174.4 s → page hidden +175.2 s (`track=live muted=true videoPaused=true`) → visible +186.6 s (`track=live`, video playing) → UNMUTED same instant. **The stream recovered by itself; it did not end.** Only one short lock was tried. |

Conclusions: E1 probe = `PASS` for capability detection. This is not an MV pass: no app-level test has run. G-04 (camera in background) is downgraded from "likely problem" to "short-lock recovery observed in the browser; re-test 5 min background and app-level behaviour (MV-10)".

## Follow-up — IndexedDB persistence (Owner-reported, 16:25)
After closing and reopening the probe page the marker read `written 16:22:23 18/12/2026 (188 s ago)` → the IndexedDB record **survived** the reopen. Limits: observed after ~3 min only; whether Safari fully terminated the tab/process was not verified; the iOS 7-day script-storage rule and `persist()=false` are untested (needs a re-check after 24 h and 7+ days without use, MV-09 / G-05).
