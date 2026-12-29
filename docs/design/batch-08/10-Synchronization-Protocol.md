# 10 - Synchronization Protocol (PROPOSAL; reuses BATCH-07 identity contracts)

## Request identity (unchanged)
Per item: `idempotencyKey` (UUIDv4, one per scan), `qrPayload`, `clientCheckinAt`. Server fingerprint = SHA-256(`v1\n` + deviceId + `\n` + qrPayload + `\n` + clientCheckinAt truncated to micros) (`SubmitCheckinApplicationService.fingerprint`, WIP). **No new identity semantics** (instruction 12): same key + same device + same fingerprint => stored record; different device or content => 409/per-item `CHECKIN_REQUEST_CONFLICT`; unknown/revoked device => audited structured outcome, never a replay.

## Transport options (D-B08-04)
| Option | Description | Verdict |
|---|---|---|
| **A (recommended)** | New additive endpoint `POST /api/checkin/offline/sync` with an envelope `{batchId, designationId, certId, fromSeq, toSeq, closing?, chainHead?, items:[{idempotencyKey, qrPayload, clientCheckinAt, seq, prevHash, hash}]}` returning `{batchId, items:[...per-item results...], watermark, closure?}`. Items run through the **same** `submitCheckin` pipeline | Needed because closure/watermark cannot be added to the bare-array `/api/checkin/batch` response without breaking its shape |
| B | Extend `/batch` items with optional `offline` fields, keep array response; watermark by separate `GET` | Smaller change, weaker closure evidence |
| C | Use `/batch` unchanged | Cannot satisfy closure; D-15 stays permanently |
`/api/checkin` and `/batch` remain valid for online clients (unchanged contracts; BATCH-07 owns them).

## Server processing (Option A)
1. Rate-limit (new path must be added to the filter; per request).
2. Authenticate device key first; REVOKED/unknown => structured response, items audited as `DEVICE_REVOKED/DEVICE_NOT_FOUND` exactly as online, **no replay** (PD-13), no closure.
3. Validate envelope: 1..500 items (**canonical PD-13 limit**, `@Size(max=500)`); `seq` strictly increasing inside the batch; `designationId` belongs to the device; reject whole batch with 400 only for malformed envelope (nothing committed).
4. Is the designation ACTIVE or TERMINATING for this device? If neither (never designated / CLOSED): items are processed as ordinary online scans (the server cannot refuse a legitimate scan just because it arrived late) but flagged `source=OFFLINE_SYNC` with null designation and a per-item `notice: OFFLINE_NOT_DESIGNATED`; closure never granted. (Open: D-B08-13 whether to refuse instead.)
5. For each item sequentially: `submitCheckin` (device -> replay -> signature -> scope -> `tryAccept` G->L1->L6->L7). `serverReceivedAt` = server clock at that item (PD-05) - **late sync past validUntil => EXPIRED_WINDOW** (AC-CHK-07-04), original `clientCheckinAt` kept untouched.
6. Persist `seq`, `designation_id`, `certificate_id`, `sync_batch_id`, `source` on the record (one INSERT, same transaction as the decision).
7. Per-item failure isolation: conflict => `error: CHECKIN_REQUEST_CONFLICT`, infrastructure => `TEMPORARY_FAILURE`; other items unaffected; a batch is **not** one transaction.
8. Watermark: after the loop, `acked_through_seq` = highest `seq` such that every `seq` from the previous watermark+1 up to it has a committed record for this designation. Gaps are reported, not guessed.
9. Closing sync (`closing=true`): accepted only when `toSeq == chainHead.seq`, the server-side chain recomputation matches, watermark == `toSeq`, and the client declares the local queue empty of non-terminal rows. Then designation => CLOSED_SYNCED in a separate small transaction (doc 13). A lie by a hostile client (omitting scans) is undetectable; that is the trust statement behind PD-04's "controlled procedure".
10. Response is returned only after the commits (a lost response => the client retries the same batch; every item replays).

## Client algorithm
```
loop (online && key present && lock acquired):
  rows = scans where state in (PENDING, RETRY) ordered by seq limit N   # N default 100 (HEAD used 100), max 500
  mark SENDING, record outbox_batch (ids only)
  POST sync  (timeout 12 s, same body for the same batchId)
  for each response item matched by idempotencyKey:
      authoritative result -> write server{}, state ACKED_*, drop qrPayload     # one tx per response
      error=CHECKIN_REQUEST_CONFLICT -> PROTOCOL_CONFLICT
      error=TEMPORARY_FAILURE -> RETRY (backoff)
  unmatched ids -> RETRY ; HTTP 429/5xx/network -> all RETRY
  update meta.lastSync*, show progress
```
A new batch reuses the **same `batchId` only if it contains the identical item set**; otherwise a new id. Batch ids are informational (items, not batches, are the idempotent unit).

## Failure matrix
| Event | Server | Client |
|---|---|---|
| Lost response | records committed | retry same ids => replay, no second ACCEPTED |
| Server 5xx before commit | none | retry |
| Partial commit then crash | prefix committed | retry all; committed ones replay |
| 409 on an item | no detail leaked | `PROTOCOL_CONFLICT`, operator action |
| Device revoked mid-queue | all later items `DEVICE_REVOKED` (audit) | `UNRESOLVED_REVOKED`, queue kept |
| Event cancelled before sync | items `EVENT_CANCELLED` | ACKED_REJECTED + conflict notice |
| Sync at/after `vu` | `EXPIRED_WINDOW` | ACKED_REJECTED + conflict notice (PD-05) |
| Rate limit 429 | none | backoff, keep |
| 500 items with 1 very slow item | sequential; total time bounded by server | chunk = 100 default |

## ACK semantics
"Acknowledged" = the server committed the audit row and returned its canonical result for that `idempotencyKey`. Revocation, expiry, `HTTP 200` alone, or logout are not acknowledgements.
