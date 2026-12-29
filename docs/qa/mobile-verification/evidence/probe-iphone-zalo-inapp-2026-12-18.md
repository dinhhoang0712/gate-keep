# Probe result — iPhone, Zalo in-app browser (WKWebView; UA `Zalo iOS/261201804`) — 2026-12-18 16:29  [HW]

NOT Chrome and NOT Safari: the link was opened inside Zalo. Recorded as an extra, **unsupported** environment (E9).
Observed: `isSecureContext` OK, IndexedDB OK, RS256 OK, Web Locks OK, `AbortSignal.timeout` OK, camera rear OK (`environment`, 1280x720, torch supported, 7 cameras), API 401/404/200/200.
**`navigator.serviceWorker` is MISSING** (`probe SW register`: TypeError) — consistent with WKWebView, which has no Service Worker.
Consequence for the app: `Checkin.jsx` registers the worker only if `'serviceWorker' in navigator`, so scanning would still work online and the IndexedDB queue exists, but there is **no offline shell reload** in in-app browsers. Not a supported mode; the guide should tell operators to open the gate page in Safari/Chrome.
This run says nothing about Chrome iOS camera (E3 still unresolved).
