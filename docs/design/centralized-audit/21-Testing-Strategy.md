# 21 - Testing Strategy (baseline v1.1; design only, nothing executed)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Machine-readable: `audit-test-cases.json` (46 cases, each with `assertions`, `round2` marker and status `NOT_EXECUTED`), `audit-acceptance-criteria.csv` (50 criteria), `round2-test-reconciliation.csv`.

## Round-2 reconciliation of the 39 round-1 cases
Result: **39 -> 46 cases.** 12 existing cases received additional assertions (no duplicated cases), 2 were repurposed (TC-AUD-020 also gained an assertion) (TC-AUD-016: cleanup guard -> "no deletion path", because D-A08 removed cleanup; TC-AUD-020: canonical vectors now include the Python/Node run), 7 new cases (TC-AUD-040..046) were added only where no existing case could host the assertion.
| AC | Covered by | Round-2 action |
|---|---|---|
| AC-07 | TC-AUD-002\|TC-AUD-009 | EXTENDED_ASSERTION |
| AC-13 | TC-AUD-016 | COVERED_ROUND1 |
| AC-31 | TC-AUD-017 | EXTENDED_ASSERTION |
| AC-32 | TC-AUD-006 | EXTENDED_ASSERTION |
| AC-33 | TC-AUD-007\|TC-AUD-040 | NEW_TC+EXTENDED_ASSERTION |
| AC-34 | TC-AUD-041 | NEW_TC |
| AC-35 | TC-AUD-013 | EXTENDED_ASSERTION |
| AC-36 | TC-AUD-013 | EXTENDED_ASSERTION |
| AC-37 | TC-AUD-013 | EXTENDED_ASSERTION |
| AC-38 | TC-AUD-042 | NEW_TC |
| AC-39 | TC-AUD-042 | NEW_TC+EXTENDED_ASSERTION |
| AC-40 | TC-AUD-009\|TC-AUD-044 | NEW_TC+EXTENDED_ASSERTION |
| AC-41 | TC-AUD-019 | EXTENDED_ASSERTION |
| AC-42 | TC-AUD-002 | EXTENDED_ASSERTION |
| AC-43 | TC-AUD-015 | EXTENDED_ASSERTION |
| AC-44 | TC-AUD-014 | EXTENDED_ASSERTION |
| AC-45 | TC-AUD-020\|TC-AUD-043 | NEW_TC+EXTENDED_ASSERTION |
| AC-46 | TC-AUD-028 | EXTENDED_ASSERTION |
| AC-47 | TC-AUD-045 | NEW_TC |
| AC-48 | TC-AUD-046 | NEW_TC |
| AC-49 | TC-AUD-022\|TC-AUD-024 | EXTENDED_ASSERTION |
| AC-50 | TC-AUD-024 | EXTENDED_ASSERTION |
Cases extended: TC-AUD-002, TC-AUD-006, TC-AUD-007, TC-AUD-009, TC-AUD-013, TC-AUD-014, TC-AUD-015, TC-AUD-017, TC-AUD-019, TC-AUD-020, TC-AUD-022, TC-AUD-024, TC-AUD-028, TC-AUD-042.

## Environments (isolated, no shared runtime)
Testcontainers PostgreSQL and Kafka (already present: `org.testcontainers:kafka`/`postgresql`, `spring-kafka-test`, `spring-boot-testcontainers`, `ticketing-platform/pom.xml` VERIFIED); unique database/topic names per class. New for round 2 and requiring approval/experiments: nginx container for TC-AUD-046, SASL/ACL Kafka for E-08. Toxiproxy is not in the repository and is not assumed.

## Fault injection
Kafka outage: pause/stop the test broker. DB outage: pause the test Postgres **for at least 2 x `max.poll.interval.ms`** (TC-AUD-009). Consumer crash before/after commit: test hook. Held transaction for reconciliation: an open JDBC transaction that has inserted a ledger row (TC-AUD-013). Clock skew: injected `Clock`.

## Rules
Focused tests per work package (no full regression unless requested). Backend validation when implemented: `.\mvnw.cmd -B -ntp verify` in the new service and each modified service. No case is marked passing unless run. Executed in the design phase **only**: JSON-contract fixtures (ajv) and the Python/Node canonicalization vectors (`validation-report.json`).
