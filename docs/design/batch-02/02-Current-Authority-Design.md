# WP-01 — Current Authority Design

**Finding:** GAP-IDN-012 (P0 remediation priority)  
**Requirements:** FR-IDN-10, FR-IDN-11, FR-IDN-12, FR-PAY-09  
**Acceptance criteria:** AC-IDN-10-02; AC-IDN-11-04; AC-IDN-12-03;
AC-PAY-09-02  
**Policy:** PD-08

## Root cause and source evidence

Both resource-server configurations derive authorities directly from the
signed JWT `roles` claim. Identity's configuration uses a local RS256 public
key; Ticketing uses Identity's JWKS. Neither protected request path performs
a current account status/role lookup.

- `backend/identity-service/src/main/java/com/ticketing/identity/config/SecurityConfig.java`:
  `JwtAuthenticationConverter` maps the `roles` claim; `/api/user/admin/**`
  requires that snapshot role.
- `backend/ticketing-platform/src/main/java/com/ticketing/shared/config/SecurityConfig.java`:
  the JWT converter does the same; `/api/admin/payments/**` is gated by the
  snapshot `ROLE_ADMIN`.
- `backend/ticketing-platform/src/main/java/com/ticketing/shared/web/AuthenticatedUser.java`:
  `Actor` role flags and `email_verified` are read from JWT-derived state.
- `AdminUserApplicationService.updateRoles/updateStatus` does not invalidate
  already issued access JWTs. Locking revokes refresh tokens, but existing
  access JWTs remain cryptographically valid until expiry.

This is a source-inspection finding; stale-token requests were not executed as
part of design work.

## Selected request flow

### Identity Service

For authenticated protected requests, resolve the JWT subject to a user row and
load current roles, status, and `emailVerified` from Identity persistence. Do
not authorize through the JWT role claim. Apply the current role set to the
request's Spring authentication before route authorization, or use an
equivalent authorization manager that checks the resolved state. `/api/user/me`
must resolve by the authenticated subject, not a caller-provided ID.

### Ticketing Platform

1. Validate JWT signature, expiry, issuer/audience policy as configured, and
   subject locally using the existing JWKS resource-server decoder.
2. For a protected request, call Identity's internal authority endpoint with
   the original user JWT and a separate Ticketing service credential.
3. Identity independently validates the forwarded user JWT and gets the
   normalized subject from its verified `sub`; it must not trust a subject
   supplied in an unverified request body.
4. Identity returns only current account authority data needed by Ticketing:
   account status, current role names, and current email verification state.
5. Ticketing constructs request-scoped authorities from the response. Route
   matchers enforce current roles. Existing ownership checks remain in
   Ticketing application/domain logic and take the subject from the verified
   JWT.
6. Email-verification checks in `AuthenticatedUser` must use the current
   verified state for protected operations, rather than the stale
   `email_verified` claim.

No cache is used for authorization responses in the initial design. A cache
would create an explicit revocation delay and weaken the acceptance criterion.

## Internal endpoint contract proposal

Proposed route: `POST /internal/v1/authority/check`.

Request:

- `Authorization: Bearer <user-access-jwt>`
- separate service authentication credential in a dedicated header
- no subject, role, or status supplied by the caller

Success response contains a minimal projection:

- normalized subject/email (or stable user UUID if contract consumers need it)
- `status`
- sorted current role names
- current `emailVerified`

The endpoint performs no mutation, returns no profile or credential fields,
and never returns password hashes, refresh tokens, verification/reset tokens,
failed-login counters, or audit history.

Response semantics:

- `401`: missing/invalid/expired user JWT or invalid service credential.
- `403`: authenticated subject is absent or is not in an allowed active state.
- `200`: current state resolved; Ticketing then applies route-specific current
  role requirements.
- `503`: Identity cannot resolve state due to temporary internal/database
  failure. Do not map this to 401 or silently fall back to JWT claims.

An explicit `status=LOCKED` response may instead be returned as `200` and
rejected by Ticketing as `403`; choose one wire convention and keep it
consistent. The recommended contract is `403` for locked/non-ACTIVE accounts,
with no role payload, reducing accidental downstream use.

Service authentication initially uses a separate high-entropy credential
configured only for the Identity and Ticketing processes, compared in constant
time and rotated through deployment configuration. It must travel over TLS in
production and must never be logged. This is the smallest project-local
mechanism because no service-auth framework or client currently exists.
Service-scoped OAuth credentials and mTLS were considered; both require
additional issuer/certificate lifecycle infrastructure not present in the
repository. If deployment cannot provide TLS and secret rotation, the endpoint
is not ready for production exposure.

## Route and domain impact

The request classes and route families are listed in
[Architecture Design](01-Architecture-Design.md#route-impact). Specifically,
the acceptance-critical paths are:

- Identity admin list/detail/status/role routes under
  `/api/user/admin/**`.
- Ticketing admin payment lookup under `/api/admin/payments/**`.
- Prior-token profile and other protected user operations subject to the
  explicit recovery exceptions.
- Ticketing authenticated buyer and manager routes that use current status,
  role, verified-email, or ownership rules.

Public event browsing, unauthenticated login/registration/recovery, provider
callbacks, and device-key check-in do not receive a user-authority call unless
their existing route contract independently requires user authentication.

## Alternatives

- **Short JWT lifetime only:** rejected; leaves an authorization window and
  does not satisfy checks on previously issued JWTs.
- **Revocation list or token version:** could be effective but requires adding
  token state/version persistence and distribution semantics. It remains an
  option if per-request Identity latency proves unacceptable.
- **Event-fed Ticketing authority replica:** rejected initially because there
  is no existing replica or invalidation contract, and event lag creates stale
  authority.
- **Per-request Identity lookup:** selected for the narrowest correctness
  change using Identity as the authority source.

## Transaction, latency, and race behavior

The authority read is not in a distributed transaction with Ticketing's
business write. A request authorized immediately before a role/status update
can finish after that update commits. Subsequent requests will observe the new
state. For operations that require no in-flight completion after revocation,
BA must define a stronger coordination contract before implementation.

Use finite connect/read timeouts and fail closed. Initial numeric budgets are a
configuration decision to be made after measuring local and CI integration
latency; avoid long waits that consume Ticketing request threads. Keep public
catalog requests independent of Identity. Add bounded concurrency/connection
pooling and operational metrics for call latency, timeout, and availability;
do not log bearer tokens or the service credential.

Failure matrix:

| Condition | Protected route response | Business action |
| --- | --- | --- |
| No/invalid/expired user token | 401 | Not invoked |
| Valid token, account not ACTIVE | 403 | Not invoked |
| Current role insufficient | 403 | Not invoked |
| Identity timeout/unavailable/malformed response | 503 | Not invoked; no stale-claim fallback |
| Identity authority success | Route result | Continue to existing ownership/domain checks |
| Identity outage on public browsing | Existing public response | Continues |

## Database/API, migration, and compatibility

No Identity schema change is required for the authority read itself. The
internal endpoint is a new private API contract between two existing services;
it does not alter public DTOs. During rollout, Ticketing must not run in a mode
that silently trusts stale role claims when the endpoint fails. Deploy Identity
endpoint and service credential configuration before enabling Ticketing's
current-authority enforcement, while ensuring protected calls fail closed if
either side is misconfigured. Existing user JWT issuance can remain unchanged;
role/status claims may remain for compatibility but are informational only for
the affected authorization paths.

## Security and client impact

- Current roles/status prevent stale ADMIN authority from surviving role
  revocation or account lock on subsequent requests.
- User JWT and service credential are both required for the cross-service
  authority endpoint; protect against unauthorized probing and credential
  replay by transport security and network policy.
- The response is minimized and short-lived (request scope only).
- Do not cache authority or expose endpoint output to Web/Mobile.
- Web/Mobile should see 401 for invalid credentials, 403 for current
  insufficiency/locked state, and recoverable service-unavailable handling for
  503. No client API payload change is needed.

## Test design and existing coverage

Planned automated verification (all new/modified tests remain `NOT_RUN`):

- `TC-IDN-10-02`: USER and ORGANIZER receive 403 from list/detail; no user data
  returned.
- `TC-IDN-11-04`: issue ADMIN JWT, revoke ADMIN, then prior JWT gets 403 on
  Identity admin operation with no read/write.
- `TC-IDN-12-03`: issue JWT, lock account, then prior JWT gets 403 for restricted
  personal/admin read and protected write, with no mutation.
- `TC-PAY-09-02`: ADMIN role removed, prior JWT gets 403 on both payment lookup
  paths and no payment data is returned.
- New internal endpoint tests: invalid user token, invalid service credential,
  current role/status projection, no sensitive fields, timeout/5xx fail-closed,
  malformed response, and no downstream use-case invocation on failure.
- Cross-service PostgreSQL-backed integration test: a role/status change is
  committed in Identity, then the old JWT is used against a Ticketing protected
  route; assert 403 and no business mutation.
- Regression tests: current ORGANIZER retains only organizer capabilities and
  event ownership restrictions; public browse and device-key check-in do not
  acquire an Identity dependency.

Existing security/controller tests cover claim-based access in isolation and
are not evidence of current-authority enforcement. Existing
`AuthenticatedUser` tests or consumers should be inventoried during
implementation; no assertion currently establishes stale-claim rejection.

## Rollback and Definition of Done

Rollback is a coordinated configuration/application rollback: disable
Ticketing's internal lookup only if the deployed JWT lifetime/revocation window
is explicitly accepted by the product owner. Do not silently add stale-claim
fallback. Prefer rolling back the Ticketing release while keeping the
backward-compatible Identity endpoint. Remove the endpoint only after all
callers are confirmed absent.

DoD: invalid credentials map to 401; locked/non-ACTIVE and insufficient current
roles map to 403; Identity outage maps to 503; old JWTs lose current authority
on subsequent protected calls; no stale fallback/cache exists; ownership and
email-verification policies remain enforced; public paths remain available;
service authentication and production transport are reviewed; all required
tests pass when implementation is later authorized and performed.


## Approved request contract
Identity owns current status, roles and email verification. Ticketing sends locally verified user JWT plus separate high-entropy service credential to private `POST /internal/v1/authority/check`; Identity validates JWT independently. Caller-supplied subject/role is ignored. No cache or stale fallback. Missing/invalid/expired JWT=401; locked/insufficient=403; authority dependency failure=503. Bound connect/read timeout at 250ms/750ms initially (configurable), and measure histogram from Ticketing authorization start through response; verify p50/p95/p99 under expected protected-request load before rollout. Production TLS, isolated local HTTP only, route isolation, constant-time credential comparison, secret rotation and no secret logs are deployment gates. Requests authorized before a mutation commits may finish under their transaction contract; no distributed transaction or instant cancellation is claimed. Public catalog/provider/device auth remain independent.
