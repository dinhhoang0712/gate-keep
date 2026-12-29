# WP-04 — Account Lockout Integrity

**Finding:** GAP-IDN-002  
**Requirements:** FR-IDN-02, FR-IDN-11, FR-IDN-12  
**Acceptance criteria:** AC-IDN-02-01..10; AC-IDN-11-05; AC-IDN-12-05  
**Priority:** P1

## Root cause and source evidence

`AccountLockoutRecorder.recordFailedAttempt` is a separate `REQUIRES_NEW`
transaction, correctly preserving an increment when login throws. It still
loads `failedLoginAttempts`, increments in application memory, and saves the
whole user without row locking or an atomic update. Concurrent requests can
overwrite each other's increments. A successful login resets the counter in
`UserApplicationService.login` without serializing that reset against failed
attempt writes.

Evidence:

- `backend/identity-service/src/main/java/com/ticketing/identity/application/service/AccountLockoutRecorder.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java`
- `backend/identity-service/src/main/java/com/ticketing/identity/infrastructure/persistence/UserEntity.java`
- `backend/identity-service/src/main/resources/db/migration/V1__init.sql`

## Selected design

Use a row-serialized state transition per account. In a short independent
transaction, lock the `users` row by ID, re-read status and counter, increment
one, transition to LOCKED at the configured threshold, persist, and revoke
refresh tokens in the same transaction when the resulting lock policy requires
it. Keep `REQUIRES_NEW` so the failed-login response does not roll back the
counter update.

For a successful password verification, acquire the same user-row lock before
resetting a nonzero failure counter and before issuing tokens. Recheck account
status under the lock. The lock acquisition order defines the serialization
order: failures serialized before a successful login are reset; failures
serialized after it count as subsequent attempts.

Alternative: a single SQL increment with a `CASE` expression can make the
counter/status update atomic, but success-reset, status recheck, last-ADMIN
policy, and token revocation still need a coordinated transaction. Row locking
keeps one auditable transition path and is selected for the initial change.
Optimistic version/retry is also possible but adds retry behavior and does not
remove the need to coordinate status and token revocation.

## Approved lockout behavior (CR-IDN-001)

Use a deterministic serialized failure window per account. USER/ORGANIZER
accounts lock at five consecutive failures. ADMIN locks at five only when
another ACTIVE ADMIN remains. For the final ACTIVE ADMIN, preserve ACTIVE and
set `throttledUntil = thresholdTime + 15 minutes`. Password login during the
throttle returns 429 with `Retry-After` calculated from the fixed deadline;
do not extend the deadline, issue tokens, or revoke existing sessions solely
because of attacker-triggered failures. At expiry, clear throttle and the old
failure window atomically before evaluating the next eligible attempt; that
attempt starts a fresh window. Successful authorized password reset clears
both. Successful login resets the normal consecutive failure count.

Automatic ADMIN lockout acquires the same database-level advisory invariant
guard as role/status changes, then locks the target user row and dependent
refresh-token rows in the common order. If no other ACTIVE ADMIN remains,
persist the throttle without changing status or revoking existing sessions.
Keep request-source rate limiting. This does not eliminate targeted
denial-of-service risk.

## Transaction and rollback behavior

Failure recording is committed independently of the login error response.
Counter increment, threshold status transition, and required refresh revocation
commit together. If persistence fails, return an infrastructure failure rather
than claiming the failed attempt was recorded; do not create an unbounded
retry loop. A valid login's counter reset and token issuance are one transaction
so a token is not issued from an account concurrently moved to LOCKED.

## Test design

Use isolated PostgreSQL 16 with controlled barriers:

- Five concurrent bad-password attempts from count zero produce a counter of
  five and exactly one LOCKED transition; subsequent correct login returns
  423 and no token.
- Concurrent failed attempts exceeding threshold cannot lose increments.
- Coordinate a successful and failed login on the same account; assert an
  outcome consistent with the row-lock serialization order, no lost update,
  correct counter reset/increment, and no token after LOCKED.
- A successful login resets prior failures and issues one session.
- Transaction failure while revoking refresh tokens leaves a consistent
  account/session state.
- Verify final-ADMIN fixed throttle, Retry-After, no extension, expiry reset, and reset clearing.

Existing `AccountLockoutRecorderTest` and `UserApplicationServiceTest` are
partial unit coverage only; they do not prove concurrent database behavior.
Planned IDs TC-IDN-02-01..04 remain; supplemental PostgreSQL cases are
`NOT_RUN`.

## Dependencies and Definition of Done

Dependencies: WP-02 shared invariant guard; WP-03 lock ordering for reset/refresh; current `security.account.max-failed-login-attempts`
configuration remains five unless BA changes it.

DoD: no concurrent increment is lost; successful and failed attempts serialize
predictably; threshold and 423 contract are preserved; session revocation is
atomic when required; final-ADMIN policy is explicitly approved and tested.


## CR-IDN-001 approved behavior
Five consecutive failed password attempts lock USER/ORGANIZER. ADMIN is automatically locked only if another ACTIVE ADMIN remains. The fifth failure for the final ACTIVE ADMIN keeps status ACTIVE and sets a fixed `throttledUntil = now + 15 minutes`; response 429 includes remaining `Retry-After`, no tokens are issued, and existing sessions are not revoked solely for attacker-triggered attempts. Repeated requests do not move `throttledUntil`. At expiry, atomically clear throttle and old failure window before evaluating the next attempt; that attempt begins a fresh window. Authorized successful reset clears both. All ADMIN-count-reducing transitions use ADR-04 shared guard. Keep configured source-IP rate limit. This reduces but does not eliminate targeted denial-of-service risk. Security events contain no credentials and are separate from success audit history.
