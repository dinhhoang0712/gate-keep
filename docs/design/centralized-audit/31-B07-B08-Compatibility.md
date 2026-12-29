# 31 - B07 / B08 Compatibility

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Governing rules
1. **One transition, one authoritative record, one audit event derived from it.** The audit design must not create a competing permanent store for the same device transition.
2. Audit never writes to `checkin_records`/`checkin_devices`; it records references and decision facts (`record_id`, `outcome`, `entry_no`, fingerprint prefix) - no copy of admission data, QR payload or API key.
3. Preserve: V19 global request identity (idempotency key uniqueness across devices for authenticated outcomes, unauthenticated rejections excluded), payment guards (`payment_requests_guard`, append-only dispositions, protected VNPay obligations), admission locking and the B06 offline-risk invariant D-15.
4. Offline `OBSERVED`/provisional results are device observations, never authoritative ACCEPTED.

## 2. B07 CLOSURE-05 (durable revocation audit) - coordination
State (VERIFIED): the TL gate is OPEN. B07 proposes either `ALTER TABLE checkin_devices ADD COLUMN revoked_by` or an append-only `checkin_device_audit` (preferred in its text); `revoke` already returns `outcome.transitioned()`; today the actor exists only in a log line.
Audit position:
| B07 outcome | Audit behaviour for AE-DEV-002 |
|---|---|
| revoked_by column approved | audit event is emitted in the same transaction when `transitioned = true`; actor id = the value written to `revoked_by`; no second actor store |
| checkin_device_audit approved | the B07 row is the authoritative record; the audit event is derived from it in the same transaction with a deterministic event id; the audit event may reference `checkin_device_audit.id` in metadata |
| nothing approved | AE-DEV-002 stays SUPPLEMENTARY/undefined and the requirement FR-CHK-03 'audit' remains unmet by durable evidence; the audit ledger is NOT used to quietly become the only store (that would be a competing store decided without B07) |
Safeguards against two permanent records for one transition:
- Deterministic event id from `(DEVICE, deviceId, REVOKED)`: a second attempt or a second code path violates `UNIQUE(event_id)` and is a no-op (F-32, TC-AUD-028).
- Idempotent retry (`transitioned = false`) emits no transition event (optionally a supplementary `REPEATED` observation, not a transition).
- Concurrent revoke: the B07 `UPDATE ... WHERE status='ACTIVE'` already serializes; only the winner has `transitioned = true`.
- Registration follows the same pattern (`created_by` exists today).

## 3. Locking and D-15 (B07 L0>A>G>L1>L2>L5>L3>L4>L6>L7)
- The ledger insert is the **last** statement of the transaction and touches only new tables; it acquires no lock on events, tickets, devices or payments, so it cannot invert the documented order.
- `BIGSERIAL`/`nextval` takes no transactional lock; the `UNIQUE(event_id)` index insert only conflicts with an identical event id (deterministic ids), which is the intended serialization.
- No synchronous call to Kafka or Audit Service inside the admission transaction (relay is asynchronous).
- Rejections: for outcomes already persisted in `checkin_records` the ledger row is written in the same transaction (DERIVED_FROM_RECORD). For paths where an exception rolls back the admission transaction, the `REQUIRES_NEW` recorder is used - but admission rejections must not add a *second* permanent row when `checkin_records` already holds the rejection (rule 1).
- Verification: TC-AUD-045 re-runs the B07 closure concurrency scenarios (scan vs revoke, scan vs cancel in both orders) with the ledger enabled; AC-47.

## 4. V19 global request identity
`idempotency_key` uniqueness for authenticated outcomes and the `request_fingerprint` stay exactly as in V19. The audit envelope carries only `request_fingerprint_prefix` (first 8 hex) and `record_id`; `requestId`/`correlationId` are separate from the idempotency key. An idempotency-key conflict (`CheckinRequestConflictException`) gets its own `ADMISSION_IDEMPOTENCY_CONFLICT` event; an exact replay emits nothing (FR-CHK-08).

## 5. B08
- Offline designation/certificate/closure/sync events (AE-OFF-001..011) use deterministic ids for unique transitions (designation closure, cessation) and follow the same derive-from-record rule once M8-1..M8-6 exist. Until B08 is approved and implemented they are **contracts**, not captured data.
- `LOCAL_PROVISIONAL_ADMISSION_OBSERVED`: actor.type DEVICE, outcome OBSERVED (schema-enforced, DB CHECK); the later authoritative result is a separate event linked by `causationId`.
- The designated-device offline model, `legacy_offline_unresolved`, and D-15 queries are untouched; audit does not clean legacy devices (XB-B08-09).
- XB-B08-05/06 (B07 freeze, V19 fate and migration numbering) remain prerequisites for any audit migration number (D-A17).

## 6. Obligations
XA-01, XA-02, XA-03, XA-04, XA-05, XA-16, XA-17. Tests: TC-AUD-025..029, 045; AC-14, AC-20, AC-21, AC-46, AC-47.

## 7. Phase 02 update
- B07 sources and `V19__checkin_idempotency_scoping.sql` are committed (`e686de8`); earlier "V19 untracked" wording is superseded. Committed is not accepted.
- F7-12 remains a B07 responsibility. Finalized plan (V20 `revoked_by` nullable, conditional UPDATE preserving the original actor and timestamp, actor from the verified JWT, audit event only on `transitioned()`, id from `UUID.nameUUIDFromBytes`, A7-0056 CLAIMED/UNCONFIRMED fixtures): doc 36 section 5. Hardware deferrals A7-0090/A7-0094 unchanged. Nothing applied.
