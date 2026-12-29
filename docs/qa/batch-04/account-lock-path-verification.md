# BATCH-04 — Account advisory-lock path verification (WP04-QA01)

Scope: every code path that can **increase** the number of physical `RESERVED` tickets of one normalised owner (the F04-22 cap of 10), and proof that
each one runs under the account lock **A** in the approved order. Static evidence is from the source tree at the tested state
(`evidence/regression-summary.json`); runtime evidence is the named tests. **No deadlock-freedom proof is claimed** — the lock order is
a discipline verified by targeted real-PostgreSQL races, not a formal proof.

## 1. Cap-increasing paths (exhaustive search)

| # | Path | How it creates `RESERVED` tickets | Takes A? | Evidence |
|---|---|---|---|---|
| 1 | `POST /api/ticket-types/{id}/reservations` (`TicketController` → `ReserveTicketUseCase`) | `ReserveTicketApplicationService` line ~172, the **only** place that builds `TicketStatus.RESERVED` | yes: `locks.lockAccount(owner)` before the event gate | `ReserveTicketApplicationServiceTest#takesTheAccountLockBeforeTheEventGate…`; `Batch04ConcurrencyMatrixIT#R04_11_R04_12/R04_13` |
| 2 | Waitlist promotion (`WaitlistPromotionService.promote` → `ReserveTicketUseCase`, `fromWaitlist=true`) | same method (joins the promoter's transaction) | yes, inherited (A is taken inside the joined call) | `Batch04ConcurrencyMatrixIT#R04_14`, `#INT_07` |
| 3 | Guest invitation | creates `ISSUED` tickets directly, never `RESERVED` | n/a (does not touch the cap) | `InviteGuestsApplicationServiceTest`, `Batch04ConcurrencyMatrixIT#INT_17` |
| 4 | Transfer | voids one `ISSUED` ticket and issues another `ISSUED` ticket | n/a | `TransferTicketApplicationServiceTest` |
| 5 | Any status transition **into** `RESERVED` | none exists (`TicketStatus` exits of `RESERVED` are ISSUED/CANCELLED only) | n/a | source search: `TicketStatus.RESERVED` appears only at the builder above |
| 6 | Raw SQL / migrations | the V1 column default is `'RESERVED'`, but no application INSERT omits `status`; V16 adds `chk_tickets_status` | n/a | source search + `MigrationV16GuardIT` |

Result: exactly **one** cap-increasing implementation, reached by two entry points (public reserve, waitlist promotion); both pass through A.

## 2. Order and propagation (promotion → reserve)

`L0 waitlist entry (FOR UPDATE SKIP LOCKED) → A account advisory lock (0x0B04_0001, key) → G event gate → L1 event → L2 reservation/tickets → L5 payment → L3 ticket type → L4 coupon`
(L6 check-in is outside the reservation path). `promote()` is `@Transactional`; the nested `reserveTickets` joins it, so A is acquired **after** L0 and before G, identical to
the public path. Scalar projections are read before any lock; entities are loaded only with `FOR UPDATE`.

## 3. Real-PostgreSQL concurrency evidence (Testcontainers, latch-synchronised)

| Scenario | Test | Asserted |
|---|---|---|
| 2 parallel at 9 held, different types / same type | `R04_11_R04_12_…` | exactly one admitted; total ≤ 10 |
| 5 parallel tabs at 8 held | `R04_13_…` | exactly two admitted |
| waitlist promotion racing a direct reserve of the same owner | `R04_14_…` | total ≤ 10, no oversell |
| direct reserve racing promotion over the same quota | `INT_07_…` | no oversell |
| lock-key function: normalisation and different owners | `R04_16_…` | same key for case/whitespace variants, different for different owners |
| two different owners whose keys collide | `R04_17_…` | serialised, no deadlock, both succeed |
| a held lock of owner X | `R04_18_…` | owner Y not blocked |
| lock held by another transaction | `Batch04ReservationConcurrencyIT#aBlockedAccountLockEndsInABoundedTemporaryFailure…` | `lock_timeout` 5 s → 503 + Retry-After, nothing changed (D-11) |
| failed reserve rolls back | `Batch04ReservationConcurrencyIT#aRejectedReserveRollsBackCompletely…` | A released, cap not consumed |
| failure injected mid-write / outbox failure | `R02_08`, `R02_09` | whole transaction rolled back |
| mixed workload of every entry point | `INT_18` | counters equal persisted tickets, no deadlock, no unexpected exception |
| 60 buyers, 10 tickets | `Batch04ReservationConcurrencyIT#tcRes0203…`, `CanonicalReservationApiIT#TC_RES_02_03` | ≤ 10 winners, exact counters |

## 4. Limits of this verification

- Races are repeated a bounded number of times; they demonstrate the discipline, they are not exhaustive schedule exploration.
- Lock-order violations introduced by **other modules** (payment, check-in) calling into the catalog are covered only through the mixed workload and the BATCH-03 `EventAdmissionContentionIT`.
- `spring.jpa.open-in-view` remains at the framework default (see F04-21 in `findings-disposition.md`).
