# BATCH-08 Phase 05 — authority/sync decision matrix and trust-bundle key rotation

## 1. Sync decision matrix (implemented in OfflineSyncService; verified by Batch08OfflineSyncIT and LIVE-1..4)
`boundary = min(state_changed_at if REVOKED/EXPIRED, lease_not_after)`.

| Authority | Device | Observation vs boundary | Result |
|---|---|---|---|
| ACTIVE | ACTIVE | any | PROVISIONAL_ADMIT goes to the Admission Engine (server clock); other kinds stored as claims (RECORDED) |
| REVOKED / EXPIRED | ACTIVE | clientCheckinAt <= boundary | re-decided by the engine (late delivery is legitimate) |
| REVOKED / EXPIRED | ACTIVE | clientCheckinAt > boundary | not sent to the engine: NOT_AUTHORIZED (admit claims) / RECORDED, reconciliation AFTER_AUTHORITY |
| GRANTED / CLOSED / wrong epoch | any | any | batch refused 403 AUTHORITY_NOT_ACTIVE; nothing stored (audited DENIED) |
| any | REVOKED | any | batch refused 403 DEVICE_REVOKED; queue preserved on the device |
| duplicate delivery | - | - | identical answer from the stored observation; no new row; same key + other fingerprint = CHECKIN_REQUEST_CONFLICT |

A sync only touches `last_contact_at`: it never extends the lease, changes state or reactivates an authority. Lease renewal is the lease endpoint, for an ACTIVE authority only.

Revoked-device recovery: an administrator `POST /designations/{id}/recovery-import` stores the queue as RECOVERED_FOR_REVIEW (never engine-bound, never silently discarded or marked reconciled). Such a designation can be closed only with **E2** (cessation). **E1** needs a closing batch with `close_candidate` (all ACKED, no gaps, no NOT_AUTHORIZED, authority not ACTIVE) and an ACTIVE device, otherwise 400 EVIDENCE_REQUIRED.

## 2. Manual key rotation (D-B08-43, automatic rotation / KMS deferred)
Properties: `ticketing.checkin.offline.bundle-signing-key-path` (PKCS#8 RSA >= 2048, outside the repository, read-only mount, not the QR or JWT key), `bundle-key-id` (explicit, required), `bundle-retiring-keys` (`kid=/path/public.pem`, comma separated). Missing or invalid configuration answers 503 (fail closed).
1. Generate the new key pair and mount it; choose a NEW kid.
2. Put the previous PUBLIC key in `bundle-retiring-keys` under its old kid; deploy. New bundles are signed with the new kid; `activate` and `GET /api/checkin/offline/designations/bundle-keys` list current + retiring keys with RFC 7638 fingerprints.
3. Operators pin the new key by typing the fingerprint read over a separate channel; bundles signed with the old kid still verify while the old key stays pinned.
4. After the longest bundle TTL has passed, remove the retiring entry.
A device never trusts a key carried by a bundle; a wrong fingerprint refuses preparation.

## 3. Known limitations
Offline-ready state is memory-only (reload requires re-preparation online). The AE-OFF-012 recovery event is catalogued but not emitted. Live WebKit offline-admission evidence is missing (F8-24).
