# 13 - Concurrency and Locking (analysis only; **no new lock order is finalised**)

## Observed hierarchy (SOURCE)
Accepted: `L0 waitlist -> A account -> G event admission gate -> L1 event row -> L2 reservation -> L5 payment -> L3 ticket type -> L4 coupon -> L6 ticket` (BATCH-06 doc 11; `EventRepositoryAdapter.java:44-47`). BATCH-07 WIP proposes **L7 = checkin_devices row, after L6**.

Actual transitive paths read now:
| Path | Locks in order | Source |
|---|---|---|
| Scan (WIP) | G shared (advisory) -> L1 `events` `FOR SHARE` -> L6 advisory(ticket) -> L7 `checkin_devices FOR SHARE` -> insert | `CheckinRecordRepositoryAdapter.java:67-80` |
| Event cancel | G **exclusive** -> L1 `FOR NO KEY UPDATE` (lifecycle) -> obligations | `EventRepositoryAdapter.java:80-83`; `EventApplicationService.java:190-194` |
| Revoke device (WIP) | `UPDATE checkin_devices` (device row) only | `CheckinDeviceRepositoryAdapter.java` (WIP; F7-01/02 design says FOR UPDATE) |
| Transfer | L2 -> L6 row -> L6 advisory | BATCH-06 doc 11 |
| Manual void | L2 -> L6 (+advisory via `TicketUsagePort`) | `VoidTicketApplicationService.java:67-74` |
| Refund claim | L2 -> L5 -> L6 advisory (id order) | `PaymentRefundApplicationService.java:164-171` |
Observation: WIP `tryAccept` now takes **G -> L1 before L6**, so scan vs event-cancel is serialised by the gate (cancel's exclusive G waits for in-flight scans; later scans read CANCELLED). That addresses the concern of OI-B07-01 *if* gate mode is not `off` (default `shared`); whether it resolves D-B07-05 is BATCH-07's call. BATCH-08 sync inherits it per item; **do not depend on it until B07 acceptance** (checkpoint IC-1).

## Candidate additions needed by BATCH-08 (PROPOSAL only)
| Candidate | Purpose | Candidate position |
|---|---|---|
| L8 designation row / (event) designation advisory | serialise designate/replace/terminate/close | **after L7** (terminal): revoke = L7 `FOR UPDATE` then L8 `FOR UPDATE`; designate = G? no: designate = L1 `FOR SHARE` (event valid) -> L7 `FOR SHARE` (device ACTIVE) -> L8 insert; sync closure = L7 `FOR SHARE` -> L8 `FOR UPDATE`; scan sync item path unchanged (reads designation state *without* locking, via the item's own snapshot of `designation_id` = recorded as data, not as a gate) |
| Partial unique index (one open authority/event) | DB-level backstop for AC-CHK-01-06 | no lock needed |
| Certificate issuance vs refund guard | prevent FR-2 | needs a decision: issuance takes G shared + reads `voided_tickets` in one snapshot is insufficient (refund path does not take G). Options: (a) refund/transfer/void guards additionally read "designation exists" **after** taking L6 (they already hold L6 when calling `usageEstablishable`), and issuance builds the snapshot **while holding a per-event advisory lock that those paths also take shared** (new lock at L? needs placement before L6); (b) make issuance re-validate after commit and publish `denied` delta on next refresh (weaker) |

## Pair analysis (static reading; deadlock freedom is **not claimed**)
| Id | Pair | Observation / risk | Residual | Planned evidence |
|---|---|---|---|---|
| CR8-01 | designate vs designate (same event, two devices) | no lock exists today; unique partial index decides, loser gets 23505 -> must map to 409 | LOW with index | TC-B08-S19, N>=25 rounds |
| CR8-02 | designate vs replacement/terminate | terminate and designate on same event: must not yield two open rows; index + ordering L7->L8 | MED until designed | TC-B08-S20 |
| CR8-03 | sync item vs online admission, same ticket | L6 serialises; unique index backstop | LOW | TC-B08-S08, existing `CheckinRecordConcurrencyIT` pattern |
| CR8-04 | sync/issuance vs refund claim | see FR-2; G/L6 not shared by issuance | **HIGH design gap** | TC-B08-S21 (after B07) |
| CR8-05 | sync item vs transfer | transfer holds L6; sync item holds L6; ordered by L6; transfer's `voidIfUnused` checks ACCEPTED under L6 | LOW | TC-B08-S22 |
| CR8-06 | sync item vs manual void | void takes L6 via `voidIfUnused` | LOW | TC-B08-S22 |
| CR8-07 | sync item vs event cancellation | G exclusive vs scan's G shared | LOW (WIP) / HIGH if gate `off` | TC-B08-S15 |
| CR8-08 | sync item vs device revoke | L7 shared/exclusive (WIP) | LOW (WIP) | TC-B08-S16 |
| CR8-09 | two concurrent sync batches of one device (two tabs / retry while first in flight) | items processed sequentially per request; same-UUID items race on unique key -> second sees KEY_CONFLICT -> replay; **watermark computation** must be derived from committed rows (query), never an in-memory counter, and the closing step needs L8 `FOR UPDATE` | MED | TC-B08-S23 |
| CR8-10 | closing sync vs revoke | revoke after closing check but before CLOSED commit: closure must re-check device status under L7; if revoked first => TERMINATING path only via cessation | MED | TC-B08-S25 |
| CR8-11 | provisioning (certificate issue) vs designate/terminate | issuance requires ACTIVE designation under L8 `FOR SHARE`; terminate takes `FOR UPDATE` | MED | TC-B08-S26 |
| CR8-12 | `last_seen_at` update vs revoke | WIP throttles update; unchanged | LOW | existing |
| CR8-13 | client: enqueue vs sync vs tab | Web Locks per device | LOW | browser TCs |

## Integration checkpoints (no finalisation before these)
IC-1 B07 accepted L7 + G/L1/L6 order in `tryAccept`; IC-2 B07 accepted revoke semantic (idempotent, row lock); IC-3 D-B07-05 ruling; IC-4 B07 V19 applied and next migration number known; IC-5 B07 `lastSeen` behaviour; IC-6 TL decision D-B08-04 (endpoint) and D-B08-16/17 (closure). After IC-1..6 re-derive L8 position with `LockOrderProbe` evidence (existing helper).
