# Detailed Test Cases

The canonical structured source is [`test-cases.json`](test-cases.json). It
contains 77 cases: the original 67 planned `TC-*` IDs are preserved and 10
CR-IDN-001/002 cases are added. Each case includes
high-risk cases. Every case includes objective, priority, test level,
platform, preconditions, test data, ordered steps, HTTP/database/UI oracle,
no-mutation assertions, cleanup, automation target, and `NOT_RUN` status.

## Canonical coverage index

| FR | Acceptance criteria covered |
| --- | --- |
| FR-IDN-01 | AC-IDN-01-01..07 |
| FR-IDN-02 | AC-IDN-02-01..10 |
| FR-IDN-03 | AC-IDN-03-01..03 |
| FR-IDN-04 | AC-IDN-04-01..05 |
| FR-IDN-05 | AC-IDN-05-01..03 |
| FR-IDN-06 | AC-IDN-06-01..03 |
| FR-IDN-07 | AC-IDN-07-01..03 |
| FR-IDN-08 | AC-IDN-08-01..07 |
| FR-IDN-09 | AC-IDN-09-01..03 |
| FR-IDN-10 | AC-IDN-10-01..03 |
| FR-IDN-11 | AC-IDN-11-01..05 |
| FR-IDN-12 | AC-IDN-12-01..05 |
| FR-PAY-09 | AC-PAY-09-01..03 |

## Mandatory high-risk coverage

1. Concurrent refresh single winner: TC-IDN-03-03.
2. Refresh failure after consume rollback: TC-IDN-TOKEN-01.
3. Concurrent email verification consume: TC-IDN-TOKEN-02.
4. Concurrent reset with different passwords: TC-IDN-08-05.
5. Reset replay after a new session: TC-IDN-08-03.
6. Concurrent failed-login increments: TC-IDN-LOCKOUT-01.
7. Concurrent successful and failed login: TC-IDN-LOCKOUT-02.
8. Last ADMIN role removal: TC-IDN-11-03.
9. Last ADMIN account lock: TC-IDN-12-04.
10. Concurrent role/status mutations: TC-IDN-11-05 and TC-IDN-12-05.
11. Durable audit record: TC-IDN-ADMIN-AUDIT-01.
12. Invalid registration and reset no mutation: TC-IDN-01-03 and
    TC-IDN-08-06.
13. Logout network/server failure and local cleanup: TC-IDN-04-05 and
    TC-IDN-LOGOUT-01.
14. Payment lookup no provider call/state mutation: TC-PAY-09-01,
    TC-PAY-09-03, TC-PAY-ADMIN-01.
15. Stale ADMIN JWT on Ticketing: TC-IDN-11-04 and TC-PAY-09-02.
16. Locked account with old JWT: TC-IDN-12-03.
17. Authority service unavailable: TC-IDN-AUTH-03.
18. Audit/revocation transaction rollback: TC-IDN-ADMIN-AUDIT-02.

The added Unicode validation coverage includes ASCII, multibyte,
supplementary, composed/decomposed sequences, and 8/128/129 boundaries.
Final-admin lockout coverage includes conditional lock, fixed throttle,
Retry-After, no extension, expiry reset, reset clearing, and concurrent admin
mutation. All new cases remain `NOT_RUN`.

Additional client refresh single-flight and logout-during-refresh coverage is
TC-IDN-CLIENT-01 (planned in the automation backlog) and TC-IDN-LOGOUT-02.
`TC-PAY-ADMIN-01` and the history portion of `AC-PAY-09-01` are blocked until
BATCH-05 defines durable history sources. WP-08A lookup/security cases remain
in BATCH-02.

## Existing test inventory classification

- **Partial:** `UserApplicationServiceTest` covers selected registration,
  login, and reset service branches, but not all API contracts, transaction
  rollback, races, or full AC assertions.
- **Partial:** `AccountLockoutRecorderTest` verifies a threshold branch with
  mocks, not concurrent persistence.
- **Partial:** Ticketing admin payment controller/service tests cover selected
  access, malformed/missing IDs, repository reads, and provider independence;
  no current-authority or durable alert/disposition assertion exists.
- **Pattern only:** Ticketing PostgreSQL Testcontainers tests demonstrate an
  integration pattern; they do not cover Identity token/admin invariants.
- **No direct assertion found:** Identity admin lookup/role/status API tests,
  refresh rotation tests, logout outcome UX tests, and exact profile projection
  tests are absent from the inspected audit inventory.
- **Manual/native:** UAT navigation, secure-storage restoration, and Android/iOS
  secure storage behavior require platform runs in addition to mocked tests.

No case is marked PASS. Refer to the JSON for exact ordered steps and state
oracles.


## CR-IDN-001/002 added detailed cases (all NOT_RUN)
- **TC-IDN-01-04** — Accept ASCII and multibyte password at 8 code points. Oracle: Both register and login succeed; clients accept both exact 8-code-point values. Test status: NOT_RUN.
- **TC-IDN-01-05** — Count supplementary characters as code points. Oracle: Both succeed at the 8-code-point minimum. Test status: NOT_RUN.
- **TC-IDN-01-06** — Do not normalize composed and decomposed passwords. Oracle: Exact registered string succeeds; alternate sequence fails. Test status: NOT_RUN.
- **TC-IDN-01-07** — Enforce password maximum at 128 code points. Oracle: 128 accepted; 129 returns 400. Test status: NOT_RUN.
- **TC-IDN-02-05** — Lock ordinary ADMIN when another ACTIVE ADMIN remains. Oracle: Ordinary failure responses follow contract; after threshold target is 423 locked. Test status: NOT_RUN.
- **TC-IDN-02-06** — Throttle final ACTIVE ADMIN for 15 minutes. Oracle: Threshold returns 429 with Retry-After representing 15 minutes. Test status: NOT_RUN.
- **TC-IDN-02-07** — Do not extend final-admin throttle or revoke existing sessions. Oracle: 429 each time; Retry-After decreases from original deadline. Test status: NOT_RUN.
- **TC-IDN-02-08** — Reset final-admin failure window at throttle expiry. Oracle: Before expiry 429; at expiry ordinary wrong attempt 401; next four are 401; fifth new-window attempt reaches policy threshold. Test status: NOT_RUN.
- **TC-IDN-02-09** — Password reset clears final-admin throttle and failures. Oracle: Reset 204 then login 200. Test status: NOT_RUN.
- **TC-IDN-02-10** — Serialize automatic lockout against admin mutation. Oracle: Conflicting mutation returns 409; other result follows policy. Test status: NOT_RUN.
