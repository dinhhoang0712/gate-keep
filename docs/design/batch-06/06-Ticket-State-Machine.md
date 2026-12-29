# 06 - Ticket State Machine

Authoritative matrix (machine-readable: `docs/qa/batch-06/ticket-state-transitions.json`). No new state is proposed.

| From | To | Actor | Trigger | Guards | Code | Status |
|---|---|---|---|---|---|---|
| (none) | RESERVED | buyer/guest/waitlist | reserve | B04 | ReserveTicketApplicationService | IMPLEMENTED |
| RESERVED | ISSUED | system | payment completed / recovery sweep | payment allows issuing; event not CANCELLED unless already ISSUED | ConfirmReservationApplicationService:49 | IMPLEMENTED |
| RESERVED | CANCELLED | system/buyer | payment failed, expiry, buyer cancel, refund-before-issue | no protecting payment | CancelReservationApplicationService | IMPLEMENTED (B04) |
| ISSUED | TRANSFERRED | owner | POST /api/ticket/{id}/transfer | owner; no active refund claim; transfer_count<2; to!=owner; now<startsAt-60m (DEFECT: <=); NOT checked: event CANCELLED; unused via voidIfUnused | TransferTicketApplicationService:60 | PARTIAL (F6-01,F6-02) |
| ISSUED | VOID | organizer(owner of event)/ADMIN | PATCH /api/ticket/{id}/status | ticket-local table only; NOT checked: used, refund claim | VoidTicketApplicationService:43 | PARTIAL (F6-04) |
| ISSUED | REFUNDED | system (provider-confirmed refund) | RefundReservationApplicationService | payment REFUNDED | RefundReservationApplicationService:52 | IMPLEMENTED |
| ISSUED | REFUNDED | organizer/ADMIN | PATCH status=REFUNDED | NONE on money | VoidTicketApplicationService:43 | DEFECT (F6-03) |

Illegal (enforced by `TicketStatus.canTransitionTo`; the DB CHECK constrains values, not transitions): all exits from CANCELLED/VOID/REFUNDED/TRANSFERRED; RESERVED->VOID/REFUNDED/TRANSFERRED; ISSUED->CANCELLED; any ->RESERVED.

## Where "used" and "protected" live
- **Check-in is not a ticket status.** Admission is the set of `checkin_records` rows with `outcome='ACCEPTED'`; a ticket is exhausted when count = `tickets.max_entries`. A used ticket stays ISSUED.
- **Financial protection is not a ticket status.** While `payment_requests.refund_state IN (CLAIMED, SUBMITTING, UNCONFIRMED)` the ticket row stays ISSUED but is held at the gate through `voided_tickets(reason='refund pending')` and transfer is refused.
- **Offline uncertainty is not represented** (D-15 is computed from `checkin_devices`).
- **Event cancellation** deliberately leaves ISSUED tickets ISSUED (PD-03).

Consequence: usability of a ticket (what the buyer sees) is derived from 4 sources, and the API currently exposes only the status (F6-05). Proposal: compute a server-side `usability` projection rather than add states.
