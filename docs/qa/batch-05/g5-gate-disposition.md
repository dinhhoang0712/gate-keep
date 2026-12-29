# BATCH-05 — G5 pre-activation gate disposition (2026-12-12)

Evidence levels: **TEST** = an automated test that was run in the final regression (303 unit + 389 IT, BUILD SUCCESS); **IMPL** = implemented in code, no TC-level evidence row recorded yet; **OPEN** = depends on the Project Owner / real Sandbox. Nothing here is acceptance.

## OI-01 … OI-08
| OI | Disposition | Level |
|---|---|---|
| OI-01 conservative settlement | implemented (D-01); tests rewritten per D-01 | TEST |
| OI-02 `uncertainty_since` 5-minute anchor | implemented in reconciliation/alerts | IMPL |
| OI-03 auto refund submission off | `ticketing.payment.refund.auto-submit-unfulfilled=false`; refunds are ADMIN-triggered | IMPL |
| OI-04 6 h follow-up after 24 h | implemented in the reconciliation schedule | IMPL |
| OI-05 querydr/refund checksum algorithm | **OPEN**: HMAC-SHA512 pipe scheme unverified against the real Sandbox | OPEN |
| OI-06 merchant IPN URL + registered Return URL | **OPEN**: Owner must register the IPN URL; Return URL corrected locally to `http://localhost:5173/payment/result` | OPEN |
| OI-07 EXTERNAL_REFUND_RECORDED needs evidence, never sets REFUNDED | implemented | TEST (SUP-FC-06) |
| OI-08 merchant querydr/refund enabled + IP whitelist | **OPEN**: Owner/VNPay confirmation | OPEN |

## F-01 … F-20
| F | Disposition | Level |
|---|---|---|
| F-01 MOCK refund-required has no disposition | case + NON_FINANCIAL_CLOSE for MOCK/FREE | TEST (SUP-FC-06) |
| F-02 rejected refund never surfaced | `REFUND_REJECTED` case, ADMIN-triggered retry | TEST (SUP-FC-03, SUP-RF-12) |
| F-03 no durable alert/disposition history | cases + append-only dispositions + alerts | TEST (append-only trigger, SUP-FC-04) |
| F-04 PENDING/NOT_FOUND settled FAILED | D-01: never FAILED on absence | TEST (F-04 tests rewritten) |
| F-05 TransactionStatus 04/07 as failure | not settled as failure | IMPL (not re-verified individually) |
| F-06 amount mismatch silent | `AMOUNT_MISMATCH_CAPTURED` case | TEST (SUP-FC-07) |
| F-07 `vnp_TmnCode` not validated | validated; fixtures signed with the configured TmnCode | IMPL |
| F-08 no pre-checks before provider refund | deadline/usage/lineage/claim checks; D-15 offline-authority refusal (no idle-time rule) | TEST (SUP-RF-02/03/18) |
| F-09 code 91 enables new refund id | querydr result can never be `rejected`; 91 leaves the refund unconfirmed | TEST (VnpayGatewayTest, 14/14) |
| F-10 late lookup keyed on failure text | replaced by durable reconciliation schedule | IMPL |
| F-11 no persisted schedule | persisted schedule, SKIP LOCKED, claim recovery | TEST (SUP-RC-01/02) |
| F-12 no CHECK constraints / unique refund id | V17: 15 `chk_pr_*` constraints | TEST (MigrationV17GuardIT 9) |
| F-13 admin cannot see provider/refund/cases | admin payment/case/provider-event APIs and UI | TEST (admin API IT); UI via mocked Playwright only |
| F-14 no provider amount ceiling | `VnpayAmountPolicy` (protocol limits only; merchant limits unverified) | TEST (4 + 17) |
| F-15 no method selection / raw strings | capabilities + `statusDetail` UI | mocked Playwright only |
| F-16 owner cannot read MOCK/FREE payment | buyer by-reservation lookup | IMPL (not re-verified individually) |
| F-17 no obligation on event cancel | `CAPTURE_ON_CANCELLED_EVENT_ISSUED` case | TEST |
| F-18 MOCK refund contradiction | refund path is VNPay only; MOCK/FREE handled by cases | IMPL |
| F-19 automatic provider refund | ADMIN-triggered only | IMPL |
| F-20 transfer/scan between claim and outcome | refund claim voids; races tested | TEST (refund-vs-scan 4 rounds, SUP-RF-07/09/10) |

## Local closure verdict (2026-12-12, after the Technical Lead's final closure decision)
Closed locally: D-15 offline-refund eligibility implemented and tested (the 15-minute idle rule is rejected); F-09 closed at business level (gateway test plus the existing refund-claim, ambiguous-outcome, repeated-ADMIN-request, reconciliation and crash-window integration tests; provider command count stays 1); approved Return URL verified by unit test (encoded, signed, `vnp_ReturnUrl` per transaction); `npm ci`, lint, 34 unit tests, build and the whole mocked Playwright config (146 passed, 1 skipped) all run; final backend run BUILD SUCCESS (305 + 390, 0 failures, fingerprint `bc8b1e66c74d717b`); dataset preserved (payments 157, tickets 398, events 60, ticket types 190, reservations 230, accounts 120, 0 cases, 0 VNPAY rows); connectivity revalidated after the backend restart.
**G5 dependencies (verified only by controlled execution, not yet run):** OI-05, OI-06 (merchant acceptance of the localhost Return URL), OI-08.
**Not closed:** the live BATCH-02/03/04/05 Playwright regressions on an isolated stack were **not run** because the user withdrew the requirement to run complete regressions (too slow); the isolated-stack script is prepared but unexecuted, and the live helpers still point at the main containers. Several TCs still lack a TC-level evidence row.
**Payment initiation and recovery remain disabled.** Activation needs the Technical Lead's acceptance of this report and the Owner's go-ahead for G5-A.
