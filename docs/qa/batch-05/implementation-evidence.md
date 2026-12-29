# BATCH-05 implementation evidence (checkpoint, 2026-12-12)

The frozen design/QA artifacts in this folder are unchanged and remain design-only. This file and `implementation-evidence.csv` record what was **actually executed**. No acceptance criterion is declared passed here: an AC passes only when every mandatory assertion of every one of its cases has sufficient evidence, and most cases below are PARTIAL_EVIDENCE.

## Executed (final state, 2026-12-12)
| Check | Result |
|---|---|
| Artifact validator (188 cases) | PASS (consistency only, not a functional result) |
| **Final complete backend regression** `./mvnw.cmd -B -ntp -Pintegration-tests verify` (includes EventAdmissionContentionIT), run after the D-15 change | BUILD SUCCESS, 11 min 42 s; surefire 305 tests, failsafe 390 tests (28 IT classes); 0 failures, 0 errors, 0 skipped, nothing excluded. Reports: `backend/ticketing-platform/target/surefire-reports`, `target/failsafe-reports`; log: scratchpad `final-regression2.log`. Source fingerprint (sha256 of `src` + `pom.xml`, first 16 hex, taken just before the run): `bc8b1e66c74d717b`. Superseded earlier runs: 303 + 389 (fingerprint `e5dcf1fe0037cfcf`, before D-15) and the 646-test IT-only run, whose count came from a different command form and cannot be reconciled one-to-one with the 28-class failsafe total; none of them is the final result. After this run no production source changed (only docs and scripts) |
| PaymentProviderRegistryIT (D-11) | 7/7 PASS |
| PaymentCapabilitiesTest / VnpayAmountPolicyTest / CreatePaymentRequestApplicationServiceTest | 7 / 4 / 17 PASS |
| PaymentRecoveryIT | 29/29 PASS (admin financial APIs, cancellation obligation, refund-vs-scan, refund-vs-cancel, SUP-RF-18, SUP-RF-15, SUP-RS-07, SUP-FC-09, SUP-LK-01) |
| MigrationV17GuardIT | 9/9 PASS |
| Frontend `npm ci` (frontend dev server on 5173 stopped and restarted with the project script; lockfile hash unchanged) | PASS |
| Frontend `npm run lint` | PASS |
| Frontend `npm run test:unit` | 34/34 PASS (includes new paymentPresentation tests) |
| Frontend `npm run build` | PASS (chunk-size warning only) |
| Playwright regression config (mocked API; auth, buyer, permissions, screens 14-18), whole config in one run, twice (before and after `npm ci`) | 146 passed, 1 skipped, 0 failed. The skipped test is `auth-login.spec.mjs:133`, which runs only when AUTH_TEST_EMAIL and AUTH_TEST_PASSWORD (a real-account login) are set |
| BATCH-02/03/04/05 live Playwright specs on an isolated stack | **NOT RUN** by the user's instruction ("no more complete regressions, too slow"). The isolated stack script `scripts/qa-isolated-stack.ps1` is written and syntax-checked but was never executed; the live specs hard-code the main containers in `tests/helpers` and would need that to be parameterised first |
| Focused tests for D-15 / F-09 / Return URL | PaymentRecoveryIT 29/29 (3 offline-authority tests); VnpayGatewayTest 15/15 (refund-lookup 91 never confirms or rejects; approved local Return URL percent-encoded and covered by the signature) |
| Real VNPay Sandbox transaction | NOT RUN (no provider call has been made) |

## Honest limits of the new evidence
- SUP-LK-01: a pg_stat_database deadlock counter delta of 0 and 221 samples over 3 rounds. It does not prove the absence of deadlocks.
- SUP-RF-15: the crash windows are simulated inside one JVM, not a real process kill.
- Two real application instances were not run.
- No acceptance criterion is declared passed here.

## Real failures found by regression (before fixes)
1. `EventAuthorityRoutesTest`: `GET /api/payment/capabilities` required a role but was not covered by the current-authority filter. Production fix.
2. 14 BATCH-03/04 and Canonical ITs failed on V17 constraints (settled payment without `completed_at`; raw INSERT without `provider_environment`; VNPAY fixture without identity). Fixtures were corrected; the constraints were not relaxed.

## Main database (not modified)
Read-only preflight on `ticketing_platform` (Flyway at V16): all 11 V17 guards return 0. Data: 157 payments (23 FREE completed, 121 MOCK completed, 13 MOCK failed), 60 events, 190 ticket types, 398 tickets, 230 reservations; no VNPAY rows.
Backup outside the repo: `C:\Users\Admin\db-backups\ticketing-b05-pre-v17\ticketing_platform_pre_v17.dump`, SHA-256 `0aa32c3dc5f39f577cec65296b43ddb4a3fb8ac5230c19f221d4eae3c82d8089`.
Restore rehearsal in a throwaway container (removed afterwards): restored counts equal the originals; V17 applied by psql (not Flyway) with backfill FREE=23, MOCK_SIMULATED=134, 15 check constraints created. ## V17 applied to the main database (2026-12-12 12:28, Project Owner authorised the controlled stop)
Sequence: backend stopped (PID 31484, `spring-boot:run`); no open connections; final backup `ticketing_platform_pre_v17_final.dump` (SHA-256 `7ab0e0b2d14db549ed39d67e0aa6818f3ed10c170f102d8adf236d5dbebed914`); 11 guards re-run = 0; Flyway forward-only 16 -> 17 (0.135 s); backend restarted with `scripts/start-local.ps1 -Services ticketing` (provider `mock`).
Verification: payments 157, events 60, ticket types 190, tickets 398, reservations 230 (all unchanged); backfill FREE=23, MOCK_SIMULATED=134; 3 new tables, 15 validated `chk_pr_*` constraints, guard trigger present; 0 financial cases; startup log has no ERROR; `/api/event` 200, capabilities/admin 401 unauthenticated, VNPay IPN 404 (VNPay disabled).
Incident: two start attempts used the wrong credentials/target (the second pointed at the identity-service server on port 5436, which has no `ticketing_platform` database or `ticketing_app` role); both were stopped, nothing was changed, and the main DB stayed at V16 until the correct start.

## Not yet done
Two real application instances; real process-kill crash test; live Playwright regression of BATCH-02/03/04 against the running backend; whole-config Playwright re-run after the last fixes; genuine VNPay Sandbox transaction and IPN (needs a public HTTPS IPN URL registered by the Project Owner); verification of merchant per-transaction limits and merchant refund/query capability.
