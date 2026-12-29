# 10 - Idempotency and Duplicate Prevention
| Concept | Mechanism today | Gap |
|---|---|---|
| Request idempotency | global UNIQUE `idempotency_key`; lookup-then-insert | not device/payload bound; race -> 500 (F7-03/04) |
| Business duplicate | advisory lock + count + partial unique `(ticket_id, entry_no) WHERE ACCEPTED` | none found (needs execution evidence) |
Design: canonical payload = `sha256(qrPayload) + clientCheckinAt (ISO instant)`. Option A (no migration): compare stored `device_id`, `client_checkin_at` and re-verified ticket id from the stored record - sufficient for ACCEPTED/DUPLICATE/void rows; INVALID_SIGNATURE rows have no ticket so a payload hash is needed => **recommend V19 option B** (`request_fingerprint`), nullable for history (null = skip payload comparison, device still compared). A successful replay never counts as an admission (returns stored row; no insert). Conflict returns 409 without data. Revocation: replay for a revoked device is *not* served (device check first).
