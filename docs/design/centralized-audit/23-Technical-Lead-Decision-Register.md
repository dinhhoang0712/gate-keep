# 23 - Technical Lead Decision Register (round 2)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Source of dispositions: the TL round-2 instruction. Decisions without a disposition in that instruction are **OPEN**; no meaning or approval was invented. The v1.0 proposals are recorded in doc 26 (consequences column).

| Id | Decision | Disposition | Source | Consequence |
|---|---|---|---|---|
| D-A01 | Independent Audit Service | APPROVED | TL round-2 instruction | None. Module-in-monolith alternative is history only. |
| D-A02 | Dedicated logical PostgreSQL database audit_service | APPROVED | TL round-2 instruction | Instance topology (shared instance vs separate container) was not decided; recommendation unchanged: shared in development. |
| D-A03 | Durable source audit ledger; immutable content separated from mutable delivery state | APPROVED | TL round-2 instruction | Realized as audit_source_event + audit_delivery_state (doc 27). v1.0 single-table ledger superseded. |
| D-A04 | Action-specific data minimization; no email/IP by default | APPROVED | TL round-2 instruction | Per-action allowlists are produced in BATCH-12; IP only by a later explicit approval. |
| D-A05 | Organizer-scoped audit reads | OPEN | no TL disposition supplied | ADMIN-only MVP remains the working assumption, not a decision. |
| D-A06 | Dedicated least-privilege service-to-service credentials | APPROVED | TL round-2 instruction | Supersedes the v1.0 'per-source API key' wording; credential type open (doc 29). |
| D-A07 | Audit read-lag objective | OPEN | no TL disposition supplied | p95 < 30 s remains an unmeasured proposal. |
| D-A08 | No automatic deletion of source ledgers or central audit events in the course MVP | APPROVED | TL round-2 instruction | Supersedes the v1.0 guarded-cleanup design (removed). Reconciliation never authorizes deletion. |
| D-A09 | Mandatory audit events are never sampled; noisy unauthenticated traffic needs a separate policy | APPROVED | TL round-2 instruction | New open item XA-22: the separate policy for noisy unauthenticated traffic. |
| D-A10 | Database role structure (one runtime role vs split pools) | OPEN | no TL disposition supplied | Doc 16 role list stays a proposal. |
| D-A11 | Cryptographic tamper-evident checkpoints | DEFERRED | TL round-2 instruction | audit_integrity_checkpoints not created; envelope signatures also deferred (doc 29). |
| D-A12 | Audit sensitive audit-data access and export; separate table not mandatory | APPROVED | TL round-2 instruction | Realized as self-audit events in audit_events; audit_access_logs DEFERRED. |
| D-A13 | Bounded synchronous export | APPROVED_WITH_CONDITIONS | TL round-2 instruction | Final limits need a workload justification (measurement before implementation). |
| D-A14 | DLT alert thresholds and max consumer pause | OPEN | no TL disposition supplied | Doc 29 proposes metrics, not thresholds. |
| D-A15 | Kafka transport authentication/encryption | OPEN | no TL disposition supplied | Evaluated in doc 29 as requested (area D); recommendation, not decision. |
| D-A16 | Canonicalization implementation / dependency | OPEN | no TL disposition supplied | Rules are specified (doc 06); in-house strict canonicalizer proposed; any library needs approval. |
| D-A17 | Migration numbers derived from the accepted repository checkpoint; never modify applied migrations | APPROVED | TL round-2 instruction | No migration number is assumed anywhere in this design (V19 is untracked B07 work). |
| D-A18 | Historical import scope | OPEN | no TL disposition supplied | Default stays: no import, nothing fabricated. |

## Fixed by Owner/TL earlier (unchanged)
PostgreSQL; independent Audit Service; exactly three backend apps; Kafka; transactional outbox at sources; at-least-once + idempotent persistence; append-only; relational + JSONB; Flyway; REST query API; JWT/RBAC; Clean Architecture; independent DB ownership; no ClickHouse/Elasticsearch/MongoDB/Redis/RabbitMQ.

## New items raised by Round 2 (not decisions yet)
XA-22 policy for noisy unauthenticated traffic (D-A09 condition); E-08/D-A15 Kafka authentication; D-A13 workload justification; B-01 R2-01..R2-15 text.

## Phase 02 status (BATCH-12)
D-A05 resolved (ADMIN-only; Owner directive, TL Phase 01). D-A07, D-A10, D-A14, D-A15, D-A16, D-A18 remain OPEN with wording unchanged; evidence-based packets with alternatives, recommendation, consequences and blockers: doc 36 section 4.
