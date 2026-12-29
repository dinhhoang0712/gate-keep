# 27 - IndexedDB Durable Queue, State Machine and Multi-Tab Design

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: PROPOSED. Refines doc 08/09 (`gate-keep-gate-v2`). Not implemented.

## 1. Database `gate-keep-gate-v2` (schema version 2)

| Store | Key | Content | Notes |
|---|---|---|---|
| `meta` | `key` | `schemaVersion`, `deviceId`, `authorityEpoch`, `designationId`, clock anchor `(S0,W0)`, high-water mark `H`, `lastSeq`, `chainHead`, `persistGranted` | single-row-per-key |
| `authority` | `designationId` | trust bundle JWS + parsed claims, device public key id | verified at start |
| `snapshot` | `snapshotId` | deny-list (ticket ids voided/refunded at issue time), digest, age | staleness shown |
| `scans` | `seq` (auto, strictly increasing, no reuse) | observation record, `state`, `idempotencyKey` (UUID, unique index), `qrPayload`, `clientCheckinAt` string, `localDecision`, `hash`, `prevHash`, `sig`, `batchId?`, `serverOutcome?`, `attempts` | **QR payload retained until terminal ACK** |
| `outbox_batches` | `batchId` | `fromSeq`, `toSeq`, `digest`, `state`, `sentAt` | batch is immutable once created |
| `audit_local` | auto | local events (clock anomaly, update deferred, storage warning) | diagnostics; not authoritative |

Legacy `gate-keep-checkin` v1 is **never deleted automatically**; on first open the app reads it, reports "n legacy scans found", and requires staff to resolve (import as unconfirmed or export) - AC-CHK-06-03 defensive fixture.

## 2. Commit-before-display rule

A scan result is rendered as "recorded" only in the `oncomplete` handler of the readwrite IndexedDB transaction that wrote the `scans` row (and `meta.lastSeq/chainHead`) in the same transaction. If the transaction errors, aborts, hits quota or is blocked: UI shows **"NOT RECORDED - do not rely on this scan"** and admission guidance is online-only/manual. `durability: "strict"` is requested where supported (UNVERIFIED-PRIOR); it narrows but does not remove the OS-crash window, so loss of the last few records on power loss is a documented residual risk (R-QUE-02), detected at next start by `lastSeq`/`chainHead` mismatch with what the server holds.

## 3. Queue item state machine

```
              commit ok
  (scan) ──────────────► QUEUED ──batch assembled──► BATCHED ──send──► SENDING
                                                                        │
              ┌─────────────────────────────────────────────────────────┤
              │ network error / timeout / 5xx / TEMPORARY_FAILURE / 409 item conflict
              ▼                                                          │ item has terminal server outcome
        SENDING_UNKNOWN ──retry same batch/same bytes──► SENDING         ▼
                                                                    ACKED_TERMINAL ──(after UI shown, retention)──► PURGEABLE
```

- Terminal outcomes = the engine's decided outcomes (`ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, EVENT_CANCELLED, EVENT_NOT_ACTIVE, DEVICE_REVOKED, DEVICE_NOT_FOUND`).
- `CHECKIN_REQUEST_CONFLICT` and `TEMPORARY_FAILURE` are **not** terminal (B07 handoff): the item returns to `SENDING_UNKNOWN`; `CHECKIN_REQUEST_CONFLICT` additionally raises a staff alert after N attempts (data inconsistency).
- Transitions are written to IndexedDB **before** the network call (`SENDING` persisted first), so a crash leaves `SENDING`, recovered as `SENDING_UNKNOWN`.
- Only `ACKED_TERMINAL` items may leave the queue, and only after the batch ACK covering them is persisted. Deletion of unacked items is impossible in code paths except explicit E2 cessation by Admin evidence.
- An uncertain outcome is never converted to a terminal one by the client.

## 4. Multi-tab design

Goals: exactly one writer for scan capture and for drain; other tabs read-only.

| Concern | Mechanism | Fallback if unavailable |
|---|---|---|
| Active scanner tab | `navigator.locks.request('gate:'+designationId+':scanner', {ifAvailable:true}, ...)` held for tab lifetime | offline authority disabled |
| Sync drain single flight | `navigator.locks.request('gate:'+designationId+':drain', ...)` | same |
| Seq allocation | inside the same readwrite IDB transaction that reads `meta.lastSeq` and writes `scans` (IDB serialises overlapping readwrite txs on the same store) | n/a |
| UI notification | BroadcastChannel `gate-v2` (advisory: "queue changed", "another tab is active") | polling IDB on focus |
| Tab crash | Web Locks release automatically; next tab takes over; items in `SENDING` recovered to `SENDING_UNKNOWN` | n/a |
| Two windows after browser restart | second one gets lock-denied -> read-only banner | n/a |

BroadcastChannel loss never affects correctness because every decision rereads IndexedDB inside a transaction.

## 5. Reload / update / restart rules

- Reload with unsynced or unknown items is allowed (data is in IDB), but **deliberate auto-reload on SW update is forbidden** (doc 26 rule 2).
- On start: verify bundle JWS, schema version, `chainHead` re-derivation, clock guard, persistence status; any failure -> offline disabled but queue is preserved and sync remains available.

## 6. Storage loss and quota

- Request `navigator.storage.persist()` at activation; record result; show `estimate()` usage; hard cap (D-B08-26, proposed 5000 items; each record is a few hundred bytes plus the QR string) after which new offline scans are refused.
- Detect loss: on start, if `meta` is missing but a `designationId` is known from the server (activation record), treat as storage loss -> offline disabled, call it to the server on first contact; the server shows designation TERMINATING and the gap `[lastAckedSeq+1, ?]` unknown -> **E2 required** for unrecoverable seqs. No claim that browser storage cannot be lost (CP-B08-03).

## 7. NFR-06 mapping

100 queued scans, 10 min offline, app restart, reconnect before validity end: with 100 items in <= 1 batch of 500 (or 2 of 50 if the TL sets a smaller cap), sync target 60 s. This is a design target; **NOT_EXECUTED**.
