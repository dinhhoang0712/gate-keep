# 10 - Cross-Domain Integrity (B02, B03, B04 reviews and cross-batch checks)

## 1. B02 - identity, authority, security

| Review item | Finding |
|---|---|
| Authentication, refresh, logout, verification, reset, lockout, role isolation, admin audit | accepted (76/77 TC); nothing in the MOCK-only decision touches them |
| Current Authority | ticketing resolves authority against Identity on each request (fail closed; B05 SUP-AU-01..04 verify it for payment routes but have no per-TC evidence) |
| Session management | unchanged; mobile and web use the same refresh model |
| Verified-email gate | BRule-004/PD-08: gates **new** reserve/waitlist/payment; recovery of an existing payment obligation is not blocked (AC-PAY-01-04/05, 02-04, 03-04). MOCK checkout keeps this gate (`require-verified-email=true`) |
| Payment-related deferred obligations | WP-08B and FR-PAY-09 remainder. B05 delivered the admin lookup/list/provider-events/financial-case endpoints (`AdminPaymentController`, ROLE_ADMIN); the B05 TCs that would prove them (`PAY-09-01..03`, `SUP-AD-01..05`) have no per-TC evidence, so B02's PARTIAL stays PARTIAL (F-15) |
| Distributed rate limiting | B02 deferral to B14 unchanged; payments-per-window default 20 (`ticketing.rate-limit.payments-per-window`) |
| Security guarantees to preserve | no weakening proposed. In fact F-01/F-02 *strengthen* the posture (no unguarded outbound provider call; forceOutcome control) |

**Conclusion:** the new scope does not affect any B02 acceptance condition. No B02 reopening.

## 2. B03 - events, catalog, cancellation, storage

| Review item | Finding |
|---|---|
| Event lifecycle / gate (V14) | DRAFT -> PUBLISHED -> CANCELLED; event gate lock is the first lock in the order Gate -> Event -> Reservation -> Ticket (B04 `04-Transaction-and-Lock-Graph.md`, B06 lock-order tests) |
| Public catalog, ownership, ticket types, sales window | payment-agnostic |
| RustFS banners (V15) | independent of payment; its acceptance report is separate |
| **Cancellation and unfulfilled reservations** (FR-EVT-03/10, PD-03, BRule-023) | rule set: stop reserve/payment immediately; hold without protected payment is cancelled; a **protected PENDING payment** is kept and reconciled; issued tickets are not auto-REFUNDED; the gate refuses cancelled-event tickets (B06 F6-08). With MOCK-only: MOCK/FREE payments are never PENDING for long (synchronous), so the "pending protected" branch applies in practice only to the historical VNPAY record. Event cancellation with issued MOCK/FREE tickets closes as `NON_FINANCIAL_CLOSE` and promises no money back |
| Historical financial protection | `EventCancellationObligationAdapter` still opens the correct case for VNPAY rows by `provider_environment`; nothing is weakened. Must stay in B05/B06 regression |
| B07/B08 dependencies | XB-B07-02 (gate refuses CANCELLED events), cancellation notice wording (XC-23) |
| Open items | `TC-EVT-07-03` partial (hold/schedule belongs to B04), `TC-MON-06` owned by B04, `TC-CONC-11` closed in B06 as SATISFIED_LOCAL |

**Conclusion:** no B03 reopening. One wording obligation: FR-EVT-10 and cancellation e-mails/UI must be reviewed so that MOCK/FREE holders are not promised a monetary refund (B13).

## 3. B04 - reservation, inventory, locks

| Review item | Finding |
|---|---|
| Overselling prevention, physical ticket cap, quota restoration, account advisory lock, event gate | accepted (28 AC PASS, 1 with deferred assertion). The MOCK-only scope creates no new write path to inventory: MOCK/FREE go through the same Confirm/Cancel services |
| Idempotency | one payment per reservation (BRule-006); concurrent first requests -> one payment (AC-PAY-02-03, TC-PAY-02-03 unexecuted per TC) |
| Transaction ordering | payment creation/outbox in one transaction; provider call outside any business lock (SUP-LK-03/SUP-RF-11 partial); sync F-01 fix must keep "no provider call inside a transaction" |
| Pending-payment reservation protection | BRule-003: not swept, not buyer-cancelable, still counts toward the account cap (F04-22) until resolved. Needed for the historical hold; evidence SUP-IV-01..04 has **no per-TC rows** |
| Hold expiry in MOCK-only | MOCK completes in the request; a hold expires at TTL 10 min server time (exclusive) |

Regression obligations (also in `cross-batch-obligations.csv`):

| Batch | Obligation | Trigger |
|---|---|---|
| B09 (coupon/pricing) | XB-16 window obligation, XB-18 bundle allocation, FREE via 100% coupon (AC-PAY-08-01..03), PD-16 allocation `[5001,5001,5000,5000]` | any pricing/coupon change |
| B10 (waitlist) | offer -> reservation -> MOCK payment keeps account cap and gate order; SUP-IV-01/03 | waitlist promotion changes |
| B12 | OSIV pre-lock entity-load audit (XB-B12-01) for any changed payment/ticket path, including the F-01 gate; `Batch04ClosureIT` and `MigrationV16GuardIT` stay in the regression set | F-01/F-02 fixes |
| B14 | route-policy matrix for payment/admin routes (SUP-AU-06) and rate limits for `POST /api/payment/requests` | route changes |

**Conclusion:** no B04 reopening; keep all B04 locking evidence in the final regression. B05's SUP-IV/SUP-PR/SUP-RS TCs must be executed so B04's cross-batch assumptions are proven, not inherited.

## 4. Cross-domain checks performed

| Check | Result |
|---|---|
| Does any non-payment module depend on a VNPay type? | no: `catalog` uses ports (`ReservationPaymentGuardPort`, `RefundReservationUseCase`) implemented by payment adapters; grep shows only payment classes use `OnlinePaymentPort`/`VnpayGateway` |
| Is ticket issuance coupled to the provider? | no: driven by `payment-completed` outbox event; MOCK/FREE and VNPay share it |
| Are events/outbox topics affected? | no topic or name changes proposed (`payment-completed`, `payment-failed`, `payment-refunded` remain) |
| Are DB contracts affected? | none: V17 CHECKs already allow MOCK_SIMULATED/FREE/VNPAY_* |
| Reports/dashboard | **conflict F-04**: revenue semantics |
| Mobile | parity gap and F-01 auto-sync (XC-19) |

## 5. Dashboard / revenue conflict (F-04) in detail
* Current code: `EventReportService` sums `amount_cents` of all COMPLETED payments and counts REFUNDED amounts; `payments.csv` exports provider.
* Planned (B05 `SUP-ENV-04`, B06 `XB-B11-01`): only `VNPAY_PRODUCTION` counts as revenue.
* A MOCK-only release has no `VNPAY_PRODUCTION` rows -> revenue 0 -> the APP-07 dashboard shows no sales value.
* BRule-020 text supports counting simulated/sandbox payments. Recommended resolution (D-05): count MOCK as **simulated revenue**, displayed with an explicit label and excluded from any "real revenue" figure that a future provider would feed.

## 6. Historical anomalies and B12 reconciliation obligations
All figures below are *as last recorded* and **must be re-queried read-only** before any B12 action; none was queried here.

| Group | Recorded | Note |
|---|---|---|
| Orphan voided rows (no ticket) | 274 historical, provenance unproven; all with reason "transferred to another account" and 0 TRANSFERRED tickets existed | manifest + sha256 `voided-historical-274.txt` |
| Test contamination | 52 rows, proven test leakage (topic count 326 = rows 326; 52/52 ids in topic) | `voided-test-contamination-52.txt`; cause F6-12 fixed |
| Orphan check-ins | 8 (4 ACCEPTED + 4 DUPLICATE) referencing absent ticket ids; 10 total `checkin_records` incl. 2 valid | `checkin-orphans-8.txt` |
| Subsequent legitimate/QA rows | 6 Dataset v5.0 + 18 BATCH-06 live QA transferred tickets, all matching real tickets | `live-qa-fixture-inventory.csv` (37 tickets over 9 live runs) |
| 346 vs 350 | 346 at 16:31Z (manifest) = 326 + 6 + 14; 350 at 23:56 local final = 326 + 6 + 18. The inventory file shows 9 live runs x 2 voided = 18; runs `165233` and `165359` (run ids are UTC; their fixture files were written at 23:52 and 23:54 local = 16:52 and 16:54Z, after the 16:31Z manifest) account for the +4. **Reconciled from artifacts; live database not queried** | F-11 |

The anomaly manifest states that none of the 326 orphan voided ids equals a current ticket id (so none can deny or admit a legitimate ticket) and that `voided_tickets` is a deny list that can never authorize admission. B07's code still reads `voided_tickets` (`tryAccept`); that property must be re-checked when B07 is accepted.

Exact B12 obligations:
1. Re-run the read-only anomaly queries on the current database; compare with the three manifests (hash the id lists).
2. Re-prove: zero of the 326 voided ids and zero of the 8 orphan check-in ticket ids equals any current `tickets.ticket_id`.
3. Reconcile the live `voided_tickets` count: expected `326 + 6 + 18 + (rows from any later QA/B07 fixtures)`; explain any other delta.
4. Establish provenance of the 274 (seed script history, outbox history, `ticket-voided` topic offsets) - an unproven hypothesis today.
5. Propose a controlled cleanup or a retention rule; execution only with separate Owner authorization, backup and rollback evidence; never as part of a feature batch.
6. Keep the Kafka `ticket-voided` end offset and outbox row counts in the reconciliation (B06 recorded 350).

## 7. Preserved invariants checklist (for every later regression)
Lock order Gate -> Event -> Reservation -> Ticket -> Advisory -> Financial leaf; provider calls outside transactions; `REFUNDED` only with confirmed money; RESERVED + PENDING never auto-released; one ISSUED ticket per lineage; `voided_tickets` deny-only; QR carries opaque ids only; verified-email gate for new payments only.
