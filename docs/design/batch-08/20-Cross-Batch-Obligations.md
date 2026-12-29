# 20 - Cross-Batch Obligations

Register: `docs/qa/batch-08/cross-batch-obligations.csv`. XB-B08-01..04 are inherited from BATCH-07 (`docs/qa/batch-07/cross-batch-obligations.csv`); 05-15 are new. **No obligation is closed by this phase.**

| Id | Origin | Requirement | Description | Owner | Acceptance condition | Blocking | Phase 01 status |
|---|---|---|---|---|---|---|---|
| XB-B08-01 | BATCH-06 audit / B07 handoff | D-15;PD-04 | Per-device sync watermark / outstanding offline evidence | BATCH-08 | Watermark + closing sync (doc 10); TC-B08-S27/S28 | BLOCKING_FOR_ACCEPTANCE | DESIGNED_NOT_APPROVED |
| XB-B08-02 | BATCH-06 audit / B07 handoff | PD-04 | Revocation does not invalidate an offline device; unknown until sync | BATCH-08 | TERMINATING state, no recall claim; TC-B08-S16/S29 | BLOCKING_FOR_ACCEPTANCE | DESIGNED_NOT_APPROVED |
| XB-B08-03 | BATCH-07 F7-07 | FR-CHK-06 | Replace the automatic offline path with the designated-device offline module | BATCH-08 | Offline module (docs 06-09); TC-CHK-06-01/04 | BLOCKING_FOR_ACCEPTANCE | DESIGNED_NOT_APPROVED |
| XB-B08-04 | BATCH-07 F7-13 | FR-CHK-07;FR-CHK-09 | Per-item protocol error envelope reused by sync | BATCH-07 / BATCH-08 | B07 accepted envelope; TC-B08-S09/S10 | BLOCKING_FOR_ACCEPTANCE | WAITING_B07 |
| XB-B08-05 | BATCH-08 | BATCH-07 | B07 must freeze outcome contract, fingerprint, revoke semantics and L7 before B08 implementation | BATCH-07 | Delta audit PASS (doc 19) | BLOCKING_FOR_IMPLEMENTATION | OPEN |
| XB-B08-06 | BATCH-08 | BATCH-07 | V19 fate and next migration number | BATCH-07 | Number fixed in delta audit | BLOCKING_FOR_IMPLEMENTATION | OPEN |
| XB-B08-07 | BATCH-08 | BATCH-07/Dataset | Standard Dataset v6.0 delivered before v7.0 seeding | BATCH-07 | v6.0 manifest + fingerprint | BLOCKING_FOR_QA_EXECUTION | OPEN |
| XB-B08-08 | BATCH-08 | BATCH-11 reporting | Reports must read source/offline_seq/designation and treat NULL as unknown; min(client,server) timeline verification | BATCH-11 | Report spec update | NON_BLOCKING | OPEN |
| XB-B08-09 | BATCH-08 | BATCH-12 data hygiene | Legacy devices/anomalies: no deletion; cessation records are the only closure for legacy devices | BATCH-12 | Cleanup plan references M8-3 | NON_BLOCKING | OPEN |
| XB-B08-10 | BATCH-08 | BATCH-14 security hardening | Rate limits, abuse limits and audit growth on new routes | BATCH-14 | Rules present before release | NON_BLOCKING | OPEN |
| XB-B08-11 | BATCH-08 | UX-01 implementation | Scanner Portal shell and states implemented once; B08 consumes components | UX batch | Component names agreed (DEP-20) | NON_BLOCKING | OPEN |
| XB-B08-12 | BATCH-08 | Mobile (future) | Mobile reuse of certificate/sync contract | future | API contract frozen after B08 | NON_BLOCKING | OPEN |
| XB-B08-13 | BATCH-08 | BATCH-05/06 financial | Voluntary refund/transfer/void guards never weakened; protected VNPay payment untouched | BATCH-08 | TC-B08-S29/S30 PASS | BLOCKING_FOR_ACCEPTANCE | DESIGNED_NOT_APPROVED |
| XB-B08-14 | BATCH-08 | Infra | HTTPS for phones (D-B08-11) | TL/Infra | Decision | BLOCKING_FOR_PHONE_TESTS | OPEN |
| XB-B08-15 | BATCH-08 | Documentation | Update api/business-flows/architecture docs to the designated-offline model (F8-11) | BATCH-08 | TC-B08-S53 | NON_BLOCKING | OPEN |
