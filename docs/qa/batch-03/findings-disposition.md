# BATCH-03 - Disposition of the 30 original findings

Source: output/system-audit/ba-v2.1/batches/BATCH-03/findings.json (unchanged). A finding is RESOLVED_VERIFIED only when every listed verification TC is PASS in test-execution-results.csv.

| Disposition | Count |
|---|---|
| DEFERRED_APPROVED | 5 |
| RESOLVED_VERIFIED | 25 |

| Finding | Sev. | Disposition | Verification TCs | Limitation / owner |
|---|---|---|---|---|
| F03-01 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-01-02 TC-EVT-06-02 TC-ERR-03 TC-EVT-08-02 |  Owner: BATCH-03 |
| F03-02 | MEDIUM | RESOLVED_VERIFIED | TC-TYP-01-02 TC-TYP-01-S4 TC-TYP-01-S5 TC-TYP-01-S8 |  Owner: BATCH-03 |
| F03-03 | MEDIUM | RESOLVED_VERIFIED | TC-TYP-01-S6 TC-CONC-04 |  Owner: BATCH-03 |
| F03-04 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-04-03 TC-EVT-02-S1 TC-EVT-03-S3 TC-EVT-06-S3 |  Owner: BATCH-03 |
| F03-05 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-03-01 TC-EVT-03-03 TC-EVT-03-S2 TC-EVT-03-S4 TC-EVT-03-S5 TC-DB-05 |  Owner: BATCH-03 |
| F03-06 | HIGH | RESOLVED_VERIFIED | TC-EVT-06-03 TC-EVT-06-S1 TC-EVT-06-S2 TC-CONC-01 TC-CONC-08 |  Owner: BATCH-03 |
| F03-07 | HIGH (nếu tái hiện) | RESOLVED_VERIFIED | TC-CONC-03 TC-CONC-10 TC-CONC-02 |  Owner: BATCH-03 |
| F03-08 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-04-01 TC-EVT-04-S2 TC-EVT-04-S4 TC-EVT-08-01 TC-EVT-08-03 TC-WEB-01 |  Owner: BATCH-03 |
| F03-09 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-05-01 TC-EVT-05-03 TC-EVT-05-S1 TC-EVT-05-S3 TC-EVT-05-S5 TC-DB-07 TC-WEB-04 TC-WEB-05 |  Owner: BATCH-03 |
| F03-10 | LOW | RESOLVED_VERIFIED | TC-EVT-01-S1 TC-EVT-01-S3 TC-EVT-08-02 TC-EVT-08-S1 |  Owner: BATCH-03 |
| F03-11 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-09-S1 TC-EVT-09-S3 TC-EVT-09-S5 TC-EVT-09-03 TC-WEB-11 | Response sanitising was added during QA01 after TC-EVT-09-S3 failed. Owner: BATCH-03 |
| F03-12 | LOW | RESOLVED_VERIFIED | TC-EVT-09-02 TC-ERR-04 TC-EVT-09-S6 | TC-EVT-09-01 stays PARTIAL: upload answers 200 (canonical text: 201) and the served rendition is image/jpeg (ADR-B03-10 re-encode) - Technical Lead to accept or amend the canonical expectation. Owner: BATCH-03 |
| F03-13 | LOW | RESOLVED_VERIFIED | TC-EVT-01-S2 TC-TYP-01-S4 TC-WEB-06 |  Owner: BATCH-03 |
| F03-14 | cần BATCH-02 | RESOLVED_VERIFIED | TC-AUTH-01 TC-AUTH-02 TC-AUTH-03 TC-AUTH-04 TC-AUTH-06 TC-AUTH-07 |  Owner: BATCH-02 (dependency) / BATCH-03 |
| F03-15 | MEDIUM | RESOLVED_VERIFIED | TC-DB-01 TC-DB-02 TC-DB-03 TC-DB-04 TC-DB-06 TC-DB-08 TC-DB-09 TC-TYP-01-S8 TC-EVT-07-S2 |  Owner: BATCH-03 |
| F03-16 | LOW | RESOLVED_VERIFIED | TC-TYP-01-S1 TC-TYP-01-S3 TC-MON-01 TC-MON-02 | Money display consistency (TC-MON-05) is a separate presentation check. Owner: BATCH-03 |
| F03-17 | LOW | RESOLVED_VERIFIED | TC-EVT-04-01 | Documentation review by the Technical Lead. Owner: BATCH-03 |
| F03-18 | MEDIUM | RESOLVED_VERIFIED | TC-REG-01 TC-REG-03 |  Owner: BATCH-03 |
| F03-19 | MEDIUM | RESOLVED_VERIFIED | TC-AUTH-05 |  Owner: BATCH-03 |
| F03-20 | n/a | DEFERRED_APPROVED | TC-EVT-07-03 | Reserve at 09:59/10:00/12:00 and paying an old hold are BATCH-04 reservation behaviour. Owner: BATCH-04 |
| F03-21 | LOW | RESOLVED_VERIFIED | TC-EVT-04-S3 |  Owner: BATCH-03 |
| F03-22 | HIGH | RESOLVED_VERIFIED | TC-CONC-02 TC-CONC-04 TC-CONC-05 TC-CONC-06 TC-CONC-07 TC-FIN-03 TC-FIN-04 | BATCH-03 scope verified. Remaining cross-batch obligations: refund execution (BATCH-05), ticket-lifecycle and check-in consequences of a cancelled event (BATCH-06/07), transfer-specific comprehensive coverage (TC-CONC-11, BATCH-06). Owner: BATCH-03 (lock protocol); BATCH-04/05/06/07 residual |
| F03-23 | MEDIUM | DEFERRED_APPROVED | TC-MON-06 | Allocation [5001,5001,5000,5000] is executed and accepted in BATCH-04. Owner: BATCH-04 |
| F03-24 | LOW | DEFERRED_APPROVED | TC-REG-07 | Coupon/guest error mapping is owned by BATCH-09; BATCH-03 only proves it was not changed. Owner: BATCH-09 |
| F03-25 | LOW | DEFERRED_APPROVED |  | Backlog item, not a BATCH-03 acceptance criterion. Owner: backlog |
| F03-26 | HIGH | RESOLVED_VERIFIED | TC-TYP-01-S1 TC-TYP-01-S2 |  Owner: BATCH-03 |
| F03-27 | HIGH | RESOLVED_VERIFIED | TC-FIN-01 TC-FIN-02 TC-FIN-03 TC-FIN-04 | BATCH-03 minimum protection verified. Automated provider refund execution and full payment reconciliation remain BATCH-05. Owner: BATCH-03 (minimum protection); BATCH-05 residual |
| F03-28 | MEDIUM | DEFERRED_APPROVED |  | Owned by BATCH-07. Owner: BATCH-07 |
| F03-29 | MEDIUM | RESOLVED_VERIFIED | TC-EVT-06-S1 TC-WEB-07 TC-WEB-15 |  Owner: BATCH-03 (Web) |
| F03-30 | HIGH nếu bỏ qua | RESOLVED_VERIFIED | TC-DB-06 TC-TYP-01-S8 |  Owner: BATCH-03 |

## Supplementary findings found during BATCH-03 verification (tracked separately from the 30)

| ID | Area | Finding | Disposition | Evidence |
|---|---|---|---|---|
| S03-01 | Storage | RustFS image pinned by digest; private bucket; least-privilege app credential (ADR-B03-10) | RESOLVED_VERIFIED | S3StorageAdapterRustFsIT, EventImageStorageIT, scripts/object-storage/provision.ps1 |
| S03-02 | Storage | Upload could leave metadata without objects (or reverse) | RESOLVED_VERIFIED | EventImageStorageIT (compensation, orphan cleanup, restart persistence) |
| W03-01 | Web | `/home` public catalog sat behind the private route | RESOLVED_VERIFIED | batch03-web.live.spec.mjs (anonymous catalog) |
| W03-02 | Web | Absolute http banner returned by upload was rejected by the backend on save | RESOLVED_VERIFIED | relative app path stored; live create/edit flow |
| W03-03 | Web | Cancel dialog did not send the mandatory reason | RESOLVED_VERIFIED | live cancel flow, TC-WEB-08 |
| W03-04 | Web | Catalog state not in URL; wildcard-only search | RESOLVED_VERIFIED | "catalog URL state (QA01)" 6/6 |
| W03-05 | Web | Create form defaulted category to empty; limits 255/5000 instead of PD-18 | RESOLVED_VERIFIED | TC-WEB-06 |
| W03-06 | Web | Legacy BATCH-02 Playwright specs: 7 failures reproduced on the committed baseline | RESOLVED_VERIFIED (stale fixtures corrected; no product defect; owner BATCH-02) | docs/qa/batch-03/legacy-playwright-disposition.md |
| A03-01 | API | Public detail of an ended event returned 200 | RESOLVED_VERIFIED | TC-EVT-04-03 |
| A03-02 | API | PATCH accepted a single sales boundary (canonical: 400) | RESOLVED_VERIFIED | TC-EVT-07-02 |
| A03-03 | API | Legacy unsafe banner exposed by the response | RESOLVED_VERIFIED | TC-EVT-09-S3 |
