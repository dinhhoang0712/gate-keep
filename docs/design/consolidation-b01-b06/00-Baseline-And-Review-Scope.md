# 00 - Baseline and Review Scope

Consolidation review of BATCH-01..06 under the Project Owner's MOCK-only payment decision. Read-only on production source and accepted artifacts. Review date: 2026-12-13.

Evidence labels used throughout: **[GIT]** verified with git commands, **[ART]** read or recomputed from repository artifacts, **[SRC]** static source/config reading, **[NOT-LIVE]** nothing was run against a database, broker or runtime.

## 1. Repository state [GIT]

| Item | Observed | Brief expectation | Result |
|---|---|---|---|
| Branch | `main` | main | match |
| HEAD | `01ad01fff18f9706ccfa13cce5d891aa7fbad530` | same value | match |
| `origin/main` | `d153b0879ef43242f79aa9d8b2abab7faad57d75` (B05 docs commit) | - | local is 8 commits ahead, 0 behind |
| Local-only commits | 8 (the B06 sequence `499480e` ... `01ad01f`) | "B06 local checkpoint" | B06 is **not pushed** |
| Remote reachability | not contacted (no fetch performed; `origin/main` is the last fetched ref) | - | remote state could have moved; unverified |

## 2. Accepted source versus ongoing B07 work [GIT]

HEAD is the B06 acceptance source. The working tree additionally holds B07 (and early B08 design) work by another agent: 67 status entries at review start (41 modified tracked, 26 untracked), none created by this review. (The count was 64 at the end of the review: the B07 agent deleted three scratch files under `output/` meanwhile. HEAD stayed `01ad01f` throughout.)

| Area | Entries | Meaning for this review |
|---|---|---|
| `checkin` module main source | 18 modified, 5 untracked | B07 implementation; **not** accepted; excluded from all status claims |
| `shared` (SecurityConfig, CurrentAuthorityFilter, GlobalExceptionHandler, RateLimitFilter) | 4 modified | shared contracts touched by B07; flagged in F-10 |
| `V19__checkin_idempotency_scoping.sql` | untracked | B07 migration, not part of accepted history |
| Tests | 3 checkin tests + `Batch06LifecycleIT` modified; 4 B07 test classes untracked | one accepted B06 test edited (5 assertions) - F-10 |
| `payment` and `catalog` main source | **0 modified** (`git diff HEAD` empty) | B05/B06 payment and ticket source in the working tree equals HEAD |
| Frontend | 15 modified, 3 untracked | B07 scanner/history UI |
| Docs | `docs/design/batch-07`, `batch-08`, `ux-01`, `docs/qa/batch-07`, `batch-08` untracked | not accepted artifacts |

Rule applied: any statement about "accepted" behaviour cites HEAD or an accepted artifact; anything that only exists in the working tree is called B07/B08 work.

## 3. Batch tags [GIT]

All five tags are annotated (`git tag -l --format='%(objecttype)'` returns `tag`).

| Tag | Tag object | Target commit | Annotation status |
|---|---|---|---|
| batch-02-v1.0 | 3b6a5cb | e9d5445 | ACCEPTED_WITH_DEFERRED_DEPENDENCIES |
| batch-03-v1.0 | e2793cf | a58dd33 | ACCEPTED_WITH_DEFERRED_DEPENDENCIES |
| batch-04-v1.0 | 8e2f64d | d65ae7b | ACCEPTED_WITH_DEFERRED_DEPENDENCIES |
| batch-05-v1.0 | 8fe0567 | d153b08 | "MOCK/FREE accepted with deferred external provider" |
| batch-06-v1.0 | deb8965 | 01ad01f (= HEAD) | ACCEPTED_WITH_DEFERRED_DEPENDENCIES |

There is no BATCH-01 tag: B01 is the BA baseline, not an implementation batch. Whether the tags exist on the remote was not checked; the B02, B04 and B06 annotations state they are local only.

## 4. Canonical BA baseline [ART]

* `docs/ba/manifest.json`: version 2.1.1, 70 functional requirements, 277 acceptance scenarios, 12 quality attributes, 18 policy decisions, 30 business rules, 12 use cases, 24 logical screens, 17 critical test protocols, 27 UAT scenarios.
* Integrity recomputed with the manifest's own policy (SHA-256 over UTF-8, CRLF->LF): `requirements.json` hash matches `19f3ad2a...e401`; all 59 hashed files match; the two excluded metadata files are the manifest and validation report. `git status` shows no change under `docs/ba`.
* `machine-readable-ac.json` holds 277 acceptance entries; payment domain: FR-PAY-01..10 carry **42 AC** (by domain code FR-PAY-07 is filed under RFD and FR-PAY-09 under ADM; the numbering stays FR-PAY-*).
* Observed baseline equals the reported one (v2.1.1, 70 FR, 277 AC).

## 5. Migration history [GIT][SRC]

| Version | Batch | Status |
|---|---|---|
| V1-V13 | pre-batch legacy (V13 `track_vnpay_refunds`) | applied history |
| V14, V15 | B03 (event lifecycle integrity, event image object storage) | accepted |
| V16 | B04 (reservation inventory integrity) | accepted |
| V17 | B05 (payment reconciliation and financial cases) | accepted |
| V18 | B06 (ticket lineage integrity) | accepted; B06 evidence shows Flyway 18, 0 failures on the Development database |
| V19 | B07 (check-in idempotency scoping) | **untracked, not accepted** |

No review activity executed, edited or added a migration.

## 6. Latest accepted test evidence [ART]

| Batch | Evidence | Verified how |
|---|---|---|
| B02 | 76/77 TC PASS, 1 DEFERRED | tag annotation + `output/system-audit/.../BATCH-02/acceptance-record.md` |
| B03 | 145 PASS, 1 PARTIAL, 2 DEFERRED of 148 TC | recomputed from `docs/qa/batch-03/test-execution-results.csv` |
| B04 | 278 PASS, 1 DEFERRED, 1 SUPERSEDED of 280 | tag + `ac-matrix.csv` (28 PASS + 1 PASS_WITH_DEFERRED_ASSERTION) |
| B05 | 9 verified, 25 partial, 188 total | all six disposition counts recomputed: exact match |
| B06 | 138 PASS, 1 DEFERRED, 1 GAP of 140 TC; 803 backend tests, 0 failures | TC counts recomputed; the 803 figure is reported by B06, not re-run |

B06 evidence validity: all 100 test-source SHA-256 values recorded in `docs/qa/batch-06/implementation-evidence.csv` equal the content of the same files at HEAD; 96 equal the working tree; 4 differ because B07 edited them (`Batch06LifecycleIT`, `DeviceApplicationServiceTest`, `SubmitCheckinApplicationServiceTest`, `CheckinRecordConcurrencyIT`).

## 7. Existing cross-batch registers [ART]

`docs/qa/batch-05/cross-batch-obligations.json` (19 items), `docs/design/batch-03/cross-batch-obligations.json`, `docs/qa/batch-06/cross-batch-obligations.csv` (17 items), `docs/qa/batch-05/decision-register.json`, `docs/qa/batch-06/open-issues.csv` (8 items). They are consolidated, de-duplicated and extended in `cross-batch-obligations.csv` (24 items, XC-01..24).

## 8. CR-SCOPE-002 availability [ART]

`grep -r "CR-SCOPE-002"` over the repository (excluding `node_modules`, `.git`) returns nothing. Only **CR-SCOPE-001** (Web-first release scope, approved 2026-12-10) exists (`docs/ba/11-Change-Review.md`, `17-Product-Scope.md`, `28-v21-Change-History.md`). The identifier is available.

Note: a *local* scope change record already exists for B05: **SCR-05-01** (`docs/design/batch-05/13-Scope-Change-Record-Mock-Based-Acceptance.md`, 2026-12-12). It decided that external gateway work is deferred but explicitly did **not** rewrite the BA baseline. CR-SCOPE-002 is the release-level, BA-level proposal that SCR-05-01 deliberately left open.

## 9. Method and limits

* Static reading of source, configuration and accepted artifacts; recomputation of counts from CSV/JSON; read-only git commands.
* **Not done** (by governance): no build, no test run, no database query, no runtime start, no Kafka, no tunnel check, no dependency install, no commit/tag/push/stage.
* Therefore every runtime-state claim in this package (for example the state of the protected payment, whether a tunnel process is running, which flags the live `.env` holds) is taken from existing evidence and labelled as such. The live checkpoint is planned in `07-Historical-Payment-Protection.md`.
* The one file the review could not open on purpose: the real `.env`.

## 10. Artifact map

Design/analysis documents: `docs/design/consolidation-b01-b06/` (`00`-`07`, `09`-`12`, `final-report-vi.md`). QA/machine-readable: `docs/qa/consolidation-b01-b06/` (`08-B05-QA-Debt-Reconciliation.md`, nine CSV, `manifest.json`, `validation-report.json`). `generators/` holds the four Python scripts that produced the CSV files and the validation report (rerunnable, read-only on the repository). `manifest.json` lists every file with its SHA-256; `validation-report.json` records 24 structural checks (not application tests).
