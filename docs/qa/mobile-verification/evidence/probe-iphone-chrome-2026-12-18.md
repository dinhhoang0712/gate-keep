# Probe result — iPhone, Chrome for iOS (CriOS 159.0.8154.57, iOS 26.6.1) — 2026-12-18 16:26–16:27  [HW]

Same URL/gateway/CA as the Safari run. Identical to Safari for: `isSecureContext`, serviceWorker API **and probe SW registration OK**, IndexedDB, RS256/SHA-256, `randomUUID`, Web Locks, `AbortSignal.timeout`, `createImageBitmap`, Wake Lock, API 401/404/200/200; MISSING: Vibration, BarcodeDetector, Notification; `persist()` not granted.

| Check | Result |
|---|---|
| Rear camera | **FAIL (inconclusive): `NotAllowedError`** — no stream; lifecycle log shows no camera start. Cause not yet separated: permission denied/dismissed, iOS Settings → Chrome → Camera off, or a Chrome-iOS/WKWebView platform restriction. |

Findings: hypothesis "Chrome iOS cannot register a Service Worker" is **disproved** for CriOS 159 on iOS 26.6.1 (probe SW registered). Camera on Chrome iOS is **unresolved** pending the retry below; the result is recorded as observed and no setting was weakened.

## Retry 16:30 (Owner enabled camera permission for Chrome)
UA `CriOS/159.0.8154.57`. Rear camera **OK** (`facing=environment 1280x720`, torch supported, 7 cameras). The earlier `NotAllowedError` was therefore a **permission state, not a platform limitation**. Service Worker from the earlier run is `activated` and still registered; IndexedDB marker written 16:27:07 read back 228 s later. The background/lock lifecycle was not exercised in this run.
Operator note for the guide: on iPhone, Chrome needs Settings → Chrome → Camera enabled (and the in-page prompt allowed), otherwise the scanner shows the camera-denied message and only upload/manual entry remain.
