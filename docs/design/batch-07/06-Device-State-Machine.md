# 06 - Device State Machine (SOURCE)
States: **ACTIVE, REVOKED** only (`DeviceStatus`). No new state is proposed.

| From | Operation | To | Actor / permission | Preconditions | Tx / audit | Errors |
|---|---|---|---|---|---|---|
| - | register | ACTIVE | ADMIN any event or global; ORGANIZER owned event only | label not blank | @Transactional; created_by/created_at | 403 (organizer w/o event), 404 (not yours), 400 (label>255 -> currently 500) |
| ACTIVE | revoke | REVOKED | ADMIN; ORGANIZER of device event; global device ADMIN only | exists | @Transactional; revoked_at only | 404 not-yours/unknown |
| REVOKED | revoke (retry) | REVOKED | same | - | currently overwrites revoked_at (F7-12) | target: no-op |
| REVOKED | - | ACTIVE | nobody | no endpoint | - | only via F7-01 accident |
| ACTIVE | scan | ACTIVE | device key | - | lastSeen full-row merge (F7-01) | - |

Existing vs missing: registration, revocation, listing, hashed storage, last-seen exist. Missing/unsupported: activation step (devices start ACTIVE; BA does not require one), reassignment, rotation/expiry (replace = revoke + register new), device audit history, offline designation (BATCH-08).
Machine-readable: `docs/qa/batch-07/device-state-transitions.json`.
