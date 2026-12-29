# 33 - Architecture Baseline v1.1 (PROPOSAL)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Consolidates the Round-2 revisions. v1.0 text that conflicts with this baseline is superseded; the affected documents were regenerated (03-05, 08-12, 16-19, 21-23) and carry the same statements.

## 1. Normative statements
1. Three backend applications; independent Audit Service (D-A01); dedicated logical database `audit_service` (D-A02).
2. Mandatory audit events are captured in `audit_source_event` + `audit_delivery_state` **inside the business transaction** (or `REQUIRES_NEW` for denied/failed operations); mandatory events are never sampled (D-A09).
3. Relay: short claim, send with no DB lock, short fenced acknowledgement; leases; duplicates absorbed.
4. Transport: source-specific topics, explicit provisioning, DLT partitions >= source; audit-specific consumer failure classification; transient failures never reach the DLT.
5. Persistence: idempotent, fingerprint-checked, never overwritten; `audit_events` append-only.
6. Fingerprint: canonicalization v1.1 (doc 06): strict JSON, integers only, explicit nulls, millisecond UTC timestamps, no normalization, RFC 8785 escaping/key order; Python/Node verified; **Java not claimed**.
7. Reconciliation: full-scope event-id set difference; no MAX(seq) watermark, no time window for correctness; ORPHAN_IN_CENTRAL added.
8. No automatic deletion anywhere (D-A08); restore by pull from ledgers; reconciliation never authorizes deletion.
9. Data minimization per action; no email/IP by default (D-A04); self-audit of sensitive reads/export/replay (D-A12); bounded synchronous export (D-A13, limits pending measurement).
10. Routing through the existing nginx under `/api/admin/audit/**`; `/internal/**` never proxied; dedicated service credentials (D-A06).

## 2. Database baseline
Source (identity_service, ticketing_platform): `audit_source_event`, `audit_delivery_state`. Central (`audit_service`): `audit_events`, `audit_ingestion_failures`, `audit_reconciliation_runs`, `audit_reconciliation_items`, `audit_source_checkpoints` (+ Flyway history). Not created: `audit_access_logs`, `audit_export_jobs`, `audit_integrity_checkpoints` (DEFERRED), `audit_retention_runs` (REJECTED). One sequence object may back audit-service self-events (not a table).

## 3. Changes from v1.0
| Area | v1.0 | v1.1 |
|---|---|---|
| Ledger | one table with published_at | immutable event + mutable delivery state; leases |
| Relay | copy of existing relay (locks across send) | claim/send/ack in separate short transactions |
| Reconciliation | seq window + 120 s lag + verified_through_seq | full-scope event-id set difference; checkpoint informational |
| Cleanup | guarded deletion after verification | none (D-A08) |
| Topics | audit.events.v1 shared | per-source topics, explicit provisioning |
| Consumer errors | dedicated handler, indefinite retry | explicit classification; pause; sanitized DLT |
| Fingerprint | sorted JSON, floats allowed | strict canonicalization v1.1, integers only, vectors |
| Tables | 9 evaluated | 5 central + 2 source REQUIRED_MVP; others DEFERRED/REJECTED |
| API path | /api/audit/v1 | /api/admin/audit/** |
| Tests | 39 designed | 46 designed (+7 new; 12 existing extended; 2 repurposed) |

## 4. Open decisions / blockers before implementation
1. **B-01** R2-01..R2-15 text not supplied (doc 26).
2. **B-02** B07 CLOSURE-05 outcome (durable revoke store) - blocks AE-DEV-002.
3. **B-03** Migration numbers from the accepted checkpoint (V19 fate, D-A17 approved but numbers unknown).
4. **B-04** D-A15 Kafka authentication (E-08), D-A05, D-A07, D-A10, D-A14, D-A16, D-A18 OPEN.
5. **B-05** D-A13 export limits need a workload measurement; D-A09 separate policy for noisy unauthenticated traffic (XA-22).
6. **B-06** B08 envelope finalization (XA-17).
7. **B-07** Experiments E-01..E-12 (all NOT_EXECUTED); minimum before B12 starts: E-01, E-02, E-05, E-06, E-07.

## 5. BATCH-12 work packages (revised)
| WP | Scope | Depends on |
|---|---|---|
| WP12-A | Contract library: envelope, strict canonicalizer, sanitizer (per service; Java vectors TC-AUD-043) | D-A16 |
| WP12-B | Identity: ledger+delivery state migration, recorder (SOURCE_TX / REQUIRES_NEW), lease relay, manifest/lookup endpoints, correlation filter | B-03, A |
| WP12-C | Ticketing: same; catalog/payment/checkin events; deterministic transition ids; B07 revoke derivation | B-02, B-03, A |
| WP12-D | audit-service skeleton, Flyway V1, DB roles, JWKS, health | D-A02, D-A10 |
| WP12-E | Ingest consumer: validation, source-topic check, idempotent insert, classification, pause, sanitized DLT | A, D, E-07 |
| WP12-F | Reconciliation (full-scope), checkpoints, orphan confirmation, gap ingestion, controlled replay | B, C, E |
| WP12-G | Query API + self-audit + bounded export | E, D-A13 |
| WP12-H | Ops: explicit topics, compose, init.sql + provisioning script, nginx, .env.example, service credentials, (optional) Kafka SASL/ACL | D-A15, E-06, E-08, E-11 |
| WP12-I | Tests of doc 21 (46 cases) and evidence | incremental |
Suggested order: A -> (D, B, C) -> E -> (F, G) -> H -> I (tests grow with each package). No implementation before TL approval.
