# 18 - Retention, Backup and Historical Data (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Retention, restore and recovery are specified in **doc 30** (D-A08: no automatic deletion of source ledgers or central events; reconciliation never authorizes deletion). The v1.0 guarded-cleanup table is removed.

## Historical data (unchanged principles)
- All accepted history is preserved; **no cleanup of orphan records**; **protected VNPay obligations untouched**; MOCK/FREE remain the release payment scope.
- No audit entries are fabricated for facts that predate the ledger. `security_event`, `admin_user_audit`, `payment_dispositions`, `checkin_records` remain the evidence of their eras.
- If an import is ever approved (D-A18 OPEN): `origin='IMPORTED'`, `source_seq NULL`, actor only when the legacy row proves a stable id (`admin_user_audit.actor_email` is not an id and emails are not stored: actor stays NULL, `reason_code='LEGACY_ACTOR_UNKNOWN'`), timestamps only if the legacy column semantics are confirmed (identity `TIMESTAMP` has no zone: UNVERIFIED), `metadata.unknown` lists absent attributes. Separate approved work package.
