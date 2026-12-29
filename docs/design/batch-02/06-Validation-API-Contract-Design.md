# WP-05 — Validation and API Contract Design

**Findings:** GAP-IDN-001, GAP-IDN-004, GAP-IDN-007, GAP-IDN-008  
**Requirements:** FR-IDN-01, FR-IDN-03, FR-IDN-07, FR-IDN-08  
**Policy:** PD-18 / CR-IDN-002

## Source review and root causes

- Registration DTO validates required fields and a password minimum but does
  not enforce all documented bounds or trim `fullName` before storage.
- Forgot-password input lacks the email maximum-length enforcement.
- Reset password requires consistent 8..128 Unicode code-point boundaries.
- Invalid refresh credentials map to 401; invalid verification/reset
  credentials map to 400.
- Identity currently uses Spring Boot 3.3.10, Spring Security 6.3.8 and
  BCrypt. The resolved dependency tree is recorded in ADR-11. No dependency
  upgrade is part of this design revision.

Evidence: `RegisterRequest`, `ForgotPasswordRequest`, `ResetPasswordRequest`,
`UserApplicationService`, `GlobalExceptionHandler`, `SecurityConfig`,
`UserEntity`, `V1__init.sql`, and `backend/identity-service/pom.xml`.

## Canonical server validation

| Field/use | Server rule |
| --- | --- |
| `fullName` registration | Trim leading/trailing whitespace, then require 1..120 Unicode code points. Persist the trimmed value. |
| Email registration/forgot password | Trim and lowercase with `Locale.ROOT`; validate syntax and maximum 254 characters after normalization. |
| Password registration/reset | Exact input, 8..128 Unicode code points; no trim, case conversion, or Unicode normalization. |
| Invalid request | HTTP 400 before user/token/outbox/session mutation. |
| Forged role input | Ignore/reject client-supplied role; never create ADMIN from registration payload. |
| Refresh credential | Invalid/expired/revoked returns 401; no token pair. |
| Verify/reset credential | Invalid/expired/reused token returns 400; state unchanged. |

Count code points after JSON decoding. Supplementary Unicode characters count
as one code point. Composed and decomposed sequences are not normalized or
considered interchangeable. Server validation is authoritative. Web and
Mobile mirror password code-point counting and preserve the exact password.

## Password encoder migration decision (ADR-11)

The resolved tree confirms Spring Boot 3.3.10 / Spring Security 6.3.8. The
existing schema stores `password_hash VARCHAR(255)` and has no scheme marker.
Spring's official CVE-2025-22228 and CVE-2025-22234 advisories require a
supported, fixed Spring Security line; see ADR-11 for the target alignment.
Do not retain SHA-256-prehash plus BCrypt.

New registrations and password resets use Spring Security's Argon2id
encoder, with initial evaluation parameters m=19,456 KiB (19 MiB), t=2, p=1
and a unique random salt. These are initial parameters, not a final performance
approval. Benchmark CPU, memory and concurrent login throughput in the project
environment. Persist an explicit encoding scheme marker and complete encoded
verifier. Spring's Argon2 implementation requires the Bouncy Castle provider;
that dependency is absent from the current resolved tree and must be added and
version-reviewed during implementation.

Continue verifying legacy BCrypt only within its safe 72-byte UTF-8 boundary.
Reject ambiguous longer legacy inputs and provide password-reset recovery.
After successful legacy verification, atomically upgrade to Argon2id. Never
implement custom cryptographic primitives or store plaintext.

Before migration, verify that complete Argon2id encodings and the scheme
marker fit the current 255-character column. Use an additive Flyway migration
if capacity is insufficient. Rollback must retain an Argon2id-capable reader;
reverting to BCrypt-only binaries after issuing Argon2id hashes strands those
accounts. No application dependency or schema change is made here.

Planned vectors include ASCII, multibyte, supplementary and
composed/decomposed Unicode; 8/128/129 code-point boundaries; two values with
the same first 72 UTF-8 bytes and different suffixes; legacy BCrypt
verification/upgrade; Argon2id registration/reset; and rollback compatibility.

## Validation ordering and no-mutation guarantee

Perform transport/DTO validation before application use cases. For reset,
validate new-password syntax/length before token consume. For registration,
validate normalized email, exact password and trimmed full name before
creating user/outbox records. Invalid input causes no prohibited state
mutation. Forgot-password keeps identical 204 behavior for known and unknown
valid email; an unknown address creates no user, token or outbox event.

## API error mapping

Use flow-specific exception types or controller-local mapping:

- `/api/user/refresh`: invalid, expired, revoked or reused credential → 401.
- `/api/user/email/verify`: invalid or reused verification credential → 400.
- `/api/user/password/reset`: invalid or reused reset credential → 400.
- PD-18 field validation rejection → 400 with stable field-level error shape.

Do not change global `InvalidTokenException` mapping in a way that changes
verification/reset responses.

## Client behavior and test strategy

Web and Mobile provide early feedback while treating server validation as
authoritative. Registration/reset preserve password input exactly and use the
same code-point counting rule. Full name is trimmed before its 1..120 count.
Email retains the normalized <=254 contract. A rejected request causes no
client-side authenticated/account state.

Planned tests cover:

- ASCII, multibyte, supplementary, composed/decomposed password values and
  8/128/129 code-point boundaries across server and both clients.
- Full-name trim, blank, 1, 120 and 121 code-point boundaries.
- Email normalization and 254/255 boundaries.
- No account/token/outbox/session mutation for invalid input.
- Forgot-password known/unknown response equivalence and no unknown-account
  token/outbox write.
- Reset invalid-password behavior before token consumption.
- Flow-specific invalid-token mapping.
- Argon2id vectors, legacy BCrypt login/upgrade and long-prefix collision.

## Database, migration, rollback and DoD

`users.password_hash` is `VARCHAR(255)` and `UserEntity` has no scheme-marker
field. Confirm actual encoded format length before choosing between an
unambiguous versioned value and an additive marker column. Do not edit V1.
If needed, add a forward-only Flyway migration. Keep legacy verification for
the full rollout window and retain an Argon2id-capable rollback reader.

DoD: server and client validation match CR-IDN-002; invalid values cause no
prohibited mutation; email enumeration response stays uniform; hashes remain
usable through upgrade and rollback; parameter performance is measured;
flow-specific errors are correct; and no secret is logged.
