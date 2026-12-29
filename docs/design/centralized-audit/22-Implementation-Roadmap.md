# 22 - Implementation Roadmap (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

**No implementation before Technical Lead approval.** Work packages and blockers: doc 33 sections 4-5.

| Batch | Audit-related work |
|---|---|
| BATCH-07 (closing) | durable revocation record (CLOSURE-05, XA-01/XA-16); keep V19 semantics (XA-02); migration numbering (XA-03, D-A17) |
| BATCH-08 | offline event contracts and authority lifecycle (XA-04, XA-05, XA-17) |
| BATCH-09..11 | domain coverage preparation: event/reservation/ticket (09), payment (10), reporting reads audit via API only (11) |
| BATCH-12 | WP12-A..I (doc 33) + original data-integrity obligations |
| BATCH-13 | **System-wide UI/UX Design and Implementation** (TL decision, Phase 03 checkpoint 2026-12-16). The Admin Audit Center (doc 20, `/api/admin/audit/**`) is one part of it, not the whole scope. Full UI/UX consolidation happens after the remaining business batches and backend stabilization; no broad UI redesign before then. |
| BATCH-14 | experiments not yet run, fault injection, load, security, unauthenticated-traffic policy (XA-22), Kafka auth decision, tamper-evidence decision |
| BATCH-16 | instructor APP-07 verification pack from `audit-acceptance-criteria.csv` |
Minimum experiments before BATCH-12 starts: E-01, E-02, E-05, E-06, E-07 (doc 26 table).


## Phase 03 checkpoint addendum (2026-12-16)
- BATCH-12B (system-wide architecture conformance, historical audit migration, cutover, legacy cleanup) remains **mandatory acceptance scope**; the revised D-A18 (no historical import in the MVP of BATCH-12) is preserved, the import itself is scheduled work in BATCH-12B.
- R2-07 decided: dedicated, scoped service-to-service credentials. XA-22 decided: bounded anonymous traffic, explicit rate limiting, no silent sampling of mandatory audit events.
- BATCH-08 production implementation stays frozen.
