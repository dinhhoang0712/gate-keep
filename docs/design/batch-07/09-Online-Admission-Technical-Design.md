# 09 - Online Admission Technical Design (PROPOSAL; scope = WP07-12..14)

Target decision order (single request):
1. Parse; bean validation (size limits).
2. **Resolve device** from `X-Device-Key`. Missing/unknown -> persist DEVICE_NOT_FOUND (own audit row, does not claim the client key). Revoked -> DEVICE_REVOKED (same).
3. **Replay lookup bound to device**: `(idempotency_key)` found -> if `device_id` and canonical payload (qr hash + clientCheckinAt) equal -> return stored result; else **409 CHECKIN_REQUEST_CONFLICT** (no record data).
4. Verify QR (RS256) -> INVALID_SIGNATURE.
5. Device scope -> WRONG_EVENT.
6. Event state (authoritative read): CANCELLED -> EVENT_CANCELLED; DRAFT/COMPLETED -> EVENT_NOT_ACTIVE.
7. Window `[vf, vu)` with injected `Clock` -> EXPIRED_WINDOW.
8. `tryAccept` under L6: deny list/allow-list ISSUED, refund hold, **device re-validated under shared L7 row lock**, count/insert with ON CONFLICT -> ACCEPTED / DUPLICATE / TICKET_VOIDED.
9. Response from committed state only; any exception -> 5xx, never ACCEPTED.
Ordering note: event state before window is proposed so a cancelled event is not reported as merely expired (D-B07-02).
Idempotency vs duplicate: replay returns the *same record* and adds nothing; a new UUID on an exhausted ticket produces a new DUPLICATE audit row (not an admission).
Persisting a rejected outcome must be race-safe (`INSERT ... ON CONFLICT` then re-read) so concurrent same-key requests never 500 (F7-04).
Rate/size: keep batch <=500; reject >limit with 400.
