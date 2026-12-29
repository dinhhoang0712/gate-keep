# 00 - Baseline and Handoff

## Repository (SOURCE, read-only git/OS commands)
| Item | Observed |
|---|---|
| Branch / HEAD | `main` / `01ad01fff18f9706ccfa13cce5d891aa7fbad530` (docs(batch-06) ...). Tag `batch-06-v1.0` exists locally (tags batch-02..06 present) |
| origin/main | local is **8 ahead, 0 behind** (`git rev-list --left-right --count origin/main...HEAD` = `0 8`); BATCH-06 is not pushed |
| Working tree | **63 changed/untracked paths at final fingerprint time** (49 when this audit began, then 51, 54, 63 while reading; this count includes the two BATCH-08 documentation directories created by this phase): BATCH-07 implementation is **actively changing**. Counts will differ at any later reading |
| Created by this phase | only `docs/design/batch-08/**` and `docs/qa/batch-08/**` |

## Accepted source vs in-progress source
- **Accepted (BATCH-06, tag `batch-06-v1.0` = HEAD)**: every file identical to HEAD.
- **BATCH-07 in progress, NOT an accepted dependency**: 24 of the 56 fingerprinted files differ from HEAD or are untracked (list: `docs/qa/batch-08/implementation-evidence.csv`, column `acceptance_class`). Examples: `SubmitCheckinApplicationService.java`, `CheckinRecordRepositoryAdapter.java` (L7 device row lock, request fingerprint), `V19__checkin_idempotency_scoping.sql` (untracked), `CheckinController.java`, `frontend/src/services/checkinService.js` (rewritten online-only), `Checkin.jsx`, `checkinCrypto.js`.
- This audit reads the **working tree** for behaviour and marks every observation that rests on a BATCH-07 file as `WIP`. Where HEAD behaviour matters (e.g. the automatic offline path) it was read with `git show HEAD:<path>`.
- Fingerprints: SHA-256 over UTF-8 with CRLF->LF (same policy as BATCH-07 `manifest.json`). They describe the files at the moment of reading and are **expected to go stale**; doc 19 defines the delta audit that re-hashes them.

## Canonical baseline read (SOURCE)
`docs/ba/03-SRS.md` (FR-CHK-06/07, NFR-06, NFR-09), `04-Business-Rules.md` (BRule-012), `06-Acceptance.md` (US-CHK-01/06/07), `20-Policy-Decisions.md` (PD-04, PD-05, PD-13). BA files hashes: `manifest.json` -> `ba_baseline`. No canonical text was rewritten.

## BATCH-07 handoff read (SOURCE)
`docs/design/batch-07/13-Offline-Boundary-and-Cross-Batch-Dependencies.md` (8-point handoff), `20-Decision-Register.md` (D-B07-01..11), `docs/qa/batch-07/cross-batch-obligations.csv` (XB-B08-01..04), findings F7-07 and F7-13. BATCH-07 artifacts are untracked and unreviewed by the Technical Lead as far as the repository shows; they are treated as **proposals**, not as accepted contracts.

## Runtime
Not observed. No process, port, container or database was inspected or used (instruction: no tests/services/DB/Kafka while BATCH-07 is active). Every behavioural statement is from source reading; nothing is claimed as reproduced.

## Earlier retained facts that still bound BATCH-08
- BATCH-06 accepted with deferred dependencies (803 tests at fingerprint `d153b08+worktree:0fd4752f0570f53e`) - RETAINED, not re-run.
- D-15 (Technical Lead): revocation/expiry/elapsed time never prove offline sync; implemented in `TicketUsageAdapter.usageEstablishable` (SOURCE, HEAD-identical file).
- Standard Dataset v6.0 is a future BATCH-07 deliverable; v7.0 here is planned on top of it (doc 18).
