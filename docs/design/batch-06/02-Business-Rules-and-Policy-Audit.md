# 02 - Business Rules and Policy Audit

| Rule | Source | Implemented? | Evidence |
|---|---|---|---|
| Only owner transfers | PD-06, AC-TKT-05 | Yes (404 for others) | TransferTicketApplicationService.java:63-66 |
| ISSUED, unused | PD-06 | Yes (status check + voidIfUnused) | :72-75, :89 |
| <= 2 transfers across lineage | PD-06 | Yes, via `transfer_count` copied +1 to the child | :79; child count = old+1 |
| Deadline `now < start-60min` | PD-06 | **No - allows equality** | F6-01 :86 |
| Event not cancelled | PD-06 | **No** | F6-02 |
| New id + new QR, old TRANSFERRED | PD-06 | Yes | :95-125 |
| Quota/reservation unchanged | PD-06 | Yes (no counter call; same reservationId) | :108 |
| Refund claim blocks transfer | B05 | Yes | :70 `hasActiveRefundClaim` |
| Void only from ISSUED | FR-TKT-06 | Yes | TicketStatus.canTransitionTo |
| REFUNDED only with confirmed money | AC-TKT-06-03 / PD-12 | **No** | F6-03 |
| QR only when usable | AC-TKT-03-03 | **No (server)** | F6-05 |
| Voluntary refund >= 24 h before start | PAY-07-01 | Yes (`isAfter(start-24h)`) | PaymentRefundApplicationService.java:220 |
| MOCK/FREE no monetary refund | PD-12 | Yes (provider != VNPAY rejected) | :205 |
| Events cancelled: tickets stay ISSUED, no bulk refund | PD-03 | Yes | EventApplicationService / EventCancellationObligationAdapter |
| Gate refuses CANCELLED event | PD-03 | **Not found** | F6-08 |

## Approved rules preserved (not re-decided)
D-15 (offline), F-09 (ambiguous refund), D-10 (case split), PD-12 (ADMIN refund workflow, evidence/reason), PD-13 idempotency, lock hierarchy.

## Financial constraints
No fake provider refunds; MOCK_SIMULATED never revenue (XB-B11-01); refund claim voids the *currently valid* ticket; quota is not restored by refund (RefundReservationApplicationService javadoc) - to be kept.

## Policy decisions needed
See 18-Decision-Register (12 items).
