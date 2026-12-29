# 19 - Implementation Work Packages (dependency order; nothing started)
| WP | Objective | Scope | Files | Decision/dependency | Schema |
|---|---|---|---|---|---|
| WP07-10 | Baseline & prerequisites | Stack authorised; re-measure DB fingerprint; execute inherited B06 safety ITs selectively | none | D-B07-09 | No schema |
| WP07-11 | Device lifecycle remediation | F7-01, F7-12, F7-14 (targeted lastSeen update, idempotent revoke, label size) | CheckinDeviceRepositoryAdapter, RevokeDeviceApplicationService, RegisterDeviceRequest + tests | none | No schema (revoked_by optional V19) |
| WP07-12 | Device auth/authorisation + replay | F7-03, F7-04, F7-13: reorder auth before replay, 409 conflict, per-item batch error | SubmitCheckinApplicationService, CheckinController, GlobalExceptionHandler, mapper | D-B07-04 | Needs V19 only for option B |
| WP07-13 | Admission policy | F7-05, F7-06, F7-15: half-open window, event-state outcomes, ISSUED allow-list | SubmitCheckin..., CheckinRepositoryAdapter, CheckinOutcome, Clock bean | D-B07-02 | No schema |
| WP07-14 | Concurrency | F7-02: device re-check + L7 shared lock; lock-order docs; race ITs | CheckinRecordRepositoryAdapter, device adapter | D-B07-03, D-B07-05 | No schema |
| WP07-15 | Financial/ticket safety verification | XB-B07-01/02, MOCK/FREE, protected payment, D-15 regression | tests only | none | No schema |
| WP07-16 | Migration (conditional) | V19 per 16-Migration-Proposal | V19__checkin_idempotency_scoping.sql | TL approval | Schema |
| WP07-17 | Device management frontend | F7-09 organizer flow, selector filter | AdminDevices, routes | none | No schema |
| WP07-18 | Web scanner | F7-07, F7-08, outcome mapping, request-in-flight, history | Checkin.jsx, checkinService.js, checkinCrypto.js | D-B07-06 | No schema |
| WP07-19 | Admission history | F7-10 endpoint + UI table | new use case in checkin module, controller, frontend page | D-B07-07 | No schema |
| WP07-20 | Integration & regression | Focused ITs per memory rule (no full suite unless requested); isolation fingerprints | tests | D-B07-09 | - |
| WP07-21 | Dataset v6.0 | 18-Dataset-v6-Plan; seeder via application workflows | scripts/seed-standard-checkin-dataset-v6.ps1 | after WP07-12/13 | - |
| WP07-22 | QA reconciliation & acceptance prep | assertion matrix closure; evidence hashes | docs/qa/batch-07 | all | - |
Implementable without schema change: all except the optional V19 parts of WP07-12/16. Out of scope: BATCH-08 offline model, mobile/Expo, payment provider execution. Acceptance for each WP = its mandatory assertions executed with recorded evidence. Risks: F7-01/02 reproduction requires Docker; locking change must be validated by randomised rounds; 409 contract affects the web client and the (future) mobile client.
