# BATCH-02 Test Plan

## Objectives and scope

Verify the observable contracts for FR-IDN-01..12 and FR-PAY-09 against all 60
scoped canonical ACs: authentication, current authority, tokens, lockout, validation,
profile projection, admin-user management, read-only payment lookup, Web and
Mobile behavior. Include negative, boundary, authorization, ownership,
security, concurrency, idempotency, rollback, integration, API contract,
regression, and UAT checks.

Excluded: executing tests in this design stage, changing BA acceptance text,
or treating filename-level mapping as assertion evidence.

## Test levels

- Unit/component: pure validation, mapping, client state transitions, encoder
  vectors, UI state.
- Service/API integration: actual HTTP status/body, Spring Security chain,
  persistence state, and no-mutation assertions.
- PostgreSQL integration: concurrent transactions, advisory locks, token
  consumption, lockout, durable audit, and rollback.
- Cross-service integration: real Identity endpoint plus Ticketing protected
  route using issued JWTs; no mock-only proof for stale authority.
- Web/Mobile: browser component/route tests and native mocked API/storage tests;
  live backend delivery is opt-in where email/provider side effects exist.
- UAT: role-based workflows using synthetic accounts and payments.

## Entry criteria

- Approved BA v2.1.1 hash is verified and exact FR/AC oracle is loaded.
- Isolated PostgreSQL 16 integration database is available; no developer
  database or Compose volume is reset.
- Service credential/TLS configuration exists for WP-01 cross-service cases.
- WP-04 final-ADMIN throttle policy and WP-08 alert/disposition ownership are
  resolved for the test branches that depend on them.
- Web CI Node 22 and mobile CI Node 22 are used; backend CI uses Temurin Java
  21 and repository Maven wrappers.
- Test data is synthetic; no real email, payment provider, or customer account
  is contacted.

## Exit criteria

- Every one of 60 scoped AC has at least one mapped detailed case and a planned
  automated or explicit manual/native target.
- All P0 security/concurrency/transaction cases pass on the required database
  environment.
- No unexpected mutation, credential exposure, or provider invocation occurs.
- Frontend/mobile lint, unit, type, build, typecheck, browser/native checks and
  backend verification pass in their supported runtimes.
- Traceability, failures, skips, environment, and evidence are recorded.
- No test remains represented as PASS unless it was executed with attached
  evidence.

## Test categories

| Category | Core coverage |
| --- | --- |
| Functional/API | Registration, login, refresh/logout, verification/recovery, profile, admin management, payment lookup. |
| Negative/boundary | PD-18 ranges; malformed IDs/tokens; expired/revoked credentials; missing fields. |
| Authorization/ownership | Current ADMIN/ORGANIZER/USER, stale token, locked account, owner-only buyer reads, public/device-key exceptions. |
| Security | Token secrecy, response field minimization, email enumeration, service authentication, fail-closed outage. |
| Concurrency/idempotency | Token single-use, login counter, last ADMIN lock, logout repeat, refresh single-flight. |
| Rollback | Failure after token consume, audit insert, refresh revocation, validation rejection. |
| Web/Mobile | Validation parity, logout outcome, auth restoration, current profile/session errors. |
| Regression/UAT | Public browse, organizer ownership, ticket/payment unaffected behavior, admin workflows and no-provider lookup. |

Detailed IDs and case oracles are in `test-cases.json`. Planned TC IDs from BA
remain the parent IDs. Supplemental cases use stable `TC-IDN-*`/`TC-PAY-*`
identifiers and are also `NOT_RUN`.
