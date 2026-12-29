# 15 - API Contract Proposal (additive; routes below are PROPOSALS, existing contracts unchanged)

Shared contracts (AGENTS.md): no existing route, DTO or event name is altered. New routes need Technical Lead approval (D-B08-04). Auth conventions follow `SecurityConfig` (JWT roles for management, `X-Device-Key` for devices). New paths require explicit matcher entries and a `RateLimitFilter` rule (the current rule matches only `/api/checkin` and `/api/checkin/batch`, WIP `RateLimitFilter.java:114-125`).

| # | Route | Auth | Purpose |
|---|---|---|---|
| 1 | `POST /api/checkin/events/{eventId}/offline-designation` body `{deviceId}` | ADMIN or event ORGANIZER (`ManagementAccess`), not-yours = 404 | designate (AC-CHK-01-07) |
| 2 | `GET /api/checkin/events/{eventId}/offline-designation` | same | current + history, `offlineUncertain`, watermark, last sync |
| 3 | `POST /api/checkin/events/{eventId}/offline-designation/{designationId}/terminate` | same | ACTIVE -> TERMINATING (idempotent) |
| 4 | `POST .../{designationId}/cessation` body `{reason, evidenceRef, acknowledgeResidualRisk:true}` | **ADMIN only** | CLOSED_CESSATION (controlled procedure) |
| 5 | `POST /api/checkin/device/offline/provision` body `{cnf?}` | `X-Device-Key` | certificate + snapshot + JWKS |
| 6 | `POST /api/checkin/offline/sync` | `X-Device-Key` | doc 10 envelope |
| 7 | `GET /api/checkin/device/session` (existing WIP) | `X-Device-Key` | **additive** `offline:{designated,state,certExp,mustRefresh,uncertainFlag}` |
| 8 | `GET /api/checkin/events/{eventId}/records` (existing WIP) | JWT | **additive** `source`, `offlineSeq` fields |
| 9 | `GET /.well-known/jwks.json` (existing) | public | **additive** second key (`offline-cert-key-1`); old consumers ignore unknown keys; the existing client picks by `kid` |

## Representative shapes
Designate -> `201 {designationId, eventId, deviceId, state:"ACTIVE", designatedAt, designatedBy}`.
Errors: `409 OFFLINE_AUTHORITY_EXISTS` (AC-CHK-01-06), `409 OFFLINE_AUTHORITY_NOT_CLOSED` (AC-CHK-06-06), `409 OFFLINE_DEVICE_NOT_ELIGIBLE` (revoked, global, other event, not ACTIVE), `404` (event/device not manageable), `403`/`401` per existing handler. Error body shape = existing `ErrorResponse(status, code, message)`.
Provision -> `200 {certificate:"<JWS>", snapshot:{version,at,eventStatus,eventEndsAt,deniedCount,denied:"<base64 bytes>",usedCounts:{}, hash}, jwks:{keys:[...]}, serverTime}`; refusal -> `200 {status:"REFUSED", reason:"OFFLINE_NOT_DESIGNATED|OFFLINE_AUTHORITY_TERMINATING|EVENT_CANCELLED|EVENT_NOT_ACTIVE|DEVICE_REVOKED"}` (structured, same philosophy as scan outcomes: a refusal is an answer, not an HTTP failure). `401 DEVICE_NOT_AUTHORIZED` for unknown key as in the WIP session endpoint.
Sync request/response and per-item error vocabulary: doc 10 (`CHECKIN_REQUEST_CONFLICT`, `TEMPORARY_FAILURE` reuse the BATCH-07 WIP envelope, plus `OFFLINE_SEQ_CONFLICT`, `OFFLINE_NOT_DESIGNATED` notice).

## Compatibility and security
- Online scanners continue to use `/api/checkin` unchanged; if D-B08-04 option B is chosen routes 5-6 collapse into additive fields.
- No endpoint returns a QR payload, device key or hash. History responses never include `qrPayload`.
- CORS/proxy: nginx location blocks need the new `/api/checkin/...` paths (existing `location ^~ /api/...` for ticketing to be verified in Phase 02; `nginx.conf` not edited here).
- Rate limiting: designation/management paths per user; device paths per key hash + IP; sync counts one request (max 500 items) - interplay with `checkin-device-per-window` (default 300) must be sized for NFR-06 (100 queued scans) - OI-B08-05.
- Documentation to update with implementation: `docs/api/ticketing-platform.md`, `docs/business-flows.md`, `docs/architecture.md` (they still describe the old automatic-offline flow).
