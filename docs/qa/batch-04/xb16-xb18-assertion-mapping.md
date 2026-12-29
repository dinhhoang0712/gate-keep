# BATCH-04 — XB-16 and XB-18 assertion mapping

Every mandatory assertion of the two cross-batch obligations is mapped to a test that ran in the final regression (names are resolved against the JUnit/Playwright reports by the artifact validator).
XB-19 / refund execution stays in **BATCH-05**; RB-1 and D-15-prime semantics are preserved (see `batch05-handoff-obligations.md`).

## XB-16 — sale-window boundaries and the reservation TTL

| # | Mandatory assertion | Evidence | Verdict |
|---|---|---|---|
| 1 | Reserve just before the sales start is refused (409) | `CanonicalReservationApiIT#TC_EVT_07_03_reserveHonoursTheSalesWindowBoundaries...` (`start-1s` -> 409) | covered |
| 2 | Reserve exactly at the start is accepted (inclusive) | same test (`start` -> 201) | covered |
| 3 | Reserve just before the end is accepted; exactly at the end is refused (exclusive) | same test (`end-1s` -> 201, `end` -> 409) | covered |
| 4 | An existing reservation is **not** disturbed by a later schedule change; its TTL is preserved | same test (schedule moved after the hold: ticket still RESERVED); `CanonicalEventApiIT#TC_EVT_07_03_changingTheScheduleLeavesExistingHoldsUntouched` | covered |
| 5 | A valid payment **inside** the TTL still succeeds after the schedule change | same test (`POST /api/payment/requests` -> 200/201 after the sale window was closed); live `L-02` for the normal path | covered |
| 6 | A **new** payment after the TTL is rejected | `Batch04ApiMatrixIT#R03_21_startingAPaymentExactlyAtExpiryIs409` (boundary is exclusive), `GetReservationPaymentApplicationServiceTest#anExpiredButNotYetSweptReservationCannotBePaid` | covered |
| 7 | An existing hold after its TTL is released by the sweep whatever the schedule says | `CanonicalReservationApiIT#TC_RES_03_01`, `Batch04ReservationConcurrencyIT#expiryReleasesALapsedUnprotectedHoldExactlyOnce` | covered |
| 8 | A payment already in flight keeps protecting the hold and is recovered (PENDING/COMPLETED protect; a verified FAILED releases) | `Batch04ClosureIT#R03_10`, `Batch04ReservationConcurrencyIT#aPendingOrCompletedPaymentProtects`, `PaymentRecoveryIT#reconciliationIssuesAPaidReservationAfterKafkaMovesTheEventToDlt`, `CanonicalLateIpnIT#TC_FIN_02_*` | covered |

Design-case ids that carry these assertions: R01-33, R01-34, R01-35, SUP-XB16-01..06, R03-06, R03-10, R03-15. No gap found; no test had to be added for XB-16 beyond the closure tests above.

## XB-18 — reservation-wide PD-16 allocation and persisted money

| # | Mandatory assertion | Evidence | Verdict |
|---|---|---|---|
| 1 | Exact reservation-wide allocation (remainder spread over the whole reservation, lowest ordinals take the extra cent), e.g. `[5001,5001,5000,5000]` | `PriceCalculatorTest#tcMon06CanonicalPd16Allocation`, `PriceCalculatorTest#aReservationsTotalIsSplitAcrossAllItsTickets`, `PriceCalculatorQaTest#PRC_12` | covered |
| 2 | Free reservation allocates 0 to every ticket; percent discounts round down; no overflow | `PriceCalculatorTest#freeReservationAllocatesZeroToEveryTicket`, `#percentDiscountRoundsDown`, `#percentDiscountNeverOverflows`, `#overflowIsAnErrorNotAWrongPrice` | covered |
| 3 | The persisted ticket prices equal the calculator and sum to the exact net total | `Batch04ReservationConcurrencyIT#theCanonicalPd16AllocationIsPersistedAcrossTheWholeReservation` | covered |
| 4 | Historical ticket data is not rewritten | `MigrationV16GuardIT#aConsistentDatasetMigrates...` (row hash identical before/after V16), `Batch04ApiMatrixIT#R01_03` | covered |
| 5 | The real Web shows the physical ticket count, the exact server total and the server price (not a client computation) | `buyer-flow.spec.mjs` `TC-MON-06 (Web)` (mocked, same allocation as the server), live `batch04-bundle.live.spec.mjs` `PD-16 remainder` and `bundle: quantity` (real backend) | covered |
| 6 | Money values in the persisted payment equal the reservation total | live `L-02` (`COMPLETED:MOCK:50000` for a 50 000 reservation), `Batch04ClosureIT#INT_13` | covered |

Design-case ids: PRC-01..16, SUP-XB18-01..03. PRC-15 (re-running the retired characterization test on obsolete code) is **SUPERSEDED_WITH_JUSTIFICATION** — the current behaviour is verified by items 1-5 above.
