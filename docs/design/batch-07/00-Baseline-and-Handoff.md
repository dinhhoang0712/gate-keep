# 00 - Baseline and Handoff

## Repository (SOURCE, git commands run read-only)
| Item | Observed |
|---|---|
| Branch | main |
| HEAD | `01ad01fff18f9706ccfa13cce5d891aa7fbad530` (docs(batch-06) ...) |
| origin/main | `d153b0879ef43242f79aa9d8b2abab7faad57d75`; local is **8 commits ahead, 0 behind** (never pushed) |
| Tag | `batch-06-v1.0` is annotated (tag object `deb8965...`) and peels to `01ad01fff18f9706ccfa13cce5d891aa7fbad530` = local HEAD. Tags batch-02..06 exist locally |
| Working tree at start | clean (no uncommitted BATCH-06 work) |
| Other branches | many remote feature branches, untouched |

BATCH-06 is therefore committed and tagged locally; the push to origin is **not** done (D-B07-10).

## Runtime topology (SOURCE: OS inspection)
No process listens on 8087, 8091, 5173, 5432/5436, 9092/9094; no java/node/postgres/docker process is running; the Docker daemon pipe is absent. The historical topology (8087/8091/5173, PostgreSQL via compose on 127.0.0.1:5436) could not be verified. Services were not started (not authorised for a read-only audit). Consequences: no read-only SQL, no Testcontainers ITs, no Playwright. Registered as OI-B07-02 / OI-B07-06 and decision D-B07-09.

## BATCH-06 acceptance artifacts (RETAINED, verified present)
`docs/qa/batch-06/progress.json`: status ACCEPTED_WITH_DEFERRED_DEPENDENCIES, 803 tests (354 unit/slice + 449 IT), 138/140 TCs PASS, 1 GAP (TC-TKT-08-S1 supplementary), 1 DEFERRED (TC-ND-05), build fingerprint `d153b08+worktree:0fd4752f0570f53e`. These numbers are historical observations about that fingerprint; the current HEAD adds docs only after it (`git log` shows 01ad01f is a docs commit), but BATCH-07 applicability of each inherited prerequisite is *not* assumed (see 12).

## Database baseline (RETAINED - not re-measured)
Latest retained fingerprint (`docs/qa/batch-06/evidence/isolation-final-runtime.txt`, 2026-12-12 23:55): events 80, tickets 801, reservations 462, payment_requests 330, voided_tickets 350, checkin_records 10, outbox_events 1842, tickets_md5 `4a460bb3...`, payments_md5 `56703e97...`. Flyway max 18 (V18; this repo contains V1..V18, no V19).
Protected VNPay payment `d6344a95-3f9e-476f-8191-be5268d0a915` / reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`: last recorded PENDING / VNPAY_SANDBOX / 12,000,000 / refund NONE / reconciliation SCHEDULED / ticket RESERVED (`protected-payment-final-runtime.txt`). **Not re-verified live.**

Earlier baseline (`baseline-before.txt`, Dataset v4.0 era, Flyway 17): events 60, tickets 753, checkin_devices 4, checkin_records 8, voided_tickets 274 - kept only as history, not reused as the v5.0 baseline.

### Classification (RETAINED)
| Group | Evidence | Count |
|---|---|---|
| Standard Dataset v5.0 | `evidence/dataset/seed-manifest-v5.json`, `scripts/seed-standard-ticket-lifecycle-dataset-v5.ps1` | 6 transfer/void rows in voided_tickets are v5.0 |
| BATCH-06 live QA fixtures | `live-qa-fixture-inventory.csv`: 37 ticket rows (verified by file); QA-B06-LIVE events (BATCH-06 report: 18) | 14 legitimate voided_tickets rows |
| Historical anomalies | `anomalies/manifest.txt` (sha256 recorded): 274 voided (provenance unproven) + 52 test contamination + 8 orphan checkin_records | 326 no matching ticket |
| Protected unresolved financial | the VNPAY PENDING payment above | 1 |
BATCH-06 reported total voided_tickets 350 = 346 at manifest time + later fixtures; the reconciliation `326 + 20 = 346` is in the manifest; the extra 4 appear in later fixtures and are **unreconciled in this audit** until the live DB can be queried.

### Can an anomaly deny/authorise admission? (SOURCE + RETAINED)
`voided_tickets` is a deny list read by `tryAccept` (`backend/ticketing-platform/src/main/java/com/ticketing/checkin/infrastructure/persistence/CheckinRecordRepositoryAdapter.java`:55). The manifest states 0 of the 326 anomalous rows match a current ticket id, so none can deny a current ticket; a deny row can never *authorise* anything. The 8 orphan `checkin_records` reference absent ticket ids, and `tryAccept` counts ACCEPTED rows by `ticket_id`, so they cannot mark a current ticket used. No BATCH-07 safety blocker; cleanup stays with BATCH-12 and nothing was touched. Foreign-key absence proves nothing about disposability and no deletion is proposed.

## Source fingerprints
Per-file SHA-256 (CRLF->LF normalised) for the audited production and test sources: `docs/qa/batch-07/implementation-evidence.csv`.
