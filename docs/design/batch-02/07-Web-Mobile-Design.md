# WP-06 and WP-07 — Profile, Pagination, and Logout UX

**Findings:** GAP-IDN-005, GAP-IDN-010, GAP-IDN-013  
**Requirements:** FR-IDN-04, FR-IDN-09, FR-IDN-10  
**Acceptance criteria:** AC-IDN-04-01..05; AC-IDN-09-01..03;
AC-IDN-10-01..03

## WP-06 — Profile projection

`GET /api/user/me` currently reuses `UserResponse`; the inspected record
contains `failedLoginAttempts` and `createdAt` beyond FR-IDN-09's approved
projection. Add a dedicated self-profile response containing exactly:
`id`, `email`, `fullName`, `roles`, `status`, `emailVerified`.
Do not change the ADMIN list/detail projection unless their contract requires
it. Derive the profile only from the current authenticated subject and current
authority state; ignore any supplied alternate email/ID.

Tests assert exact JSON property names and absence of password/hash,
failed-login counters, timestamps, tokens, and another user's fields.

## WP-06 — Admin pagination

The ADMIN list accepts Spring `Pageable` with default framework behavior and
no explicit maximum. Enforce page default 0, size default 20, max size 100.
For compatibility, clamp requested sizes greater than 100 to 100 before calling
the application use case, and return metadata reflecting the effective size.
Reject negative page or nonpositive size with 400; document deterministic sort
by stable user identifier as a tie-breaker for a chosen primary sort.

This design picks clamping because the canonical contract specifies a maximum
and does not require an error for oversized size. Tests must establish the
boundary at omitted size, size 100, and size 101, including page metadata and
stable non-overlapping result sets. If the API docs establish a conflicting
error response, resolve it before implementation rather than changing the
public contract silently.

## WP-07 — Logout state model

Current Web header already calls server logout, swallows errors, clears local
auth, and navigates away. Mobile `AuthProvider.logout` clears local state in a
`finally` block but propagates the server error; a screen-level handler can
show an error despite the local session having ended. Both need an explicit
result model.

| Server result | Local action | User-facing result |
| --- | --- | --- |
| 204 confirmed | Await clearing access/refresh tokens, user cache, and pending refresh state; navigate to guest screen | “Signed out”; server revocation confirmed |
| Network failure, timeout, 5xx, or persistence uncertainty | Clear local tokens and session anyway; cancel refresh/recovery callbacks; navigate to guest screen | “Signed out on this device. Server revocation could not be confirmed.” |
| 400 malformed/missing refresh credential | Clear local session; capture client defect without retrying raw token | “Signed out on this device; server revocation was not confirmed.” |
| 401/expired credential on logout | Treat as no usable server session; clear local state | Show local sign-out completion; do not claim a successful revoke of a token never accepted |

Web and Mobile must never report confirmed server revocation without an observed
204. Logout is single-flight per client session. Do not retry a timed-out logout
automatically because the server may have committed before the response was
lost. Retrying the same well-formed token manually remains safe due to server
idempotency.

Secure storage cleanup must finish before navigation/session restoration can
run. Clear in-memory profile, access token, refresh token, pending refresh
promise, and cached authorization state. On next app start, a cleared session
must not be restored from stale storage. Preserve the original server failure
only long enough to select the message; never log the refresh token.

## Platform-specific UX

- **Web:** replace the swallowed failure with an explicit local-only status
  message or accessible toast; navigate to the public home after cleanup;
  disable the logout action while in flight; do not let protected-route
  redirects race with cleanup.
- **Mobile:** await secure-storage removal; catch the logout result at the
  screen/context boundary; show an accessible native notice after the guest
  route is active; ensure app foreground/session restoration cannot reinstall
  the stale token pair.
- Both platforms must expose a clear guest state when offline.

## Test strategy and DoD

Web unit/component and browser tests simulate 204, 400, 401, network error,
timeout, and 5xx. Native tests use a mocked Identity API and secure storage and
cover Android/iOS navigation/restoration. Assert raw tokens are absent from UI,
logs, analytics, and navigation state. Concurrency test double taps and a
pending refresh during logout.

WP-06 DoD: exact six-field profile, no alternate-user disclosure, deterministic
page behavior and max 100.

WP-07 DoD: all failure classes clear local session; only observed 204 is called
confirmed; notification is accurate; storage is cleared before navigation;
no stale session restoration occurs.
