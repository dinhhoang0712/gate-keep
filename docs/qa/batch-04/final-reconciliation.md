# BATCH-04 — Final reconciliation (finalization checks requested by the Technical Lead)

Read-only unless stated. No implementation was reopened. Generated for the acceptance record `output/system-audit/ba-v2.1/remediation/BATCH-04/acceptance-record.md`.

## 1. Backend regression count reconciliation
| Item | Count | Source |
|---|---|---|
| Full Maven `clean verify -Pintegration-tests` (one sequential run) | **276 unit + 332 integration = 608** executions, 0 failures/errors/skips | Maven summary of that run |
| Surviving report files from that full run (not regenerated later) | 272 unit + 327 IT = 599 | `target/surefire-reports`, `target/failsafe-reports` (mtime 18:07-18:18) |
| Focused re-execution afterwards (one Maven invocation, no `clean`) | `WaitlistPromotionJobTest` 4, `Batch04ClosureIT` 14, `Batch04RoutePolicyIT` 5, `MigrationV16GuardIT` 5 = **28** | reports regenerated 19:56 |
| of which repeats of tests already in the full run | 4 (`WaitlistPromotionJobTest`) + 5 (`MigrationV16GuardIT`) = 9 | the full run already contained both classes |
| of which new, not in the full run | 14 (`Batch04ClosureIT`) + 5 (`Batch04RoutePolicyIT`) = **19** | classes created after the full run |
| Combined test results in the report directories | 276 unit + 351 IT = **627** (332 + 19 = 351; the repeats replace, not add) | `evidence/regression-summary.json` |
| Unique `Class#method` identifiers in those reports | **625** (two identifiers appear twice inside the existing suite: `PaymentSyncTransactionIntegrationTest#refundPreventsIssuanceRegardlessOfEventOrder`, `VnpayGatewayTest#queryRetriesRequestTimeoutWithinTheRetryBudget`) | computed from the XML |

**The combined 627 is not one Maven execution**: it is the 608 of the full run plus 19 newly added tests that were executed once in a focused run. A stale duplicate (the three IT classes had also been run through `-Dtest` and left a surefire copy) was removed from the unit report folder so it is not counted twice.

Evidence compatibility (why no second full verify was run): production sources `src/main` newest change 17:53, `pom.xml`/`src/test/resources` unchanged since the baseline day, all before the full run (18:07). Only three test files changed after the full run (`Batch04ClosureIT`, `Batch04RoutePolicyIT`, `MigrationV16GuardIT`) and exactly those were re-executed. Production + config fingerprint (sha256 over `src/main` and `pom.xml`): `96b2e5f163351755a080e5b308f27d25a2d9a0595d60aa0aff176b7443201c3a`.

## 2. Frontend and legacy regression (as accepted)
Unit 27/27; buyer mocked 47/47; regression 145/145; auth 8/8; BATCH-04 live 12/12; BATCH-03 live 29/29; legacy `live` config 15/15.
BATCH-02 live: **58 PASS, 24 SKIP, 0 FAIL** after eight tests that had hit Identity's registration limit (5 requests / 60 s / IP, HTTP 429) were re-run individually. It is **not** an unconditional pass of the full BATCH-02 inventory. Skip rationale:
- 16 isolated-Identity tests (`RUN_ISOLATED_TESTS=1` + `scripts/qa-isolated-identity.ps1`, needs a separate Identity instance). Identity source (`backend/identity-service`) has no change against the accepted baseline, so earlier evidence remains valid; they were not re-run.
- 8 screenshot-capture tests (opt-in `RUN_SCREENSHOTS=1`; capturing would rewrite accepted BATCH-02/03 screenshots).
Side effect corrected during finalization: the BATCH-03 live regression had regenerated 27 tracked BATCH-03 screenshot/manifest files; they were restored byte-for-byte from `HEAD` (file by file, no broad checkout), so the BATCH-03 acceptance evidence is unchanged.

## 3. Dataset (actual final state)
**Deviation from the Technical Lead's figures, with authority:** the decision lists 252 reservation ids, 22 QA-generated cancelled holds and 14 QA accounts. Those were the figures of the report before the Project Owner instructed ("ok xóa đi") to remove the QA-generated test data. The deletion was done once, in one transaction per database, **after** that instruction and **before** this finalization decision was received. The instruction is therefore the only authorization for it; it is recorded here so the record is not misleading.
| | Reported before the clean-up | Actual now |
|---|---|---|
| Reservation ids | 252 = 195 seed + 24 baseline + 11 retry + 22 QA | **230 = 195 + 24 + 11**, 0 unexplained |
| Tickets | 423 | **398** (268 ISSUED, 130 CANCELLED) |
| Events / ticket types / banners | 60 / 190 / 60 | 60 / 190 / 60 |
| Payments | 157 (121 MOCK COMPLETED, 23 FREE COMPLETED, 13 MOCK FAILED) | unchanged 157; **0 PENDING** |
| Identity accounts | 134 (120 + 14 QA) | **120** |
The 22 deleted reservations (25 tickets) were all CANCELLED, with no payment and no waitlist link, so counters did not move (0 oversold, 0 negative, 0 mismatched). Legitimate failed payments and historical cancelled reservations of the seed were not touched, and Dataset v3.0 was not reseeded. The list of the 22 ids and the earlier snapshot were kept outside the repository (`dataset-reconciliation.json` before-delete copy) and are not part of the commit.

## 4. Identity account reconciliation (read-only export: `evidence/dataset/identity-reconciliation.json`)
- Actual total: **120 accounts = 119 entries of `standard-dataset-roster.json` + the built-in `admin@ticketing.local`**, all classified STANDARD_DATASET; 108 ACTIVE + 12 LOCKED, matching the roster status of every entry (0 mismatches). Roles: ADMIN 10, ORGANIZER 21, USER 114 (roster unchanged).
- 14 QA_GENERATED accounts (`@example.test`, created by BATCH-02 live specs) existed until the Project Owner's clean-up instruction; they were deleted with their `user_roles`, `refresh_tokens`, `user_tokens` rows. **No privileged QA access remains** (0 `@example.test` accounts).
- Audit history was **not** deleted: `admin_user_audit` 527 rows and `security_event` 12 rows are untouched. 43 audit rows created today point at the deleted QA accounts; 343 older rows point at accounts that already did not exist before this session. No Ticketing owner lacks an Identity account (0).
- The roster buyer `vuanhnam@mail.local` that my test runs had locked twice is ACTIVE again (restored through the official admin status API); the legacy live-spec cleanup now locks only `@example.test` accounts.

## 5. QA fixture cleanup
- **What was created:** the legacy `live` and BATCH-02 specs create, per run, fixtures named `QA-<epoch-ms> integration`, `QA-<epoch-ms> UI draft`, `QA-<epoch-ms> Other owner` (+ ticket types, coupons, check-in devices, MOCK payments). Three runs on 2026-12-11 produced the nine events; the final legacy `live` run produced three more.
- **Cleanup scope:** one transaction each, restricted to events whose name matches `^QA-179[0-9]+ ` (the run-timestamp naming of today's specs, created inside today's test windows), deleting in dependency order: `payment_requests` of their reservations, waitlist entries, `coupons`, `checkin_devices` bound to those events, `event_views`, `tickets`, `ticket_types`, `events`. First transaction (9 events): 6 payment requests, 0 waitlist entries, 3 coupons, 3 devices, 3 event views, 9 tickets, 6 ticket types, 9 events. Second transaction (3 events from the final legacy run): 3 events with their dependents (per-table counts of this second transaction were not captured). The event identifiers were not individually recorded before deletion; they are identified by that name pattern and the run timestamps.
- **Post-cleanup orphan verification:** tickets, ticket types, coupons, event views without event: 0; payments without tickets: 0; waitlist entries without type: 0; events named `QA-`/`ZZ-`: 0; PENDING payments: 0; events 60. Four REVOKED global (event-less) check-in devices `QA-… Global UI` created by the same runs remain (they have no event by design); nothing else was deleted and no further broad SQL cleanup was done.
- Legitimate 60 events and all seeded history are preserved.

## 6. Demo active-hold utility (`backend/ticketing-platform/scripts/demo-active-holds.ps1`)
Usage (PowerShell, Ticketing 8091 and Identity 8087 running; credentials come from the git-ignored `.env` / environment, never from the script):
```
.\backend\ticketing-platform\scripts\demo-active-holds.ps1 -Mode dry-run          # plan only, no writes
.\backend\ticketing-platform\scripts\demo-active-holds.ps1 -Mode apply            # creates fresh holds through the public API
.\backend\ticketing-platform\scripts\demo-active-holds.ps1 -Mode validate         # read-only: active/released + counter integrity
```
Holds use the normal 10-minute server TTL (`expiresAt` is never edited) and are transient; re-run `apply` to refresh a demo. Scenarios: ordinary, bundle, free (executed once). The optional `-IncludeCap` scenario (10-ticket cap and the refused 11th) was **not executed**; only its dry-run plan was produced, so no cap coverage is claimed. The first apply attempt failed after the first reservation succeeded (the script read a field the reserve response does not contain); that single hold was **not retried** (reservation creation is not idempotent) - it was released by the expiry sweep, then removed with the QA clean-up. The script makes one attempt per scenario, records created holds in an external manifest and never blindly retries.
