# 15 - QA Test Plan

**140 test cases defined, 178 assertions (173 mandatory). Executed: 0. Coverage claimed: none.** Files: `test-cases.json` (full definitions), `assertion-coverage-matrix.csv`, `test-execution-results.csv` (all NOT_RUN), `implementation-evidence.csv`.

Classification: {'MANDATORY': 134, 'SUPPLEMENTARY': 6}. Levels: {'L2': 102, 'L3': 19, 'L1': 7, 'L4': 12} (L1 unit, L2 integration/PostgreSQL, L3 concurrency/Kafka/crash, L4 UI).
Mandatory vs supplementary is by business risk, not "one per AC": every assertion tied to money, ownership, admission or an explicit AC clause is MANDATORY; wording, informational and compatibility checks are SUPPLEMENTARY.

## Traceability design (fixed before implementation)
`FR -> AC -> assertion (A6-nnnn) -> TC -> automated method -> execution evidence -> disposition`, many-to-many.
- `assertion-coverage-matrix.csv`: one row per (assertion, TC); columns `automated_test_method` and `source_fingerprint` are **empty until a test exists**; fingerprint = sha256 (CRLF->LF) of the test source at the executed commit.
- `test-execution-results.csv`: `status` in NOT_RUN | PASS | FAIL | BLOCKED | DEFERRED; PASS is invalid unless `build_sha`, `test_method`, `executed_at_utc`, `evidence_path` and `evidence_sha256` are all filled and the evidence file exists.
- Every new automated test carries `@Tag("TC-...")` or a comment `TC: id`; validator rejects an unmapped test and a TC marked PASS without evidence.
- Existing tests are only *candidates* (`implementation-evidence.csv`) until run and mapped.

## Evidence template (per TC)
build SHA; command; test class#method; surefire/failsafe XML; SQL before/after snapshot; log excerpts (secrets and QR redacted); screenshot for L4; reviewer.

## Families
TKT-01..08 positive/negative/boundary; transfer matrix (self, unknown recipient, unauthorized, repeat, transferred/cancelled/used, third, exact boundary, cancelled event, refund claim); void; non-financial (TC-ND); event cancellation (TC-EC); QR (TC-QR); DB (TC-DB-LIN); concurrency (TC-CONC); crash (TC-CR); refund/D-15 Simulator regression (TC-RF, TC-D15); UI buyer/admin (TC-UIB/TC-UIA); cross-batch (TC-XB). Focused execution only (project memory: no full regression unless the Technical Lead asks).
