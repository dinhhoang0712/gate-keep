# BATCH-03 — FR / AC / TC acceptance matrices (derived from executed results)

TC results (148): DEFERRED 2, PARTIAL 1, PASS 145

AC (30): PARTIAL 3, PASS 27

FR (10): PARTIAL 3, PASS 7

## FR

| FR | TC | Status | Non-PASS TCs / note |
|---|---|---|---|
| FR-EVT-01 | 16 | PASS | -  |
| FR-EVT-02 | 6 | PASS | -  |
| FR-EVT-03 | 24 | PARTIAL | TC-CONC-11=DEFERRED  |
| FR-EVT-04 | 19 | PASS | -  |
| FR-EVT-05 | 17 | PASS | -  |
| FR-EVT-06 | 16 | PASS | -  |
| FR-EVT-07 | 8 | PARTIAL | TC-EVT-07-03=PARTIAL  |
| FR-EVT-08 | 11 | PASS | -  |
| FR-EVT-09 | 15 | PASS | -  |
| FR-TYP-01 | 23 | PARTIAL | TC-MON-06=DEFERRED  |

FR-EVT-10 (cross-batch with BATCH-04/05/06/07) is not part of this traceability table and is **never PASS in BATCH-03**; BATCH-03 provides the admission/lock protocol and the RB-1 minimum protection (obligations XB-01..XB-19 in docs/design/batch-03/cross-batch-obligations.json).

## AC

| AC | TC | Status | Non-PASS TCs |
|---|---|---|---|
| AC-EVT-01-01 | 3 | PASS | - |
| AC-EVT-01-02 | 7 | PASS | - |
| AC-EVT-01-03 | 7 | PASS | - |
| AC-EVT-02-01 | 2 | PASS | - |
| AC-EVT-02-02 | 1 | PASS | - |
| AC-EVT-02-03 | 3 | PASS | - |
| AC-EVT-03-01 | 11 | PARTIAL | TC-CONC-11=DEFERRED |
| AC-EVT-03-02 | 2 | PASS | - |
| AC-EVT-03-03 | 12 | PASS | - |
| AC-EVT-04-01 | 11 | PASS | - |
| AC-EVT-04-02 | 6 | PASS | - |
| AC-EVT-04-03 | 3 | PASS | - |
| AC-EVT-05-01 | 7 | PASS | - |
| AC-EVT-05-02 | 6 | PASS | - |
| AC-EVT-05-03 | 4 | PASS | - |
| AC-EVT-06-01 | 5 | PASS | - |
| AC-EVT-06-02 | 3 | PASS | - |
| AC-EVT-06-03 | 9 | PASS | - |
| AC-EVT-07-01 | 1 | PASS | - |
| AC-EVT-07-02 | 6 | PASS | - |
| AC-EVT-07-03 | 1 | PARTIAL | TC-EVT-07-03=PARTIAL |
| AC-EVT-08-01 | 4 | PASS | - |
| AC-EVT-08-02 | 5 | PASS | - |
| AC-EVT-08-03 | 2 | PASS | - |
| AC-EVT-09-01 | 3 | PASS | - |
| AC-EVT-09-02 | 4 | PASS | - |
| AC-EVT-09-03 | 8 | PASS | - |
| AC-TYP-01-01 | 7 | PARTIAL | TC-MON-06=DEFERRED |
| AC-TYP-01-02 | 15 | PASS | - |
| AC-TYP-01-03 | 2 | PASS | - |
