# 10 - Idempotency and Integrity

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Behaviour
| Case | Result |
|---|---|
| New `eventId` | INSERT, ACK |
| Existing `eventId`, same fingerprint | Idempotent success (no write), duplicate counter |
| Existing `eventId`, different fingerprint | `INTEGRITY_CONFLICT` row in `audit_ingestion_failures`; original untouched; alert; ACK (do not loop) |
| Different `eventId`, same `(source,seq)` | `SEQ_COLLISION` failure; never overwritten |
`INSERT ... ON CONFLICT DO NOTHING` **alone is forbidden** (it hides conflicts).

## Illustrative SQL (not a migration)
```sql
INSERT INTO audit_events (...) VALUES (...)
ON CONFLICT (event_id) DO NOTHING
RETURNING event_id;
-- no row returned -> SELECT fingerprint FROM audit_events WHERE event_id = :id;
--    equal   -> duplicate success
--    differs -> INSERT INTO audit_ingestion_failures(kind='INTEGRITY_CONFLICT', ...)
```
The fingerprint is **recomputed by the consumer** from the received raw message using canonicalization v1.1 (strict parse, doc 06) and compared to the carried `fingerprint`; mismatch = VALIDATION failure before any insert (catches accidental corruption; it does not authenticate the producer, doc 29).
Concurrency: the unique index serializes concurrent inserts of the same id; the loser falls into the SELECT branch.

## What "same event" means
Same `eventId` is only ever reused by the *same ledger row*. A business-level idempotent replay (e.g. exact check-in retry, FR-CHK-08) creates **no new ledger row**; a *conflicting* reuse of an idempotency key (`CheckinRequestConflictException`) creates a new event `ADMISSION_IDEMPOTENCY_CONFLICT`.

## Crash recovery
| Crash point | State after crash | Recovery |
|---|---|---|
| Source: before business commit | nothing (ledger row rolled back with business tx) | none |
| Source: after commit, before relay | row unpublished | relay on restart |
| Relay: after Kafka ack, before the acknowledgement transaction | row stays CLAIMED, lease expires | reclaimed and republished; duplicate absorbed (doc 27) |
| During publication (network cut) | unknown | `.get(5s)` fails -> retry; duplicate absorbed |
| Source service restart | ledger durable | relay resumes from unpublished rows |
| Audit consumer: before DB commit | offset uncommitted | redelivered |
| Audit consumer: after DB commit, before offset | row exists | redelivered -> duplicate success |
| Audit Service restart | offsets/consumer group | resumes from committed offset |
Tests: TC-AUD-003/004/005/010/011.
