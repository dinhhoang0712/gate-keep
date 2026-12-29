# 26 - Technical Lead Round-2 Review: Dispositions

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Review result acknowledged
ARCHITECTURE_DIRECTION_APPROVED; DETAILED_DESIGN_CHANGES_REQUIRED. Round-1 evidence (25 documents, 11 machine artifacts, 62 structural checks, 39 NOT_EXECUTED cases) is treated as design-quality evidence only. Round-1 research was not repeated; only items named by the TL were re-verified.

## 2. IMPORTANT - R2-01..R2-15 text was not supplied
The instruction asks for exact dispositions of "R2-01 through R2-15" ("previously issued"). **The text of those 15 items is not in the repository, in the conversation or in the instruction I received** (searched `docs/` for `R2-01`/`R2-15`: no match). I will not guess their wording. What is delivered instead:
- Every priority area A-I of the instruction is resolved in a dedicated document (table 4).
- The table in section 5 is a ready skeleton: paste the 15 items and each row can be completed by pointing at the area/section that resolves it.
**Blocker B-01: please provide the R2-01..R2-15 list; until then no per-item disposition is claimed.**

## 3. Decision dispositions (all 18)
| Id | Decision (as recorded in the register) | Disposition | Source of disposition | Consequence for the design |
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
Counts: APPROVED 9 (A01, A02, A03, A04, A06, A08, A09, A12, A17), APPROVED_WITH_CONDITIONS 1 (A13), DEFERRED 1 (A11), OPEN 7 (A05, A07, A10, A14, A15, A16, A18). "OPEN" means no disposition was supplied; nothing was assumed.

## 4. Round-2 priority areas -> resolution
| Area | Topic | Resolved in | State |
|---|---|---|---|
| A | Source ledger and relay | 27 | PROPOSED, experiments E-01, E-02 |
| B | Reconciliation correctness | 28 | PROPOSED, experiments E-03, E-04, E-10 |
| C | Kafka reliability (versions, provisioning, retention, acks, idempotence, identity cleanup, DLT, classification) | 29 | VERIFIED facts + PROPOSED handler; E-05, E-06, E-07 |
| D | Producer authentication | 29 | Evaluated; recommendation; decision D-A15 OPEN; E-08 |
| E | Restore and retention | 30 | PROPOSED; E-10 |
| F | Canonical fingerprint | 06 (rules), canonicalization-vectors.json | Rules specified; Python/Node VERIFIED on 34 vectors; Java NOT_EXECUTED (E-09) |
| G | B07/B08 integration | 31 | PROPOSED; depends on B07 CLOSURE-05 (OPEN) |
| H | API routing | 32 | PROPOSED; E-11 |
| I | QA coverage | 21, round2-test-reconciliation.csv | 39 -> 46 cases: 12 existing cases extended, 2 repurposed, 7 new |

## 5. R2-01..R2-15 skeleton (to be completed when the list is supplied)
| Item | Text received | Candidate area (unconfirmed) | Disposition |
|---|---|---|---|
| R2-01 | NO | - | PENDING_TEXT |
| R2-02 | NO | - | PENDING_TEXT |
| R2-03 | NO | - | PENDING_TEXT |
| R2-04 | NO | - | PENDING_TEXT |
| R2-05 | NO | - | PENDING_TEXT |
| R2-06 | NO | - | PENDING_TEXT |
| R2-07 | NO | - | PENDING_TEXT |
| R2-08 | NO | - | PENDING_TEXT |
| R2-09 | NO | - | PENDING_TEXT |
| R2-10 | NO | - | PENDING_TEXT |
| R2-11 | NO | - | PENDING_TEXT |
| R2-12 | NO | - | PENDING_TEXT |
| R2-13 | NO | - | PENDING_TEXT |
| R2-14 | NO | - | PENDING_TEXT |
| R2-15 | NO | - | PENDING_TEXT |

## 6. Remaining uncertainties
1. Effective broker/producer configuration is documented by library/Kafka defaults only (E-05).
2. Spring Kafka wiring of ContainerPausingBackOffHandler with DefaultErrorHandler in 3.2.8 (class present; setter not found by string scan; constructor form to be proven, E-07).
3. Cost of two ledger inserts on the check-in transaction (E-01).
4. Cost of full-scope reconciliation at larger volumes (E-04).
5. B07 CLOSURE-05 outcome (revoked_by vs checkin_device_audit vs nothing).
6. Kafka authentication choice (D-A15) and Docker/compose impact (E-08).
7. Identity `TIMESTAMP` (no zone) semantics, relevant only if history is ever imported (D-A18).

## 7. Technical experiments required before implementation
| Id | Experiment | Method (isolated; nothing shared is touched) | Pass criterion | Blocks |
|---|---|---|---|---|
| E-01 | Overhead of the two ledger inserts on the check-in transaction | isolated Testcontainers PostgreSQL + B07 admission path; compare p50/p95 with ledger on/off | Quantified overhead; TL accepts or asks for a cheaper design | Blocks BATCH-12 acceptance of WP12-C |
| E-02 | Claim/ack concurrency and absence of locks during Kafka I/O | N workers, broker paused mid-send, inspect pg_locks/pg_stat_activity | No row lock or open transaction during send; no lost row; stale token no-op | Blocks WP12-B/C relay |
| E-03 | Late-commit reconciliation | deterministic held transaction (seq N commits after N+k) | Row N found by the next full run | Blocks WP12-G |
| E-04 | Full-scope reconciliation cost curve | 10^4, 10^5, 10^6 ledger rows; page size 1000 | Run time and DB load acceptable at course scale; decide whether incremental (xid8 horizon) is needed at all | Decides export/reconciliation limits (D-A13) |
| E-05 | Effective Kafka configuration | isolated cp-kafka 7.5.0: kafka-configs --describe (retention, auto-create, num.partitions); log ProducerConfig of the relay | Document actual values; assert acks=all and idempotence | Blocks topic design sign-off |
| E-06 | Topic provisioning and DLT partition mismatch | isolated broker: demonstrate DLPR to partition 2 of an auto-created 1-partition DLT; test KafkaAdmin NewTopic vs script | Chosen provisioning method; DLT>=source proven | Blocks WP12-I |
| E-07 | Consumer pause during long DB outage | spring-kafka 3.2.8: DefaultErrorHandler + ContainerPausingBackOffHandler wiring (constructor/setter), outage >= 2 x max.poll.interval | No DLT, no rebalance loop, backlog drains | Blocks WP12-E |
| E-08 | Kafka SASL/SCRAM + ACL feasibility | isolated ZooKeeper-mode cp-kafka 7.5.0; per-source principals; spring-kafka client config | Source A cannot write source B's topic; compose impact documented | Informs D-A15 |
| E-09 | Java canonicalizer interoperability | Jackson with STRICT_DUPLICATE_DETECTION + custom writer vs canonicalization-vectors.json | All 34 vectors identical (TC-AUD-043) | Gate for any Java compatibility claim |
| E-10 | Restore drill | restore an older audit_service dump into a NEW database; run full-scope reconciliation | Zero open discrepancies after pull recovery | Blocks WP12-G acceptance |
| E-11 | nginx route precedence | nginx container with the proposed config: /api/admin/audit/, /api/admin/payments, /api/user, /internal, SPA fallback | Table of paths -> upstream matches doc 32 | Blocks WP12-I |
| E-12 | Deterministic transition event id | name-based UUID from the JDK (v3) or equivalent without a new dependency; concurrent revoke test after B07 CLOSURE-05 | Exactly one event per transition | Blocks AE-DEV-002 |
All experiments are **NOT_EXECUTED** in this phase.

## 8. Phase 02 addendum (BATCH-12)
- Sections 2 and 5 (R2 text "not supplied", PENDING_TEXT skeleton) are **superseded**: the official R2-01..R2-15 text was supplied and dispositioned in doc 34 section 1. The blocker B-01 is closed. Original text kept above as prior evidence.
- Experiment plan additions (new IDs; existing IDs unchanged): **E-13** PostgreSQL atomicity of business write + source ledger, REQUIRES_NEW semantics, pool behaviour; **E-14** idempotent persistence, fingerprint conflict, append-only, replay. Results: doc 36 section 3 and `docs/qa/centralized-audit/experiment-results-phase02.csv`.
- Status after Phase 02: E-01 EXECUTED (overhead quantified); E-02, E-05, E-06, E-09, E-13, E-14 PASS; E-07 observed, acceptance withheld (D-A14); E-03, E-04, E-08, E-10, E-11, E-12 NOT_EXECUTED.
