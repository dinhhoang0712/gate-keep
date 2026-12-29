# WP12-12 — Historical audit migration: source classification, tool and runbook

Status: implemented and verified on isolated PostgreSQL (see `docs/qa/centralized-audit/phase11/`). **Nothing has been run against shared Development.**

## 1. Principle

A historical row becomes an audit event only when the legacy table itself proves the fact: *what happened, to which resource, when, and (if recorded) by whom and with which outcome*. Business tables are not audit logs. The importer therefore (a) reads legacy tables, never changes them, (b) writes into the **source ledger of the service that owns the table** (so the existing relay → authenticated Kafka → central store → reconciliation → replay path carries it, with no second write path into the central store), (c) states what is unknown instead of inventing it.

## 2. Classification of every historical source

| Source (service) | Class | Decision and reason |
|---|---|---|
| `admin_user_audit` (identity) | **MIGRATE_HISTORICAL_AUDIT** | `STATUS` → ACCOUNT_STATUS_CHANGED (before/after status), `ROLES` → ROLE_CHANGED (before/after role set parsed from the legacy `Set.toString()`). The table stores an **e-mail**, not an account id → actor is stated `USER` with null id and `actor_state=UNKNOWN_LEGACY_ACTOR`. Optional `audit.backfill.resolve-actor-by-email` (default **false**) resolves a unique current account and labels it `INFERRED_FROM_EMAIL_UNVERIFIED`. Other `action` values and incomplete rows are excluded and counted. |
| `security_event` (identity) | **MIGRATE_HISTORICAL_AUDIT** | `ACCOUNT_LOCKOUT` → ACCOUNT_LOCKED, `FINAL_ADMIN_PASSWORD_THROTTLE` → ADMIN_PASSWORD_THROTTLED, actor SYSTEM (`SYSTEM_BY_POLICY`). `failed_attempts`, `throttle_seconds`, `sessions_revoked` and the prior status are **not** in the row and are not written. Other event types (not catalog actions) and rows without subject are excluded and counted by type. |
| `checkin_records` (ticketing) | **IMPORT_VERIFIABLE_AUDIT_PROJECTION** + retained | One admission event per record, **same deterministic id as the live path** (`AuditIds.transition("CHECKIN_RECORD", id, "ADMISSION")`), actor = device when recorded, UNAUTHENTICATED for DEVICE_NOT_FOUND/DEVICE_REVOKED (as live). The table stays authoritative (anti-replay, dashboards). |
| `payment_dispositions` (ticketing) | **IMPORT_VERIFIABLE_AUDIT_PROJECTION** + retained | SYSTEM_OPENED/ACKNOWLEDGE/SYSTEM_CLOSED reuse the live deterministic ids; human dispositions get a historical id unless a live event already links the row. Legacy `actor` is an e-mail → unknown; SYSTEM rows are SYSTEM. Reason text and evidence reference are **not** copied. |
| `checkin_devices` (ticketing) | **IMPORT_VERIFIABLE_AUDIT_PROJECTION** + retained | DEVICE_REGISTERED (creator is an e-mail → unknown) and DEVICE_REVOKED (actor only when `revoked_by_user_id` was recorded). Same deterministic ids as the live path. |
| `payment_financial_cases` (ticketing) | **RETAIN_AS_AUTHORITATIVE_BUSINESS_DATA** | Case state is business data; its opening is represented by the SYSTEM_OPENED disposition, so no separate event. |
| `payment_provider_events` (ticketing) | **RETAIN_AS_AUTHORITATIVE_BUSINESS_DATA** | Sanitized provider observations (no actor, no catalog action). Operational/financial evidence, not an audit fact. |
| `voided_tickets` (ticketing) | **RETAIN_FOR_OPERATIONAL_DEPENDENCY** | Local read model of ticket-voided events used by check-in; no actor. |
| `outbox_events` (both) | **RETAIN_FOR_OPERATIONAL_DEPENDENCY** | Domain messaging, not audit. |
| `audit_source_event` / `audit_delivery_state` (both) | **RETAIN** | The live source ledger; the importer appends to it. |
| `payment_requests`, `tickets`, `events`, `users` … | **EXCLUDE_WITH_JUSTIFICATION** | Business state. Their *transitions* are audited live; before the ledger existed there is no durable evidence of actor/outcome, so nothing is fabricated. |

Not importable by design (documented, not hidden): who changed a role/status before the ledger existed is only recoverable from the retained `actor_email` column; historical LOGIN / registration / reservation / ticket events never had a durable audit row.

## 3. Event shape of an imported fact

* `occurredAt` = the legacy timestamp (`admin_user_audit`/`security_event` are `TIMESTAMP` without zone → interpreted in `audit.backfill.source-timezone`, **default UTC, recorded in the manifest; confirm it for the target database in the preflight**).
* `metadata.legacy_source`, `metadata.legacy_id` (record identity), `metadata.historical_import=HISTORICAL_V1`, `metadata.actor_state` ∈ {`UNKNOWN_LEGACY_ACTOR`, `SYSTEM_BY_POLICY`, `DEVICE_RECORDED`, `UNAUTHENTICATED_BY_OUTCOME`, `RECORDED_IDENTIFIER`, `INFERRED_FROM_EMAIL_UNVERIFIED`}.
* Outcome: SUCCESS for rows that only ever recorded successful changes; the recorded admission outcome for check-in records.
* Event id: live deterministic id when the live path has one, otherwise `UUID v3("historical|service|table|legacyId")`. Fingerprint and contract verification are the normal recorder's; the **central store marks these events `origin=IMPORTED`** (fixed in this batch: it was always `LIVE`).

## 4. Tool

`IdentityHistoricalBackfill` / `TicketingHistoricalBackfill` run inside the owning service (its runtime DB role: SELECT on legacy tables, INSERT on the ledger — no new privilege). `HistoricalBackfillRunner` is inert unless `audit.backfill.mode` is set (`AUDIT_BACKFILL_MODE`).

| Mode | Effect |
|---|---|
| `dry-run` | builds and contract-verifies every envelope, looks ids up, writes nothing, consumes no sequence value; prints the manifest |
| `execute` | inserts; one short transaction per event; idempotent (`ALREADY_PRESENT`), resumable after any interruption; `CONFLICT` (same id, different fact) is never overwritten and fails the exit code |
| `verify` | dry-run that exits non-zero while anything is still `WOULD_INSERT` or `CONFLICT` |

Parameters: `AUDIT_BACKFILL_SOURCE_TIMEZONE`, `AUDIT_BACKFILL_BATCH_SIZE`, `AUDIT_BACKFILL_LIMIT` (staged runs), `AUDIT_BACKFILL_MANIFEST_PATH`, `AUDIT_BACKFILL_EXIT_AFTER` (default true). Run it as a one-shot container with `SPRING_MAIN_WEB_APPLICATION_TYPE=none` and **`AUDIT_RELAY_ENABLED=false`** so nothing is published before the manifest is accepted.

Manifest: per legacy source `scanned`, `eligible`, `WOULD_INSERT|INSERTED|ALREADY_PRESENT|ALREADY_PRESENT_LINKED_LIVE|CONFLICT`, every `excluded:<reason>` and `excludedType:<type>`, plus a SHA-256 over the sorted eligible event ids so a dry-run and the execution can be compared exactly.

## 5. Safety and rollback boundaries

1. Before `execute`: nothing changed; stop freely.
2. During `execute` with the relay disabled: the ledger is append-only by design, so a wrong run (for example a wrong time zone) is **not undone by deleting rows**. Recovery = restore the pre-import backup of that service database (rehearsed: C6) and repeat with correct parameters. Therefore: backup first, dry-run reviewed and signed off, execute.
3. After the relay is enabled: events are in Kafka and the central store; correction needs the restore *and* a controlled central clean-up decision (explicit Project Owner authorization; not automated).
4. The legacy tables are never modified and are retained.

## Addendum (BATCH-12B closure, TL rulings 1, 2, 6)

### Source time zone is evidence, not an assumption
- `admin_user_audit.created_at` and `security_event.created_at` are `TIMESTAMP` (no zone). The writers store `Timestamp.from(Instant.now())` through
  JDBC (the wall time of the identity JVM's default zone) and the column default uses the PostgreSQL session zone, so the zone is a property of
  how the process ran, not of the schema.
- Default is now `audit.backfill.source-timezone=AUTO`: the tool derives the offset from **reference records** (legacy rows that a live event
  links to: legacy wall time minus the live event's true instant, rounded to quarter hours) and accepts it only when every pair agrees.
  Otherwise the zone is `UNRESOLVED_NO_REFERENCE_RECORDS` / `UNRESOLVED_CONFLICTING_REFERENCE_RECORDS` and the rows are **excluded**
  (`excluded:TIMEZONE_UNRESOLVED`), never converted on a guess. An explicit zone is recorded as `OPERATOR_CONFIRMED`. The manifest carries
  `sourceTimezone`, `timezoneBasis`, `timezoneEvidencePairs`. `verify` exits non-zero while rows remain unresolved.
- Tests: `withoutAVerifiedTimeZoneTheTimestampsAreNeverConvertedOnAGuess`, `theTimeZoneIsDerivedFromReferenceRecordsWhenALiveEventLinksALegacyRow`
  (UTC+7 wall time recovered as `+07:00`; legacy 12:00 imported as 05:00Z).
- Ticketing sources are instants (`TIMESTAMPTZ`) and need no zone.
- Limitation: a derived fixed offset is exact for one era; a process that crossed a DST change needs an explicit, owner-confirmed zone. Not applicable to UTC or Vietnam time.

### Actor
`UNKNOWN_LEGACY_ACTOR` is an explicit provenance state: `actor.type=USER`, `actor.id` NULL, `roleSource=NONE` (contract-compatible, no enum change). No UUID
is derived from an e-mail; `resolve-actor-by-email` stays off by default and, when an operator enables it, marks the result `INFERRED_FROM_EMAIL_UNVERIFIED`.

### `origin=IMPORTED` is set only through the trusted import path
- Source side: the live recorders (`IdentityAuditRecorder.store`, `JdbcAuditRecorder.store`) refuse any fact whose metadata contains
  `historical_import`; only `recordHistorical` (used by the importers) can produce it. Test: `theLivePathRefusesToStampTheHistoricalMarker…`.
- Central side: `HistoricalImport.isTrustedImport(sourceService, metadata)` requires the exact marker `HISTORICAL_V1`, a `legacy_id`, and a
  `legacy_source` that the claimed source service's importer actually reads (identity: admin_user_audit, security_event; ticketing:
  checkin_records, payment_dispositions, checkin_devices). A metadata block that claims the marker but fails this is **quarantined**
  (`INVALID_SCHEMA / UNTRUSTED_HISTORICAL_MARKER`), never stored as LIVE or IMPORTED. Test in `IngestionProcessorIT` (three forged variants → none stored).
