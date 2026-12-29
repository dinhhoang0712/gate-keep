# 03 - Scope Change Proposal CR-SCOPE-002: MOCK-only payment for the course release

| Field | Value |
|---|---|
| Identifier | **CR-SCOPE-002** (verified unused; CR-SCOPE-001 is the only existing one) |
| Status | **PROPOSED - not approved. The canonical BA (v2.1.1) is not modified by this document.** |
| Requested by | Project Owner decision, 2026-12-13 |
| Baseline affected | BA v2.1.1 (70 FR / 277 AC) - proposed as a delta document, version 2.1.2 |
| Related records | CR-SCOPE-001 (Web-first); SCR-05-01 (B05 local mock-based acceptance, 2026-12-12) |
| Approvals required | Technical Lead (all items in section 12), Project Owner (section 3 confirmation already given) |

## 1. Original assignment scope

APP-07 Reliable Event Ticketing: signed QR check-in, **simulated** ticket purchasing, intermittent-network tolerance, duplicate detection, offline queue, dashboard, audit trail, concurrency testing, clock-skew testing, load testing. The assignment already says purchases are simulated; real gateway integration is not named in it. The v2.1.1 baseline nevertheless specifies VNPay behaviour (FR-PAY-04..07, PD-12, BRule-008).

## 2. Project Owner decision (2026-12-13)

The course release uses simulated payment only. In scope: MOCK customer checkout, FREE acquisition, a Provider Simulator for isolated Dev/QA verification, existing payment-state integrity, existing asynchronous ticket issuance, financial safety and historical compatibility. Out of the release acceptance scope: VNPay, MoMo, ZaloPay, Stripe and any real gateway. The decision does **not** authorize deleting integrations, historical payment data or financial safety mechanisms.

## 3. Business justification

1. Matches the instructor assignment ("simulated ticket purchasing").
2. The only real attempt (G5-A) stopped at the provider before any card step: merchant terminal not approved (SCR-05-01 section 2). Continuing is outside the team's control and does not improve the graded outcome.
3. Frees effort for the original APP-07 items that are not accepted yet: check-in, offline queue, dashboard, clock-skew and load testing (`02-APP07-Assignment-Traceability.md`).
4. Removes the public-tunnel/IPN exposure risk from the release.
5. Keeps correctness: the financial-safety design is provider-agnostic and is proven on a simulator.

## 4. Previous payment scope (BA v2.1.1)

FR-PAY-01..10 (42 AC) with VNPay as the primary method: hosted payment URL, signed IPN, querydr sync, scheduled reconciliation with 5-min/30-min/24-h follow-ups, late-capture refund obligations, admin-triggered full VNPay refund (PD-12), MOCK as a non-production helper (BRule-020 counts "simulated/sandbox" payments in revenue).

## 5. Proposed payment scope

| Class | Content |
|---|---|
| **Required current-release functionality** | MOCK customer checkout; FREE completion; idempotent payment identity; buyer/admin lookup; async ticket issuance through the outbox; reservation-hold protection; financial cases with non-financial disposition for MOCK/FREE; capability registry; verified-email gate |
| **QA-only simulation** | Provider Simulator (in-process signed provider fake in tests) used to prove IPN/sync/reconciliation/late-capture/refund-claim safety; `forceOutcome` hook under `allow-force-outcome`; Dataset seeders |
| **External integration excluded from the current release** | VNPay initiation, IPN as a customer flow, querydr recovery as a scheduled/real job, actual provider refund execution, public tunnel/IPN proxy, Sandbox gates G5-A..D (SUP-SX-01..09), MoMo/ZaloPay/Stripe |
| **Historical data protection** | the PENDING VNPAY payment `d6344a95-...` and reservation `5b57661f-...`, `payment_provider_events`, `UNKNOWN_LEGACY`/`VNPAY_SANDBOX` attribution, V3/V6/V13/V17 schema |
| **Future extension (preserved, not delivered)** | provider registry, VNPay adapter, reconciliation/recovery switches, refund claim engine, DWP-EXT-PAY (docs/design/batch-05/14) |

## 6. Affected FR (10 directly + 14 indirectly; full table in `requirement-scope-impact.csv`)

Direct: FR-PAY-01, 02, 03, 04, 05, 06, 07, 08, 09, 10. Indirect (clarify/regress): FR-RES-03/04/05, FR-EVT-03, FR-EVT-10, FR-TKT-01/02/06/08, FR-CPN-03, FR-RPT-01/02, FR-NTF-02, FR-IDN-05. No FR is deleted or renumbered.

## 7. Affected AC (all 42 FR-PAY AC classified)

| Treatment | Count | AC |
|---|---|---|
| RETAIN_REQUIRED_RELEASE | 20 | AC-PAY-01-02..05, 02-01..04, 03-01..04, 07-02, 08-01..03, 09-01..03, 10-07 |
| MODIFY_ADD_MOCK_VARIANT | 1 | AC-PAY-01-01 (text says "VNPay mode") |
| RETAIN_SIMULATOR_ONLY | 17 | AC-PAY-04-01..03, 05-01..03, 06-01, 06-03, 06-05, 06-07, 07-03, 10-01..06 |
| RETAIN_HISTORICAL_PROTECTION | 3 | AC-PAY-06-02, 06-04, 06-06 |
| EXCLUDE_FROM_RELEASE_ACCEPTANCE | 1 | AC-PAY-07-01 (provider refund execution) |
| Total | 42 | |

"Excluded from release acceptance" means: the AC is not required to be demonstrated for release. The AC text stays in the baseline marked `EXCLUDED_BY_CR-SCOPE-002`, with its tests kept. "Simulator only" means: must be demonstrated on the signed simulator, because the financial invariant protects data that still exists.

## 8. Affected business rules and policy decisions

| Id | Current text (summary) | Proposed change |
|---|---|---|
| BRule-008 | VNPay signature + amount + state verified; browser not authoritative | scope note: applies to the retained IPN/sync code and the historical record; not exercised by release demos |
| BRule-009 | verified late collection -> one REFUND_REQUIRED; unresolved never auto-failed | unchanged; verified on simulator |
| BRule-020 | revenue from confirmed (simulated/sandbox) payments | **clarify** how MOCK revenue is labelled and reported (D-05) |
| BRule-003, PD-02 | protected payment is never auto-released | unchanged; protects the historical hold |
| BRule-023, PD-03 | cancellation classes, no fabricated refunds | add: MOCK/FREE use non-financial disposition |
| PD-12 | keep full VNPay refund + ADMIN workflow; do not fake MOCK/FREE/GUEST money | keep as future capability; refund execution disabled in release |
| PD-13, BRule-006 | payment idempotency | unchanged |
| BRule-004, PD-08 | verified email gates new payment | unchanged |

## 9. Affected API contracts (no change proposed to any route, DTO or schema)

`POST /api/payment/requests` (method resolved server-side; MOCK/FREE only in release), `GET /api/payment/capabilities` (VNPAY absent), `GET .../by-reservation/{id}`, admin payment endpoints, financial-case endpoints. `POST /api/payment/vnpay/sync/{txnRef}`, `GET /api/payment/vnpay/ipn` and `POST /api/payment/requests/{id}/refund` stay as contracts but are not release behaviours. **One behaviour correction is proposed** (not a contract change): `vnpay/sync` must not call the provider while recovery is disabled (F-01, D-02).

## 10. Affected QA cases

* B05: 188 TC retained with original ids; re-classified in `b05-test-case-reconciliation.csv`: 33 MOCK/FREE required, 62 simulator, 39 shared integrity, 28 historical compatibility, 2 superseded (replacement required), 14 future-batch, 10 external-only excluded. None becomes PASS because of the scope change.
* BA: TC-PAY-* planned tests in `requirements-traceability.csv` keep their ids; the delta file adds a `release_scope` column rather than editing rows.
* Critical test protocols CT-03, CT-09, CT-15 (BA doc 24) use a fake VNPay: they remain valid as simulator protocols; CT-13 load stays in B16.

## 11. Historical compatibility

No data migration, no schema change, no record edit. `UNKNOWN_LEGACY`, `VNPAY_SANDBOX`, `MOCK_SIMULATED`, `FREE` stay valid; V17 constraints stay. The protected payment stays PENDING until authoritative provider evidence (`07-Historical-Payment-Protection.md`). The `VNPAY_PRODUCTION` value stays allowed.

## 12. Release acceptance changes and required Technical Lead approvals

| Change | Approval item |
|---|---|
| VNPay/MoMo/ZaloPay/Stripe excluded from release acceptance; 9 SANDBOX TC remain DEFERRED_EXTERNAL | D-01 |
| AC-PAY-01-01 gets a MOCK variant; AC-PAY-07-01 excluded; 17 AC simulator-only; 3 AC historical-protection | D-01 |
| Corrective change F-01 (sync gate) | D-02 |
| Release configuration guard for forceOutcome/MOCK (F-02) | D-03 |
| MOCK success rate for demo (F-03) | D-04 |
| Revenue/dashboard semantics for MOCK (F-04) | D-05 |
| Documented exception for AC-PAY-06-04 on the historical payment (F-05) | D-06 |
| Live verification checkpoint for the protected payment | D-07 |
| The in-test simulator satisfies "Provider Simulator" | D-08 |
| B05 acceptance-condition record (F-06) | D-01 |

Complete list with options and recommendations: `12-Technical-Lead-Decision-Register.md`.

## 13. What this proposal explicitly does not do

It does not edit `docs/ba`, does not delete or disable code, does not change a Flyway migration, does not alter any record, does not promote a single test to PASS, and does not claim that MOCK-only simplifies the safety work: the financial-safety assertions (57 invariants without per-TC evidence, 22 partial) remain required.
