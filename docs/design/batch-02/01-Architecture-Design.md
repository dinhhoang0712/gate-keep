# BATCH-02 Architecture Design

## Scope

This document records the GROUP-A design boundary for the identity and ticketing
services. It covers current request authority (WP-01) and atomic administrative
role/status mutation with durable audit (WP-02). It does not specify later
token lifecycle, lockout counter, validation, client logout, or payment history
remediation.

Canonical baseline: BA v2.1.1, SHA-256
`19f3ad2a90a410e93a017c5a9b1d27df50119d44ac776da35e530f23b6a5e401`.

## Existing architecture and evidence

- Identity Service issues RS256 JWTs and validates its own JWTs from its local
  public key. Its converter maps the `roles` claim to Spring authorities.
  Evidence: `backend/identity-service/src/main/java/com/ticketing/identity/config/SecurityConfig.java`.
- Ticketing Platform validates user JWTs using Identity's JWKS URL and also
  derives `ROLE_*` authorities from the JWT `roles` claim.
  Evidence: `backend/ticketing-platform/src/main/java/com/ticketing/shared/config/SecurityConfig.java`.
- The JWT subject is the normalized email. Ticketing ownership checks and
  `AuthenticatedUser` use that subject; `email_verified` is also read from the
  signed claim. Evidence:
  `backend/ticketing-platform/src/main/java/com/ticketing/shared/web/AuthenticatedUser.java`.
- The Identity database owns `users`, `user_roles`, and refresh tokens. Its
  current schema has no administrative audit table. Evidence:
  `backend/identity-service/src/main/resources/db/migration/V1__init.sql`.
- `AdminUserApplicationService.updateStatus` and `updateRoles` save independent
  target-user changes without a global invariant guard or durable audit row.
  Evidence:
  `backend/identity-service/src/main/java/com/ticketing/identity/application/service/AdminUserApplicationService.java`.
- Ticketing authorization and resource ownership are separate: current global
  authority should come from Identity, while event ownership and resource rules
  remain in Ticketing's existing domain/application services.

## Selected design

1. Identity remains the source of truth for account status, current roles, and
   email verification.
2. Identity requests resolve the authenticated subject against the current
   Identity database for protected operations.
3. Ticketing continues local JWT signature/expiry validation, then resolves the
   user JWT against a narrowly scoped protected Identity authority endpoint
   before authorizing protected requests. The returned current roles replace
   the JWT role snapshot for that request. Ticketing retains ownership checks.
4. Every administrative status/role mutation takes the same PostgreSQL
   transaction-level advisory lock, checks the remaining ACTIVE ADMIN count,
   applies the mutation, and appends the audit row in the same transaction.
5. Public routes remain independent of Identity availability. Protected routes
   fail closed if current authority cannot be established.

```mermaid
sequenceDiagram
    participant C as Client
    participant T as Ticketing Platform
    participant I as Identity Service
    participant DB as Identity PostgreSQL
    C->>T: Protected request + user JWT
    T->>T: Verify signature, expiry, subject
    T->>I: Authority check (user JWT + service credential)
    I->>I: Verify user JWT and service identity
    I->>DB: Read current user status, roles, email verification
    DB-->>I: Current authority state
    I-->>T: Current state or 401/403
    T->>T: Authorize current role; apply local ownership rule
    T-->>C: Business response or 401/403/503
```

## Route impact

The request-time check applies to authenticated Identity and Ticketing business
routes, with policy exceptions only where BA expressly permits access for
recovery or session termination. Route-specific required roles remain defined
by the existing security matchers.

| Service | Existing protected route families | Current authority effect |
| --- | --- | --- |
| Identity | `/api/user/me`, `/api/user/logout`, `/api/user/email/verify/resend`, `/api/user/admin/**` | Resolve ACTIVE status for protected user operations; evaluate ADMIN from current roles for all four admin routes: list, detail, status update, role update. Preserve explicit logout/resend recovery behavior subject to BA policy. |
| Ticketing | Admin payment lookup `/api/admin/payments/**` | Require current ADMIN for GAP-IDN-012 / FR-PAY-09. |
| Ticketing | Event/ticket management: `POST /api/event`, `PATCH /api/event/*`, `POST /api/event/*/ticket-types`, `GET /api/event/*/tickets`, `PATCH /api/ticket/*/status`, `/api/manage/**` | Require current ADMIN or ORGANIZER per existing route; preserve event ownership checks. |
| Ticketing | Check-in device and dashboard routes under `/api/checkin/devices/**` and `/api/checkin/events/*/{stats,timeline}` | Require current ADMIN or ORGANIZER per existing route; preserve event scope and device rules. |
| Ticketing | Buyer-authenticated ticket, reservation, waitlist, payment, transfer, resend, and `/api/my/**` routes | Require current ACTIVE account; keep resource ownership and email-verification rules in Ticketing. |
| Ticketing | Public catalog/browsing and provider callback/device-key paths | No end-user authority lookup when the route is intentionally public or uses its existing non-user credential. |

Exact route matcher behavior must be rechecked when implementation tasks are
executed; this table groups routes by the actual matchers in
`shared/config/SecurityConfig.java` and should not broaden access.

## Alternatives considered

| Alternative | Assessment |
| --- | --- |
| Shorten access-token lifetime | Reduces stale-claim exposure but does not meet request-time revocation semantics; rejected as sole solution. |
| Local role/status cache in Ticketing | Adds invalidation and stale windows; rejected for authorization decisions covered by GAP-IDN-012. |
| Publish role/status events and maintain a Ticketing replica | Adds event consistency, replay, and operational state without an existing authority projection; not selected for the initial remediation. |
| Validate current authority through Identity on every protected request | Selected. It uses the existing source-of-truth service and adds no new service or persistence replica. |
| Database-per-service shared table access | Rejected; violates service ownership and would couple Ticketing to Identity schema. |

## Cross-cutting failure semantics

- Invalid, expired, malformed, or unknown user credentials: `401`.
- Valid user credential with LOCKED/non-ACTIVE status or insufficient current
  role: `403` for protected business operations. Identity login's existing
  locked-account `423` contract is unchanged.
- Identity cannot be reached, times out, returns an invalid response, or cannot
  resolve authority: `503`; protected work is not invoked and no stale-claim
  fallback occurs.
- Public browsing continues while Identity is unavailable.
- Use a short configurable connection/response timeout, bounded connection
  pool, and no authorization-result cache. Set initial timeout budgets from
  measured local latency during implementation; do not claim a latency SLO
  before measurement.
- A request is authorized against the current-state read that completed before
  local business execution. A role/status change can race with an already
  authorized in-flight request. The design prevents subsequent requests from
  using old claims; it does not claim a distributed transaction across Identity
  and Ticketing. High-risk writes needing stronger semantics require a separate
  BA decision.

## Service authentication

No existing service-to-service authentication client or mechanism was found in
Ticketing. The initial endpoint must require both the user's bearer JWT and a
separate credential identifying the Ticketing service. The credential must be
stored outside source control, compared in constant time, rotated without
logging, and accepted only on the internal authority route. Production traffic
must be protected in transit. The current Compose topology does not establish
that service-to-service TLS is already configured; deployment TLS and secret
delivery are therefore explicit implementation prerequisites. Do not expose
the authority route publicly or accept the user JWT alone as proof of a
calling service.

## Modules/classes expected to change during implementation

- Identity Service: `SecurityConfig`, request authority resolver, internal
  authority controller/service/DTO, `AdminUserApplicationService`, user
  persistence adapter/repository, additive migration, tests.
- Ticketing Platform: `SecurityConfig`, current authority client/DTO,
  request authorization integration, and route/security tests. Keep business
  logic and ownership checks in their existing modules.
- Web/Mobile: no route or payload change is planned for GROUP-A. They should
  receive the established authentication/authorization/unavailable responses
  through existing API error handling; UI recovery behavior is assessed in a
  later web/mobile work package if necessary.

## Dependencies and Definition of Done

Dependencies: agreed protected-operation scope for logout/resend; service
credential provisioning and in-transit protection; measured timeout budget;
WP-02 lockout policy decision recorded under WP-04.

GROUP-A is ready for implementation planning when the current-authority
contract, route mapping, status/error behavior, outage behavior, race boundary,
and migration approach in the linked WP documents are accepted. Implementation
is not part of this design invocation.
