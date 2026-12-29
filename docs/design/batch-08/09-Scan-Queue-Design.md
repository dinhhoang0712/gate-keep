# 09 - Durable Scan Queue Design (PROPOSAL)

Invariant: **a record is written durably before the operator sees PROVISIONAL**, and is deleted only by an authoritative ACK or an audited disposition (NFR-06, DR-08).

| Situation | Required behaviour |
|---|---|
| Scan creation | Web Lock `queue` -> verify (doc 06) -> `scans.put` + `meta.nextSeq` in one transaction -> on commit show PROVISIONAL. If the transaction fails: `STORAGE_UNAVAILABLE`, **no admission message** |
| Duplicate local scan (same ticket) | `byTicket` lookup under the lock. Single-entry: second => refusal `LOCAL_DUPLICATE` (no new queue row; a `audit_local` line). Same *physical retry of the camera* within 3 s is suppressed by the existing `shouldSubmitFrame` rule, not by queue logic |
| Browser refresh / restart | State rebuilt from IndexedDB; `SENDING` rows are reset to `RETRY` (their batch may have committed server-side, replay by UUID resolves it); no row lost |
| Network interruption mid-sync | Rows stay `SENDING`/`RETRY`; retried with **identical** body (same `scanId`, `qrPayload`, `clientCheckinAt`); exact replay returns the stored result (AC-CHK-07-02) |
| Failed synchronization | classify (doc 10): transient => `RETRY` with exponential backoff + jitter (cap 60 s, no maximum attempts); `409` => `PROTOCOL_CONFLICT` (stop auto-retry, operator-visible); `DEVICE_REVOKED/NOT_FOUND` => `UNRESOLVED_REVOKED` (never deleted) |
| Partial synchronization | Each item ACKed individually; response is correlated **by `idempotencyKey`** (not position); items missing from the response stay `RETRY`; response array of unexpected size => treat whole batch as unconfirmed |
| Retry | no cap that discards; operator "Thử lại ngay" button; automatic retry only while online and certificate/key available |
| Queue recovery | on start, `outbox_batches` in `SENDING` are reconciled by re-sending the same ids; corrupted record (JSON/shape invalid) is **quarantined** (`state: CORRUPT`, shown, never deleted) |
| Storage exhaustion | `QuotaExceededError` on enqueue => no provisional; banner "Bộ nhớ đầy"; existing queue untouched; operator must sync/free space |
| Device logout / disconnect | Disconnect clears the in-memory key and certificate-usable flag only if the operator confirms; with `PENDING|RETRY|SENDING|PROTOCOL_CONFLICT|UNRESOLVED_REVOKED` rows present the UI warns "Còn N lượt chưa đồng bộ" and the queue persists (no purge, DR-08) |
| Device revocation | on 401/DEVICE_REVOKED: stop provisional immediately, keep queue, show instruction to contact organizer; closure only through doc 04 procedures |
| Operator disconnects network deliberately | no data change |
| Multi-tab | Web Locks serialise enqueue and sync per `(deviceId)`; a second tab sees `locked` and becomes read-only. If `navigator.locks` is missing the offline mode is **disabled** (HEAD did the same) |

Acknowledgement rule (client): a record becomes terminal only if the response item has the same `idempotencyKey`, a known canonical outcome, a parseable `serverReceivedAt`, and, for ACCEPTED, `ticketId` + integer `entryNo >= 1` (reuses `interpretScanResponse` rules from `checkinService.js`, WIP). Anything else = `RETRY` (INVALID_RESPONSE).

Ordering: sync sends rows ordered by `seq`; the server processes the array sequentially (current implementation), so intra-batch order is server order.

Retention after ACK and export: doc 08. A "Xuất báo cáo đồng bộ" (ticket ids, local times, states - no QR payload) supports the controlled cessation procedure for revoked devices.
