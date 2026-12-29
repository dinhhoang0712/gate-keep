# BATCH-02 Concurrency Test Plan

All concurrency verification uses PostgreSQL 16 and at least two independent
transactions/connections. Use latches/barriers to establish a known overlap,
not sleeps or probabilistic repeated loops. Capture transaction outcomes and
query final persisted state after all workers complete.

| Scenario | Planned IDs | Controlled synchronization | Deterministic oracle |
| --- | --- | --- | --- |
| Same refresh token submitted twice | TC-IDN-03-03 | Both workers pause after owner lookup, then race conditional consume. | Exactly one 200, one 401; one new active refresh token; old token consumed once. |
| Failure after refresh consumption | TC-IDN-TOKEN-01 | Inject failure after conditional consume and before pair insert/commit. | Whole transaction rolls back; no partial pair; old token remains usable if rollback precedes commit. |
| Same email-verification token twice | TC-IDN-TOKEN-02 | Two workers synchronize before conditional consume. | One consume/state transition; loser returns 400; verified flag true once. |
| Same reset token with different passwords | TC-IDN-08-05 | Workers synchronize after owner lookup; conditional consume decides winner. | One 204, one 400; exactly one password matches; all preexisting refresh tokens revoked. |
| Reset replay after new session | TC-IDN-08-03 | Complete reset, establish a new login session, then replay old token. | Replay 400; new refresh token remains unrevoked and usable. |
| Concurrent failed logins | TC-IDN-LOCKOUT-01 | Five or more requests verify wrong password then rendezvous before serialized update. | No lost increments; threshold status and refresh revocation follow policy. |
| Concurrent successful and failed login | TC-IDN-LOCKOUT-02 | Good and bad attempts pause before user-row serialization. | Result corresponds to lock acquisition order; no issued token after LOCKED; counter is not lost. |
| Last ADMIN role removal | TC-IDN-11-03 | Single mutation with one ACTIVE ADMIN. | 409; role and audit rows unchanged. |
| Last ADMIN lock | TC-IDN-12-04 | Single status mutation with one ACTIVE ADMIN. | 409; target remains ACTIVE; no success audit. |
| Concurrent role/status mutation | TC-IDN-11-05 / TC-IDN-12-05 | Two mutations rendezvous before advisory lock, use independent connections. | At least one ACTIVE ADMIN after commit; conflicting operation 409; each success has one audit row. |
| Durable audit and rollback | TC-IDN-ADMIN-AUDIT-01/02 | Force audit insertion/revocation failure in transaction. | User state, role rows, refresh tokens, and audit row all roll back. |
| Concurrent Web/Mobile refresh attempts | TC-IDN-CLIENT-01 | Trigger multiple protected calls that receive 401 at the same time. | One network refresh per client session; queued requests use same new access token. |

## Harness requirements

- Barrier synchronization is released only after every expected worker reaches
  the synchronization point; fail the test if any worker times out.
- Each worker has a distinct transaction/connection; no shared persistence
  context.
- Set bounded transaction and lock timeouts; surface deadlock/timeout as a
  failure unless an explicit retry policy is under test.
- After completion, read final state in a fresh transaction.
- Repeat only as supplementary stress; a deterministic barrier test is the
  correctness oracle.
- Keep external mail/provider systems mocked and assert call counts.

| Automatic lockout versus role/status mutation | TC-IDN-02-10 | Two independent PostgreSQL transactions rendezvous before the shared advisory serialization guard. | At least one ACTIVE ADMIN remains; loser has deterministic 409 and no partial audit/session/user mutation. |
