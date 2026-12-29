# 03 - Current System Audit (SOURCE; no runtime reproduction claimed)

Legend: **HEAD** = accepted BATCH-06 file; **WIP** = BATCH-07 in-progress working tree (not accepted). Paths are relative to `backend/ticketing-platform/src/main/java/com/gatekeep/` (BE) or `frontend/` (FE). Status: IMPL = implemented, PART = partial, MISSING, UNSAFE.

| Area | Status | Observation (exact location) |
|---|---|---|
| Device domain | PART | `CheckinDevice` has `eventId` (null = global), `status ACTIVE/REVOKED`, `apiKeyHash`, `createdBy`, `lastSeenAt` (`BE checkin/domain/model/CheckinDevice.java:14-31`). **No designation/offline concept anywhere** (grep: no "offline"/"designat" in `checkin/**` main source) |
| Device credentials | IMPL | SecureRandom key shown once, SHA-256 base64url at rest (`checkin/infrastructure/security/ApiKeyHasher.java:23-35`); header `X-Device-Key` (`checkin/web/CheckinController.java`) |
| Device authorization | PART | Event scope check `WRONG_EVENT` (`SubmitCheckinApplicationService.java` WIP :86-88); organizer can only manage own events (`CheckinDeviceController.java`). Global device allowed for ADMIN |
| Offline designation | **MISSING** | AC-CHK-01-06/07, FR-CHK-06 unimplemented. No table, endpoint, rule |
| Offline certificates | **MISSING** | Only `GET /.well-known/jwks.json` (`catalog/web/JwksController.java:27`), public, one key, constant `kid = "ticket-service-key-1"` (`RsaKeyProvider.java:48`). No device-bound certificate, snapshot, expiry |
| QR protocol | IMPL | `kid.b64url(json).b64url(RS256-sig over the b64 payload ASCII)`; claims `tid,eid,tt,vf,vu,iat,me?` (`catalog/infrastructure/security/TicketQrSigner.java`, `checkin/infrastructure/security/QrClaimsJson.java:13-17`). **No version/`typ` claim**; versioning only via `kid` |
| QR verification (server) | IMPL | `TicketQrVerifier.java:40-62`: split on `.`, RS256 verify, **`kid` (parts[0]) is ignored** - any prefix verifies with the single key (F8-15) |
| QR verification (client) | PART/UNSAFE-label | `FE src/services/checkinCrypto.js` `verifyOffline`: WebCrypto RSASSA-PKCS1-v1_5/SHA-256 from cached JWK, kid lookup (unknown kid -> `PENDING`), event check, window. Boundary bug: client accepts when `floor(now/1000) == vu`; server rejects at `vu` (half-open) (`checkinCrypto.js` window line vs `CheckinRecordRepositoryAdapter.java:102`) - F8-07. Returns outcome `ACCEPTED` for a local result (WIP file; the function body is HEAD-identical) |
| Admission records | IMPL | Append-only `checkin_records` (V4 + WIP V19 `request_fingerprint`), partial unique index `(ticket_id, entry_no) WHERE outcome='ACCEPTED'` (V8:21; V4's one-per-ticket index was replaced). **No column says whether a scan was offline**, no sequence, no designation/certificate/batch id |
| Online check-in | IMPL (WIP-changed) | `POST /api/checkin`. Order: device -> replay (device+fingerprint bound) -> signature -> scope -> `tryAccept` under G -> L1 -> L6 -> L7 (`CheckinRecordRepositoryAdapter.java:67-126` WIP) |
| Batch check-in | PART | `POST /api/checkin/batch`, `@Size(max=500)` (`CheckinController.java:52` WIP), sequential, one commit per item, per-item `error` for conflict/temporary failure (WIP). Response is a bare array: no batch envelope, no watermark |
| Synchronization endpoints | PART | Only the batch endpoint above; no sync/closure/watermark endpoint |
| Request idempotency | IMPL (WIP) | `request_fingerprint = SHA-256("v1\n"+deviceId+"\n"+qr+"\n"+clientAt(micros))`; replay only for same device+fingerprint else 409/per-item `CHECKIN_REQUEST_CONFLICT` (`SubmitCheckinApplicationService.java:136-160,163-170`). HEAD: global `UNIQUE(idempotency_key)` (V4) |
| Duplicate admission | IMPL | Count of ACCEPTED rows vs `me` under L6 (`CheckinRecordRepositoryAdapter.java:117-122`); unique partial index backstop `idx_checkin_records_accepted_entry` (V8:21) |
| Offline storage (FE) | PART/legacy | `src/services/checkinStore.js`: DB `gate-keep-checkin` v1, stores `scans` (keyPath `idempotencyKey`) and `settings`; no indexes, no retention, `getAll()` reads. **Unused by the WIP scanner** (online-only) but still shipped. HEAD stored raw `qrPayload` per scan |
| IndexedDB / Web Locks | PART | HEAD `checkinService.js` serialised scan+flush with `navigator.locks.request('gate-keep-checkin')`; WIP removed locks together with offline |
| Scanner components | IMPL (WIP) | `Checkin.jsx` memory-only device key, `purgeLegacyStoredKey`, unresolved/retry UX, `CameraScanner.jsx` (jsQR, secure-context check, image upload) |
| Service Worker / PWA | PART | `frontend/checkinPwa.js` emits `/checkin-sw.js`: precaches `/checkin`, icon, manifest and **every built js/css of the whole SPA**; network-first navigation with cache fallback; cache name = hash of asset list; deletes old `gate-keep-gate-*`; registered PROD-only with **no scope option** (default scope = `/`); no `skipWaiting`/update UX; no fetch timeout (F8-09). Manifest `public/checkin.webmanifest` scope `/checkin` |
| Secure context | RISK | `frontend/nginx.conf` serves HTTP :8080; SW, `crypto.subtle`, `getUserMedia` need a secure context except `localhost` (F8-10) |
| Event cancellation | PART | `tryAccept` reads `events.status` FOR SHARE (WIP :73); `EVENT_CANCELLED/EVENT_NOT_ACTIVE` (WIP). Cancel opens obligations (`EventApplicationService.java:194`). Offline device cannot know a cancellation after disconnect |
| Ticket transfer / VOID / refund | IMPL | Each takes L6 advisory via `TicketUsagePort.voidIfUnused` and calls `usageEstablishable` (`TransferTicketApplicationService.java:105-113`, `VoidTicketApplicationService.java:67-74`, `PaymentRefundApplicationService.java:164`) |
| D-15 | IMPL, **over-conservative** | `TicketUsageAdapter.java:57-80`: if the ticket type window has opened and **any** device with `event_id = ticket.event_id` exists (ACTIVE or REVOKED, designated or not), `usageEstablishable` is false. No closure evidence can ever flip it |
| Rate limit | PART | `/api/checkin` and `/batch` per device-hash and per IP, per **request** not per item (WIP `RateLimitFilter.java:114-125`); a new sync path is not covered unless added |

## Findings
Full table: `docs/qa/batch-08/findings.csv` (F8-01..F8-20). Severity summary: P0 1 (HEAD auto-offline ACCEPTED path, neutralised only by unaccepted WIP), P1 5, P2 9, P3 5 (20 total).

## Unsafe behaviour list (explicit)
1. HEAD web client labelled offline results `ACCEPTED` and displayed them with the normal success banner for **any** key-holding browser (`git show HEAD:frontend/src/services/checkinService.js` `submitScan`; F7-07). WIP removes it; not accepted.
2. Server cannot distinguish an offline-origin item, so it cannot enforce "designated device only" for offline usage even after B08 UI work (F8-05).
3. D-15 can never be relaxed, so any offline feature makes refunds/transfers/voids for the event permanently blocked after window open (F8-04) - safe but unusable.
4. Revoked-device queued scans are only audited as `DEVICE_REVOKED`; no path produces closure evidence (F8-06).
5. Client window check is inclusive at `vu` (F8-07).
