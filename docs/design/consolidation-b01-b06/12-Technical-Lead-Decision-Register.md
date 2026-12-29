# 12 - Technical Lead Decision Register

Status of every row: **OPEN**. The Technical Lead review gate is the stopping point of this review; no implementation starts before decisions D-01 and D-02 at minimum. "Recommendation" is the reviewer's proposal, not a decision.

| Id | Decision required | Options | Recommendation | Blocks | Findings / refs |
|---|---|---|---|---|---|
| **D-01** | Approve CR-SCOPE-002: MOCK-only release scope, AC treatment (20 retain / 1 modify / 17 simulator-only / 3 historical-protection / 1 exclude), BA delta 2.1.2 without editing v2.1.1; and formally record the two B05 acceptance conditions that today rest on a user-message note (131 TC without per-TC evidence; recovery suspension for the historical payment) | (a) approve as proposed; (b) approve with changes to AC treatment; (c) reject / keep VNPay in release scope | (a). Also sign the B05 conditions in the same record | B09 design; any BA delta; B05 acceptance record completeness | F-06, F-19, `03-...Proposal.md` |
| **D-02** | How to close the outbound-call gap in `vnpay/sync` | (a) code change: gate sync on `vnpayRecoveryEnabled()` + negative IT; (b) release build with `vnpay.enabled=false` (no IPN/sync/refund beans); (c) both; (d) accept risk, document | (c): build/profile with `vnpay.enabled=false` for graded release, plus the code gate so a recovery checkpoint stays deliberate | the claim "no external provider call"; live checkpoint design | F-01, PC-16 |
| **D-03** | Protect `forceOutcome` in a MOCK-only release | (a) `.env.example` default false only; (b) plus startup guard bound to a release profile/property; (c) remove the hook from non-test builds | (b) | release candidate | F-02, F-13 |
| **D-04** | MOCK success rate | (a) keep 0.9 (random 10% failures; models flaky payment); (b) 1.0 default, 0.9 only in a named demo configuration; (c) per-request forced outcome only | (b). "Intermittent-network tolerance" is about connectivity, not random payment failure | demo reliability | F-03, PC-23 |
| **D-05** | Revenue/report semantics for MOCK payments (BRule-020 vs XB-B11-01 / SUP-ENV-04) | (a) MOCK counted and labelled "simulated"; (b) simulated and real shown separately; (c) MOCK excluded (dashboard revenue 0) | (b) | B11 design freeze; dashboard acceptance | F-04, FR-RPT-01/02 |
| **D-06** | Release exception for AC-PAY-06-04/06-06 on the historical PENDING payment while recovery is suspended | (a) accept with admin banner (current); (b) require a provider-free read-only alert; (c) resume recovery at a checkpoint | (a) now, (c) at the checkpoint | final acceptance wording | F-05 |
| **D-07** | Schedule the live read-only checkpoint (protected payment unchanged, effective flags, capabilities, no tunnel, no provider traffic) | before B16 final regression and before sign-off / only at sign-off / not planned | before B16 and at sign-off | live evidence for section 10 of the brief | `06-...md` section 3, `07-...md` section 6 |
| **D-08** | Accept "Provider Simulator" = in-test signed provider fake + MOCK adapter with forceOutcome (no deployable simulator service) | (a) accept; (b) require a deployable simulator in the dev stack | (a) | QA design for B15/B16 | F-14 |
| **D-09** | B07 acceptance condition: list and justify every modified accepted test and shared file (`Batch06LifecycleIT` TICKET_VOIDED -> EVENT_CANCELLED; SecurityConfig, CurrentAuthorityFilter, GlobalExceptionHandler, RateLimitFilter) | require at B07 gate / skip | require | B07 acceptance | F-10 |
| **D-10** | Clock-skew and offline test cases have no canonical FR/AC | (a) add TCs under FR-CHK-04/06 in the BA delta without renumbering; (b) track as assignment-only QA items; (c) leave uncovered | (a) | APP-07 coverage claim | `02-...md` row 12 |
| **D-11** | Authorization model for remediating historical anomalies (274/52/8) in B12 | (a) separate written Owner authorization per cleanup with backup; (b) leave permanently and document; (c) cleanup inside B12 without extra approval | (a) | B12 | F-17, XC-13 |
| **D-12** | Confirm provider refund execution (AC-PAY-07-01, TC-PAY-07-01) is excluded from release acceptance while the guard/claim/ambiguity safety stays required | confirm / keep in release | confirm | worklist ranking | PC-19 |
| **D-13** | V17 main-database preflight TC `SUP-MG-09` cannot be run retroactively (Flyway 18 already applied): accept existing Flyway history and B06 post-migration checks as the replacement evidence | accept / require a separately authorized read-only audit | accept with a Flyway-history snapshot at the checkpoint | worklist row | `b05-test-case-reconciliation.csv` |
| **D-14** | Convention for replacement tests of superseded TCs (`TC-PAY-01-01-M`, original id kept NOT_RUN) | approve naming / other | approve | traceability | `08-...md` |

## Decision record (to be completed by the Technical Lead)

| Id | Decision (a/b/c/other) | Date | Notes |
|---|---|---|---|
| D-01 | | | |
| D-02 | | | |
| D-03 | | | |
| D-04 | | | |
| D-05 | | | |
| D-06 | | | |
| D-07 | | | |
| D-08 | | | |
| D-09 | | | |
| D-10 | | | |
| D-11 | | | |
| D-12 | | | |
| D-13 | | | |
| D-14 | | | |

## Minimum set to proceed
D-01 and D-02 unblock the next implementation step; D-03/D-04 can be taken together in the same change; D-05 must be decided before B11 design; D-07 and D-11 are scheduling decisions.
