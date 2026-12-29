# 25 - BATCH-08 handoff (nothing of BATCH-08 was started)

Kept for BATCH-08 and deliberately inert in the web scanner: `src/services/checkinStore.js` (IndexedDB `gate-keep-checkin`), `checkinCrypto.verifyOffline`, `refreshCertificate`/JWKS usage patterns, `checkinPwa.js`, `public/checkin-sw.js`/`checkin.webmanifest`. Old pending scans stored by the pre-BATCH-07 portal are not read or submitted any more.

Contract points BATCH-08 must honour:
* `POST /api/checkin/batch` is position-preserving with per-item `error` (`CHECKIN_REQUEST_CONFLICT`, `TEMPORARY_FAILURE`); an offline client must treat both as "not confirmed".
* Identity of a scan = `(idempotencyKey, deviceId, SHA-256 of "v1\n"+deviceId+"\n"+qrPayload+"\n"+clientCheckinAt(micros))`; offline replays must keep `clientCheckinAt` byte-stable.
* Global devices: no offline authority (D-15 comment in `TicketUsageAdapter`).
* Server order of checks is fixed (device > event > ticket > window > status > holds > entries); an offline decision may never be shown as ACCEPTED without server confirmation.
* Open obligations that remain BATCH-08 or later: AC-CHK-01-06/07 (offline), FR-CHK-06/07, durable `revoked_by`, broader abuse controls (BATCH-14), historical anomaly cleanup (BATCH-12: 274 + 52 voided rows without a ticket, 8 orphan check-in rows - preserved untouched).

## Final-closure dependency classification (2026-12-16)
| Dependency for BATCH-08 | Status |
|---|---|
| Online admission semantics, server check order, entry numbering | VERIFIED |
| Idempotency contract (global key; replay = same device + same fingerprint; conflict 409; revoked/unknown devices own no key) | VERIFIED |
| Lock order L0→A→G→L1→L2→L5→L3→L4→L6→L7 and deterministic race tests | VERIFIED (tested pairs only) |
| Financial invariants (holds, claim states CLAIMED…UNCONFIRMED, D-15 conservative `usageEstablishable`) | VERIFIED |
| Device lifecycle + durable revocation actor (V20/V21) and audit events | VERIFIED on Testcontainers; Dev DB migration NOT applied |
| QR verification online | VERIFIED; offline verification, designation, per-device sync watermark | READY_FOR_IMPLEMENTATION (inputs defined, nothing built) |
| Audit obligations: offline-synced scans must emit admission events through the same `checkin_records` insert path | READY_FOR_IMPLEMENTATION; coordinate with SESSION-AUDIT |
| Real-camera / second-device acceptance | DEFERRED (hardware) |
| Migration numbering after V23 | BLOCKED on coordination (V24+ must be agreed with SESSION-AUDIT) |
Stable actor identity: user = `revoked_by_user_id` UUID (+ email subject); device = device UUID; unauthenticated = no actor. Known limitations: legacy revoked rows have unknown actor; offline not implemented.
