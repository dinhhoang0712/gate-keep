# WP-03 — Atomic Token Lifecycle

**Findings:** GAP-IDN-003, GAP-IDN-006, GAP-IDN-009  
**Requirements:** FR-IDN-03, FR-IDN-05, FR-IDN-08  
**Acceptance criteria:** AC-IDN-03-01..03; AC-IDN-05-01..03;
AC-IDN-08-01..08  
**Priority:** P0 for refresh/reset; P1 for email verification

## Existing behavior and root cause

Identity persists only token hashes in `refresh_tokens` and `user_tokens`.
`UserApplicationService.refresh`, `verify`, and `reset` currently read an
active token, check it in Java, then save `revokedAt`/`usedAt`. The repository
interfaces have bulk invalidation/revocation operations but no conditional
single-token consume operation. Two requests can therefore both observe the
same token as usable before either commits. Reset then updates the password and
revokes refresh sessions; verification updates the user's verified flag.

Evidence:

- `backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/infrastructure/persistence/SpringDataRefreshTokenJpaRepository.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/infrastructure/persistence/SpringDataUserTokenJpaRepository.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/domain/model/RefreshToken.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/domain/model/UserToken.java`
- `backend/identity-service/src/main/resources/db/migration/V1__init.sql`

No PostgreSQL race reproduction was run during design.

## Alternatives and selection

| Approach | Evaluation |
| --- | --- |
| Conditional `UPDATE ... WHERE active predicates` and require exactly one affected row | Selected for single-use consumption. The database is the arbitration point; the loser observes zero rows. |
| Pessimistic `SELECT ... FOR UPDATE` | Correct if every caller locks and rechecks, but holds a token row through password hashing/session work and is easier to apply inconsistently. |
| Optimistic version column | Requires a new version column and retry/conflict policy; less direct than conditional consumption for a one-time predicate. |

Use conditional token consumption, combined with a stable account/token lock
order where the account's status and session set also change. Read token owner
by hash, lock the user row, then conditionally consume the token. The owner
lookup is advisory only; the conditional update is authoritative.

## Common validity predicates

At one captured UTC `now` per operation:

- token hash matches the hash of the presented raw credential;
- expected token type matches;
- token is not already consumed/revoked;
- `expires_at > now`;
- owning user exists and is in a state allowed by the operation;
- refresh also requires user `ACTIVE`;
- never persist or log raw token values.

The consume query must include all token predicates and return an affected-row
count. Only `1` permits the protected state change; `0` means invalid, expired,
revoked, or already consumed. External response mapping remains flow-specific:
refresh credential failure is 401; email verification and reset credential
failure is 400. Do not remap every `InvalidTokenException` globally.

## Per-flow transaction and lock order

### Refresh rotation

1. Hash the raw refresh token; find only its owner ID using a non-locking read.
2. Lock the account row (`users`) and recheck `ACTIVE`.
3. Conditionally set the old refresh token's `revoked_at` only if its owner,
   hash, unrevoked state, and unexpired predicate still match.
4. If the update count is not exactly one, return 401 and issue nothing.
5. Create exactly one new access/refresh pair from current roles and verification
   state; persist the new refresh-token hash in the same transaction.
6. Commit both old-token consumption and new-token insertion atomically.

The account-row lock serializes refresh against admin lock and reset. The shared
lock order is `users row -> refresh_tokens row(s)`. A locked account returns
403 for protected refresh/account state and cannot receive a new pair. Exact
status mapping must preserve the refresh-invalid 401 contract.

### Email verification

1. Hash token and read owner ID.
2. Lock the user row.
3. Conditionally consume the matching EMAIL_VERIFICATION row only if unused and
   unexpired.
4. If one row was consumed, set `email_verified=true` and commit both writes.
5. A repeat or concurrent loser returns 400 and does not change account state.

The lock order is `users row -> user_tokens row`. Issuing/replacing verification
tokens must follow the same order before invalidating prior tokens and adding a
new one.

### Password reset

1. Hash token and read owner ID.
2. Lock the user row.
3. Conditionally consume the matching PASSWORD_RESET row only if unused and
   unexpired. Invalid password input must be rejected before consumption.
4. For the winning request, set the encoded password, clear failed attempts,
   transition LOCKED to ACTIVE as current behavior and BA prescribe, and revoke
   all refresh sessions.
5. Commit consumption, user update, and session revocation in one transaction.

The lock order is `users row -> user_tokens row -> refresh_tokens rows`. A
losing/replayed request must not touch the password or refresh-token table. This
ensures a replay cannot revoke a new session established after the successful
reset.

## Rollback and recovery

If token consumption succeeds but password write, user update, refresh-token
revocation, or new-token insertion fails, the transaction rolls back the token
consumption and every related mutation. No “consume then compensate” sequence
is allowed. If the response is lost after commit, retry sees an already
consumed token and returns the flow's invalid-credential response; client
re-authentication/recovery is the safe path.

## Client concurrent refresh behavior

Web's shared Axios refresh interceptor and Mobile's API/session refresh path
must coalesce concurrent 401-triggered refresh requests into one in-flight
refresh operation per session. Queue pending requests behind that operation.
If rotation fails, clear the local session once and return each waiting
request's original authentication failure. A second refresh using the old
credential must not be attempted by a different interceptor or screen.

## Database changes and compatibility

No token table migration is required if existing hash, expiry, and consumed
columns support the conditional predicates. Add repository methods backed by
modifying SQL. Check affected-row semantics and persistence-context clearing
after bulk updates so stale JPA entities cannot overwrite consumed state.
Indexes on unique token hash already support direct lookup; any additional
index requires query-plan evidence.

## Test strategy

Use PostgreSQL 16 integration tests with independent transactions and explicit
barriers/latches. Mockito tests can cover service branches but are not
concurrency evidence.

- Concurrent refresh: one old token, two requests; exactly one 200 and one 401,
  one new active refresh token, old token unusable.
- Refresh partial-failure injection after conditional consume: rollback leaves
  old token active and creates no partial token pair.
- Concurrent email verification: one token and two requests; at most one 204,
  one verification transition, loser 400.
- Concurrent password reset with different passwords: exactly one 204, one
  400; winning password is deterministic from the winning transaction, and
  sessions are consistent.
- Reset replay after a new login/session: replay 400 and new session remains
  active.
- Invalid/expired credentials and invalid password boundary produce no
  prohibited state mutation.
- Deadlock/lock-order test mixes refresh, reset, and admin lock under
  synchronization; assert bounded completion and consistent state.

Planned IDs retained: TC-IDN-03-01..03, TC-IDN-05-01..03,
TC-IDN-08-01..07. Supplemental IDs are in the QA catalog. All remain
`NOT_RUN`.

## Dependencies and Definition of Done

Dependencies: WP-04 account lockout semantics; WP-05 validation must reject
invalid reset passwords before token consume; WP-01 authority policy must not
block required logout/recovery paths.

DoD: each credential is consumed at most once; every consume and associated
state change is atomic; refresh/reset/verification status mappings remain
flow-specific; old sessions are revoked as required; PostgreSQL concurrency
and rollback evidence covers races; no raw token is stored or logged.
