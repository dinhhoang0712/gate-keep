# 11 - Reconciliation and Replay (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

The reconciliation algorithm was **replaced** in Round 2: see **doc 28** (full-scope event-id set difference; no MAX(source_seq) watermark; no reliance on sequence order = commit order; no time window for correctness; ORPHAN_IN_CENTRAL added; DUPLICATE is a metric). This document keeps replay.

## Controlled replay (D-A12: self-audited)
ADMIN-triggered `POST /api/admin/audit/replay` (mandatory self-audit event `AUDIT_REPLAY_REQUESTED`): input = source + event ids or an id range, <= 1000 ids per request; executes doc 28 section 9 (pull envelope from the source point endpoint, same validator and idempotent insert). Replay **preserves** `eventId`, `occurredAt`, actor and fingerprint because it moves the stored envelope; if the source returns 404 the result is `UNRECOVERABLE` - nothing is reconstructed or synthesized. DLT recovery = fix the producer, then replay the affected ids.
Tests: TC-AUD-012, 013, 014, 015. AC-09, AC-10, AC-35..AC-37, AC-43, AC-44.
