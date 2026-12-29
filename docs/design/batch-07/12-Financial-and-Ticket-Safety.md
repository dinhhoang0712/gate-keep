# 12 - Financial and Ticket Safety
Inherited BATCH-06 guarantees mapped to evidence (RETAINED; **re-execution required** in Phase 02, nothing inherited as PASS):
| Guarantee | Production anchor | Retained test evidence (BATCH-06) |
|---|---|---|
| Old QR rejected after transfer | tryAccept `t.status IN (...TRANSFERRED)` | Batch06LifecycleIT:274 |
| Manual VOID vs scan | VoidTicketApplicationService voidIfUnused | Batch06LifecycleIT:224 |
| Cancelled-event guard | tryAccept events.status | Batch06LifecycleIT:273 (sequential) |
| Refund claim hold | TicketUsageAdapter.putVoidedTicket | PaymentRecoveryIT (XB-B07-01) |
| Accepted admission blocks voluntary refund/void | hasAcceptedAdmission / voidIfUnused | Batch06 closure |
| D-15 conservative guard | usageEstablishable | Batch06LifecycleIT#D15_* |
| PENDING provider payment/unissued ticket | RESERVED tickets have no signed QR | by construction; TC-CHK-B07-S12 |
MOCK/FREE tickets issued by confirm flow carry signed QRs and are admissible. Non-financial cancellation fabricates no refund (BATCH-06). Protected VNPay payment is only referenced read-only; no provider call, no refund, Provider Simulator for any financial fixture.
