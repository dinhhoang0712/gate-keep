# 12 - Failure Recovery (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.
Machine-readable: `docs/qa/centralized-audit/failure-scenario-matrix.csv` (33 scenarios; Round-2 rows F-25..F-33 added, F-06/F-13..F-16/F-18 revised).
| Id | Scenario | Expected behaviour | Detection | Recovery |
|---|---|---|---|---|
| F-01 | Source tx rolls back after audit row written | Audit row rolls back with business change (same tx); no event published | none needed | none |
| F-02 | Source commits, relay not yet run | Event unpublished in source audit table | reconciliation: NOT_YET_PUBLISHED | relay publishes later |
| F-03 | Kafka broker down during relay | Rows stay unpublished; retry on next poll; check-in unaffected | relay lag metric; reconciliation | automatic |
| F-04 | Relay crashes after Kafka ack before marking published | Event republished (duplicate delivery) | consumer sees same event_id | idempotent insert returns duplicate success |
| F-05 | Audit Service down | Messages wait in Kafka; source continues | consumer lag | consume on restart |
| F-06 | Audit DB down (any duration, including > max.poll.interval) | Consumer pauses partitions and keeps polling; NO valid event is sent to DLT or discarded; offsets not committed; backlog drains on recovery | consumer pause metric; lag | automatic; no operator action |
| F-07 | Consumer crashes before DB commit | Offset not committed; message redelivered | none | redelivery |
| F-08 | Consumer crashes after DB commit before offset commit | Message redelivered; same event_id and fingerprint | duplicate counter | idempotent success |
| F-09 | Same event_id, same fingerprint | No-op success | counter | none |
| F-10 | Same event_id, different fingerprint | INTEGRITY_CONFLICT row in audit_ingestion_failures; original untouched; alert | conflict metric | manual TL review |
| F-11 | Schema-invalid message | Non-retryable: DLT + ingestion failure row | DLT depth | fix producer, replay from source |
| F-12 | Message with forbidden field (token/password) | Rejected, sanitized failure record without the value | sanitizer counter | fix producer |
| F-13 | Kafka retention expired before consume | Events missing centrally; ledger still holds them (never deleted, D-A08) | reconciliation: MISSING_IN_CENTRAL | pull from source ledger through the same validator (doc 30) |
| F-14 | Audit DB restored from an older backup | Recent central events missing; Kafka offsets are ahead of the DB (irrelevant) | next full-scope reconciliation: MISSING_IN_CENTRAL for every absent id | pull from source ledgers; converge to zero open items |
| F-15 | Any attempt to DELETE/TRUNCATE a source ledger or audit_events | Rejected by trigger/privileges; no cleanup job exists in the MVP (D-A08) | privilege/trigger test | n/a |
| F-16 | Out-of-order delivery across partitions or relay workers | Stored with occurredAt/sourceSeq; no global or per-resource ordering is relied upon | none | none |
| F-17 | Late event (older occurred_at arrives later) | Accepted; ingested_at records arrival | none | none |
| F-18 | Sequence allocated before commit: a LOWER source_seq commits AFTER a higher one | Reconciliation is by event id over the full scope, so the late row is found in the next run; no watermark can skip it | reconciliation test with a held transaction | next run ingests it |
| F-19 | Source API unavailable during reconciliation | Run marked SOURCE_UNAVAILABLE; no false MISSING | run status | retry later |
| F-20 | DLT message needs recovery | Controlled replay endpoint re-consumes after fix, same event_id | DLT depth | replay |
| F-21 | Denied operation whose business tx rolls back | Audit written in REQUIRES_NEW tx (pattern of AccountLockoutRecorder) or via existing rejection record | test | n/a |
| F-22 | Consumer processes two partitions concurrently, same resource | Unique constraint decides; no duplicate rows | concurrency test | none |
| F-23 | Offline device submits provisional admissions after revoke | Recorded as device observation with authoritative server result; never ACCEPTED by observation | B08 tests | B08 protocol |
| F-24 | Clock skew on device | client_observed_at stored separately; occurred_at is server time | clock tests | none |
| F-25 | Relay worker crashes after claim, before publish | Row stays CLAIMED until lease_expires_at, then is reclaimed by any worker | expired-lease count metric | automatic republish (duplicate absorbed) |
| F-26 | Relay publishes, ack tx lost/crashes | Lease expires, row republished; consumer absorbs the duplicate | duplicate counter | automatic |
| F-27 | Stale worker acknowledges after its lease was reclaimed | UPDATE ... WHERE claim_token matches affects 0 rows: no state regression | rowcount 0 metric | none |
| F-28 | Forged event injected into Kafka (unknown event id) | Accepted as a normal message if valid, then flagged ORPHAN_IN_CENTRAL by the next run after a source point lookup returns 404 | orphan metric/alert | TL review; PLAINTEXT Kafka residual risk (doc 29) |
| F-29 | Source DB restored older than central DB | Central holds events the source ledger lost: ORPHAN_IN_CENTRAL with detail SOURCE_LEDGER_REGRESSION; nothing is deleted or fabricated | orphan metric | TL decision; business data regressed as well |
| F-30 | DLT publication fails | Recovery fails, record is NOT committed and is redelivered (failIfSendResultIsError semantics, to be proven) | DLT error metric | automatic retry |
| F-31 | Poison message arrives while the DB is down | Handled after DB recovery: failure row cannot be written, so handling is retried; partition is blocked meanwhile (acceptable, nothing else can be stored either) | lag | automatic |
| F-32 | Two code paths record the same device transition (B07 durable record and audit) | Deterministic transition event id makes the second insert a duplicate-key no-op: exactly one permanent audit event | IT | none |
| F-33 | Event carries sourceService different from its topic's source | Non-retryable SOURCE_MISMATCH: failure row + DLT; not stored in audit_events | failure metric | fix producer |

## Runbook outline
1. Lag rising: check Audit Service/DB; no action on sources. 2. Open ingestion failures: inspect by kind; fix producer; replay ids. 3. `INTEGRITY_CONFLICT` / `ORPHAN_IN_CENTRAL`: security-relevant, TL review, freeze replay of that id. 4. `MISSING_IN_CENTRAL`: controlled replay. 5. After a restore: full-scope reconciliation, keep the report. Nothing here deletes volumes, rows or resets databases.
