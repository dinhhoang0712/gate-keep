# BATCH-04 → BATCH-05 handoff obligations

Nothing below is implemented by BATCH-04 and nothing is claimed as accepted.

| Id | Obligation | Why it is open | Evidence today |
|---|---|---|---|
| XB-19 | **Execute refunds** for payments in `REFUND_REQUIRED` (MOCK and VNPay), mark `REFUNDED`, operational report | RB-1 only records the durable obligation; D-15′ allows the hold to be released while the money is still owed | `Batch04ApiMatrixIT#R03_09`, `#R05_11`; payment rows are never altered by release |
| RB-1 | Completed payment on a cancelled event: reconciliation and operator workflow | state transition exists (`COMPLETED → REFUND_REQUIRED`), no executor | BATCH-03 design 05 |
| XB-PEND | Stuck `PENDING` payments protect holds indefinitely and keep counting towards the account cap | only PENDING/COMPLETED protect (D-15′); resolution of timeouts is payment reconciliation | F04-22, `R04_05` |
| R03-16 | "No provider record after the deadline" behaviour | owned by payment reconciliation | case `R03-16` DEFERRED |
| XB-16/18 | inherited obligations (TC-EVT-07-03, TC-MON-06) | **verified in BATCH-04** (calculator, persisted API, live Web) — listed so BATCH-05 does not re-open them | `SUP-XB16-*`, `SUP-XB18-*` in `test-cases.csv` |
| OSIV | global `spring.jpa.open-in-view` decision left unchanged (all BATCH-04 mutation paths audited: `osiv-mutation-path-audit.md`) | cross-module configuration | F04-21 -> **BATCH-12** (performance -> BATCH-14) |
| Security lists | three hand-maintained lists + permitAll default remain; BATCH-04 routes covered by `route-policy-matrix.md` and executable tests | shared security contract | F04-25 -> **BATCH-14** (central route-policy evaluation) |
| Guest HTTP IT | **closed in BATCH-04**: `Batch04ClosureIT#GST_01..03` (real PostgreSQL HTTP) | — | F04-13, SF-02 now RESOLVED_VERIFIED |
| Waitlist (BATCH-09) | fairness/ordering redesign; join-vs-reserve race IT | out of scope | F04-10, F04-20 |
| Online payment live coverage | WEB04-19 (payment-protected hold) is **hybrid evidence**: the cancel request and reservation state are real, the payment-status read (`GET /api/payment/requests/by-reservation/*`, 404 while online payments are disabled) is a `page.route` stub backed by a real PENDING database fixture. Real online-payment integration coverage belongs to BATCH-05 | online payments disabled in this runtime | `batch04-journey.live.spec.mjs` |
| Observations | rate-limit filter uses `Clock.systemUTC()`; ticket-type quota has no API upper bound | not part of the F04-17/F04-24 definitions | BATCH-14 |

## Accepted BATCH-04 state for BATCH-05 (final)
Accepted state = the commit tagged `batch-04-v1.0` on `main` (predecessor `a58dd33`, tag `batch-03-v1.0`). Not implemented here, handed over as facts:
- **Migration:** `V16__reservation_inventory_integrity.sql` (applied on the main database, checksum `-892570144` in Flyway history; never edit - any change is a new forward migration).
- **Locks:** account advisory lock namespace `0x0B04_0001` (key = SHA-256 of the normalised owner); order L0 waitlist entry -> A account -> G event admission gate -> L1 event -> L2 reservation anchor -> L5 -> L3 ticket type -> L4 coupon; `lock_timeout` 5 s -> 503 + `Retry-After`.
- **Semantics:** cap 10 physical RESERVED tickets per owner; exclusive expiry (`now >= expiresAt`, evaluated after the locks); buyer cancel owner-only/idempotent; only PENDING/COMPLETED payments protect a hold; REFUND_REQUIRED releases the hold and keeps the payment row (D-15-prime); PD-16 reservation-wide price allocation.
- **Open for BATCH-05:** R03-16, XB-19 refund execution, RB-1 workflow, PENDING recovery (F04-22/23/26), and the real online-payment verification that WEB04-19 (hybrid evidence: one payment-status read stubbed with `page.route`) could not give because online payments are disabled locally.
- **Dataset v3.0 (actual final counts):** 195 seed scenarios (113 PAID, 23 FREE_CONFIRMED, 39 BUYER_CANCELLED, 20 EXPIRED_BY_SYSTEM) + 24 baseline + 11 retried = 230 reservation ids; 398 tickets (268 ISSUED, 130 CANCELLED); 157 payments (121 MOCK COMPLETED, 23 FREE COMPLETED, 13 MOCK FAILED, 0 PENDING); 60 events, 190 ticket types, 120 Identity accounts. QA-generated holds and accounts were removed on the Project Owner's instruction after the earlier 252/14 report (`final-reconciliation.md` section 3); MOCK amounts are not revenue.
- **Regression tests to keep green:** `Batch04ReservationConcurrencyIT`, `Batch04ConcurrencyMatrixIT`, `Batch04ApiMatrixIT`, `Batch04ClosureIT`, `Batch04RoutePolicyIT`, `Batch04RateLimitIT`, `CanonicalReservationApiIT`, `MigrationV16GuardIT`, `PaymentRecoveryIT`, `CanonicalLateIpnIT`, `EventAdmissionContentionIT`.
- **Caution for live runs:** the BATCH-03 live spec rewrites tracked BATCH-03 screenshots (restore them if you re-run it) and the legacy live/BATCH-02 specs create `QA-<epoch>` fixtures and `@example.test` accounts; Identity limits registration to 5 requests/60 s/IP.
