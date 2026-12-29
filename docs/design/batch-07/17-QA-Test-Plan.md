# 17 - QA Test Plan
Traceability chain: **FR -> AC -> Assertion -> TC -> automated test method -> execution evidence -> disposition**, created before implementation: `assertion-coverage-matrix.csv` (82 assertions: 76 mandatory, 6 supplementary; many-to-many via `planned_or_existing_test_method`), `test-cases.json` (47 TCs), `test-execution-results.csv` (all NOT_EXECUTED).
Levels: L2 unit/slice, L3 PostgreSQL Testcontainers, L4 +Kafka Testcontainers (only where messaging is asserted: voided-ticket projection), L5 browser, L6 isolated live. Existing candidates are *not* evidence. Mandatory = an assertion whose failure breaks a business rule (admission, authorisation, financial safety, idempotency, audit); supplementary = metrics/UX niceties. Execution policy: focused ITs only per project memory (no full suite unless requested); each IT run is bracketed by Development DB/Kafka fingerprints.

| TC | FR | AC | Title | Level | Findings | Mandatory assertions |
|---|---|---|---|---|---|---|
| TC-CHK-01-01 | FR-CHK-01 | AC-CHK-01-01 | Organizer registers device for own event | L3 |  | 3 |
| TC-CHK-01-02 | FR-CHK-01 | AC-CHK-01-02 | Organizer without eventId -> 403 | L3 |  | 1 |
| TC-CHK-01-03 | FR-CHK-01 | AC-CHK-01-03 | ADMIN global device then list shows null event, no key | L3 |  | 2 |
| TC-CHK-01-04 | FR-CHK-01 | AC-CHK-01-04 | Organizer A cannot register on organizer B's event -> 404 | L3 | F7-14 | 1 |
| TC-CHK-01-05 | FR-CHK-01 | AC-CHK-01-05 | ADMIN global registration 201 and key one-time | L3 |  | 1 |
| TC-CHK-02-01 | FR-CHK-02 | AC-CHK-02-01 | List event devices, no secrets | L3 |  | 2 |
| TC-CHK-02-02 | FR-CHK-02 | AC-CHK-02-02 | Organizer list without eventId -> 403 | L3 |  | 1 |
| TC-CHK-02-03 | FR-CHK-02 | AC-CHK-02-03 | ADMIN lists all devices | L3 |  | 1 |
| TC-CHK-02-04 | FR-CHK-02 | AC-CHK-02-04 | Organizer A list on B event -> 404 | L3 |  | 1 |
| TC-CHK-03-01 | FR-CHK-03 | AC-CHK-03-01 | Revoke then scan -> DEVICE_REVOKED; retry revoke safe | L3 | F7-01;F7-02;F7-12 | 3 |
| TC-CHK-03-02 | FR-CHK-03 | AC-CHK-03-02 | Other organizer revoke -> 404 state unchanged | L3 |  | 1 |
| TC-CHK-03-03 | FR-CHK-03 | AC-CHK-03-03 | Revoked device submit (online precondition for offline sync) | L3 | F7-13 | 2 |
| TC-CHK-04-01 | FR-CHK-04 | AC-CHK-04-01 | Valid scan accepted entryNo 1 | L3 |  | 2 |
| TC-CHK-04-02 | FR-CHK-04 | AC-CHK-04-02 | Rejection matrix: tampered, wrong event, voided, invalid key | L3 | F7-15 | 2 |
| TC-CHK-04-03 | FR-CHK-04 | AC-CHK-04-03 | Boundaries and event states | L3 | F7-05;F7-06 | 3 |
| TC-CHK-05-01 | FR-CHK-05 | AC-CHK-05-01 | maxEntries 2 two accepted | L3 |  | 1 |
| TC-CHK-05-02 | FR-CHK-05 | AC-CHK-05-02 | Third scan DUPLICATE | L3 |  | 1 |
| TC-CHK-05-03 | FR-CHK-05 | AC-CHK-05-03 | 10 devices barrier on N=2 ticket | L3 |  | 3 |
| TC-CHK-08-01 | FR-CHK-08 | AC-CHK-08-01 | Audit for accepted, duplicate, invalid signature | L3 |  | 2 |
| TC-CHK-08-02 | FR-CHK-08 | AC-CHK-08-02 | Exact replay adds no record | L3 | F7-03 | 1 |
| TC-CHK-08-03 | FR-CHK-08 | AC-CHK-08-03 | Wrong key with used UUID | L3 | F7-03;F7-04 | 3 |
| TC-CHK-09-01 | FR-CHK-09 | AC-CHK-09-01 | Same-device same-payload replay | L3 | F7-03 | 2 |
| TC-CHK-09-02 | FR-CHK-09 | AC-CHK-09-02 | Other device / changed payload -> 409 | L3 | F7-03 | 2 |
| TC-CHK-09-03 | FR-CHK-09 | AC-CHK-09-03 | Revoked / unknown key replay | L3 | F7-03;F7-13 | 2 |
| TC-CHK-B07-S01 | FR-CHK-03 | AC-CHK-03-01 | lastSeen save cannot undo revocation | L3 | F7-01 | 2 |
| TC-CHK-B07-S02 | FR-CHK-03 | AC-CHK-03-01 | Scan versus revoke linearisation | L3 | F7-02 | 2 |
| TC-CHK-B07-S03 | FR-CHK-09 | AC-CHK-09-02 | Keyless/other-device replay leak | L2 | F7-03 | 1 |
| TC-CHK-B07-S04 | FR-CHK-08 | AC-CHK-08-03 | Parallel same idempotency key | L3 | F7-04 | 2 |
| TC-CHK-B07-S06 | FR-CHK-04 | AC-CHK-04-03 | Event state outcomes incl. RESERVED/unissued ticket | L3 | F7-06;F7-15 | 1 |
| TC-CHK-B07-S07 | FR-CHK-05 | AC-CHK-05-03 | Scan versus transfer | L3 |  | 2 |
| TC-CHK-B07-S08 | FR-CHK-05 | AC-CHK-05-03 | Scan versus manual VOID | L3 |  | 1 |
| TC-XB-CHK-RF-01 | FR-CHK-04 | AC-CHK-04-02 | Refund claim states block gate (XB-B07-01) | L3 | OI-B07-04 | 2 |
| TC-XB-CHK-EC-01 | FR-CHK-04 | AC-CHK-04-03 | Cancelled event refuses admission | L3 | F7-06 | 1 |
| TC-CHK-B07-S10 | FR-CHK-04 | AC-CHK-04-03 | Scan versus event cancellation race | L3 | OI-B07-01 | 1 |
| TC-CHK-B07-S11 | FR-CHK-05 | AC-CHK-05-03 | Scans on different tickets in parallel | L3 |  | 1 |
| TC-CHK-B07-S12 | FR-CHK-04 | AC-CHK-04-01 | Payment/ownership safety: MOCK and FREE admitted, PENDING VNPay ticket not admissible, no fabricated refund | L3 |  | 2 |
| TC-CHK-B07-S13 | FR-CHK-04 | AC-CHK-04-02 | QR attack matrix | L2 | F7-15 | 2 |
| TC-CHK-B07-S15 | FR-CHK-08 | AC-CHK-08-01 | Input limits | L3 | F7-11 | 1 |
| TC-CHK-B07-S16 | FR-CHK-08 | AC-CHK-08-01 | Log and response redaction | L2 |  | 1 |
| TC-CHK-B07-S17 | FR-CHK-08 | AC-CHK-08-01 | Admission history API authorisation and PII | L3 | F7-10 | 2 |
| TC-CHK-B07-S18 | FR-CHK-08 | AC-CHK-08-01 | DB integrity: unique accepted entry, FK-free history preserved | L3 |  | 2 |
| TC-CHK-B07-S19 | FR-CHK-04 | AC-CHK-04-01 | Persistence failure never reports ACCEPTED | L3 |  | 1 |
| TC-CHK-B07-S20 | FR-CHK-04 | AC-CHK-04-01 | Web scanner and device UI | L5 | F7-07;F7-08;F7-09 | 2 |
| TC-CHK-B07-S21 | FR-CHK-08 | AC-CHK-08-01 | Test isolation guard and Development fingerprints | L3 |  | 2 |
| TC-CHK-B07-S22 | FR-CHK-01 | AC-CHK-01-05 | Dataset v6.0 validation | L6 |  | 0 |
| TC-CHK-B07-S23 | FR-CHK-05 | AC-CHK-05-03 | Online admission workload | L3 |  | 1 |
| TC-B07-D15 | FR-CHK-04 | AC-CHK-04-02 | D-15 guard preserved | L3 |  | 1 |

Performance (NFR-11): p95<=2 s, 5xx<=1 %, 0 invariant violations, 3 runs after 30 s warm-up, 4 vCPU/8 GiB, MOCK provider; record p50/p95/p99 and environment; no capacity claims. Full BATCH-14 load scope is out of scope.
Test isolation (SOURCE): `InfrastructureIsolation` rejects Development ports (9092, 29092, 5432, 5436, 5437, 8086, 8087, 8091, 9000, 9001) via `TestInfrastructureIsolationGuard`; ITs run only under `-Pintegration-tests` (failsafe, Testcontainers 1.21.4); `InfrastructureIsolationTest` has 2 tests. Kafka-asserting tests must use real Testcontainers Kafka; inert placeholders only for tests without messaging assertions. Assessment: guard design is sound; not executed here.
