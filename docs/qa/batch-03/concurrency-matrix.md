# TC-CONC-07 — risk-based concurrency matrix (BATCH-03)

Written for: Technical Lead. Real PostgreSQL 16 (Testcontainers) for every row; the application code is the production code. This matrix does **not** claim universal deadlock freedom: it records which operation pairs were raced, why, and what was observed. Lock names follow `docs/design/batch-03/04-Transaction-and-Lock-Graph.md` (L1 events, L2 reservation anchor, L3 ticket_types, L5 payment).

## 1. Operations considered

| Operation | Takes L1 (event gate)? | Included | Rationale |
|---|---|---|---|
| Event cancel (lifecycle mutator, NKU) | yes (NO KEY UPDATE) | yes | the changed protocol; every row below races it or another L1 holder |
| Event edit (PATCH fields / dates / sales schedule) | yes (NKU) | yes | same lock class as cancel; date lock vs issuance is a data race |
| Reserve | yes (SHARE, before L3) | yes | highest-volume path; sale-after-cancel and counter loss are the financial risks |
| Guest invitation | yes (SHARE) | yes | issues tickets without payment; must not issue after cancel |
| Ticket-type creation | yes (SHARE) | yes | commitment created under the gate |
| Payment initiation | no (reads payability under L2) | yes | new payment must not start for a cancelled event |
| Payment settlement (IPN / sync / reconcile) | no (L2 → conditional update L5) | yes | the financial state transition; funds must never be lost |
| Fulfilment (`Confirm`, payment-completed consumer) | yes (SHARE, before L2) | yes | the only L1→L2 path; the inversion candidate |
| Waitlist join / promotion | no (L0 then reserve path) | yes (join × cancel) | `SKIP LOCKED` is not a deadlock guarantee, so join is raced; promotion goes through reserve (covered) |
| Buyer cancels a hold / expiry sweep | no | yes (M3) | releases quota while the event is being cancelled: double or lost release risk |
| Ticket transfer | **no** (L2 → ticket FOR UPDATE; unlocked event read) | yes (M4, M5) | confirms no L1/L2 inversion; fresh ticket id vs concurrent cancel |
| Void / refund reservation | no | covered indirectly | same L2-first order as Cancel; exercised through the fulfilment and refund-obligation tests; refund execution itself is BATCH-05 |
| Check-in scan | no (own ticket lock) | excluded | does not touch events/ticket_types/payment locks; BATCH-07 |
| Read-only queries (catalog, detail, reports) | no | excluded | take no locks |

Excluded on purpose: all pairwise combinations of non-overlapping operations (no shared lock or row), e.g. check-in × ticket-type creation. Count of tests was not a goal.

## 2. Executed scenarios and observed results

| ID | Pair | Test | Observed |
|---|---|---|---|
| C1 | cancel × reserve (many buyers, paced and saturating load) | `EventLifecyclePostgresIT#cancelRacingManyReservations…`, `#cancellationUnderPacedReservationLoad…`, `#cancellationUnderSaturatingReservationLoad…` | cancel completes; zero tickets created after `cancelled_at`; counters equal persisted tickets; no deadlock |
| C2 | queued NKU behind SHARE holder, later SHARE | `EventLifecyclePostgresIT#laterSharedRequestQueuesBehindAWaitingCancel…` | no deadlock; nothing sold after cancel (PG16 lets a later SHARE join the holder group — recorded, not hidden: writer starvation is theoretical under sustained load, bounded in the load tests) |
| C3 | cancel × guest invitation | `EventAdmissionContentionIT#cancelRacingGuestIssuance…` | no guest admitted after cancel |
| C4 | cancel × ticket-type creation | `EventAdmissionContentionIT#cancelRacingTicketTypeCreation…`, `EventLifecyclePostgresIT#anEditHoldingTheEventLockBlocksTicketTypeCreationUntilItCommits` | no type created after cancel |
| C5 | cancel × payment initiation | `EventAdmissionContentionIT#cancelRacingPaymentInitiation…` | no new payment after cancel |
| C6 | cancel × fulfilment (Confirm) | `EventAdmissionContentionIT#cancelRacingFulfilment…` | never issues after cancel; every capture kept as an obligation |
| C7 | cancel × waitlist join | `EventLifecyclePostgresIT#joiningTheWaitlistRacingACancellation…` | no entry after cancel; entries = successful joins |
| C8 | cancel × cancel | `EventAdmissionContentionIT#concurrentRepeatedCancellations…` | all succeed, one set of metadata |
| C9 | date edit × reserve / guest (TC-CONC-01/08) | `CanonicalConcurrencyIT` (25 rounds each) | exactly one of the two serial orders, dates lock once a ticket exists |
| C10 | edit (name/venue/description) × cancel | `CanonicalConcurrencyMatrixIT#M1` (25 rounds) | cancel always succeeds, event ends CANCELLED; the edit is applied first (15) or refused with the documented `InvalidEventChangeException` (10); no other exception |
| C11 | edit × edit | `#M2` (25 rounds) | both complete, no deadlock |
| C12 | buyer cancels a hold × event cancel | `#M3` (25 rounds) | no RESERVED ticket remains; `reserved_count` returns to 0 exactly once (no lost/double release) |
| C13 | transfer × event cancel (TC-CONC-11 focus) | `#M4` (25 rounds) | no deadlock/hang; exactly one ISSUED ticket in the chain every round. Transfer won all 25 rounds: the lock path has no L1, so cancel does not block or invert it; transfers of already-issued tickets are not refused by a cancel (ticket-lifecycle consequences are BATCH-06/07) |
| C14 | transfer × transfer of the same ticket | `#M5` (25 rounds) | exactly one wins; one new ticket |
| C15 | rollback releases locks | `#M6`, `EventAdmissionContentionIT#aRolledBackTransactionReleasesTheAdmissionGate` | no waiting advisory lock after a failed edit; next cancels succeed |
| C16 | IPN settlement × cancel | `CanonicalLateIpnIT#TC_FIN_02_ipnRacingCancellation…` (16 rounds, cancel swept across the IPN window) | the cancel was swept 0–180 ms across the IPN window; in all 16 rounds fulfilment (asynchronous, Kafka) found the event already cancelled, so the payment ended REFUND_REQUIRED with no ticket and the provider transaction id retained; the test accepts only the two legal end states (ISSUED + COMPLETED, or REFUND_REQUIRED + no ticket) and never REFUNDED. The fulfil-before-cancel ordering is covered deterministically by `EventLifecyclePostgresIT#aReservationAlreadyFulfilledIsNeverReclassifiedByACancellation` |

## 3. Invariants checked

No deadlock or hang in the tested scenarios (all joins bounded at 30 s); no unexpected exceptions (only documented domain refusals); no sale, guest, type or payment admitted after cancellation; counters equal persisted tickets (no lost inventory update); captured funds always represented (COMPLETED or REFUND_REQUIRED); rollback releases the gate; compatible hierarchy: L1 is only ever taken first, L2/L5/L3 below it, transfer/void/refund take no L1.

## 4. Limits (explicit)

Tested scenarios only; PostgreSQL 16 on a single node; sustained-load writer starvation is bounded, not eliminated; refund execution (BATCH-05), ticket lifecycle after cancellation (BATCH-06) and check-in (BATCH-07) are outside this matrix. Comprehensive transfer coverage (TC-CONC-11) is deferred to BATCH-06 with the focused regression above.
