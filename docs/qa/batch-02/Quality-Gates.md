# BATCH-02 Quality Gates

## Design gate

- 13 originally scoped FR and 50 original AC, plus 10 approved CR-IDN-001/002 AC are represented in the traceability file.
- The QA baseline is 77 detailed Test Cases covering all 60 scoped ACs, aligned
  to BA v2.1.1 canonical requirements SHA-256
  `19f3ad2a90a410e93a017c5a9b1d27df50119d44ac776da35e530f23b6a5e401`.
- Every scoped AC has at least one detailed case; each case's FR, AC, and
  `parent_planned_tc_id` match its single traceability row and that row's
  `planned_tc_id`.
- JSON, CSV, task register, traceability, and automation backlog references
  are reconciled. Automation backlog scope remains risk-based; it does not
  imply every manual or lower-risk case is an automation task.
- Every detailed case includes preconditions, data, steps, HTTP/database/UI
  oracle where applicable, no-mutation assertion, cleanup, automation target,
  and `NOT_RUN`.
- All original and 10 added CR-IDN-001/002 cases are explicitly mapped.
- Policy/dependency blockers are visible; no fabricated result or requirement.

## Evidence and dependency gate

- An AC may be marked `PASS` only when verification evidence for every
  mandatory clause of that AC is recorded and reviewed. A linked test design,
  test name, task status, or unexecuted test is not evidence of a pass.
- An unresolved dependency affecting any mandatory AC clause keeps that AC
  `BLOCKED` or `DEPENDENCY_BLOCKED`; it cannot be marked `PASS` until the
  dependency is resolved and the affected clause has evidence.
- Cases that have not actually been executed remain `NOT_RUN`; this document
  change does not change execution status.

## Implementation validation gate

Run only after implementation and in the supported environment:

- Identity Service: `.\mvnw.cmd -B -ntp verify` from
  `backend/identity-service`.
- Ticketing Platform: `.\mvnw.cmd -B -ntp verify` from
  `backend/ticketing-platform`.
- Frontend with Node 22: `npm ci`, `npm run lint`, `npm run test:unit`,
  `npm run build`, and applicable browser tests.
- Mobile with Node 22 following `mobile/AGENTS.md`: lint, typecheck,
  Playwright Chromium, and Expo export.
- Docker/shared configuration: `docker compose --env-file .env.example config
  --quiet` when Compose is available.
- PostgreSQL 16 integration gates for token, lockout, admin invariant/audit,
  and cross-service current authority.

Do not reset local databases or delete Compose volumes. Do not run checks under
an unsupported local Node version and report them as passing.

## Release gate

- All P0/P1 security and database concurrency tests pass.
- 0 last-ACTIVE-ADMIN invariant violations.
- 0 duplicate successful token consumption in race tests.
- Audit write and domain mutation are atomic.
- Invalid requests produce no prohibited state mutations.
- Current-authority outage fails closed; public browse remains available.
- Payment lookup invokes no provider and causes no state mutation.
- Web/Mobile logout never claims server revocation without 204.
- All exceptions, skips, environment blockers, and remaining BATCH-05/BA policy
  dependencies are documented.
