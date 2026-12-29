# BATCH-02 Security Test Plan

## Authentication and current authority

- Reject missing, malformed, expired, wrong-signature JWT with 401.
- Revoke ADMIN role, then present the previously valid JWT to Identity admin
  list/detail/mutation and Ticketing admin payment lookup; expect 403 and no
  restricted data or mutation.
- Lock an account, then use its existing JWT for restricted reads and writes;
  expect 403 and no data/mutation. Login/refresh status codes retain their
  separate contracts.
- Identity authority endpoint requires both a valid user JWT and the Ticketing
  service credential; reject missing/wrong service credential with 401.
- Simulate timeout, 5xx, invalid body, and unresolved identity; protected
  Ticketing requests return 503 with no stale-claim fallback or business call.
- Public browse, provider callback, and device-key paths remain independent of
  the user authority client.

## Authorization, privacy, and ownership

- USER/ORGANIZER cannot list/detail/administer users or inspect admin payments.
- Buyer can read only owned ticket/reservation/payment paths; out-of-scope
  ownership remains 404 where currently specified.
- ORGANIZER retains only organizer capabilities and event-scoped ownership.
- Self profile contains exactly six approved fields.
- Admin audit does not expose hash/token/password values or unrelated profile
  fields.
- Payment lookup never calls a provider or changes payment state.

## Input and token security

- Forged registration role cannot grant ADMIN.
- Unknown email forgot-password response matches known-email response; unknown
  account gets no token/outbox event.
- Raw access/refresh/reset/verification tokens and service credentials are
  absent from application logs and test artifacts.
- Invalid refresh maps to 401; invalid verification/reset maps to 400.
- Password encoder vectors distinguish exact Unicode passwords and support the
  documented length without normalization.

## Abuse and resilience

- Rate-limit resend/forgot-password at configured limits; rejected request
  causes no new outbox/token.
- Logout failures report local cleanup without false remote-revoke confirmation.
- Security event evidence is sanitized and does not include credentials.
- No test uses a live provider or sends an actual email.


## CR-IDN-001/002 approved-policy cases
- Five failures lock USER/ORGANIZER; ADMIN locks only when another ACTIVE ADMIN remains. Final ADMIN remains ACTIVE and receives fixed 15-minute 429 Retry-After throttle.
- Repeated attempts do not extend throttle; no new token or attacker-triggered session revocation. Verify exact expiry reset and password-reset clearing.
- Request-source rate limiting remains; targeted final-admin denial-of-service risk is documented and not represented as eliminated.
- Count password code points without trim/case conversion/normalization; test ASCII, multibyte, supplementary, composed/decomposed, 8/128/129; trim fullName before 1..120 code-point count.
