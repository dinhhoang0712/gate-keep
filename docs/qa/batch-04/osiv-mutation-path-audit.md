# BATCH-04 — OSIV / stale-state audit of every reservation and inventory mutation path (F04-21)

`spring.jpa.open-in-view` is **not changed** (global change owned by BATCH-12; performance by BATCH-14). No optimistic-lock annotations were added to unrelated entities.
The rule verified below: *no entity that a mutation relies on is loaded before the lock that protects it; state is re-read after the lock; counters are changed only under the ticket-type row lock.*

| Mutation path | Pre-lock reads | Locks (order) | Fresh read after lock | Evidence |
|---|---|---|---|---|
| Reserve (`ReserveTicketApplicationService`) | scalar projection of the ticket type (event id, bundle size) | A account -> G/L1 event -> L3 ticket type `FOR UPDATE` -> coupon `FOR UPDATE` | ticket type re-read under L3; bundle size re-judged if edited meanwhile | `Batch04ConcurrencyMatrixIT#R02_*`, `INT_18`, `Batch04ReservationConcurrencyIT#sameAccountAcrossEventsAndTypes` |
| Buyer cancel (`CancelReservationApplicationService`) | **scalar** ownership query (no entity; SF-01 root cause removed) | L2 reservation anchor -> L3 ticket type -> L4 coupon | tickets re-read after L2 | `duplicateAndConcurrentCancellationReleaseExactlyOnce`, `R05_15`, `R05_16`, `Batch04ClosureIT#R05_25` |
| Expiry sweep (`ReservationExpiryService`) | candidate ids only | G/L1 event shared -> L2 -> L3 -> L4; Clock read after the locks | tickets re-read after L2; protection re-judged | `ReservationExpiryServiceTest`, `expiryReleasesALapsedUnprotectedHoldExactlyOnce` |
| Confirm / payment completed (`ConfirmReservationApplicationService`) | event id read unlocked (scalar) | L1 -> L2 -> L3 | tickets re-read after L2 | `Batch04ClosureIT#INT_13`, `INT_11_INT_12` |
| Payment failed release | via the cancel/expiry release path above | as above | as above | `Batch04ClosureIT#INT_14` |
| Waitlist promotion (`WaitlistPromotionService`) | none that is acted upon | L0 entry (`FOR UPDATE SKIP LOCKED`) -> A -> G -> L1 -> L2 -> L5 -> L3 -> L4 | entry re-judged under L0 | `INT_06`, `INT_07`, `R04_14` |
| Waitlist join / leave | scalar preview | L0 (leave) / event shared + L3 (join) | entry/type re-read under the lock | `INT_03`, `R05_24` |
| Guest invitation (`InviteGuestsApplicationService`) | none | event shared -> L3 ticket type `FOR UPDATE` | quota + waiting share evaluated under L3 | `Batch04ClosureIT#GST_01..03`, `INT_17` |
| Transfer / void of a ticket | scalar reservation id | L2 -> per-ticket `FOR UPDATE` | ticket read under the lock | existing BATCH-03 tests (no ticket-type counter is touched by these paths) |

Outcome: no confirmed lost-update or stale-snapshot defect remains on a BATCH-04 path. The one real defect of this class (SF-01: concurrent cancel released inventory twice) was fixed and has a regression test.
Limitation: OSIV remains enabled at the framework default for the rest of the project -> BATCH-12; load/perf characteristics of the locking -> BATCH-14.
