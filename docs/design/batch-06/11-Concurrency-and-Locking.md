# 11 - Concurrency and Locking

Hierarchy (from BATCH-05 handoff and design 03): **L0 waitlist -> A account advisory -> G event admission gate -> L1 event row -> L2 reservation anchor -> L5 payment -> L3 ticket type -> L4 coupon -> L6 ticket**. Ticket-level L6 is implemented twice: a per-ticket **advisory** lock (`pg_advisory_xact_lock(hashtextextended(ticketId,0))`, shared with check-in) and the ticket **row** lock.

## Observed paths
| Path | Order |
|---|---|
| Confirm | L1 (FOR SHARE) -> L2 -> L3 |
| Transfer | L2 -> L6 row -> L6 advisory (event read unlocked) |
| Manual void | L2 -> L6 row (no advisory) |
| Refund claim | L2 -> L5 -> L6 advisory (id order) |
| Refund application | L2 -> L6 advisory per ticket (id order) -> row update |
| Scan | L6 advisory only (reads tickets/voided_tickets) |
| Provider HTTP | outside any transaction |

## Assessment
Static reading found **no lock-order inversion** in these paths: every ticket mutation anchors on L2 first, and the scan path holds only the advisory lock and never waits on a row lock. Row-then-advisory (transfer) vs advisory-then-row (refund application) cannot cycle because both are serialised on the same L2. This is **not** a deadlock-freedom proof; it rests on the L2 anchor being universal. Gaps: manual void shares no advisory lock with scan (F6-04); transfer does not re-validate event status (F6-02, CR-04); no shared-to-exclusive upgrade was found; multiple-L6 acquisition is deterministic (ticket id text) in refund; BATCH-03 evidence M4/M5 (25 rounds) shows no hang but transfer always won.

Risk matrix: `concurrency-risk-matrix.csv` (14 rows). Required executed evidence: TC-CONC-* (11), N>=25 randomised rounds each plus `pg_locks` sampling; results are reported as observations only.
