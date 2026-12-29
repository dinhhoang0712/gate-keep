# BATCH-04 — ADR and Decision Register

Scope: Reservation & Inventory (6 FR / 29 AC, BA v2.1.1, CR-SCOPE-001 WEB_FIRST). Baseline: `main` @ `a58dd33` (tag `batch-03-v1.0`, local tag only at the time of writing).
Status values: APPROVED (Technical Lead decision), IMPLEMENTED (code + executed evidence cited), OPEN.

| ID | Decision | Status | Where |
|---|---|---|---|
| D-01 | `POST /api/reservations/{id}/cancel`: 204 on release or repeat; 401/403/404/409/503; no email-verification requirement; ADMIN has no ownership bypass | IMPLEMENTED | `TicketController`, `ReservationQueryApplicationService.cancel` |
| D-02 | Injected `Clock`; expiry boundary is exclusive: `now >= expiresAt` = expired; business time read after locks | IMPLEMENTED | `ReservationExpiryService`, `GetReservationPaymentApplicationService` |
| D-03 | Coupon is per purchased unit (fixed per unit, percent floored per unit, capped at the unit price) | IMPLEMENTED | `PriceCalculator`, `Coupon.discountFor` |
| D-04 | Refund/void/transfer never restore `issued_count` (cumulative history counter) | PRESERVED | V16 does not reconcile it |
| D-05 | Account cap serialised by a PostgreSQL transaction-scoped advisory lock (no Redis, no counter table) | IMPLEMENTED | `ReservationLockAdapter` (namespace `0x0B04_0001`) |
| D-06 | Forward-only migration after BATCH-03: **V16** | IMPLEMENTED (isolated PG only; main DB not yet migrated) | `V16__reservation_inventory_integrity.sql` |
| D-07 | In-memory single-instance rate limit accepted; distributed limiting is BATCH-14 | PRESERVED | `RateLimitFilter` unchanged |
| D-08 | `GET /api/reservations/{id}` owner-only detail | IMPLEMENTED | `ReservationQueryApplicationService.getReservation` |
| D-09 | Lifecycle conflict is 409 *after* existence/authorization/visibility (404 for missing/out-of-scope) | IMPLEMENTED | `ReserveTicketApplicationService`, quote visibility |
| D-10 | Owner cancel retry after system cancellation returns 204; ownership check precedes idempotent success | IMPLEMENTED | `cancel` — scalar `isReservationOwnedBy` first |
| D-11 | Transaction-local `lock_timeout` (config `ticketing.reservation.lock-timeout-ms`, default 5000 ms); on timeout rollback and **503** + `Retry-After` | IMPLEMENTED | `ReservationLockAdapter.applyLockTimeout`, `GlobalExceptionHandler` |
| D-12 | No separate persisted discount column; `price_cents` per ticket + `coupon_id` keep reconciliation possible (sum of ticket prices = net total) | IMPLEMENTED (no schema change) | detail API omits gross/discount |
| D-13 | Keep >= 180 ticket types; extra types only for documented dataset scenarios | OPEN (Stage B) | Dataset v3.0 |
| D-14 | Bounded cleanup of eligible unprotected holds of CANCELLED events via the same cancel use case | IMPLEMENTED | `ReservationExpiryService`, `findReleasableHolds` |
| D-15′ | REFUND_REQUIRED does not itself protect an unfulfilled hold; PENDING and COMPLETED do. Release re-verified under locks; the payment obligation row is untouched | IMPLEMENTED | `Batch04ReservationConcurrencyIT#aPendingOrCompleted…` |
| D-16 | Validated CHECK on `tickets.status` (+ price >= 0, issued_count >= 0), guard-and-fail | IMPLEMENTED (isolated PG) | V16 |
| F04-22 | Account cap counts physical RESERVED tickets of the normalized owner, **including** holds of CANCELLED events and REFUND_REQUIRED holds until actually released; limit 10 physical tickets, checked multiplication `quantity × bundleSize`; holder name/email never count | IMPLEMENTED | `assertWithinAccountCap` |

## Cap-increasing paths (reviewed in source, not assumed)

The only code that creates `RESERVED` tickets is `ReserveTicketApplicationService.reserveOne`. Waitlist promotion calls it through `ReserveTicketUseCase`, so promotion and ordinary reserve share one locking protocol. Guest invitation and ticket transfer create `ISSUED` tickets and cannot raise the RESERVED count.

## Account key encoding

`key = int32 big-endian of the first 4 bytes of SHA-256("reservation-account:" + trim(lower(email)))` (UTF-8), advisory lock pair `(0x0B04_0001, key)` via `pg_advisory_xact_lock(int4,int4)`. Unrelated accounts may collide and merely wait for each other; a collision can never bypass the cap because the cap is recounted after the lock is held.
