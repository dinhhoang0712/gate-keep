# BATCH-05 — Scope, baseline and reconciliation (Detailed Design)

Status: DESIGN ONLY. Nothing here is implemented, executed or accepted. Production code, `.env`, the main database and payment providers were not touched.
Canonical authority: BA v2.1.1, CR-SCOPE-001 (WEB_FIRST; Mobile/Expo deferred).

## 1. Baseline verification (2026-12-12)
| Item | Value |
|---|---|
| Local `main` HEAD | `d65ae7b68d3c6c325b9d9db2141e2209415f2a1f` |
| `origin/main` | same commit (`git ls-remote`) |
| Tag `batch-04-v1.0` | resolves to the same commit |
| Working tree | clean before this phase; only `docs/design/batch-05/` and `docs/qa/batch-05/` are added |
| Migrations | V1..V16 (V16 last); V17 is the next number and does not exist |
| Active payment provider (local `.env`) | `mock` |

## 2. Canonical scope: FR-PAY-01..10, 42 AC
Verified against `docs/ba/requirements.json` and `docs/ba/machine-readable-ac.json` by `docs/qa/batch-05/validate_batch05_artifacts.py`.

| FR | AC count | Policies |
|---|---|---|
| FR-PAY-01 | 5 | PD-02, PD-03, PD-08, PD-13, PD-16 |
| FR-PAY-02 | 4 | PD-13 |
| FR-PAY-03 | 4 | PD-13, PD-17 |
| FR-PAY-04 | 3 | PD-13, PD-17 |
| FR-PAY-05 | 3 | PD-13, PD-17 |
| FR-PAY-06 | 7 | PD-02, PD-03, PD-12, PD-17 |
| FR-PAY-07 | 3 | PD-12, PD-13 |
| FR-PAY-08 | 3 | PD-13, PD-16 |
| FR-PAY-09 | 3 | PD-08, PD-12 |
| FR-PAY-10 | 7 | PD-03, PD-12, PD-13 |

Ownership classes:
- **BATCH-05 owned:** the ten FRs above and all of their AC.
- **Inherited obligations (BATCH-05):** XB-02, XB-03/RB-1, XB-07, XB-11, XB-19, R03-16, F04-22, F04-23, F04-26, WEB04-19, BATCH-02 WP-08B, FR-PAY-09 history portions. Machine-readable in `docs/qa/batch-05/cross-batch-obligations.json`.
- **Closed, not reopened:** XB-16, XB-18 (CLOSED_VERIFIED). PD-16 allocation and sale-window code are untouched; the only interaction is the regression cases `SUP-PR-01/02`.
- **Shared cross-batch:** FR-EVT-10 (AC-EVT-10-01..03), ticket issuance TKT-01, reporting RPT-01.
- **BATCH-06:** ticket lifecycle, lineage and transfer semantics. BATCH-05 only designs the minimum safety boundary (refund claim blocks transfer; lineage rule "refund voids the currently valid ticket").
- **BATCH-07:** check-in. BATCH-05 only requires that a scan is refused while a refund claim is active.
- **Future operational:** distributed rate limiting and route-policy centralisation (BATCH-14), OSIV (BATCH-12), revenue reporting (BATCH-11).

Mapping caveat: no canonical document states "FR-PAY-xx -> BATCH-05" literally; the Technical Lead approved this mapping in the Detailed Design authorization.

## 3. Reconciliation of the 18 Preliminary Audit findings
Identifiers F-01..F-18 are preserved in `docs/qa/batch-05/findings.json`. All are static findings (source reading) or explicit hypotheses; **none was reproduced at runtime** (`reproduced_at_runtime=false`).

Identifier correction: the Preliminary Audit body (section 10) called the issued-ticket/cancelled-event gap "F-22" while its table named it **F-17**. They are the same finding; **F-17** is canonical and `findings.json` records the alias. No finding was invented.

New findings discovered while reading the transfer, check-in and refund code (explicitly labelled NEW, not part of the original 18):
- **F-19** automatic refund submission without ADMIN authorization (PD-03 "no bulk refund commands" versus the existing executor).
- **F-20** transfer or scan can interleave with a refund between claim and outcome; the ticket-side refund voids unconditionally (`TicketUsagePort.voidTicket`, whereas transfer uses `voidIfUnused`).

Corrections made while verifying (so they are not repeated):
- The Preliminary Audit said "payment paths do not acquire G". That is **wrong as stated**: `EventRepositoryAdapter.lockShared` takes the Event Admission Gate (`0x0B03_0001`, shared) before the event row lock, so new-payment creation and Confirm acquire G transitively. `settle`, refund claim/apply and the reconciler take L2 -> L5 only. Details in `03-Architecture-Providers-Locks.md`.
- The audit's provider statements about codes 04 and 07 were incomplete; see `07-VNPay-Contract-Verification.md`.

## 4. Sources read in this phase
BATCH-04: `05-Pricing-Specification`, `06-Database-and-Migration-Plan`, `07-API-Contract`, `10-ADR-and-Decision-Register`, `04-Transaction-and-Lock-Graph`, `account-lock-path-verification`, `osiv-mutation-path-audit`, `route-policy-matrix`, `final-reconciliation`, `test-execution-and-disposition`, `batch05-handoff-obligations`.
Code: payment module (all classes listed in the audit), `ConfirmReservation`, `CancelReservation`, `RefundReservation`, `GetReservationPayment`, `ExpireReservationsJob`, `TransferTicketApplicationService`, `SubmitCheckinApplicationService`, `TicketUsageAdapter`, `EventRepositoryAdapter` (gate), `SecurityConfig`, `RateLimitFilter`, `PaymentEventListener`, `OutboxRelayPublisher`.
Tests (bodies read, not only names): `CanonicalLateIpnIT`, `PaymentRecoveryIT` (refund and late-charge cases), `OnlinePaymentApplicationServiceTest` (reconcile cases), `VnpayGatewayTest` (query mapping, retries), plus the method inventory of `VnpayPaymentFlowIT`, `PaymentSyncTransactionIntegrationTest`, `CreatePaymentRequestApplicationServiceTest`, `CurrentAuthoritySecurityTest`, `VnpaySignerTest`, `ReservationPaymentFlowIT`.
Not read in full (limitation): the V16 evidence JSON under `output/`, remaining Identity-side authority code, mobile.

## 5. Existing tests that encode behavior superseded by approved decisions
These must be **rewritten with traceability, not silently deleted** (`SUP-LG-13`):
| Existing test | Encodes | Superseded by |
|---|---|---|
| `OnlinePaymentApplicationServiceTest#reconcileFailsAPaymentPastItsDeadlineThatTheProviderNeverSaw` | NOT_FOUND past deadline -> FAILED + `payment-failed` | D-01 |
| `PaymentRecoveryIT#reconciliationRefundsALateChargeWithNoIpn` | expiry-FAILED then late capture auto-refunded | D-01, D-06, OI-03 |
| `VnpayGatewayTest#queryMapsNotFoundPendingAndFailed` | status 02 -> FAILED mapping is acceptable | stays valid for 02 only if OI-01 is approved; 04/07 mapping must change |
| `VnpayPaymentFlowIT` expiry/late payment cases | depend on the deadline-failure branch | D-01 |

## 6. Handoff correction (without touching accepted evidence)
`docs/qa/batch-04/batch05-handoff-obligations.md` is accepted BATCH-04 evidence and is **not edited**. Its XB-19 row says "MOCK and VNPay". Canonical PD-12 and AC-PAY-07-02 override: **MOCK/FREE/GUEST never receive a fictitious refund**; a MOCK `REFUND_REQUIRED` obligation receives an audited non-financial administrative disposition (D-05). This document is the authoritative correction; BATCH-05 acceptance will cite it.
