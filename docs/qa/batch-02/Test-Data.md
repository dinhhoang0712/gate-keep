# BATCH-02 Test Data

All values below are synthetic `.test` identities or isolated database
fixtures. Generate fresh UUIDs per test run where noted.

## Identity fixtures

- `admin-a@example.test`: ACTIVE, verified, ADMIN, known password.
- `admin-b@example.test`: ACTIVE, verified, ADMIN, known password.
- `user-a@example.test`: ACTIVE, verified, USER.
- `user-b@example.test`: ACTIVE, verified, ORGANIZER.
- `unverified@example.test`: ACTIVE, unverified, USER.
- `locked@example.test`: LOCKED, previously issued access/refresh tokens.
- `target@example.test`: user whose roles/status are mutated.
- Additional users: synthetic UUID/email sequence to make a 21-user page fixture.

The single-admin invariant fixture has exactly one ACTIVE ADMIN and at least
one non-admin target. Concurrency fixtures use two ACTIVE ADMINs unless the
case explicitly tests the final one.

## Token fixtures

- Active refresh token: raw token available only in test memory; only SHA-256
  hash persisted.
- Expired refresh token: expiry before captured test `now`.
- Revoked refresh token: `revoked_at` non-null.
- Verification/reset token: valid, expired, consumed, unknown, and two concurrent
  requests using the same raw value.
- JWT variants: valid ADMIN, valid USER, valid ORGANIZER, old ADMIN after role
  removal, old user token after account lock, expired, bad signature.
- Never write raw token values to log snapshots or test artifacts.

## Validation data

- Full name code-point lengths: 0, 1, 120, 121; whitespace-only and padded
  value normalizes to trim.
- Email lengths: 254 and 255 after trim/lowercase; valid syntax and malformed
  syntax; known and unknown normalized email.
- Password code-point lengths: 7, 8, 128, 129; ASCII and multibyte Unicode;
  no trimming; pair sharing first 72 UTF-8 bytes.
- Crafted registration request includes `roles:["ADMIN"]` and must not grant it.
- UUID path values: valid generated UUID, malformed value, well-formed absent ID.

## Ticketing/payment fixtures

- Existing persisted payment rows representing FREE, MOCK, and VNPAY, including
  completed, pending, and REFUND_REQUIRED states.
- Separate actual alert/disposition fixtures only after BATCH-05 defines their
  schema. Until then, payment tests assert that the lookup neither fabricates
  these records nor claims history is complete.
- Provider stub records invocation count; lookup cases require count zero.

## Cleanup

Delete only isolated test-owned database fixtures, containers, and mock state.
Keep test secrets ephemeral and out of persistent artifacts. Do not use real
SMTP, VNPay sandbox credentials, or local developer accounts.
