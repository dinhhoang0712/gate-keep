# 15 - Online and Offline Audit Integration (BATCH-07 / BATCH-08)

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Principle: observation vs decision
| Kind | Producer | Outcome | May be authoritative? |
|---|---|---|---|
| Server decision (online) | ticketing check-in service | SUCCESS/DENIED | Yes - mirrors `checkin_records` |
| Device observation (offline) | device, reported at sync | **OBSERVED** | **No**. A provisional offline admission is never stored as `ACCEPTED`; the schema forbids `LOCAL_PROVISIONAL_ADMISSION_OBSERVED` with any outcome other than OBSERVED and requires actor.type DEVICE |
| Authoritative result after sync | ticketing | SUCCESS/DENIED | Yes (`AUTHORITATIVE_ADMISSION_RESULT`, links `causationId` to the observation) |

## Preserving B06 D-15 and B07 invariants
- At most one `ACCEPTED` per ticket/entry remains enforced by `checkin_records` unique indexes (V4/V8); audit never writes to them.
- Exact replay adds no `checkin_record` and no audit event (FR-CHK-08, AC-14).
- Idempotency-key reuse by another device remains a conflict (V19) -> `ADMISSION_IDEMPOTENCY_CONFLICT`.
- Unauthenticated rejections (`DEVICE_NOT_FOUND`/`DEVICE_REVOKED`, `device_id` NULL) are audited with actor UNAUTHENTICATED; no client-claimed identity is recorded.
- No duplication: the admission event carries `{record_id, outcome, entry_no, request_fingerprint_prefix}` and decision facts, not the full record, not the QR payload, not the API key.

## Coverage map
| Capability | Events | State today |
|---|---|---|
| Device registration / revocation / authentication | AE-DEV-001..003 | B07 implemented in working tree; revoke actor not durable (XA-01) |
| Admission accepted/rejected/duplicate | AE-ADM-001..003,006 | checkin_records exist |
| Idempotency replay/conflict | AE-ADM-004,005 | Conflict exception exists (untracked B07 code); not persisted |
| Offline authorization / closure / certificates | AE-OFF-001..005 | Design only (M8-1..M8-3) |
| Clock uncertainty | AE-OFF-006 | `client_checkin_at` vs `server_received_at` exist |
| Local provisional admission | AE-OFF-007 | Design only |
| Sync batch / ack / conflict / authoritative result | AE-OFF-008..011 | Design only (M8-4, M8-5) |

## Clock handling
`occurredAt` is always server time; `clientObservedAt` is stored separately, never used for ordering, never trusted for authority (V4 comment: client time is attacker-controllable). Skew beyond a threshold is an observation event, not a rejection reason inside audit.

## BATCH-08 dependencies
XA-04, XA-05; `source`/`offline_seq` columns (M8-5) become metadata keys; envelopes for offline events must be finalized with the B08 protocol before BATCH-12 starts. Legacy devices keep `legacy_offline_unresolved` semantics; audit does not clean them (XB-B08-09).
