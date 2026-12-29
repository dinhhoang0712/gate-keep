# 21 - Online Scanner Portal (implemented)

Scope: the existing React page `/checkin` (alias `/scanner`, same component - no second implementation). Online-only (D-B07-06). Frontend files: `src/pages/CheckinPage/{Checkin.jsx,CameraScanner.jsx,scannerRules.js,checkin.css}`, `src/services/checkinService.js`, `src/services/checkinCrypto.js` (outcome texts only), `src/pages/AdmissionHistoryPage/AdmissionHistory.jsx`, device admin `src/pages/AdminDevicesPage/*`.

## Credential provisioning
1. An ADMIN (global device) or the owning ORGANIZER (event device) registers a device in `/admin/devices`; the API key is shown **once** in a dialog.
2. At the gate the operator pastes the key into "Khóa thiết bị" and presses *Kết nối*. The page calls `GET /api/checkin/device/session` (key in the `X-Device-Key` header only); on 200 it shows the label and the authorised event scope, on 401 it refuses ("không hợp lệ hoặc đã bị thu hồi").
3. The key lives in React state/a ref **only** (no localStorage, sessionStorage, IndexedDB, URL, query string or log). A reload forgets it. The pre-BATCH-07 localStorage entry `eventhub-device-key` is removed on page load (that single key). *Ngắt kết nối thiết bị* clears the key, session, history and any unresolved attempt.
4. If the server later answers `DEVICE_REVOKED`/`DEVICE_NOT_FOUND` (or a 401 on the history read) the page locks itself out immediately.

## Inputs (one pipeline)
| Input | Behaviour |
|---|---|
| Camera | rear camera preferred (`facingMode: environment`), camera selector when >1 device, jsQR decoding of a 200 ms frame loop, torch when supported, permission/not-found/in-use/overconstrained messages, **secure-context detection** (non-HTTPS/non-localhost disables the button and explains), tracks stopped on stop/unmount/tab change |
| Image upload | PNG/JPEG only, <= 8 MB, decoded locally with jsQR on a canvas (<= 2000 px); the image is never uploaded |
| Máy quét (HID) / manual | text box; Enter submits; payload max 4096 chars |
All three call the same `scan(value)`; backend rejects payloads > 4096 (400).

## Submission pipeline (D-B07-06, PD-13)
* `newScanAttempt(payload)` creates a frozen logical request `{qrPayload, idempotencyKey, clientCheckinAt}`; every deliberate scan gets a **new** id; camera frames of the same code within 3 s are one scan (`shouldSubmitFrame`); an in-flight lock ignores re-entrant scans.
* A success is only a fully validated 2xx body (known outcome, parseable `serverReceivedAt`, matching `idempotencyKey`, ACCEPTED needs `ticketId` and `entryNo >= 1`). Everything else - network failure, timeout (12 s), 5xx, 429, other 4xx, malformed body - is **unresolved**.
* Unresolved state shows: *"Chưa xác nhận được kết quả soát vé. Không cho phép vào cửa cho đến khi hệ thống xác nhận."* with **Thử lại cùng lượt quét** (re-sends the identical request; the server replays the original result, so a lost response never becomes a second admission - proven live) and **Bỏ qua lượt quét này**. New scans are blocked while a result is unresolved.
* HTTP 409 shows "YÊU CẦU XUNG ĐỘT" and never admits.
* Only `ACCEPTED` renders the success state ("CHO VÀO"). DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, EVENT_CANCELLED, EVENT_NOT_ACTIVE, DEVICE_NOT_FOUND, DEVICE_REVOKED each have Vietnamese messages in `outcomes` and never the success class.
* The offline store (`checkinStore.js`, `verifyOffline`) is untouched but unused; no queue, no "Chờ đồng bộ", no auto-sync.

## History
* Device panel: `GET /api/checkin/device/records` (own recent attempts, server timestamps, ticket id suffix, entry no.; no QR, no holder).
* Managers: `/manage/events/:eventId/admissions` (link "Lịch sử soát vé" on the event page): outcome/device/date filters, 20 per page, replays are not counted because they never create rows.

## Device management UI (F7-09)
`/admin/devices` is open to ADMIN and ORGANIZER. ORGANIZER sees only devices of events they manage (one `GET /api/checkin/devices?eventId=` per non-cancelled managed event), cannot create global devices (option hidden; the API also answers 403), and cannot select CANCELLED events. ADMIN keeps the global view. Revocation keeps its confirmation dialog.

## Tests
`tests/checkinScanner.test.mjs` (unit, pure rules), `tests/screen13.spec.mjs` (20 route-mock browser tests incl. camera fixture with a `captureStream` canvas, permission denial, track release, image upload with a generated QR PNG), `tests/screen17.spec.mjs` / `tests/permissions.spec.mjs` (device UI scope), `tests/batch07-scanner.live.spec.mjs` (3 live tests against the real stack: admission/duplicate, **server-admitted-but-response-lost** via `route.fetch()` + `abort`, revocation lock-out).
