# 14 - API Contract Delta (all items PROPOSED; contracts are shared and need approval)
| Change | Type | Notes |
|---|---|---|
| `POST /api/checkin` & `/batch`: new outcomes EVENT_CANCELLED, EVENT_NOT_ACTIVE | additive enum values | BA-defined; D-B07-02; stats must treat as rejected |
| `POST /api/checkin`: **409 CHECKIN_REQUEST_CONFLICT** | new error | no ticketId/outcome in body |
| `/batch`: per-item protocol error object | response shape | position-preserving |
| `GET /api/checkin/events/{eventId}/records` (paged, filter outcome/device/date) | new read endpoint | D-B07-07; manage-access; no qrPayload |
| `POST /api/checkin/devices`: 400 for label >255 | validation | no shape change |
| Revoke retry returns unchanged resource | behaviour | no shape change |
No route removed; no auth model change; request DTO unchanged (device identity still derived from key).

---
## Phase 02 - implemented contract (supersedes the "PROPOSED" wording above)
| Route | Change as implemented | Notes |
|---|---|---|
| `POST /api/checkin`, `POST /api/checkin/batch` | outcomes `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE` added | `TICKET_VOIDED` = void/refund/transfer/not-ISSUED; unknown ticket statuses are rejected (allow-list ISSUED) |
| `POST /api/checkin` | **409** `CHECKIN_REQUEST_CONFLICT` | same identifier from another authenticated device, or from the same device with a different QR/`clientCheckinAt`; body has no ticket id/outcome. Same device + same payload = prior result (replay, no new row). |
| `POST /api/checkin` | `qrPayload` max 4096 chars (400 beyond) | blank still 400 |
| `POST /api/checkin/batch` | per-item `error` (`CHECKIN_REQUEST_CONFLICT`, `TEMPORARY_FAILURE`) | item order preserved; a bad item never fails the batch |
| `GET /api/checkin/events/{eventId}/records` | new | ADMIN or owning ORGANIZER (not yours = 404, USER = 403, anonymous = 401); filters `outcome, deviceId, from, to, page, size` (size capped at 100); rows: id, ticketId, eventId, deviceId, deviceLabel, outcome, entryNo, serverReceivedAt, detail; **no QR, no holder name/e-mail** |
| `GET /api/checkin/device/session` | new, `X-Device-Key` | 200 `{deviceId,label,status,eventId,eventName,eventStatus,lastSeenAt}`; 401 `{code:DEVICE_NOT_AUTHORIZED}` for missing/unknown/revoked; never echoes the key |
| `GET /api/checkin/device/records?limit=` | new, `X-Device-Key` | the calling device's own recent attempts (limit <= 50) |
| `POST /api/checkin/devices` | label max 255, not blank | 400 otherwise |
| `PATCH /api/checkin/devices/{id}/revoke` | atomic; retry returns the original `revokedAt` | ORGANIZER only for own-event devices; global = ADMIN (others get 404) |
| Rate limit | `ticketing.rate-limit.checkin-device-per-window` (300) and `checkin-ip-per-window` (1500) | 429 + `Retry-After`, code `RATE_LIMITED`; also covers the two device GET routes; key is hashed |
| `SecurityConfig` / `CurrentAuthorityFilter` | records route added to both | found by the existing guard test `EventAuthorityRoutesTest` |
