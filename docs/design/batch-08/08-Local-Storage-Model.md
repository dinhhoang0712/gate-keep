# 08 - Local Data Model (IndexedDB) (PROPOSAL)

New database name `gate-keep-gate-v2` (the legacy `gate-keep-checkin` v1 is **read once for migration/inspection and never deleted automatically**: it may hold unsynchronised HEAD-era scans, DR-08). All stores are scoped by `(deviceId, eventId)`; the key hash used in HEAD (`fingerprint(key)`) is not reused as an identity.

| Store | Key | Indexes | Content |
|---|---|---|---|
| `meta` | `'device'` | - | `schema`, `deviceId`, `eventId`, `designationId`, `provisionedAt`, `lastServerTime`, `monotonicAnchor`, `lastSyncAt`, `lastSyncResult`, `knownRevoked`, `knownEventState` |
| `authority` | `'current'` | - | the certificate JWS text, parsed claims, `usable` flag + reason, `supersededBy?` (history rows keyed by `cid` kept for audit) |
| `snapshot` | `eventId` | - | `denied` set (ArrayBuffer of 16-byte ids, sorted), `usedCounts`, `at`, `hash`, `watermark` |
| `jwks` | `'qr'` | - | public JWK(s) used for QR + certificate verification, `fetchedAt` |
| `scans` | `scanId` (= the request `idempotencyKey` UUID) | `bySeq` (unique, `seq`), `byState` (`state`), `byTicket` (`ticketId`), `byFingerprint` (`qrFp`) | queue record, below |
| `outbox_batches` | `batchId` | `byState` | in-flight sync batches (ids, item ids, `sentAt`, `state`) so that a crash mid-sync resumes without resequencing |
| `audit_local` | autoincrement | `byAt` | local refusals (no QR text): `{at, reason, ticketId?, qrFp?}`; capped ring (e.g. 1000) - these are *not* admissions |

## `scans` record
| Field | Notes |
|---|---|
| `scanId` / `idempotencyKey` | UUIDv4 generated once, never changed (doc 10) |
| `seq` | per-device monotonic integer, assigned inside the Web Lock together with the write (gapless unless refused records are skipped by design - refusals do not consume `seq`) |
| `prevHash`, `hash` | SHA-256 chain over `seq|scanId|qrFp|clientCheckinAt|prevHash` (tamper-evidence + server contiguity check) |
| `deviceId`, `eventId`, `designationId`, `certId` | context at scan time |
| `qrPayload` | **kept only while `state` is not terminal** (needed to rebuild the identical request and for server-side signature verification). Removed (`undefined`) on terminal ACK. Optionally AES-GCM wrapped with a non-extractable key (D-B08-12) |
| `qrFp` | SHA-256 hex of the QR payload; survives after payload removal; also the local duplicate detector |
| `ticketId`, `ticketTypeId`, `maxEntries` | from verified claims (non-secret identifiers) |
| `clientCheckinAt` | the **exact ISO-8601 string** later sent (ms precision) - never regenerated, so the server fingerprint (micros-truncated) is stable on every retry |
| `monotonicAt` | `performance` anchor reading for clock-forensics |
| `local` | `{state:'PROVISIONAL', entryOrdinal}` - always PROVISIONAL, never ACCEPTED |
| `sync` | `state` (below), `attempts`, `firstAttemptAt`, `lastAttemptAt`, `nextAttemptAt`, `lastError` (class only: NETWORK/HTTP_5xx/429/INVALID_RESPONSE/CONFLICT_409/TEMPORARY_FAILURE) |
| `server` | authoritative result: `outcome`, `entryNo`, `serverReceivedAt`, `detail?`, `firstCheckinAt?` (from the response); `ackedAt` |
| `operator` | optional audited disposition (`acknowledgedBy` local label, `at`, `note`) for terminal conflict items |

Sync states: `PENDING` -> `SENDING` -> (`ACKED_ACCEPTED` | `ACKED_DUPLICATE` | `ACKED_REJECTED`) or `RETRY` (network/5xx/429/TEMPORARY_FAILURE) or `PROTOCOL_CONFLICT` (409/`CHECKIN_REQUEST_CONFLICT`, never auto-retried) or `UNRESOLVED_REVOKED` (server answered DEVICE_REVOKED/DEVICE_NOT_FOUND). Only the ACKED_* states are terminal.

## Retention
| Data | Rule |
|---|---|
| Non-terminal scans | indefinite until ACK or audited disposition (DR-08) |
| Terminal scans | keep the metadata row (no QR) for the event + 30 days (configurable), then purge **only after** closure evidence for the designation exists; keep a count in `meta` |
| `qrPayload` | removed at ACK; never exported |
| `audit_local` | ring buffer |
| Certificate/snapshot | replaced on refresh; on closure/ cessation or logout-of-device they are **purged**, queue untouched |
| Device API key | never stored |

## Sensitive data protection
Storage is origin-scoped plain IndexedDB (not encrypted by the browser at the application level). Mitigations: store the minimum (ids, hashes, QR only while pending), no buyer PII (holder name/event name shown from the *server* response in memory, not persisted), optional wrapping of `qrPayload` with a non-extractable AES-GCM `CryptoKey` kept in IndexedDB (protects casual DB-file copy, not same-origin code) - D-B08-12. A pending QR is a bearer admission token for an unspent ticket: device theft with unsynced records is a residual risk, which is why `maxOfflineWindow` and the sync cadence matter.

## Operations that must be atomic (single IndexedDB transaction)
enqueue scan (`scans` put + `meta.nextSeq` update); apply server results (scans put + `meta.lastSync*`); provisioning replace (`authority` + `snapshot` + `jwks`). Sequence assignment and the write happen inside `navigator.locks.request('gate-keep-gate:<deviceId>:queue', {mode:'exclusive'})`.
