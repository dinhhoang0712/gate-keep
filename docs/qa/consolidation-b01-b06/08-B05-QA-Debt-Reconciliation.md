# 08 - B05 QA Debt Reconciliation

Inputs (read-only): `docs/qa/batch-05/test-cases.csv` (188 TC, original ids), `tc-disposition-mock-scope.csv`, `dwp-tc-map-outstanding.csv`, `implementation-evidence.csv`, `test-execution-results.csv`, and B06 evidence (`docs/qa/batch-06`). Outputs: `b05-test-case-reconciliation.csv` (188 rows), `remaining-assertion-worklist.csv` (179 rows). Both are generated from the inputs by a deterministic rule set, not typed by hand. **No test was run in this review and no status was upgraded.**

## 1. Reported counts versus actual artifacts

| Reported | Actual (recomputed) | Match |
|---|---|---|
| 188 test cases | 188 (182 MANDATORY + 6 SUPPLEMENTARY) | yes |
| 9 fully verified | 9 (`SUP-LG-01,02,04..10`: REGRESSION_PASS of existing suites) | yes |
| 25 partially verified | 25 (PARTIAL_EVIDENCE) | yes |
| 9 external Sandbox deferred | 9 (`SUP-SX-01..09`, DEFERRED_EXTERNAL_DEPENDENCY) | yes |
| 10 isolated live deferred | 10 (7 SUP-WB + PAY-03-03 + SUP-LG-11/12) | yes |
| 4 operational/migration not executed | 4 (SUP-MG-09, SUP-SEC-02, SUP-DS-01, SUP-DS-02) | yes |
| 131 not mapped to execution evidence | 131 (NO_PER_TC_EVIDENCE_NOT_CLAIMED) | yes |

9+25+9+10+4+131 = 188. `test-execution-results.csv` still says NOT_RUN for all 188 by design (the B05 validator requires it); executions live in `implementation-evidence.csv` (37 rows).

Caution on "9 verified": they are *regression* passes of legacy classes (e.g. `CanonicalLateIpnIT`, `PaymentRecoveryIT`, `VnpayPaymentFlowIT`) re-run on 2026-12-12 against the B05 tree, not new B05 assertions.

## 2. Classification of all 188 test cases

Primary class (one per TC; ids preserved; a secondary class is given where two apply):

| Class | TC | Meaning |
|---|---|---|
| REQUIRED_MOCK_FREE_RELEASE | 33 | assertion about behaviour customers/admins get in the release |
| REQUIRED_PROVIDER_SIMULATOR | 62 | provider-driven state/financial safety proven on the signed simulator |
| SHARED_BUSINESS_INTEGRITY | 39 | holds for every provider (authority, races, locks, inventory, cases) |
| HISTORICAL_COMPATIBILITY | 28 | V17 guards, legacy regression, legacy VNPAY rows, signature vectors |
| SUPERSEDED_WITH_TRACEABLE_REPLACEMENT | 2 | TC-PAY-01-01 (VNPay 5,000,000 initiation; replacement = MOCK variant `TC-PAY-01-01-M`, to be authored) and SUP-LG-13 (rewritten tests; per-test mapping open) |
| FUTURE_BATCH_OBLIGATION | 14 | isolated live Playwright (B13/B15/B16) and operational gates |
| EXTERNAL_PROVIDER_ONLY_EXCLUDED | 10 | SUP-SX-01..09 and TC-PAY-07-01 (provider refund happy path) |
| **Total** | **188** | |

Rules (applied in `generators/gen_b05.py`, summarized): (1) a TC is *external-only* only if it cannot execute without a real provider or tunnel (SUP-SX-*) or tests a feature excluded by the Owner (TC-PAY-07-01); (2) anything proving a financial or security invariant on state that still exists - including the historical PENDING payment - stays `REQUIRED_PROVIDER_SIMULATOR`, `SHARED_BUSINESS_INTEGRITY` or `HISTORICAL_COMPATIBILITY`, never external-only; (3) provider-agnostic buyer/admin behaviour is `REQUIRED_MOCK_FREE_RELEASE`; (4) deferral of live UI/ops cases is `FUTURE_BATCH_OBLIGATION`, not a pass.

### Cross-tab: B05 disposition x consolidated class

| B05 disposition | MOCK/FREE | Simulator | Shared | Historical | Superseded | Future | External | Total |
|---|---|---|---|---|---|---|---|---|
| VERIFIED | 0 | 0 | 0 | 9 | 0 | 0 | 0 | 9 |
| PARTIALLY_VERIFIED | 1 | 13 | 9 | 1 | 1 | 0 | 0 | 25 |
| NO_PER_TC_EVIDENCE | 32 | 49 | 30 | 18 | 1 | 0 | 1 | 131 |
| DEFERRED_EXTERNAL | 0 | 0 | 0 | 0 | 0 | 0 | 9 | 9 |
| DEFERRED_ISOLATED | 0 | 0 | 0 | 0 | 0 | 10 | 0 | 10 |
| OPS/MIG not executed | 0 | 0 | 0 | 0 | 0 | 4 | 0 | 4 |

Reading: of the 179 non-verified TC only 10 are external-only. 153 (33 MOCK/FREE + 62 simulator + 39 shared + 19 historical) stay required, 2 need a replacement before release, 14 move to future batches. The Owner's decision therefore removes at most 10 of the 179 from the required set.

## 3. Financial and security invariants (must not be downgraded)

| B05 disposition | financial/security invariant = YES | NO |
|---|---|---|
| NO_PER_TC_EVIDENCE | **57** | 74 |
| PARTIALLY_VERIFIED | **22** | 3 |
| OPERATIONAL/MIG | 1 | 3 |
| VERIFIED / EXTERNAL / ISOLATED | 0 | 28 |

79 TC (57 + 22) are financial/security invariants without complete evidence; they form the P1 block of the worklist (79 rows). B05's final report cites "43 financial + 14 security" for the 57; the sum matches. None of them is classified external-only.

## 4. Reuse of B06 evidence

B06 did not record B05 TC ids in its assertion matrix (`assertion-coverage-matrix.csv` has no `TC-PAY-*`/`SUP-*` rows), and its own register marks B05-PREREQ as `MAPPED_PARTIAL`. Therefore **no B05 TC is upgraded**. For 17 TC the review lists a *candidate* B06 test (column `b06_candidate`, verdict `CANDIDATE_REQUIRES_ASSERTION_LEVEL_REVIEW`):

`TC-PAY-07-02, TC-PAY-07-03, SUP-RF-04, 05, 06, 08, 12, 14, 17, SUP-EC-01, 02, SUP-FC-05, 09, SUP-CP-01, 03, SUP-LG-02, SUP-RS-04`. `SUP-RF-16`, `TC-PAY-07-01` and `SUP-IV-04` have no B06 candidate.

Admissibility test a candidate must pass before it may be recorded as evidence for the B05 TC:

1. **Assertion**: it asserts the same observable as the B05 TC's `assertions` column (not a neighbouring invariant).
2. **Source revision**: B06 test sources executed equal HEAD `01ad01f` content (100/100 hashes verified in this review), so revision is acceptable for B06 test code. Production-source fingerprints were not recorded by B06; the working tree has no payment/catalog diff, so the production revision is HEAD as long as the test is re-run on a clean checkout of HEAD or the B07-free tree.
3. **Execution conditions**: Testcontainers PostgreSQL 16 + Kafka for `Batch06ClosureIT`; unit mocks in `PaymentRefundBoundaryTest` do not satisfy an L2 (real database) TC. `Batch06ClosureIT#TC_XB_04` is a configuration assertion; it covers SUP-CP-01/03 and SUP-RF-14 only partially (no live stack).

Likely outcomes on review: SUP-EC-01/02 (B06 `TC_EC_01/02/05/08/09`) and SUP-RF-08 (lineage guard, V18) are strong candidates; SUP-RF-17's only candidate (`TC_CONC_LO_01` lock-order) tests a different subject and probably fails the assertion test. These are predictions for the reviewer, not results.

## 5. Remaining assertion worklist (exact)

`remaining-assertion-worklist.csv` has one row per non-verified TC (RA-001..RA-179) with: action (`MAP_OR_EXECUTE` 131, `COMPLETE_MISSING_ASSERTIONS` 25, `KEEP_DEFERRED_EXTERNAL` 9, `RUN_ISOLATED_LIVE` 10, `RUN_OPERATIONAL_GATE` 4), the TC's own assertion list as the remaining assertion, B05 work package, candidate B06 evidence, priority and target gate.

| Priority | Rows | Definition |
|---|---|---|
| P1 | 79 | financial/security invariant, class simulator/shared/MOCK-FREE/historical |
| P2 | 74 | other required release, simulator, shared or historical TC |
| P3 | 16 | future-batch, superseded and operational rows |
| P4 | 10 | external-only (stay DEFERRED, not PASS) |

Exit rule for every row: status stays `NOT_RUN`/`NOT_CLAIMED` until executed with per-assertion evidence on the final source revision. Suggested execution order: (1) P1 simulator/shared rows owned by WP05-02/03/04 (`PAY-04..06`, `PAY-10`, `SUP-CB/PV/RC/RS/RF/FC/IV`); (2) MOCK/FREE rows (`PAY-01..03, 08, 09`, `SUP-CP`, `SUP-AD`); (3) migration guards `SUP-MG-01..08`; (4) live rows with B15/B16.

## 6. What this reconciliation does not claim

* No TC changes status; none is PASS because the provider is excluded.
* The 9 external TC remain DEFERRED_EXTERNAL; the Owner's decision explains why they are not release-required, it does not execute them.
* Nothing here proves the B05 behaviour is wrong; it proves the evidence is incomplete.
* An `AC` becomes PASS only when every one of its mandatory TC rows has per-assertion evidence. B05 still claims no AC.
