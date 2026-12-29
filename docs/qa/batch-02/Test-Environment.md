# BATCH-02 Test Environment

## Required runtimes

| Area | Required environment |
| --- | --- |
| Identity Service | Temurin Java 21, repository Maven wrapper, PostgreSQL 16 for integration/concurrency. |
| Ticketing Platform | Temurin Java 21, repository Maven wrapper, PostgreSQL 16 Testcontainers pattern; H2 is smoke-only. |
| Web | Node.js 22 as pinned by CI; `npm ci`, lint, unit, build, browser tests. |
| Mobile | Node.js 22 as pinned by CI; follow `mobile/AGENTS.md`, lint, TypeScript check, Playwright Chromium and Expo export. |
| Shared Compose config | Docker Compose if available; validate config against `.env.example`, no volume reset. |

The inspected local Node is v20.20.1 while CI pins Node 22. Do not install or
upgrade tooling during this design step; run client checks only in the pinned
CI-compatible environment.

## Database isolation

- PostgreSQL 16 with a unique database/schema/container per integration test
  suite.
- Concurrency cases use separate JDBC connections and transactions with
  explicit barriers.
- Do not use Mockito, H2, or shared local Compose data as proof of locking or
  atomic token consumption.
- Test teardown removes only fixtures created by the isolated test context.
- Never reset developer databases or delete Docker volumes.

## External dependencies

- Stub email delivery/outbox relay; assert persisted outbox intent instead of
  sending mail.
- Stub payment provider at the port boundary and assert zero calls for lookup.
- Cross-service authority tests run Identity and Ticketing in an isolated
  network with non-production synthetic service credentials and protected
  transport. Credentials must not appear in logs/artifacts.
- Browser/native tests use deterministic mocked API responses except the
  dedicated isolated cross-service suite.

## Evidence to capture

Record commit SHA, Java/Node/PostgreSQL versions, migration version, test
selector, total/pass/fail/error/skip, container image digest where available,
correlation IDs, and sanitized assertion artifacts. Never publish raw tokens,
passwords, service credentials, or email reset links.
