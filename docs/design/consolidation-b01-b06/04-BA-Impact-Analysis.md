# 04 - BA Impact Analysis (BATCH-01 review)

Scope: reconcile the MOCK-only payment decision with the canonical BA v2.1.1 and list **proposed** changes only. Nothing under `docs/ba` is edited. Row-level data: `requirement-scope-impact.csv`.

## 1. Headline

The baseline is already largely compatible with a MOCK-only release:

* SRS constraint **C-01**: "course project, synthetic test data, **VNPay sandbox or mock**, no real monetary charge".
* State machine (`23-State-Transitions.md`, Payment): `[*] --> COMPLETED: FREE or mock success`, `[*] --> FAILED: mock failure` already exist.
* Business process (`14-Business-Processes.md:52`) and Data Dictionary (`25-Data-Dictionary.md:41`, provider enum FREE/MOCK/VNPAY) already model all three providers.
* Role/permission matrix (`12-Role-Permission.md`) contains **no** VNPay-specific rule: no change.

The delta is therefore narrow: VNPay is named as *the* payment mode in a limited set of places, and revenue/report wording needs one clarification.

## 2. Document-by-document reconciliation

| BA document | VNPay-bound content | Proposed change (CR-SCOPE-002 delta only) |
|---|---|---|
| 01-BRD | line 23 lists payment in the MVP critical chain | none (payment stays); add one sentence: payment = MOCK/FREE for the course release |
| 02-PRD | no VNPay text | none |
| 03-SRS | FR-PAY-04/05/06/07 rows (lines 44-49) name VNPay; NFR-02/03 use "fake signed VNPay"; NFR-08 mock provider; C-01 | mark FR-PAY-04..07 `release_scope=SIMULATOR_ONLY/EXCLUDED`; NFR-02/03 stay as simulator protocols; C-01 unchanged |
| 04-Business-Rules | BRule-008 (VNPay verification), BRule-020 (revenue "simulated/sandbox") | BRule-008 scope note; BRule-020 clarification D-05 |
| 05/06 Use Cases, Acceptance | AC-PAY-01-01 "VNPay mode" and 15 VNPay mentions in `06-Acceptance.md` | AC-PAY-01-01 gets MOCK variant; others get a `release_scope` tag; no text deleted |
| 07-Backlog, 08-RTM | RTM rows 137-139 etc. map FR-PAY-05 to `OnlinePaymentApplicationService` | RTM stays; add `release_scope` column in the delta |
| 12-Role-Permission | none | none |
| 13-Decision-Tables | line 32 "VNPay positive amount -> PENDING / Signed payment link"; line 48 "verified VNPay collection -> admin exception, full refund only" | add MOCK row "positive amount, MOCK -> COMPLETED/FAILED synchronously"; keep VNPay rows as future/historical |
| 14-Business-Processes | line 52 already branches FREE / MOCK / VNPAY | none |
| 17-Product-Scope, 18-Feature-Catalog | FEAT-PAY-04/05/07 name VNPay; no CR-SCOPE-002 | add CR-SCOPE-002 paragraph under CR-SCOPE-001; feature rows tagged |
| 20-Policy-Decisions | PD-12 "keep full VNPay refund, ADMIN workflow ..., do not fake MOCK/FREE/GUEST money"; PD-13 | PD-12: keep as future capability, refund execution disabled in release; no new PD number |
| 22-FSD-Index, functional/PAY.md, RFD.md | PAY.md 10 and RFD.md 3 VNPay mentions | tag the same FR/AC |
| 23-State-Transitions | `[*] --> PENDING: VNPay` | annotate: reachable only by historical/Provider-Simulator data in release |
| 24-Quality-Acceptance | CT-03, CT-09, CT-15 use fake signed VNPay; CT-13 reference load | CT-03/09/15 remain valid simulator protocols; CT-13 untouched |
| 25-Data-Dictionary | provider FREE/MOCK/VNPAY | none |
| requirements-traceability.csv (277 rows) | PAY rows planned TC | add `release_scope` in the delta; do not rewrite rows |

Proposed delivery: a single `docs/ba-delta/CR-SCOPE-002.md` plus machine-readable tags (not created here), version label 2.1.2, with a regenerated manifest. The canonical files remain byte-identical.

## 3. Exact affected requirements

* **FR-PAY-01..10 (42 AC)**: classified in `03-...Proposal.md` section 7. 20 retained for release, 1 modified, 17 simulator-only, 3 historical-protection, 1 excluded.
* **Related FR to clarify or regress (14)**: FR-RES-03/04/05, FR-EVT-03, FR-EVT-10, FR-TKT-01/02/06/08, FR-CPN-03, FR-RPT-01/02, FR-NTF-02, FR-IDN-05.
* **Unaffected**: the other 46 FR (identity, event, type, device, check-in, offline, waitlist, guest, remaining report/notification items).

## 4. Business-rule and decision-table findings

1. **BRule-020 versus the planned revenue filter (F-04, P1).** BRule-020 counts revenue "from actual confirmed (simulated/sandbox) payment". B05 TC SUP-ENV-04 and B06 obligation XB-B11-01 say "revenue = VNPAY_PRODUCTION only; MOCK never revenue". Current code (`EventReportService.java:96`) sums every COMPLETED payment. In a MOCK-only release the planned filter yields zero revenue and an empty dashboard. This must be settled before B11 (D-05). Options: (a) report MOCK as clearly labelled simulated revenue; (b) show real and simulated side by side; (c) keep zero and drop revenue from the dashboard. Recommendation: (b).
2. **PD-12 wording.** "Do not fake money for MOCK/FREE/GUEST" is consistent with B06's non-financial disposition; it must not be read as requiring a refund transaction for MOCK.
3. **FR-EVT-10 AC-EVT-10-01..03** speak of "pending protected" and "issued tickets are not automatically REFUNDED". In MOCK-only, "pending protected" can only concern the historical VNPAY record because MOCK resolves synchronously.
4. **State transitions.** No state is added or removed; `REFUND_REQUIRED` and `REFUNDED` stay reachable only through simulator or historical data.
5. **Permissions.** No change; refund route stays ROLE_ADMIN.
6. **Decision tables.** One new MOCK row; nothing deleted.

## 5. Unrelated policies deliberately left alone

Hold TTL (PD-02), event cancellation rules (PD-03), identity (PD-08), channel parity (PD-09), data retention (PD-15), ticket transfer cutoffs, check-in rules and the 70-FR structure are not touched by this review.

## 6. Risk if the BA delta is not approved

Acceptance would be judged against ACs that name VNPay: AC-PAY-01-01 has no MOCK expression, AC-PAY-04..07/10 require evidence the release will not produce. Graders and later batches (B09-B16) would see "42 AC FAIL/NOT_RUN" instead of "20 required PASS + 22 qualified". The change record turns that into an explicit, auditable scope decision.
