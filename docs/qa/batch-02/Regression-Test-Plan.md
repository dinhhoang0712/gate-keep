# BATCH-02 Regression Test Plan

## Identity Service

- Registration remains `201`, normalized duplicate remains `409`, and rejected
  validation creates no account or outbox event.
- Login success retains 900-second access expiry, role and email verification
  claims; wrong password remains 401; ordinary locked login remains 423; final-ACTIVE-ADMIN throttle is 429 with fixed Retry-After.
- Refresh remains a rotation and returns 401 for invalid/expired/revoked input.
- Logout remains idempotent for well-formed active/revoked/expired refresh
  tokens and returns 204 only when the server confirms the request contract.
- Verification/reset remain 204 on success, 400 on invalid credential, and
  single use.
- Self profile schema and ADMIN response projection stay separate.
- ADMIN status lock still revokes refresh sessions when the invariant permits.

## Ticketing Platform

- Current authority check runs before every protected route, while event
  ownership and buyer ownership remain enforced by existing modules.
- Public event browse and device-key check-in do not call Identity.
- Payment lookup by either identifier remains provider-independent and
  read-only.
- Payment create, sync, refund, reconciliation, and provider callback behavior
  remain outside the lookup projection and retain their own authorization.

## Web/Mobile

- Register/reset boundary messages agree with server validation.
- Login, token refresh, profile restoration, and logout do not install stale
  claims after 401/403/503.
- Web navigation and native Expo Router return to guest state after local
  cleanup.
- App restart after logout does not restore secure-storage tokens.
- Native Android and iOS are tested independently for secure storage and
  navigation lifecycle.

## Existing test inventory handling

`UserApplicationServiceTest` and `AccountLockoutRecorderTest` provide partial
unit coverage. Existing Ticketing Testcontainers tests provide a PostgreSQL
pattern. Existing admin payment controller/service tests partly cover roles,
missing IDs, and provider independence. They must be reviewed by assertions and
extended; filename existence alone is not coverage. No result in this design
pass changes existing test status.

- Registration/login/reset preserve exact Unicode password code points. Full name trims before code-point count; email normalization and <=254 contract remain unchanged.
