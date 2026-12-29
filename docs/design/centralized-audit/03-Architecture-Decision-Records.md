# 03 - Architecture Decision Records (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

High-level direction (PostgreSQL, independent service) is selected by the Owner/TL and was re-confirmed in Round 2. Detailed decisions marked REVISED are proposals.

## ADR-AUD-01 - Independent service boundary

**Round-2 status:** APPROVED (D-A01)

**Context.** APP-07 requires an audit trail; evidence is spread over two services (identity-service, ticketing-platform) with different databases. The Owner/TL selected an independent Audit Service (3 apps total).

**Existing implementation observations.** Audit-like data exists but is fragmented: security_event and admin_user_audit (identity), payment_dispositions (append-only trigger), checkin_records (append-only by convention only), one log-only revoke audit (SRC-01,02,08,10,11).

**Requirements.** Cross-service timeline by actor/resource/correlation; ticketing-platform must not hold write power over audit history; check-in must not call audit synchronously; stay a modular monolith (no splitting of catalog/payment/checkin/notification).

**Alternatives.** A) Independent Audit Service. B) Audit module inside ticketing-platform (identity ships events over Kafka). C) Merge identity into the monolith and add a module. D) Extend per-service audit tables only, no central store.

**Tradeoffs.** A: strongest write-separation and one query surface; adds one app, one DB, one nginx route, reconciliation. B: two apps, cheaper, but audit lifecycle tied to ticketing-platform and weaker separation. C: rewrites shared contracts (routes, DBs, JWKS, compose) and touches accepted B01-B06: rejected. D: no cross-service trace; fails APP-07 intent.

**Failure modes.** Audit Service down: events queue in Kafka and in source ledgers (no business impact). Service misused as an authorization source: forbidden by design (ADR-AUD-12).

**Security impact.** New trust boundary: service-to-service reads (reconciliation) need authentication; audit endpoints expose cross-domain history to ADMIN only.

**Resource impact.** One Spring Boot app (~384-512 MB heap budget, unmeasured), one logical database, no gateway: one added nginx location block.

**Testing strategy.** Architecture test: no ticketing/identity class imports an audit client; runtime test: check-in succeeds with Audit Service stopped (TC-AUD-007/008/036).

**Proposed decision.** APPROVED by the Technical Lead (D-A01): independent thin Audit Service; existing ticketing modules are not split. The module-in-monolith alternative remains documented only as history.

**Remaining uncertainty.** TL may still prefer B for effort; decision D-A01.

## ADR-AUD-02 - PostgreSQL storage

**Round-2 status:** APPROVED DIRECTION

**Context.** Primary DB technology is fixed as PostgreSQL by the Owner/TL.

**Existing implementation observations.** Both services use PostgreSQL 16 (docker-compose postgres:16-alpine) with Flyway; existing patterns include JSONB-free TEXT payloads, partial unique indexes, triggers for append-only (V17).

**Requirements.** Relational filtering by actor/resource/time, controlled JSONB for before/after/metadata, transactional idempotent insert, constraints.

**Alternatives.** A) PostgreSQL relational + JSONB. B) JSONB-only table. C) Specialised store (ClickHouse/Elasticsearch/Mongo) - excluded by instruction.

**Tradeoffs.** A keeps queries indexed on typed columns and still tolerates evolving metadata. B loses constraints and index precision.

**Failure modes.** JSONB bloat from oversized metadata (mitigated by schema limits: 32 keys, 512 chars); index growth.

**Security impact.** Allowlisted keys enforced before insert; no secrets in JSONB.

**Resource impact.** Estimate ~1.5-3 KB per event including indexes (UNMEASURED assumption); see doc 19 for sizing formula.

**Testing strategy.** Migration test on empty and restored DB (TC-AUD-034); constraint probes (TC-AUD-017).

**Proposed decision.** PostgreSQL, typed columns for every queried field, JSONB only for before/after/metadata.

**Remaining uncertainty.** Real event volume unknown until B07-B10 produce traffic; revisit only with measurements.

## ADR-AUD-03 - Database ownership and deployment

**Round-2 status:** APPROVED (D-A02) - instance topology sub-question open

**Context.** Audit data needs independent ownership while dev must stay light.

**Existing implementation observations.** docker/postgres/init.sql creates roles identity_app/ticketing_app and two databases; healthcheck in docker-compose counts exactly 2 databases; init.sql runs only on an EMPTY data directory (SRC-26).

**Requirements.** No cross-database FK or direct source DB access; independent credentials; documented backup/restore.

**Alternatives.** A) Third logical DB audit_service in the shared instance (dev). B) Separate PostgreSQL container/instance. C) Same database, separate schema.

**Tradeoffs.** A: no extra container, separate role/DB, but shared instance = shared failure and shared backup scope. B: true isolation, more memory/ops. C: weakest separation, rejected.

**Failure modes.** Existing Docker volumes will NOT run the new init.sql section: DB would be missing; compose healthcheck would need to expect 3.

**Security impact.** Database-level CONNECT revoked from PUBLIC (as existing init.sql does); audit roles cannot read other databases.

**Resource impact.** A: ~0 extra containers; B: one more postgres (~150-250 MB idle, unmeasured).

**Testing strategy.** Provisioning test on an existing volume copy (never delete volumes) and on a fresh volume.

**Proposed decision.** APPROVED (D-A02): dedicated logical PostgreSQL database `audit_service`. The TL did not decide the instance topology; recommendation unchanged (shared instance for development, separate instance when independence must be demonstrated). Existing volumes need an explicit provisioning script; no volume is deleted.

**Remaining uncertainty.** D-A02 (A vs B) and who runs the manual step on existing volumes.

## ADR-AUD-04 - Kafka transport

**Round-2 status:** REVISED PROPOSAL (source-specific topics)

**Context.** Kafka is the existing event transport.

**Existing implementation observations.** cp-kafka 7.5.0 + ZooKeeper, single broker, replication factor 1 for offsets, no retention override found (broker default); topics named per property file; producers send headerless JSON strings via KafkaTemplate; consumers module-scoped group ids (SRC-19..21,26). Round-2 verification: Boot 3.3.10 BOM gives kafka-clients 3.7.2 and spring-kafka 3.2.8; no NewTopic/KafkaAdmin in main code; compose sets no auto-create or retention overrides; broker listeners are PLAINTEXT (SRC-29..32,35).

**Requirements.** Decouple source from Audit Service; at-least-once; replay possible; no new broker.

**Alternatives.** A) One topic audit.events.v1 + DLT. B) Topic per domain. C) Reuse existing domain topics as audit input.

**Tradeoffs.** A: simplest ops, schema uniformity, one consumer; per-domain scaling not needed at this scale. B: more topics to provision. C: couples audit to domain event shapes, which are not audit envelopes.

**Failure modes.** Retention expiry before consumption; single broker loss; auto-create semantics unverified.

**Security impact.** Plaintext listeners today (PLAINTEXT) - audit payloads are allowlisted so contain no secrets; transport encryption is a deployment concern (D-A15).

**Resource impact.** 3 partitions (dev) is ample; messages ~1-2 KB.

**Testing strategy.** Kafka outage and retention-expiry tests (TC-AUD-007, 014).

**Proposed decision.** Source-specific topics `audit.events.identity.v1` and `audit.events.ticketing.v1`, each with a `.DLT`, explicitly provisioned (partitions, retention); DLT partitions >= source partitions. Supersedes the single shared topic of v1.0 because per-source ACLs need per-source topics (doc 29). No replay topic.

**Remaining uncertainty.** Topic creation mechanism and partition count must be confirmed before BATCH-12 (not verified).

## ADR-AUD-05 - Transactional Outbox / durable source ledger

**Round-2 status:** APPROVED (D-A03) - REVISED to ledger + delivery state

**Context.** Mandatory audit must be captured atomically with business change and survive Kafka retention and audit DB restore.

**Existing implementation observations.** OutboxRelayPublisher marks published_at after broker ack; OutboxCleanupJob DELETES published rows after 7 days (SRC-15..17). Outbox rows carry no actor/correlation/seq semantics.

**Requirements.** Durable source, replayable, atomic with business tx, not dependent on Kafka retention, exact manifest for reconciliation.

**Alternatives.** A) New append-only ledger table per source service + dedicated relay. B) Reuse outbox_events and exempt audit rows from cleanup. C) CDC (Debezium). D) Logical replication from source DB to audit DB. E) Single table with mutable delivery columns (rejected by the TL: immutable content must be separated from mutable delivery state).

**Tradeoffs.** A: clear semantics (source_seq, never auto-deleted below confirmed checkpoint), small new code that follows the existing relay pattern. B: semantic overload and shared cleanup risk. C: new dependency/service (forbidden without approval). D: direct source DB access (forbidden).

**Failure modes.** Ledger growth (no automatic deletion in the MVP, D-A08: storage is monitored, not purged); relay lag; expired leases causing duplicates; sequence gaps from rollback.

**Security impact.** audit_source_event rows contain only the allowlisted envelope; UPDATE/DELETE/TRUNCATE rejected for every role; delivery state holds no payload.

**Resource impact.** One extra insert per audited operation inside the business tx; check-in hot path adds ~1 small insert (cost UNMEASURED).

**Testing strategy.** Source tx rollback test; relay crash test; cleanup guard test (TC-AUD-006, 016).

**Proposed decision.** APPROVED (D-A03) in revised form: `audit_source_event` (immutable content, fingerprint) + `audit_delivery_state` (mutable status, lease owner/token/expiry, attempts, published_at), both inserted in the business transaction. Relay: short claim transaction (FOR UPDATE SKIP LOCKED + lease), Kafka send with no database lock held, short acknowledgement transaction fenced by claim token (doc 27). Existing outbox and its 7-day cleanup are untouched.

**Remaining uncertainty.** D-A03 (A vs B). Whether the existing identity outbox has any cleanup (not found).

## ADR-AUD-06 - Delivery semantics

**Round-2 status:** REVISED PROPOSAL

**Context.** Need dependable delivery without claiming exactly-once.

**Existing implementation observations.** Existing relay is at-least-once (code comment in OutboxRelayPublisher). Producer acks/idempotence are not set in application.properties.

**Requirements.** At-least-once end to end; duplicates harmless; no global ordering; no exactly-once claim.

**Alternatives.** A) At-least-once + idempotent consumer. B) Kafka transactions (EOS). 

**Tradeoffs.** A is simple and verifiable. B adds producer/consumer transactional coupling and still cannot cover the Kafka->PostgreSQL boundary without idempotence anyway.

**Failure modes.** Duplicate delivery after relay crash; reordering across partitions.

**Security impact.** None beyond integrity checks in ADR-AUD-07.

**Resource impact.** Negligible.

**Testing strategy.** Duplicate-delivery and crash tests (TC-AUD-003, 010, 011).

**Proposed decision.** At-least-once with idempotent persistence. Relay producer settings are asserted by test, not assumed (library defaults acks=all/idempotence are documented but unverified at runtime). Duplicates are expected after lease expiry.

**Remaining uncertainty.** Whether current producer defaults already give acks=all (client default; not verified at runtime).

## ADR-AUD-07 - Idempotency

**Round-2 status:** REVISED PROPOSAL (canonicalization v1.1)

**Context.** Same event can arrive many times; conflicting reuse of an id must be detectable.

**Existing implementation observations.** FR-CHK-08 already demands exact replay adds no record; checkin_records.request_fingerprint (V19, uncommitted) follows the same idea.

**Requirements.** New id -> insert. Same id + same fingerprint -> idempotent success. Same id + different fingerprint -> integrity conflict. Never overwrite. No blind ON CONFLICT DO NOTHING.

**Alternatives.** A) INSERT ... ON CONFLICT (event_id) DO NOTHING RETURNING, then SELECT fingerprint when no row returned. B) SELECT then INSERT. C) ON CONFLICT DO UPDATE.

**Tradeoffs.** A is race-safe and one round trip in the common case. B races. C overwrites history.

**Failure modes.** Two consumers racing on the same id (unique constraint serializes); conflicting payload.

**Security impact.** Conflict path records only ids and fingerprints, never the conflicting payload body beyond the sanitized envelope.

**Resource impact.** Extra SELECT only on duplicates.

**Testing strategy.** Concurrent writers test (TC-AUD-005), conflict test (TC-AUD-004), canonical vectors (TC-AUD-020).

**Proposed decision.** Option A with canonicalization v1.1 (doc 06): strict JSON parsing (duplicate keys rejected), integers only (|n| <= 2^53-1), explicit nulls, canonical millisecond UTC timestamps produced by the source, no Unicode normalization, RFC 8785 string escaping and UTF-16 key order. Python and Node agree on 34 vectors; Java compatibility is NOT claimed until TC-AUD-043 passes.

**Remaining uncertainty.** Canonicalization library choice (RFC 8785) needs approval: no new dependency without approval.

## ADR-AUD-08 - Append-only persistence

**Round-2 status:** REVISED PROPOSAL (no deletion, D-A08)

**Context.** History must not be rewritten.

**Existing implementation observations.** payment_dispositions uses an append-only trigger (SRC-08); checkin_records relies on convention (SRC-11).

**Requirements.** No UPDATE/DELETE on audit_events for any runtime role; superuser caveat acknowledged.

**Alternatives.** A) Trigger raising on UPDATE/DELETE + privilege revocation. B) Privileges only. C) Triggers only.

**Tradeoffs.** A is defence in depth (existing project pattern). Triggers can be disabled by table owner/superuser: documented residual risk.

**Failure modes.** Owner/superuser tampering; migration that disables the trigger.

**Security impact.** Superuser tamper is detectable only with ADR-AUD-15 checkpoints (DEFERRED).

**Resource impact.** Trigger cost negligible (no updates happen).

**Testing strategy.** TC-AUD-017, TC-AUD-018.

**Proposed decision.** Option A on audit_events and audit_source_event (UPDATE/DELETE/TRUNCATE rejected); audit_delivery_state is the only mutable audit table by design. No automatic deletion anywhere in the MVP (D-A08).

**Remaining uncertainty.** Whether to require tamper-evident checkpoints (D-A11).

## ADR-AUD-09 - Relational and JSONB schema

**Round-2 status:** UNCHANGED (schema tightened: integers only)

**Context.** Need fast filtered queries and flexible context.

**Existing implementation observations.** No JSONB used so far in either service.

**Requirements.** Typed columns for all filterable fields; controlled JSONB for before/after/metadata only.

**Alternatives.** A) Typed columns + 3 JSONB columns. B) Single JSONB. C) EAV.

**Tradeoffs.** A is predictable. B/C hurt index use and constraints.

**Failure modes.** Unbounded JSONB; accidental sensitive keys.

**Security impact.** Allowlist at producer AND consumer; key-name denylist pattern in schema.

**Resource impact.** No GIN index in MVP (no demonstrated query).

**Testing strategy.** Schema fixtures valid/invalid (docs/qa fixtures), TC-AUD-019, 021.

**Proposed decision.** Option A; schema in audit-event-schema.json.

**Remaining uncertainty.** Per-action allowlists of before/after keys must be written per catalog entry in BATCH-12.

## ADR-AUD-10 - Eventual consistency

**Round-2 status:** UNCHANGED (lag SLO D-A07 OPEN)

**Context.** Audit reads may lag behind business writes.

**Existing implementation observations.** Relay polls every 2 s; consumer latency adds to it.

**Requirements.** Document staleness; no business decision reads audit.

**Alternatives.** A) Eventual, UI shows 'as of' watermark. B) Synchronous write-through.

**Tradeoffs.** B contradicts the no-synchronous-dependency rule.

**Failure modes.** UI shows an event as missing right after an action.

**Security impact.** None.

**Resource impact.** None.

**Testing strategy.** End-to-end lag measurement in load test (TC-AUD-035); target p95 < 30 s is a PROPOSAL, not a measured fact.

**Proposed decision.** A. API returns watermark metadata (latest ingested occurred_at per source).

**Remaining uncertainty.** Lag SLO value (D-A07).

## ADR-AUD-11 - Authentication

**Round-2 status:** APPROVED (D-A06) - credential mechanism open

**Context.** Audit Service needs to authenticate admins and, for reconciliation, source services.

**Existing implementation observations.** ticketing-platform validates RS256 JWT through identity JWKS (application.properties security.jwt.jwk-set-uri); identity issues roles/email_verified claims (SRC-04).

**Requirements.** Reuse JWT/JWKS for users; authenticate service-to-service calls; no shared secret in code.

**Alternatives.** Users: A) JWT via JWKS (same as ticketing). Service calls: A) service JWT from identity; B) per-source static API key in env + network isolation; C) mTLS.

**Tradeoffs.** Users: A only sensible. Service calls: A reuses JWKS but requires an identity change; B simplest but weakest; C strongest, needs PKI.

**Failure modes.** JWKS unavailable at startup; leaked service key.

**Security impact.** Service credentials must be least-privilege read-only for the source manifest API.

**Resource impact.** Small.

**Testing strategy.** TC-AUD-022 plus service-credential negative tests.

**Proposed decision.** Users: JWT/JWKS. Service-to-service: APPROVED (D-A06) dedicated least-privilege credentials, one per source, valid only for the read-only manifest/lookup endpoints; type of credential (static secret vs signed token) to be fixed after experiment. Not the user JWT, not shared across sources.

**Remaining uncertainty.** D-A06; any identity change is a shared-contract change requiring approval.

## ADR-AUD-12 - Authorization

**Round-2 status:** UNCHANGED (D-A05 OPEN)

**Context.** Audit data is sensitive; Audit Service must not influence ticketing decisions.

**Existing implementation observations.** Existing RBAC: ADMIN/ORGANIZER/USER (docs/ROLE-PERMISSION-MATRIX-v2.1.1.md); roles in JWT may be stale (FR-IDN-11).

**Requirements.** ADMIN-only MVP; organizer scoping later; Audit Service never an authorization source.

**Alternatives.** A) ADMIN-only. B) ADMIN all + ORGANIZER own events via scope.eventId. 

**Tradeoffs.** B needs ownership data the Audit Service must not read from source DBs (would need a call or replicated ownership).

**Failure modes.** Stale role in JWT grants read after demotion.

**Security impact.** Every read is logged (access log CONDITIONAL).

**Resource impact.** None.

**Testing strategy.** TC-AUD-022 matrix.

**Proposed decision.** A for MVP; B deferred.

**Remaining uncertainty.** D-A05; whether ADMIN role check must consult identity instead of token (FR-IDN-11 sensitivity).

## ADR-AUD-13 - Retry and DLT

**Round-2 status:** REVISED PROPOSAL (failure classification, pause)

**Context.** Failures must not drop events nor flood the DLT.

**Existing implementation observations.** Shared DefaultErrorHandler retries ~30 s then sends to <topic>.DLT on the same partition (SRC-19). No DLT consumer or recovery found.

**Requirements.** Transient errors retried indefinitely with pause; permanent errors to DLT; DLT recoverable.

**Alternatives.** A) Dedicated error handler for audit consumer. B) Reuse shared handler.

**Tradeoffs.** B would DLT valid events during a >30 s DB outage - unacceptable. A adds a small config class inside the audit service only.

**Failure modes.** DLT partition shortage; poison message loop.

**Security impact.** DLT contains sanitized envelopes only.

**Resource impact.** Pause/resume prevents hot loop.

**Testing strategy.** TC-AUD-002, 009, 012.

**Proposed decision.** Dedicated audit error handling with explicit classification: transient infrastructure errors retry indefinitely with partition pause (never DLT, never discard); validation/forbidden-field/integrity/source-mismatch go to the DLT with a sanitized failure row; unexpected errors are retried a bounded number of times and then quarantined as UNEXPECTED_ERROR with an alert (doc 29).

**Remaining uncertainty.** Max pause duration and alert thresholds (D-A14).

## ADR-AUD-14 - Reconciliation

**Round-2 status:** REVISED PROPOSAL (full-scope reconciliation)

**Context.** Kafka success is not proof of central persistence.

**Existing implementation observations.** No reconciliation exists; outbox published_at only proves broker ack.

**Requirements.** Exact event-level protocol; distinguish 7 gap kinds; handle late events, reordering, rollback gaps.

**Alternatives.** A) Seq-window manifests with event ids and fingerprints via paginated source API. B) Counts only. C) Direct DB compare.

**Tradeoffs.** A exact and bounded. B hides compensating errors. C forbidden.

**Failure modes.** Source unavailable; manifest window racing in-flight transactions.

**Security impact.** Manifest API is read-only, authenticated, returns ids/fingerprints not payloads.

**Resource impact.** Windowed paging keeps memory bounded.

**Testing strategy.** TC-AUD-013, 014, 015, 018.

**Proposed decision.** Full-scope, event-id based reconciliation: every run scans the complete source event-id space and compares with the central set. No MAX(source_seq) watermark, no reliance on sequence order = commit order, no time window for correctness (doc 28).

**Remaining uncertainty.** Window size; who may trigger replay.

## ADR-AUD-15 - Data protection

**Round-2 status:** APPROVED (D-A04)

**Context.** Audit must not become a secret store.

**Existing implementation observations.** security_event stores subject_email and source_ip; checkin_records.detail is free TEXT; payment_provider_events is sanitized (SRC-01,08,11).

**Requirements.** Never store passwords, hashes, tokens, API keys, private keys, reusable QR payloads, DB credentials, needless PII.

**Alternatives.** A) Allowlist per action + key denylist + schema limits. B) Denylist only.

**Tradeoffs.** A is safe by default; costs per-action maintenance.

**Failure modes.** New field leaks a secret; free-text detail leaks.

**Security impact.** Free text limited to controlled reason codes; email not stored (user id used); IP stored only if TL approves.

**Resource impact.** None.

**Testing strategy.** TC-AUD-019 with a corpus of forbidden keys/values.

**Proposed decision.** APPROVED (D-A04): action-specific data minimization; no email or IP by default; allowlist/denylist and consumer re-validation remain. Tamper-evident checkpoints stay DEFERRED (D-A11).

**Remaining uncertainty.** D-A04 (IP address and email retention).

## ADR-AUD-16 - Query architecture

**Round-2 status:** REVISED (namespace /api/admin/audit)

**Context.** Admin Audit Center needs search, detail, timelines, traces.

**Existing implementation observations.** No audit query exists today; B07 added a CheckinHistoryController for admission history (untracked).

**Requirements.** Keyset pagination, bounded filters, stable ordering.

**Alternatives.** A) Direct SQL on audit_events with typed indexes. B) Search engine (excluded).

**Tradeoffs.** A sufficient for expected scale.

**Failure modes.** Deep OFFSET scans; unbounded time ranges.

**Security impact.** ADMIN only; filters validated; no raw SQL.

**Resource impact.** Max page 200; time range cap without resource filter.

**Testing strategy.** TC-AUD-023.

**Proposed decision.** Direct SQL on audit_events, keyset pagination, namespace `/api/admin/audit/**` (consistent with the existing `/api/admin/payments` style; no version segment). Sensitive reads are self-audited (D-A12).

**Remaining uncertainty.** Index set validated by EXPLAIN on realistic data in B14.

## ADR-AUD-17 - Export

**Round-2 status:** APPROVED WITH CONDITIONS (D-A13)

**Context.** Instructor/ops may need an extract.

**Existing implementation observations.** None exists.

**Requirements.** Bounded, integrity-verifiable, itself audited.

**Alternatives.** A) Synchronous capped CSV/NDJSON with count + SHA-256 trailer. B) Async jobs table.

**Tradeoffs.** A avoids a job table; B only if volumes demand.

**Failure modes.** Large export holds DB resources.

**Security impact.** Export is a mandatory audit event; same authz.

**Resource impact.** Row cap (default 50,000) and statement timeout.

**Testing strategy.** TC-AUD-024.

**Proposed decision.** APPROVED WITH CONDITIONS (D-A13): bounded synchronous export (row cap, statement timeout, count + SHA-256 trailer), self-audited. Final limits require a workload measurement (E-04 area); no export job table.

**Remaining uncertainty.** D-A13.

## ADR-AUD-18 - Observability

**Round-2 status:** UNCHANGED

**Context.** Must detect lag, DLT growth, conflicts.

**Existing implementation observations.** Actuator health groups exist in ticketing (application.properties); logs carry correlationId in ticketing only (SRC-22).

**Requirements.** Metrics: ingest rate, lag, duplicates, conflicts, DLT depth, reconciliation gaps, relay backlog at sources.

**Alternatives.** A) Micrometer metrics via existing Actuator. B) New stack.

**Tradeoffs.** A no new dependency beyond what Spring Boot Actuator provides (verify per service).

**Failure modes.** Silent consumer stall.

**Security impact.** Metrics carry no payloads.

**Resource impact.** Small.

**Testing strategy.** Alert rule tests in B14.

**Proposed decision.** A; add correlation filter to identity-service (XA-11).

**Remaining uncertainty.** Whether Micrometer is already on identity's classpath (not verified).

## ADR-AUD-19 - Deployment

**Round-2 status:** REVISED PROPOSAL (existing nginx, /api/admin/audit/**)

**Context.** Third app in compose behind nginx.

**Existing implementation observations.** frontend/nginx.conf proxies /api/user to identity and /api/ to ticketing; no gateway (SRC-27).

**Requirements.** No gateway; minimal shared-contract change.

**Alternatives.** A) New nginx location /api/audit/ . B) API gateway.

**Tradeoffs.** A is one block; B unjustified at 3 services.

**Failure modes.** Ordering: location ^~ /api/audit/ must precede the generic /api/ block.

**Security impact.** Internal manifest endpoints not exposed via nginx.

**Resource impact.** One more container.

**Testing strategy.** Compose config check (docker compose --env-file .env.example config --quiet) at B12.

**Proposed decision.** Reuse the existing frontend/nginx.conf: one `location ^~ /api/admin/audit/` (rate-limited like the others), explicit `location ^~ /internal/ { return 404; }`; no Spring Cloud Gateway (doc 32). Compose/nginx changes remain shared contracts applied at BATCH-12 after approval.

**Remaining uncertainty.** Compose/nginx are shared contracts: approval required.

## ADR-AUD-20 - Clean Architecture

**Round-2 status:** UNCHANGED

**Context.** Project convention is hexagonal-style modules (web / application / domain / infrastructure) in each service.

**Existing implementation observations.** checkin module has application.port and application.service, domain.model, infrastructure.persistence, web (SRC-11).

**Requirements.** Same conventions in the Audit Service; domain independent of Spring/Kafka.

**Alternatives.** A) Module layout identical to existing services. B) Flat package.

**Tradeoffs.** A consistency; slight boilerplate.

**Failure modes.** Business logic leaking into Kafka listener.

**Security impact.** Ports isolate persistence permissions.

**Resource impact.** None.

**Testing strategy.** ArchUnit-style dependency tests only if ArchUnit already exists (not verified; otherwise code review).

**Proposed decision.** A: packages ingest, query, reconciliation each with web/application/domain/infrastructure.

**Remaining uncertainty.** Existing architecture-test tooling unverified.
