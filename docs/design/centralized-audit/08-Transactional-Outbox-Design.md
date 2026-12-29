# 08 - Durable Source Ledger: Capture Policy (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Ledger tables, atomic creation, relay, leases and crash recovery are specified in **doc 27** (supersedes the v1.0 single-table ledger and its guarded cleanup). This document keeps the capture policy.

## 1. Why the existing outbox cannot be the audit source (VERIFIED)
`OutboxRelayPublisher` marks `published_at` after the broker acknowledges; `OutboxCleanupJob` deletes published rows after 7 days; identity's outbox is never cleaned; outbox rows have no actor/correlation/sequence semantics; the relay keeps its transaction open across `send().get(5s)`. The existing outbox is left untouched.

## 2. Failure policy
| Class | Capture failure | Behaviour |
|---|---|---|
| MANDATORY, successful operation | ledger insert fails | business transaction fails (same transaction) - fail-closed |
| MANDATORY, denied/failed operation | `REQUIRES_NEW` insert fails | operation still denied/failed (safe outcome); ERROR + `audit_source_write_failures_total`; incident metric |
| SUPPLEMENTARY | any failure | swallowed after metric/log; never blocks |
| Relay/Kafka/Audit Service/central DB unavailable | n/a | no effect on business operations |
Mandatory events are **never sampled** (D-A09). Noisy unauthenticated traffic requires a separate TL policy (XA-22); until then every mandatory unauthenticated rejection is captured and the B07 rate limits are the only volume control.

## 3. Failed and denied operations (rollback problem)
1. Rejection already persisted as a business record (check-in rejections in `checkin_records`): ledger rows in the same transaction as that record; **no second permanent record of the same fact** (doc 31).
2. Exception rolls back the business transaction (403/409 on admin actions): `REQUIRES_NEW` recorder (pattern of `AccountLockoutRecorder`: separate bean, own transaction).
3. Authorization denial before service code (Spring Security 401/403): a security handler calls the same recorder (supplementary unless the action is mandatory).
UNVERIFIED: whether every B07 check-in rejection path commits its `checkin_records` row when an exception follows (TC-AUD-045/027).

## 4. Replay and recovery
No Kafka dependence for recovery: reconciliation + pull from the ledger (docs 28, 30). Replay moves the stored envelope; actor, timestamps and fingerprint are never recomputed.
