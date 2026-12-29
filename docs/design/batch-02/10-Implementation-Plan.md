# BATCH-02 Implementation Plan

All tasks are proposals; every implementation status is `NOT_STARTED`, except
the explicit WP-02 policy dependency. This plan does not authorize or claim
implementation.

## Sequence

| Order | Work | Depends on |
| --- | --- | --- |
| 1 | Resolve current-authority route exceptions, service credential, and protected transport; implement Identity current-authority resolution and private endpoint. | WP-01 contract |
| 2 | Implement Ticketing current-authority client/filter, preserving ownership and public routes; measure latency and set bounded timeout. | Identity endpoint |
| 3 | Add additive audit migration/repository, common PostgreSQL invariant lock, actor capture, and atomic role/status audit. | WP-02 design; final-admin lockout policy |
| 4 | Implement conditional refresh/email/reset token consumption with uniform account→token→refresh lock order and flow-specific HTTP mapping. | WP-03 |
| 5 | Serialize failed and successful login state changes; implement approved final-admin lockout resolution. | WP-04 policy |
| 6 | Align Spring Boot/Security to a supported release, then implement shared server/client validation and versioned password encoder with legacy-hash compatibility. | WP-05 encoder proof and Unicode clarification; dependency alignment approval |
| 7 | Add profile projection and admin pagination behavior; align Web/Mobile logout result UX. | WP-06/WP-07 |
| 8 | Resolve BATCH-05 alert/disposition source and implement read-only payment projection. | WP-08 dependency |
| 9 | Run service/frontend/mobile/Compose checks in compatible environments; execute QA suites and record truthful results. | All implementation work |

## Work packages and affected code

- WP-01: Identity `SecurityConfig`, current-authority application/persistence
  ports and private controller; Ticketing `SecurityConfig`, authority client,
  request authorization and error mapping. No Web/Mobile API payload change.
- WP-02: Identity additive migration, repository/adapter, `AdminUserApplicationService`,
  actor resolution, and PostgreSQL integration tests.
- WP-03/WP-04: Identity `UserApplicationService`, `AccountLockoutRecorder`,
  token/user repositories, and PostgreSQL integration tests.
- WP-05: Identity request DTOs, validation/error mapping, password encoder
  adapter and login migration path; Web/Mobile auth forms.
- WP-06/WP-07: Identity profile DTO/pagination; Web header/profile/auth context
  and Mobile auth context/profile/navigation.
- WP-08: Ticketing payment read model/controller/DTO/repository and Admin
  Payments Web/Mobile views, only after BATCH-05 source decisions.

## Release and rollback

Roll out additive Identity schema first. Deploy Identity endpoint and safely
provision service credentials/transport before Ticketing begins depending on
it. Configure bounded timeouts and observe latency. No stale-claim fallback
may be enabled silently. Maintain legacy password hash verification through
the full deployment rollback window. Keep audit/history schema on rollback.

## Open decisions/dependencies

- Last ACTIVE ADMIN versus automatic fifth-failure lockout policy.
- Unicode “character” definition for PD-18.
- Exact production service-to-service TLS/credential delivery and rotation.
- BATCH-05 authoritative alert/disposition data model and ownership.
- Confirm oversized admin page behavior is compatible with existing API clients.

## Completion gates

Each work package must meet its linked Definition of Done, pass focused
service-specific checks, and update `implementation-tasks.json` only with
observed status. All new design test cases remain `NOT_RUN` until actually
executed. No acceptance criterion is marked verified based on a test name or
source inspection alone.


## Approved incremental implementation order
IMPLEMENTATION-00 baseline verification, safe commit strategy, dependency/test environment preparation; 01 current authority and cross-service security; 02 ADMIN invariant and audit; 03 atomic token lifecycle and lockout; 04 password encoder/validation/API contracts; 05 profile/pagination/Web-Mobile logout; 06 WP-08A read-only payment security; 07 full scoped verification/regression/acceptance. Each group includes focused automated tests and actual execution. WP-08B is deferred to BATCH-05.
