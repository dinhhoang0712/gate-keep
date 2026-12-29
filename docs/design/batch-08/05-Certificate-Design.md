# 05 - Offline Authorization Certificate and Admission Snapshot (PROPOSAL)

Persistent offline credentials need Technical Lead approval (instruction 9): **D-B08-05**. Nothing below is approved.

## Components delivered to a designated device (one authenticated call, doc 15)
1. **Certificate (JWS, RS256)** signed by a *dedicated* key (recommended, D-B08-06) - not the ticket QR signing key (domain separation; avoids cross-protocol signing-oracle reasoning). Published in the existing JWKS as a second key with its own `kid` (`offline-cert-key-1`); the existing client already selects keys by `kid`, the server `TicketQrVerifier` uses its own key provider and is unaffected.
2. **Admission snapshot** (signed, either inside the JWS or detached with a hash in the certificate).

Certificate claims (all required):
| Claim | Meaning |
|---|---|
| `typ` | `gate-keep-offline-cert` (prevents confusion with other tokens) |
| `ver` | certificate format version (1) |
| `cid` | certificate UUID (unique, audit key) |
| `did`, `eid`, `dsg` | device UUID, event UUID, designation UUID |
| `iat`, `nbf`, `exp` | server issue time, not-before, not-after (epoch s) |
| `st` | server time at issue (client clock sanity baseline) |
| `qk` | accepted QR key ids (list), e.g. `["ticket-service-key-1"]` |
| `snap` | `{v, hash(SHA-256 of canonical snapshot), count, at}` |
| `cnf` | optional proof-of-possession: SHA-256 thumbprint of a device-generated public key (decision D-B08-07) |
| `mx` | max provisional entries per ticket honoured locally = claims `me` of the QR (informational) |

Never present: private keys, device API key or hash, buyer name/email, QR payloads, payment data.

## Snapshot (what the device must know to refuse safely)
| Field | Purpose |
|---|---|
| `eventStatus`, `eventEndsAt`, `snapshotAt` | known cancellation / end (AC-CHK-06-07); local refusal when not PUBLISHED |
| `denied[]` | ticket ids of the event that are **not admissible at `snapshotAt`**: in `voided_tickets` (void, refund hold/claim, transfer-void) or `tickets.status <> 'ISSUED'` or payment REFUNDED, or already holding ACCEPTED entries == `me` (server-known fully used). 16 bytes/id (binary) or UUID text; size bound **D-B08-08** (e.g. 50k ids ~ 0.8-1.8 MB) |
| `usedCounts` | optional: server-known accepted entries per multi-entry ticket (so the local counter starts correct) |
| `watermark` | server-side per-device acknowledged sequence at snapshot time (doc 10) |

Why a deny-list and not an allow-list: tickets issued, transferred-in or re-issued after the snapshot have **new ids** (transfer creates a new ticket id/QR, PD-06) and would be wrongly refused with an allow-list. The cost is fail-open for post-snapshot voids; bounded by D-15 (voluntary refund/transfer/void blocked once the window opened, doc 12) and by the staleness limit.

## Issuance rules
- Only `POST /api/checkin/device/offline/provision` with a valid ACTIVE device key **and** an ACTIVE designation of that exact device.
- Refused (structured 200/409, no certificate): device REVOKED, designation missing/TERMINATING/CLOSED, event CANCELLED/not PUBLISHED/ended (`EVENT_CANCELLED` / `EVENT_NOT_ACTIVE`), global device.
- Re-issue (refresh) replaces `exp`; the previous certificate row is marked SUPERSEDED but **stays valid locally until its own `exp`** (cannot be recalled).
- Snapshot built in one transaction with the issuance row (consistent read, doc 13).

## Lifetime and rotation
- Proposed defaults (D-B08-09): `maxOfflineWindow` 12 h, staleness limit for the snapshot 2 h before the gate opens and refreshed on every online contact; both configurable, not hard-coded.
- Key rotation: certificate `kid` and `qk` allow overlap; the existing single-key QR setup has **no rotation** (`RsaKeyProvider.java:47`); any QR key rotation is out of BATCH-08 and requires its own batch (QR re-issue).

## Trust model on the client
Trust anchor = JWKS obtained over HTTPS when online (same origin as the app). The client verifies certificate signature, `typ`, `ver`, `did == local device`, `eid`, `nbf <= now <= exp`, snapshot hash, then pins `cid` locally. Anything failing => no provisional (reason code local). Revocation/cancellation learned online => certificate and snapshot are **marked unusable immediately** but the queue is kept.

## Not claimed
The certificate cannot prove the device is honest or unique, only that the server authorised it. Two cloned browsers with the same certificate are indistinguishable offline unless `cnf` proof-of-possession is adopted (then a cloned certificate without the device's non-extractable key cannot sign queue records; the server rejects unsigned/forged records at sync).
