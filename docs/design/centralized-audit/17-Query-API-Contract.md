# 17 - Query API Contract (baseline v1.1, PROPOSED)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Namespace `/api/admin/audit/**` (existing style: `/api/admin/payments`; no version segment). Routed by the existing nginx (doc 32). Authentication: Bearer JWT validated via identity's JWKS. Authorization: **ADMIN only** in the MVP (D-A05 OPEN); the Audit Service is never an authorization source for ticketing decisions; reads are eventually consistent (`asOf` per source in every response).

| Endpoint | Purpose | Self-audited (D-A12) |
|---|---|---|
| `GET /api/admin/audit/events` | search; filters: `from`,`to` (required unless resource/correlation/actor given), `domain`,`action`,`outcome`,`actorId`,`resourceType`,`resourceId`,`scopeEventId`,`correlationId`,`sourceService` | no (metric) |
| `GET /api/admin/audit/events/{eventId}` | detail incl. before/after, fingerprint, origin | **yes** |
| `GET /api/admin/audit/resources/{type}/{id}/timeline` | resource timeline | no |
| `GET /api/admin/audit/actors/{id}/timeline` | actor timeline | no |
| `GET /api/admin/audit/correlations/{correlationId}` | cross-service trace | **yes** |
| `GET /api/admin/audit/ingestion-failures` | failures (sanitized) | no |
| `GET /api/admin/audit/reconciliation/runs`, `/items` | status, discrepancies | no |
| `POST /api/admin/audit/replay` | controlled replay (<=1000 ids) | **yes (mandatory)** |
| `GET /api/admin/audit/export` | bounded synchronous export | **yes (mandatory)** |

## Pagination and limits
Keyset only: `limit` default 50, max 200, opaque `cursor` over `(occurredAt, eventId)`; stable under concurrent inserts; no OFFSET. Search without resource/correlation/actor filter must span <= 31 days; statement timeout 5 s.
**Export (D-A13 APPROVED_WITH_CONDITIONS):** synchronous, row cap (proposal 50,000), statement timeout, NDJSON/CSV with `count` and SHA-256 trailer over the canonical rows, one export per admin at a time, nginx `proxy_read_timeout 60s`. The cap and timeout are placeholders: **final limits require a workload justification (E-04 and a measurement of realistic result sizes)** before implementation. No export job table.

## Errors (problem+json style; field names aligned with docs/api at BATCH-12)
400 invalid filter/cursor/limit/range; 401; 403 not ADMIN; 404 unknown id; 409 replay already running; 422 replay range exceeds bound; 503 database unavailable (no partial data). Errors never echo filter values.

## Not provided
Any write to `audit_events` via API; reading source databases; update/delete of events.

## Implementation status (WP12-08, 2026-12-16)

Implemented in `backend/audit-service` (packages `query`, `security`), uncommitted, awaiting Technical Lead acceptance. Differences from this baseline, all deliberate and reported in `phase09-wp1208-query-export-report-vi.md`:

- Authority: JWT signature via Identity JWKS, but the ADMIN decision comes from Identity `POST /internal/v1/authority/check` on every request (uncached, fail closed: 401/403 -> 403, otherwise 503). A stale `roles` claim never grants access; the `uid` claim is never used as the actor id.
- Replay is `POST /api/admin/audit/replay` with `{"eventIds":[...<=1000]}`; only events with an OPEN `MISSING_IN_CENTRAL` item are eligible. There is no resolve/close/acknowledge endpoint (no destructive resolution). A review/acknowledgement workflow is NOT implemented.
- Self events (AUDIT_SENSITIVE_READ, AUDIT_REPLAY_REQUESTED, AUDIT_EXPORT_CREATED) carry no payload fields because the approved allowlist has none; row count and filters are therefore not stored (contract change required to add them).
- Export cap `audit.query.export-max-rows` (default 10000) is a placeholder pending workload justification; over cap -> 422, never truncated.
- Unanchored searches require `from`/`to` (<= 31 days); `asOf.completeness` is always `NOT_ASSERTED`.
- Migration `V3__audit_query_support.sql` (sequence + indexes) is NOT applied to any shared Development database.
