# 04 - Offline Authorization Lifecycle (PROPOSAL)

Goal: satisfy FR-CHK-06 / AC-CHK-01-06/07 without ever implying that the server can reach a disconnected device.

## Entities
- **Device** (existing): `ACTIVE | REVOKED`, optional `event_id`.
- **Offline designation** (new): one row per (event, device) grant. States below. Holds `designated_by`, `designated_at`, `terminated_at/reason`, `closure_kind/closed_at`.
- **Certificate** (new, doc 05): short-lived, server-signed statement that *this designation* may admit provisionally until `notAfter`. Many per designation (rolling refresh).
- **Closure evidence** (new): closing-sync record or controlled cessation record.

## Designation state machine
| From | Operation | To | Notes |
|---|---|---|---|
| (none) | designate (Organizer/Admin, online) | ACTIVE | Preconditions: device ACTIVE, `device.event_id = event`, no designation of the event in ACTIVE/TERMINATING. Else **409** `OFFLINE_AUTHORITY_EXISTS` (ACTIVE) or `OFFLINE_AUTHORITY_NOT_CLOSED` (TERMINATING) - AC-CHK-01-06 / 06-06 |
| ACTIVE | revoke device / explicit terminate / replacement request accepted only after closure (so not a trigger) | TERMINATING | Certificates stop being *issued*; existing ones cannot be recalled. Event cancellation or end does **not** change the state (no scheduler): it only makes certificate issuance refuse (`EVENT_CANCELLED`/`EVENT_NOT_ACTIVE`); closure evidence is still required |
| TERMINATING | closing sync accepted (contiguous watermark, queue-empty declaration) | CLOSED_SYNCED | closure evidence = sync batch row |
| TERMINATING | controlled cessation record by ADMIN (reason, evidence reference, residual-risk acknowledgement) | CLOSED_CESSATION | "controlled documented procedure" of PD-04; audited |
| ACTIVE | closing sync with explicit "release authority" | CLOSED_SYNCED | Voluntary handover through the server, device online |
| CLOSED_* | any | - | terminal; never reopened (new designation = new row) |

Revocation of the device **never** sets a CLOSED state (DR-05). A device whose designation is TERMINATING keeps its pending queue; it is simply not authorised to continue.

## Rules by topic
| Topic | Rule |
|---|---|
| One authority per event | Partial unique index on `(event_id) WHERE state IN ('ACTIVE','TERMINATING')`. Application pre-check gives the 409, the index is the guarantee |
| Authorized administrative designation | `POST /api/checkin/events/{eventId}/offline-designation` uses the same `ManagementAccess.assertCanManage` as device management (organizer owner or ADMIN; not-yours = 404). A **global** device (event null) cannot be designated (D-B07-11: no offline authority) |
| Active device requirement | designation requires `status=ACTIVE` at commit (L7 FOR SHARE or stronger, doc 13); revoke after designation moves it to TERMINATING in the same transaction |
| Event scope | certificate and snapshot name exactly one `eventId`; scan of another event => local `WRONG_EVENT` reason, never provisional |
| Certificate issuance | only to the designated device authenticated by its API key, only while designation ACTIVE, event PUBLISHED and not ended; designation alone does not authorise offline use until a certificate + snapshot were actually fetched (AC-CHK-01-07 "provisioned before") |
| Certificate expiration | `notAfter = min(issued + maxOfflineWindow, event.endsAt)`; expiry only stops *local* provisional admission; server state unchanged (not closure) |
| Device revocation | server rejects all later submissions (`DEVICE_REVOKED`, FR-CHK-03). A disconnected device keeps its certificate until `notAfter` and **can still admit provisionally** - this is the documented residual risk; mitigations = short `notAfter`, online re-check on every contact, closure by evidence only |
| Device replacement | new device registered online-only. Designation allowed only when the old designation is CLOSED_*. Otherwise 409 `OFFLINE_AUTHORITY_NOT_CLOSED`; replacement keeps working **online**. No offline handover |
| Authority termination | explicit `POST .../terminate` (Organizer/Admin) => TERMINATING, same closure rules; device revoke does it implicitly in the same transaction |
| Authoritative sync closure | see doc 10 (watermark + closing batch). Without it the designation stays TERMINATING indefinitely and D-15 stays in force |
| Historical offline authorization | designations/certificates are append-only history; reports can list "who held authority when". Closed designations never re-block D-15 |
| Unresolved offline usage | any designation in ACTIVE/TERMINATING, any legacy event-scoped device without closure record => `offlineUncertain(event)=true` (doc 12) |
| Online-only operation | event without ACTIVE designation, or any non-designated device: server-confirmed admission only (current B07 behaviour). The scanner shows "Chỉ soát vé trực tuyến" |

## What the system must never claim
- That revocation reached a disconnected scanner.
- That an expired certificate means the device uploaded everything.
- That the absence of ACCEPTED rows proves no one was admitted offline.

## Legacy devices (pre-B08)
All existing event-scoped devices could (at HEAD) admit offline with no designation (F8-01). They have no designation row; they stay `LEGACY_UNRESOLVED` for D-15 until an Admin cessation record or a closing sync (legacy client cannot send one) exists. Migration must not auto-close them (doc 14).
