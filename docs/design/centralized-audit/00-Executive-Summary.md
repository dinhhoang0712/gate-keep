# 00 - Executive Summary: Centralized Audit Service (baseline v1.1)

> **Round 2:** direction APPROVED by the Technical Lead; detailed design revised per docs 26-33. Section 'Proposed architecture' below reflects v1.1. Still not implemented.

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## What was asked
Design (research only) a dedicated Centralized Audit Service on PostgreSQL, fed by Kafka through a transactional outbox, append-only and idempotent, serving APP-07 (audit trail, reliable QR check-in, intermittent networks, concurrency/clock-skew/load testing). Target: exactly three backend apps: identity-service, ticketing-platform, audit-service.

## Headline findings (all VERIFIED unless noted)
1. **Audit-like data already exists but is fragmented**: `security_event` and `admin_user_audit` (identity), `payment_dispositions` (append-only trigger), `checkin_records` (append-only only by convention), plus a revoke audit that exists **only as a log line** (RevokeDeviceApplicationService). See doc 01.
2. **The current outbox cannot be the durable audit source**: `OutboxCleanupJob` deletes published rows after 7 days and `published_at` only proves broker acknowledgement. A dedicated, append-only **source ledger** in each producing service is required (doc 08, ADR-AUD-05).
3. **The shared Kafka error handler would send valid audit events to the DLT during a database outage >30 s** (KafkaConsumerConfig). The audit consumer needs its own handler (ADR-AUD-13).
4. **Correlation ids exist only in ticketing-platform** and only in logs/response headers; identity-service has no filter and outbox rows carry no correlation/actor fields (doc 01).
5. **No offline structures exist in code**; B08 is design-only (M8-1..M8-6). Offline audit is therefore a *contract* to align, not an integration to build now (doc 15).
6. **Existing Docker volumes will not pick up a new database from `docker/postgres/init.sql`** (runs on empty data directories only); the compose healthcheck counts exactly two databases. Both are shared contracts.

## Proposed architecture in one paragraph (v1.1)
Each source writes an immutable, fingerprinted `audit_source_event` and a mutable `audit_delivery_state` **inside the business transaction** (or `REQUIRES_NEW` for denied/failed operations). A lease-based relay publishes with no database lock held during Kafka I/O to source-specific topics. The Audit Service consumes at-least-once, classifies failures (transient errors never reach the DLT) and inserts idempotently with fingerprint checks; conflicts are recorded, never overwritten. Reconciliation is a full-scope event-id set difference (no sequence watermark, no time window); missing events are pulled from the ledgers; nothing is ever deleted automatically. Reads: ADMIN-only keyset API under `/api/admin/audit/**` behind the existing nginx; no gateway.

## What is NOT claimed
No global ordering, no end-to-end exactly-once, no protection against a database superuser (tamper-evident checkpoints are an optional DEFERRED extension), no measured performance numbers (all sizing is formula + stated assumption).

## Decisions (round 2)
9 APPROVED, 1 APPROVED_WITH_CONDITIONS, 1 DEFERRED, 7 OPEN - see doc 23. Remaining blockers and experiments: docs 26 and 33.

## Gate
This phase stops at the Technical Lead design review. No source, migration, topic, dependency or runtime change was made. Machine-readable evidence is under `docs/qa/centralized-audit/`.
