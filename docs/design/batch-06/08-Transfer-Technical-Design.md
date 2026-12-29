# 08 - Transfer Technical Design (proposed delta over existing)

## Existing transaction (TransferTicketApplicationService)
1. `lockReservation` (L2) -> `findByTicketIdForUpdate` (row lock).
2. Owner check (404), active refund claim check, status ISSUED, enabled, count < max, to != owner.
3. Read event (no lock); cutoff check (**defect**); no status check (**defect**).
4. `ticketUsagePort.voidIfUnused` (advisory lock on ticket held to commit; writes `voided_tickets`).
5. Old -> TRANSFERRED + outbox `ticket-voided`; build child (new UUID, signed QR, count+1, same reservation, same price/validity/maxEntries) + outbox `ticket-issued`.

## Proposed changes
| # | Change | Finding |
|---|---|---|
| T1 | Inject `Clock`; reject unless `now.isBefore(startsAt - cutoff)` | F6-01 |
| T2 | Reject when event CANCELLED (status read after L2; no new lock level) | F6-02 |
| T3 | `statusReason = "transferred"` (no recipient email) in buyer-visible fields; keep recipient email only in an audit store/outbox | F6-05 |
| T4 | Optional (V18): set `root_ticket_id`; rely on unique(transferred_from) as backstop; map unique violation to 409 | F6-06 |
| T5 | Return `transfersRemaining`, `transferDeadline` on ticket DTO (additive) | F6-10 |

Unchanged: error semantics (404 non-owner, 409 otherwise), response without QR, quota untouched, provenance preserved, refund guard.

## Failure and recovery
All steps are one DB transaction; any failure rolls back both tickets, `voided_tickets` write and both outbox rows. Outbox relay is at-least-once; consumers are idempotent (ticket id keyed). Crash after commit before publish: relay resumes.

## Behaviours to keep explicit in tests
Exactly-at-cutoff, count boundary at 2 -> third refused (also when the request comes from the child), recipient not registered (allowed), self-transfer, transferred/cancelled/used source, refund claim, event cancelled, concurrent scan, concurrent transfer, concurrent refund, concurrent cancel (TC ids in 15).
