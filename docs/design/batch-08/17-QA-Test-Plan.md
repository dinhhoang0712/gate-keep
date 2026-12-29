# 17 - QA Test Plan (all newly planned tests are NOT_EXECUTED; no PASS is claimed)

Traceability chain maintained in `docs/qa/batch-08/`: **FR -> AC -> Assertion -> TC -> Test Method -> Execution Evidence -> Disposition** (`assertion-coverage-matrix.csv`: 202 assertions; `test-cases.json`: 67 TCs = 14 canonical mandatory + 53 supplementary; `test-execution-results.csv`: every row `NOT_EXECUTED`). Existing candidate tests are WIP/unaccepted and were **not run**.

## Levels and the test inventory demanded by the instruction
| Level | Covers | TCs |
|---|---|---|
| L3 PostgreSQL Testcontainers | 39 | TC-CHK-01-06, TC-CHK-01-07, TC-CHK-06-05, TC-CHK-06-06, TC-CHK-07-01, TC-CHK-07-03, TC-CHK-07-04, TC-CHK-07-05, TC-B08-S08, TC-B08-S09, TC-B08-S10, TC-B08-S11, TC-B08-S12, TC-B08-S13, TC-B08-S14, TC-B08-S16, TC-B08-S17, TC-B08-S18, TC-B08-S19, TC-B08-S20, TC-B08-S21, TC-B08-S22, TC-B08-S23, TC-B08-S25, TC-B08-S26, TC-B08-S27, TC-B08-S28, TC-B08-S29, TC-B08-S30, TC-B08-S31, TC-B08-S32, TC-B08-S33, TC-B08-S34, TC-B08-S35, TC-B08-S36, TC-B08-S45, TC-B08-S46, TC-B08-S48, TC-B08-S52 |
| L5 Browser (Playwright, offline context) | 8 | TC-CHK-06-01, TC-CHK-06-04, TC-CHK-06-07, TC-B08-S38, TC-B08-S39, TC-B08-S40, TC-B08-S41, TC-B08-S43 |
| L1 unit/slice | 7 | TC-CHK-06-02, TC-B08-S01, TC-B08-S02, TC-B08-S03, TC-B08-S44, TC-B08-S47, TC-B08-S53 |
| L5 Browser IndexedDB persistence | 4 | TC-CHK-06-03, TC-B08-S04, TC-B08-S05, TC-B08-S24 |
| L5 Browser network interruption | 2 | TC-CHK-07-02, TC-B08-S42 |
| L5 Browser Service Worker | 2 | TC-B08-S06, TC-B08-S07 |
| L4 Kafka+PostgreSQL Testcontainers (isolated) | 2 | TC-B08-S15, TC-B08-S37 |
| L6 Physical phone | 3 | TC-B08-S49, TC-B08-S50, TC-B08-S51 |

Instruction coverage map: unit tests (S01-S03, S44, S47, 06-02); PostgreSQL integration (all L3); **actual Kafka** where relevant (S15 event cancellation, S37 void propagation - isolated Testcontainers broker per BATCH-06 doc 20, never shared/dev Kafka); offline browser tests (06-01/04/07, S38-S43); IndexedDB persistence (06-03, S04, S05, S24); Service Worker (S06, S07); network interruption (07-02, S42); device authorization (01-06/07, 06-04/05/06, S45); certificate verification (S02, S31, S32); synchronization (07-01..05, S08-S11, S16-S18, S23, S27, S33, S34, S52); concurrency (S19-S23, S25, S26); financial safety (S12-S14, S21, S22, S29, S30, S36); Playwright (all L5); physical-phone (S49-S51).

## Canonical TCs (mandatory)
| TC | AC | Title | Level | Planned method |
|---|---|---|---|---|
| TC-CHK-01-06 | AC-CHK-01-06 | Second offline designation for an event is refused | L3 PostgreSQL Testcontainers | `OfflineDesignationIT#secondDesignationReturns409AndKeepsOneOpenRow` |
| TC-CHK-01-07 | AC-CHK-01-07 | Organizer/Admin designates an eligible device online and it is provisioned | L3 PostgreSQL Testcontainers | `OfflineDesignationIT#designateThenProvisionIssuesCertificateAndSnapshot` |
| TC-CHK-06-01 | AC-CHK-06-01 | Offline valid QR yields PROVISIONAL and a persisted queue record | L5 Browser (Playwright, offline context) | `offline-scanner.spec#validQrOfflineIsProvisionalAndPersisted` |
| TC-CHK-06-02 | AC-CHK-06-02 | Missing key/cache or bad signature gives no provisional admission | L1 unit/slice | `offlineVerifier.test#missingCertificateOrBadSignatureNeverProvisional` |
| TC-CHK-06-03 | AC-CHK-06-03 | Defensive legacy conflicting queue survives restart and is adjudicated by the server | L5 Browser IndexedDB persistence | `offline-restart.spec#legacyConflictQueueSurvivesRestartAndStaysProvisional` |
| TC-CHK-06-04 | AC-CHK-06-04 | Non-designated device offline gets no provisional admission | L5 Browser (Playwright, offline context) | `offline-scanner.spec#nonDesignatedDeviceOfflineRequiresOnline` |
| TC-CHK-06-05 | AC-CHK-06-05 | Self-designation attempt fails and no provisional is granted | L3 PostgreSQL Testcontainers | `OfflineDesignationSecurityIT#deviceKeyCannotDesignateItself` |
| TC-CHK-06-06 | AC-CHK-06-06 | Replacement stays online-only while the old authority is unresolved | L3 PostgreSQL Testcontainers | `OfflineDesignationIT#replacementRefusedWhileOldAuthorityTerminating` |
| TC-CHK-06-07 | AC-CHK-06-07 | Wrong key/cache or known cancellation/revocation prevents provisional admission | L5 Browser (Playwright, offline context) | `offline-scanner.spec#knownCancellationOrRevocationPreventsProvisional` |
| TC-CHK-07-01 | AC-CHK-07-01 | Queue of three syncs in order; acknowledged items are not resent | L3 PostgreSQL Testcontainers | `OfflineSyncIT#threeQueuedScansReturnThreeOutcomesInOrder` |
| TC-CHK-07-02 | AC-CHK-07-02 | Lost response after commit then retry with the same UUID | L5 Browser network interruption | `OfflineSyncIT#lostResponseRetryReplaysStoredResult` |
| TC-CHK-07-03 | AC-CHK-07-03 | Two queued scans of one single-entry ticket yield ACCEPTED then DUPLICATE | L3 PostgreSQL Testcontainers | `OfflineSyncIT#twoQueuedScansSameTicketAcceptedThenDuplicate` |
| TC-CHK-07-04 | AC-CHK-07-04 | Sync at or after validUntil returns EXPIRED_WINDOW | L3 PostgreSQL Testcontainers | `OfflineSyncIT#lateSyncReturnsExpiredWindowAndKeepsClientTime` |
| TC-CHK-07-05 | AC-CHK-07-05 | Defensive: two devices with conflicting queues are adjudicated by commit order | L3 PostgreSQL Testcontainers | `OfflineSyncIT#conflictingQueuesFollowCommitOrderAndNeverEnableSecondAuthority` |

## Isolation and execution rules (Phase 02, after B07 acceptance)
- Category A (unit/slice/DB) runs with Kafka inert; Category B (messaging) with isolated Kafka+PostgreSQL containers (BATCH-06 doc 20). No test points at the Development database or Kafka (5436/5437/9092). Before/after Development fingerprints are taken only if D-B08-19 authorises runs against it; otherwise the Development stack is not touched at all.
- Per AGENTS.md validation: backend `.\mvnw.cmd -B -ntp verify` from the service directory, frontend `npm ci`, `npm run lint`, `npm run test:unit`, `npm run build`, Playwright offline specs against `vite preview` (service worker only exists in a production build). The user's standing preference is **focused tests, not a full regression run** unless explicitly requested; each work package names its focused set.
- Concurrency TCs: N>=25 randomised rounds, `pg_locks` sampling, `LockOrderProbe`; results are observations, not deadlock-freedom proofs.
- Clock-dependent TCs use the injectable `Clock`; browser TCs use Playwright clock control, never `sleep`.

## Physical-phone verification plan (TC-B08-S49..S51)
Prerequisite: HTTPS to the scanner origin (D-B08-11); the BATCH-07 WIP LAN-HTTPS scripts (DEP-21) serve a dev server and would need a production build plus extra proxied routes. Devices: one Android (Chrome), one iOS (Safari), recorded with OS/browser versions. Protocol P1: provision online -> enable airplane mode -> scan 10 valid + 2 invalid + 1 duplicate printed QRs -> kill browser -> reopen offline -> scan 5 more -> disable airplane -> re-enter key -> sync -> compare server rows with the paper log. P2: `navigator.storage.persist()` and `estimate()` results; Home-Screen install vs tab; idle storage-eviction observation recorded as measured (not asserted). P3: clock +/-1 h offline. P4: battery saver/tab discard. Evidence: screen recording, exported sync report (no QR), DB query of the isolated database. Result recorded per device; unsupported behaviour becomes a documented limitation, not a PASS.

## Evidence requirements per TC
`evidence_requirements` in `test-cases.json`; every executed TC must record build fingerprint, executor, UTC time, evidence path and SHA-256 in `test-execution-results.csv`. Until then status stays `NOT_EXECUTED` and disposition `PLANNED`.

## Known gaps in this plan (stated, not hidden)
- Defensive ACs (06-03, 07-05) test conflict handling only; they must never be used to justify concurrent multi-authority operation.
- S21 (issuance vs refund) cannot be finalised before D-B08-18.
- Rate-limit sizing (S46) depends on reading the limiter window (OI-B08-05).
- Browser-matrix coverage is Chromium in CI; Safari/Firefox only through the physical-phone protocol.
