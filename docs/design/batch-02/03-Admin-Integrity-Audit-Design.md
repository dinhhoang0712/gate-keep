# WP-02 — ADMIN Integrity and Audit Design

**Finding:** GAP-IDN-011 (P0 remediation priority)  
**Requirements:** FR-IDN-11 and FR-IDN-12  
**Acceptance criteria:** AC-IDN-11-03, AC-IDN-11-05, AC-IDN-12-04,
AC-IDN-12-05  
**Related finding/dependency:** GAP-IDN-012; WP-04 / GAP-IDN-002 lockout policy  
**Policy:** PD-08

## Root cause and source evidence

`AdminUserApplicationService.updateRoles` and `updateStatus` read and save one
user without checking the count of ACTIVE ADMIN accounts, taking a
cross-account lock, or writing durable audit history:

- `backend/identity-service/src/main/java/com/ticketing/identity/application/service/AdminUserApplicationService.java`
  (`updateStatus`, `updateRoles`).
- `backend/identity-service/src/main/java/com/ticketing/identity/infrastructure/persistence/SpringDataUserJpaRepository.java`
  has ordinary find/save operations and no invariant query or serialization
  lock.
- `backend/identity-service/src/main/resources/db/migration/V1__init.sql`
  defines `users` and `user_roles` but no admin audit table.

Static inspection shows both paths can remove the last ACTIVE ADMIN; concurrent
outcomes were not reproduced during this design pass.

## Invariant and required mutations

Invariant after every committed authority mutation:

```text
count(users.status = ACTIVE and user_roles.role = ADMIN) >= 1
```

Role replacement and status mutation are the immediate administrative paths.
Any future path that can remove ADMIN or transition an ADMIN out of ACTIVE must
use the same serialization mechanism. Automatic failed-login lockout is also a
status transition that can violate the invariant and is a policy dependency
with WP-04; it must not be left outside the invariant implementation.

## Selected serialization design

Use a fixed PostgreSQL transaction-level advisory lock in the Identity database
for every mutation that can change ADMIN membership or an ADMIN account's
ACTIVE status:

1. Begin a single database transaction.
2. Acquire the shared advisory lock using a documented constant lock key.
   Acquire it before loading the target and before any related user/role writes.
3. Load the target's current status and roles after the lock is acquired.
4. Compute the proposed state and whether it removes an ACTIVE ADMIN.
5. Count ACTIVE ADMIN users while still holding the lock.
6. If the proposed state would make the count zero, reject with HTTP 409 and
   perform no target or audit mutation.
7. Persist target user/status/role changes, refresh-session revocation when
   required by FR-IDN-12, and one audit row in the same transaction.
8. Commit; transaction-level lock releases automatically.

Every participating code path must use the same key, lock order, and database.
The single global lock intentionally serializes rare administrative mutations;
these operations are low volume and correctness is more important than parallel
admin-write throughput. Keep ordinary reads and unrelated user actions outside
this lock.

```mermaid
sequenceDiagram
    participant A as AdminUserApplicationService
    participant DB as PostgreSQL
    A->>DB: BEGIN
    A->>DB: pg_advisory_xact_lock(shared_key)
    A->>DB: Read target + count ACTIVE ADMIN
    alt Would leave zero ACTIVE ADMIN
        A->>DB: ROLLBACK
        A-->>A: Conflict (HTTP 409)
    else Invariant preserved
        A->>DB: Update user/status/roles
        A->>DB: Revoke refresh tokens if locking
        A->>DB: Insert audit row
        A->>DB: COMMIT
    end
```

### Alternatives

| Mechanism | Assessment |
| --- | --- |
| PostgreSQL transaction advisory lock | Selected: serializes cross-row invariant without adding a lock row; lock lifetime naturally follows the transaction. Every writer must obey the shared-key protocol. |
| Lock all current ADMIN rows with `SELECT ... FOR UPDATE` | Does not alone serialize the transition where the set/count can change or where two operations lock different targets; predicate/phantom handling needs extra care. |
| Lock one dedicated singleton row | Strong explicit mutex and portable query semantics, but requires a seeded lock row and schema invariant; acceptable fallback if advisory-lock support is rejected. |
| Serializable isolation with retry | More implicit and may abort/retry transactions; broader behavior changes and retry policy make it less suitable for this focused fix. |
| Application JVM mutex | Rejected: does not coordinate multiple Identity instances. |

## Audit schema proposal

Add an additive Identity migration, for example
`V2__admin_user_audit_and_invariant_support.sql`; do not edit V1. Proposed
append-only table `admin_user_audit`:

| Column | Purpose |
| --- | --- |
| `id BIGSERIAL PRIMARY KEY` | Stable audit ordering/key |
| `actor_user_id UUID NOT NULL` | Authenticated administrator |
| `actor_email VARCHAR(255) NOT NULL` | Immutable actor identity snapshot for review |
| `target_user_id UUID NOT NULL` | User whose status/roles changed |
| `action VARCHAR(32) NOT NULL` | `ROLE_UPDATE` or `STATUS_UPDATE` |
| `before_values JSONB NOT NULL` | Only prior status/role names |
| `after_values JSONB NOT NULL` | Only new status/role names |
| `created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` | Server-side audit time |

Do not cascade-delete audit rows with a user. Prefer no foreign key on actor or
target (or a non-cascading reference if project policy requires referential
validation) so history survives account lifecycle changes. Add indexes on
`(target_user_id, created_at DESC)` and `(actor_user_id, created_at DESC)`.
Action and time may receive an additional index only if an actual query requires
it. No read API is in scope unless a BA requirement identifies one.

Audit values must exclude password/hash, refresh/access token, verification or
reset token, raw service credential, and unrelated profile fields. Store sorted
role names to make before/after comparisons deterministic. Audit insert failure
must roll back the account mutation and refresh-token revocation.

## Actor resolution and transaction boundaries

Derive the actor from the authenticated current-authority principal, not from a
request field. Resolve the actor's stable user UUID and normalized email from
Identity persistence within the same transaction. The actor must currently be
ACTIVE ADMIN under WP-01. Reject self-service role escalation or other
unauthorized changes before mutation; current controller/security checks remain
in force.

The transaction boundary includes advisory lock, current target read,
invariant count, user/role update, any lock-triggered refresh-token revocation,
and audit insert. No event/provider call is part of this transaction. If an
audit write, target write, or refresh revocation fails, roll back all of them.
Return `409 Conflict` for invariant violation with no target change and no
success audit row. Invalid role values retain the existing 400 contract.

## CR-IDN-001 approved lockout interaction

The final ACTIVE ADMIN remains ACTIVE after five consecutive failed password
attempts and receives a fixed 15-minute password-login throttle. Return 429
with remaining `Retry-After`; issue no token and do not revoke existing sessions
solely due to attacker-triggered failures. Repeated attempts never extend the
deadline. On expiry, clear the throttle and prior failure window atomically
before evaluating the next attempt. Successful authorized reset clears both.
An ADMIN may automatically lock only when another ACTIVE ADMIN remains.
Automatic lockout and every administrative role/status mutation that can
reduce ACTIVE ADMIN count acquire the same PostgreSQL advisory guard, then
lock affected user rows in stable UUID order, dependent token rows, and append
successful admin audit in the same transaction. Security-failure events are
sanitized and stored separately from successful admin audit. Do not hold outer
user locks while invoking `REQUIRES_NEW`; failure recording must complete
without violating the shared lock order. Retain source rate limiting and the
documented residual targeted denial-of-service risk.

## API and compatibility

No successful request/response DTO change is required. Invariant rejection is
HTTP `409` with the service's existing error envelope. Existing admin endpoint
paths and role/status request bodies remain unchanged. Successful lock retains
existing session behavior: revoke all refresh tokens in the same transaction.
Current-authority checking from WP-01 ensures prior access tokens are rejected
after the status change commits.

## Security, failure, and recovery

- Only a currently authenticated ACTIVE ADMIN may initiate changes.
- Record no secrets or credential material. Restrict database access to the
  Identity Service account and do not expose audit data through unrelated DTOs.
- A database lock timeout or deadlock must fail the request without partial
  mutation; classify and map it consistently to a retryable server failure
  unless the transaction can safely retry within a bounded policy.
- All writers use one global advisory key and acquire it before target-row
  locks to minimize deadlock risk.
- PostgreSQL is required for reliable concurrency verification. H2/Mockito
  cannot prove advisory-lock behavior.
- Backups must retain audit rows; retention/deletion policy is an explicit
  follow-up because no audit retention policy for identity-admin history is
  currently specified.

## Test design and existing coverage

New tests, all `NOT_RUN` until implementation:

- Preserve existing planned IDs `TC-IDN-11-03`, `TC-IDN-11-05`,
  `TC-IDN-12-04`, and `TC-IDN-12-05`.
- Last ACTIVE ADMIN role removal returns 409; user roles and audit table are
  unchanged.
- Last ACTIVE ADMIN status lock returns 409; user remains ACTIVE and no audit
  row is written.
- Two-admin concurrency cases synchronize role removal and status locking
  across independent transactions; assert at least one ACTIVE ADMIN remains,
  the conflicting operation returns 409, and committed mutation has exactly
  one matching audit record.
- Concurrent mixed role/status changes across distinct target admins use a
  barrier and deterministic transaction synchronization; assert invariant
  after both transactions complete.
- Audit contents include actor UUID/email, target UUID, action, before/after
  values, and timestamp, while asserting sensitive columns/values are absent.
- Inject audit insert failure and refresh-token revoke failure; assert user,
  roles/status, refresh tokens, and audit all roll back together.
- PostgreSQL 16 Testcontainers integration tests with controlled barriers;
  no Mockito-only concurrency claim.
- Verify existing invalid-role, non-admin 403, and successful status/role
  endpoint contract regressions.

Existing Identity Mockito tests cover portions of the admin service but no
PostgreSQL concurrency or durable audit behavior was found in the Identity
module. Ticketing already demonstrates PostgreSQL Testcontainers patterns, but
the Identity module will need an isolated PostgreSQL integration-test setup.

## Migration and rollback

Migration is additive and forward-only. Create the empty audit table and
indexes; the invariant needs no backfill. Advisory locking itself does not
require a lock table. Existing rows remain unchanged.

Rollback should be an application rollback while keeping the additive audit
table. Dropping the audit table would destroy evidence and is not an acceptable
routine rollback. If the application must be reverted, pause admin mutations
or accept the documented prior risk until a compatible release is restored.

## Definition of Done

- Every role/status path that may reduce ACTIVE ADMIN membership uses the same
  PostgreSQL transaction lock.
- Last-ACTIVE-ADMIN role removal and lock return 409 with no mutation.
- Concurrent role/status changes preserve at least one ACTIVE ADMIN.
- Audit rows are durable, atomic with the change, and contain actor, target,
  action, before/after values, and server timestamp.
- Audit content excludes passwords, hashes, tokens, and unrelated fields.
- Approved CR-IDN-001 throttle and shared-guard behavior is implemented consistently.
- PostgreSQL integration tests cover deterministic races and rollback.
- Existing public API contracts remain stable apart from the required 409
  invariant response.


## Approved shared invariant protocol
One PostgreSQL transaction-scoped advisory guard protects every mutation that can reduce ACTIVE ADMIN count, including automatic lockout. Lock order: invariant guard, target user rows in stable UUID order, dependent token rows, audit append. Recheck current actor ADMIN authority and active-admin count inside the transaction. A rejected final-admin mutation returns 409 with no state, session or audit write. Successful administrative mutation and append-only audit row commit together. Security failure attempts are separately sanitized; they are not represented as successful administrative history. Avoid `REQUIRES_NEW` while an outer transaction holds user locks. Failure recording runs after the password decision without retaining a conflicting outer lock; document retry/deadlock rollback as a whole operation. Retain history for course-project lifetime.
