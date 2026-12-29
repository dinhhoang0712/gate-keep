# 28 - Sync Protocol v2, Backend Integration, DB Reconciliation, Audit and Financial Safety

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: PROPOSED. Refines docs 10, 12, 13, 14, 15. No migration file was created; no endpoint exists.

## 1. Protocol (additive endpoint, proposal `POST /api/checkin/offline/sync`)

Auth: `X-Device-Key` (same as `/api/checkin`); server additionally checks designation state and `authorityEpoch`. `/api/checkin` and `/batch` are **unchanged**.

Request:
```
{ "protocol": 2, "batchId": "<uuid>", "designationId": "<uuid>", "authorityEpoch": n,
  "fromSeq": a, "toSeq": b, "closing": false, "chainHead": "<hex>", "digest": "<sha256 of items>",
  "items": [ { "seq": a, "idempotencyKey": "<uuid>", "qrPayload": "...",
               "clientCheckinAt": "<byte-stable string>", "prevHash":"..", "hash":"..", "sig":".." } ... ] }   // <= 500
```
Response (per item, same order):
```
{ "batchId": "...", "received": n, "ackedThroughSeq": k,      // highest contiguous seq with a TERMINAL outcome
  "results": [ { "seq": a, "idempotencyKey": "..", "status": "TERMINAL|RETRY|REJECTED_ITEM",
                 "outcome": "ACCEPTED|DUPLICATE|...", "entryNo": 1, "error": null } ],
  "closure": { "state": "NONE|TERMINATING|CLOSED_SYNCED", "missingSeqs": [..] } }
```

### Rules
1. **Per-item adjudication** goes through the unchanged Admission Engine (CR-01/02), each item in its own transaction (no connection held across items - BLK-09).
2. `ackedThroughSeq` advances only over a contiguous run of terminal results. An item that returned `TEMPORARY_FAILURE` or `CHECKIN_REQUEST_CONFLICT` has `status=RETRY` and is **not** counted. **A batch HTTP 200 is never an acknowledgement of items that are not individually marked TERMINAL.**
3. **Partial ack**: client marks exactly the TERMINAL items `ACKED_TERMINAL`; others return to `SENDING_UNKNOWN`.
4. **Replay**: same `batchId` + same `digest` -> server returns the stored per-item results (and re-adjudicates only items that were still RETRY). Same `batchId` + different digest -> `409 BATCH_DIGEST_MISMATCH`, nothing processed.
5. **Sequence gaps**: items are adjudicated independently of order (idempotent and commutative per ticket under L6), but the **watermark** and closure only advance contiguously. A batch whose `fromSeq > serverWatermark+1` is accepted with `closure.missingSeqs` listing the gap; closing is refused (`409 GAP_OPEN`) until the gap is filled or E2 recorded.
6. **Out-of-order / duplicate batches**: harmless by rule 4 and per-item idempotency; the watermark is monotonic (`GREATEST`).
7. **Superseded epoch / not designated / TERMINATING-closed**: `409 AUTHORITY_SUPERSEDED` - items **are not processed**; client keeps them. (A revoked device still gets `DEVICE_REVOKED` per item through the engine's audited path - decision for TL: process or refuse? Default: refuse the whole batch, because revoked devices cannot establish authority; D-B08-25.)
8. **Hash chain check** is a server-side verification of `prevHash/hash/sig`; failure marks the batch `TAMPER_SUSPECTED`, items are still adjudicated (the physical scans happened) but flagged; closing evidence needs Admin review.
9. **Clock fields**: server stores `serverReceivedAt` per item (existing) and batch-level `observedSkew`; does not use skew for decisions.
10. **No automatic retry by infrastructure**: NGINX proxies with no `proxy_next_upstream` retry for POST (current config has none; keep it). Client retry uses same bytes. 429 from the per-IP limiter => client backs off, items stay unacked.

## 2. Backend integration

- New module code lives in `checkin` (designation, closure, ledger). Business logic stays in the module; catalog changes (keyring) only if rotation is approved.
- Locking: the Admission Engine order G->L1->L6->L7 is untouched. Designation/closure rows are locked **outside** per-ticket locks; the Phase 01 "L8" position must be re-derived after B07 acceptance (not assumed). Revoke hook: designation -> TERMINATING inside the revoke tx.
- Rate limit: add rules for `/offline/sync` and provisioning; a per-IP limit of 10 r/s burst 30 and shared NAT at one venue must be reviewed (batch of 500 = 1 request).
- Request size: 500 items x ~0.6 kB QR+metadata ~ 300 kB, under `client_max_body_size 6m`.

## 3. DB reconciliation (no migration file created, no number assigned)

| Phase 01 item (doc 14) | Reconciled with actual schema | Change |
|---|---|---|
| M8-1 `checkin_offline_designations` | no conflict; FKs to `events`, `checkin_devices` | keep; add `authority_epoch`, `device_pubkey_jwk`, `granted_by`, `activated_at` |
| M8-2 `checkin_offline_certificates` | none | keep; stores bundle metadata (not private keys) |
| M8-3 `checkin_offline_closures` | none | keep; E1/E2 with `evidence_note`, `closed_by` |
| M8-4 `checkin_sync_batches` | none | add `digest`, `status`, `observed_skew_ms`, `tamper_flag` |
| M8-5 `checkin_records` additive columns | `request_fingerprint` (V19) exists; `entry_no` (V8) exists | add nullable `source`, `offline_seq`, `designation_id`, `certificate_id`, `sync_batch_id`; **must not** alter the V19/V8 unique indexes |
| M8-6 `checkin_devices.legacy_offline_unresolved` | `revoked_by` is B07-owned and absent | keep; do not add `revoked_by` here |

Migration number: next free number must be taken from the repository state **at implementation time** after BATCH-07 acceptance (V20 is proposed by B07 CLOSURE-05, not created). ERD and data dictionary: updated in doc 14 appendix by the TL-approved implementation phase; this phase supplies the table above only.

## 4. Financial safety (D-15)

- D-15 stays as is. B08 does not relax it. A7-0056 is outstanding; relaxing requires: A7-0056 confirmed, D-B08-02 approved, closure evidence E1/E2 present for **every** designation and legacy device of the event.
- Offline admissions that end `EXPIRED_WINDOW`/`EVENT_NOT_ACTIVE` are covered by CP-B08-01. Until ruled, such tickets remain refundable by policy; staff conflict display is the only control, and this is recorded as risk R-FIN-01.
- MOCK/FREE release does not weaken any guard; no financial transaction is fabricated; protected VNPay history is never used as a destructive fixture.

## 5. Centralized Audit compatibility (BATCH-12 builds the service)

- B08 produces **durable source rows** locally (designation transitions, closure evidence, sync batch ledger, per-item provenance). They are append-only in the transaction of the action; no dependency on the audit service.
- Offline observations are **never** represented as authoritative `ACCEPTED`; they appear as `source=OFFLINE_SYNC` with the engine's real outcome and the local decision as a separate field.
- B07 revocation durable evidence (F7-12 / CLOSURE-05) remains B07; B08 links to it. Mandatory durable source audit is not deferred to BATCH-12.
- Centralized Audit docs 15, 27, 31, 32 were **not read in this phase**; compatibility is stated against B07 handoff principles only and must be re-checked against `docs/design/centralized-audit/31-B07-B08-Compatibility.md` by the owner of that design (UNVERIFIED).

## 6. API / NGINX

Single origin, no Spring Cloud Gateway. `/api/` already routes to ticketing; the new paths need no NGINX change except possibly per-path limit zones. The SW file stays `no-cache`. `/.well-known/jwks.json` remains the public QR key endpoint. Bundle provisioning is an authenticated API (never static).
