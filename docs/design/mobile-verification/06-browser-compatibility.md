# 06 — Cross-platform browser compatibility (one PWA, one API)

Scope: Android Chrome, iOS Safari, iOS Chrome, desktop Chrome/Edge/Firefox. No native app, no per-device code paths. Rule: a missing browser capability may only **reduce an optional aid**; it must never relax signature verification, device authentication or the provisional/authoritative boundary.

Evidence legend — **CODE**: read in this tree · **DESKTOP**: `docker/mobile/probe` run on Playwright Chromium 153 / Firefox 157 / WebKit-for-Windows (`evidence/desktop-engine-probe.txt`; automated, fake camera, **not** a phone) · **H**: hypothesis from vendor docs/knowledge, must be confirmed on the phone with the probe page `/mv-probe/` · **HW**: confirmed on hardware (none yet).

| Capability | App dependency (CODE) | If missing | Desktop result | iOS Safari / iOS Chrome | Android Chrome |
|---|---|---|---|---|---|
| Secure context | `CameraScanner` disables camera when `isSecureContext===false` | Manual/upload entry | OK (all 3) | needs CA full-trust (Apple doc) · H | needs user CA · H |
| Camera `getUserMedia`, `facingMode: ideal environment`, `playsInline muted` | `CameraScanner.jsx` | error message + upload + manual | Chromium/Firefox OK (fake); WebKit-Windows build has **no** `getUserMedia` (build limitation, not iOS) | Safari **HW OK (iPhone, Safari 26.6.1)**; (H: iOS 14.3+ also in Home Screen mode; permission re-asked per page load); **Chrome iOS: H unknown** (WKWebView; forum/bug evidence from 2020 conflicting) → decided by MV on iPhone | H OK |
| Torch | `getCapabilities().torch` guarded | friendly message | NA | **HW: supported on iPhone Safari 26.6.1** (earlier hypothesis wrong) | H varies by device |
| Camera lifecycle (background/lock) | stop on unmount only; **no `visibilitychange`/`pagehide` handling** (G-04) | scanner may look "running" with dead video | not testable | HW (Safari tab, short lock): track muted then unmuted on return, **not ended**; longer background untested | H track may end |
| QR decode | `jsQR` canvas (pure JS, no `BarcodeDetector`) | image upload / manual | n/a | identical code path ⇒ same decoder; speed/focus HW | same |
| Service Worker | registered in PROD only if `'serviceWorker' in navigator` | online-only, no offline shell | OK (all 3) | Safari: H OK (iOS 11.3+). **Chrome iOS: H likely unavailable** (WKWebView) ⇒ offline *shell reload* may not work there; queue/offline admission do not depend on SW | OK H |
| IndexedDB (queue, authority, key store) | `offline/queue.js`, `checkinStore.js` | `OFFLINE_UNSUPPORTED` (offline disabled; online works) | OK | H OK; private-mode/eviction risks (G-05) | H OK |
| Web Crypto (SHA-256, RSASSA-PKCS1-v1_5 verify) | `trustBundle.js`, `checkinCrypto.js`, `pinning.js` | **offline admission must stay disabled** (never skip verification) | OK incl. RS256 | H OK (secure context only) | H OK |
| `crypto.randomUUID` | idempotency keys | — (secure-context only; Safari ≥15.4) | OK | H iOS ≥15.4 | H |
| Web Locks | `tabGuard.js` | `DEGRADED` mode, IndexedDB unique keys still guarantee integrity | OK | H Safari ≥15.4 | H OK |
| `AbortSignal.timeout` | **used unguarded** in `checkinService.js:32`, `offlineApi.js:8` (R-01) | fetch throws → scan "unresolved" (fail-closed) | OK | needs Safari/iOS ≥16.0 · H | Chrome ≥103 |
| Storage persistence `navigator.storage.persist()` | **not called** (G-05) | eviction risk for queued provisional admissions | Chromium: not granted silently; **Firefox: prompt can hang the promise** (probe guards with 4 s timeout) | Safari ≥17 supports API; effect on the 7-day script-storage rule not documented → measure with MV-09 | Chrome grants heuristically |
| PWA install | manifest has SVG icon only (G-06) | works as a tab | n/a | Home Screen from Safari; other iOS browsers: H (iOS 16.4+) | Chrome install prompt may require PNG 192/512 · H |
| Wake Lock (screen stays on) | not used | screen may lock during gate duty | present | H Safari ≥16.4 | present |
| Haptics / audio | optional (`useHaptics`, `useAudioCue`) | silent | Vibration missing on Firefox/WebKit | iOS has no `vibrate` · H | OK |

## Findings that need a decision (not applied)
* **R-01** `AbortSignal.timeout` on old iOS (<16): add a feature-detected helper (`AbortController`+`setTimeout`). Fail-closed today, so *safe but unusable*; fix only if the Owner's iPhone or the supported-OS policy requires it.
* **G-04/G-05/G-06** as in `01-current-system-analysis.md`; implement only if MV-09/MV-10 fail or the probe shows the capability is missing. Each is a separate small WP needing file ownership (`frontend/src/pages/CheckinPage/*`, `public/checkin.webmanifest`).
* **Support statement (proposed, replaces "works everywhere")**: *Supported* = rows proven PASS in `platform-test-matrix.md`; everything else "best effort / not claimed".
* Minimum OS policy suggestion (to be confirmed by the probe): iOS ≥16.4, Android Chrome ≥110, current desktop evergreen.

Sources consulted: [Apple – trust profiles](https://support.apple.com/102390), [WebKit – storage policy](https://webkit.org/?p=14403), [WebKit bug 185448](https://bugs.webkit.org/show_bug.cgi?id=185448), [Chrome – port forwarding](https://developer.chrome.com/docs/devtools/remote-debugging/local-server). WKWebView/Chrome-iOS service-worker and camera statements found were old or contradictory and are therefore left as **H**.
