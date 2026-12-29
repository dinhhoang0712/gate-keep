# 02 - Architecture Overview

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Context
```
 Browser/Scanner --nginx--> identity-service ----+
        |                   ticketing-platform --+--(ledger + relay)--> Kafka audit.events.<source>.v1 --> audit-service --> PostgreSQL audit_service
        +--/api/admin/audit/--------------------------------------------------------^ (ADMIN read API)       ^
                                      source manifest API (read-only, authenticated) <--- reconciliation
```
## Components
| Component | Responsibility | Owner |
|---|---|---|
| Source ledger `audit_source_event` (in identity DB and ticketing DB) | Durable, append-only, atomic with business tx; carries `source_seq` | source service |
| Ledger relay | Publish unpublished rows; mark `published_at` after ack | source service |
| Source manifest API | Paged `(seq, eventId, fingerprint, publishedAt)` and single-event fetch | source service |
| Audit consumer | Validate, sanitize, idempotent insert, failure recording | audit-service |
| Reconciliation | Compare manifests with `audit_events`; ingest gaps via same path | audit-service |
| Query API | Search, detail, timelines, trace, failures, reconciliation status, replay, export | audit-service |

## Principles
1. Business transaction never waits for Audit Service or Kafka.
2. Ledger is the source of truth for *what should exist*; `audit_events` is the central copy.
3. Kafka success is not proof of central storage; reconciliation is.
4. Audit never feeds ticketing decisions.
5. Authoritative admission data stays in `checkin_records`; audit holds references and decision facts (doc 15).
6. Clean Architecture per module, same package conventions as existing services (ADR-AUD-20).

## Service-internal modules (audit-service)
`ingest` (listener, validator, repository), `query` (controllers, use cases), `reconciliation` (scheduler, source clients), `shared` (envelope, canonicalization). Each: `web / application / domain / infrastructure`.

## Out of scope / rejected
ClickHouse, Elasticsearch, MongoDB, Redis, RabbitMQ, CDC, API gateway, splitting ticketing modules, cross-database FKs, direct source-DB reads.
