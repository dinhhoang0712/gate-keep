# Security review 01 (WP-SEC1) - static, read-only

Scope: identity-service, ticketing-platform, `frontend/nginx.conf`, `docker-compose.yml` (port exposure only). Route/role matrix is covered by readiness register R2 and was not repeated.
Method: source reading and grep only. No Maven, Docker, npm or network scans were run; no `.env` values were read or printed.

## Summary

| Severity | Count |
|---|---|
| High | 1 |
| Medium | 6 |
| Low | 8 |
| Info (positive controls) | see end |

## Findings

### SEC-01 - Proxy-shared rate-limit buckets (login-adjacent, reserve, pay, check-in) - Medium/High (treat as High for release)
- Class: BACKEND_DEFECT (configuration default is unsafe for the shipped topology)
- Evidence:
  - `backend/ticketing-platform/.../shared/web/ratelimit/RateLimitFilter.java` keys on `clientIp()`; it uses `getRemoteAddr()` unless `ticketing.rate-limit.trust-forwarded-for=true`.
  - `.env.example:60` and `docker-compose.yml:169` set `TICKETING_RATE_LIMIT_TRUST_FORWARDED_FOR=false`.
  - `frontend/nginx.conf` proxies everything and overwrites `X-Forwarded-For` with `$remote_addr` (correct), so behind nginx every client has the nginx container IP.
  - `backend/identity-service/.../config/RateLimitFilter.java:87` always uses `getRemoteAddr()` and has no trust option at all.
- Exploitability: through the shipped nginx path, all users share one bucket per route. One client sending 5 `register` / `password/forgot` / `email/verify/resend` requests per minute makes those endpoints return 429 for everyone (identity). On ticketing, 10 reservations/min and 20 payments/min are global across all buyers, and a single abuser doing 1500 scans/min exhausts the check-in IP bucket for every gate. Ticket-hoarding and sale-day self-DoS are both realistic. The per-device bucket (300/min) is unaffected.
- Fix: set trust-forwarded-for=true in the nginx-fronted Compose profile (nginx overwrites the header). Add an equivalent trusted-proxy option to identity-service (for example `ForwardedHeaderFilter` restricted to the proxy, or a flag matching ticketing). Add a regression test for "two IPs, two buckets". Do not enable trust when ports 8087/8091 are directly reachable (see SEC-03).
- Not verifiable statically: the actual env used by the Dev stack.

### SEC-02 - Ticket QR and ticket details readable by an unverified-email account (ownership is by email string) - Medium
- Class: AUTHORIZATION_DEFECT
- Evidence: `catalog/web/TicketController.java:100-111` (`GET /api/ticket/{id}`) and `:117-129` (`/api/my/tickets`) decide ownership by `ticket.getOwnerEmail().equalsIgnoreCase(requester)` where requester = JWT `sub`. No `emailVerified` check on read (comment at `:86` explicitly keeps read access for unverified owners). `requireVerifiedEmail` is applied only to reservations (`:79`) and waitlist (`WaitlistController.java:62`). `resend`/`transfer` also take the same email-based identity.
- Exploitability: a ticket issued or transferred to an email that has no account yet (guest invite `InviteGuestsApplicationService`, transfer `TransferTicketApplicationService`) can be claimed by anyone who registers that address; registration needs no email proof and the JWT is issued immediately. They then see the QR (`TicketResponse.forOwner`) and can resend/transfer it onward. Targeted attack requires knowing the recipient email, and the legitimate recipient later fails to register (409).
- Fix: require `email_verified=true` (current authority, not the JWT snapshot) for QR-bearing reads, resend and transfer-out; return the ticket without QR for unverified owners. Keep the 404-for-not-yours convention.
- Not verifiable statically: whether `ticketing.require-verified-email` (`TicketController.java:66`) is on in Dev, and whether the frontend depends on unverified read.

### SEC-03 - Backend ports published on all interfaces, bypassing nginx - Medium
- Class: OPTIONAL_ENHANCEMENT (deployment hardening), becomes a defect in any shared network
- Evidence: `docker-compose.yml:13` `"8087:8087"` and `:92` `"8091:8080"` (no `127.0.0.1` bind, unlike postgres `:66`, broker `:232`, kafka-ui `:315`, object-storage `:341`).
- Exploitability: direct access skips nginx rate limit, `client_max_body_size`, and the `/internal/` block; Swagger UI and `/api-docs` (permitAll in both SecurityConfigs; `springdoc.*` set in both application.properties) and actuator health become reachable; clients can forge `X-Forwarded-For` if SEC-01 is fixed by trusting it. Internal endpoints still need their own credential (SEC-14).
- Fix: bind to `127.0.0.1` (or drop the publish) for 8087/8091; disable springdoc outside dev (`springdoc.api-docs.enabled`, `springdoc.swagger-ui.enabled` by profile).

### SEC-04 - No security headers in nginx - Medium
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `frontend/nginx.conf` has no `Content-Security-Policy`, `X-Content-Type-Options`, `X-Frame-Options`/`frame-ancestors`, `Referrer-Policy`, `Permissions-Policy` or HSTS (grep confirmed none; only Cache-Control and Service-Worker-Allowed). Note also that `add_header` inside a `location` replaces server-level headers, so headers must be repeated per location or put in an include.
- Exploitability: clickjacking of ticket/payment pages; no CSP defence-in-depth while access and refresh tokens live in `localStorage` (SEC-05); the camera/scanner PWA has no Permissions-Policy. HSTS depends on TLS termination, which is not visible here.
- Fix: add `nosniff`, `frame-ancestors 'none'`, `Referrer-Policy: strict-origin-when-cross-origin`, a CSP compatible with Vite output and the service worker (`checkin-sw.js`), `Permissions-Policy: camera=(self)`; HSTS at the TLS edge. Ensure `Cache-Control: no-store` on `/api/` responses carrying tokens or QR.

### SEC-05 - Access and refresh tokens in localStorage - Medium
- Class: OPTIONAL_ENHANCEMENT (architecture)
- Evidence: `frontend/src/contexts/AuthContext.jsx:22-23`, `services/authService.js:30-43`, `services/axiosClient.js:75-107`. No `dangerouslySetInnerHTML`/`innerHTML` found in `src` (non-test), which lowers present XSS risk.
- Exploitability: any future XSS yields a 7-day refresh token (`refresh-token-ttl-seconds` default 604800). Refresh rotation limits replay of a stale copy but not a live theft.
- Fix: until a cookie-based flow is approved, add CSP (SEC-04), shorten refresh TTL, and add refresh-token reuse detection (SEC-10). Any move to HttpOnly cookies is a contract change needing approval.

### SEC-06 - JWT validation: no issuer or audience check; single fixed key id; no rotation path - Medium
- Class: BACKEND_DEFECT / OPTIONAL_ENHANCEMENT
- Evidence:
  - `ticketing-platform/.../shared/config/SecurityConfig.java` `NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build()` with no `OAuth2TokenValidator` for `iss`/`aud`; same in identity `SecurityConfig` `withPublicKey(...)`. Defaults give RS256 only plus `exp`/`nbf` with 60 s skew (good: `alg` cannot be downgraded to `none`/HS256).
  - `identity-service/.../RsaKeyProvider.java`: `KEY_ID = "user-service-key-1"` constant; `JwksController` publishes exactly one key; comment states "no rotation/kid lookup is needed".
  - Default `jwk-set-uri` is `http://localhost:8087/...` (plain HTTP, internal).
- Exploitability: today only one issuer signs and one key exists, so impact is low. If the JWKS URI were ever pointed at a shared or compromised host, or a second issuer is added, tokens would validate without an issuer match. Key rotation currently invalidates all sessions at once and the verifier cache (default 5 min) delays recovery. A missing key file silently generates a new key in identity (`RsaKeyProvider` logs a warning only), unlike ticketing, which fails closed.
- Fix: add `JwtValidators.createDefaultWithIssuer(issuer)` in both services; add a `kid` list to JWKS to allow overlap rotation; make identity key generation fail closed outside dev (mirror `ticketing.qr.require-existing-key`).
- Not verifiable: filesystem permissions of the key volume, secret backup/rotation procedure.

### SEC-07 - Identity: login has no IP-level throttle; account lockout is a DoS lever - Medium
- Class: BACKEND_DEFECT (design trade-off)
- Evidence: `identity-service/.../config/RateLimitFilter.java` `LIMITED_ROUTES` lists only register, forgot, resend; `/api/user/login` and `/refresh` are absent. Per-account lockout after 5 failures with throttle (`AccountLockoutRecorder`, `UserApplicationService.login` ~`:141-170`); lock persists until admin unlock or password reset.
- Exploitability: credential stuffing across many accounts is not throttled per source IP (only per account); an attacker can lock any known account (5 wrong passwords) causing denial of service; the final-admin throttle (15 min) mitigates admin lockout only. Lock response (423) also confirms the account exists.
- Fix: add a per-IP (after SEC-01 is resolved) limiter on login/refresh/verify/reset; consider timed lockout instead of permanent lockout for non-admin accounts; keep response bodies uniform.

### SEC-08 - Registration reveals whether an email exists - Low
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `UserApplicationService.register` throws `EmailAlreadyRegisteredException` (409). The filter comment accepts this probe and relies on the rate limit (ineffective per SEC-01 in the proxied case, but globally capped, so enumeration is slow).
- Fix: accept and document, or respond 202 with an email-based flow.

### SEC-09 - Password policy is length only; verification/reset tokens are well handled - Low
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `ValidationPolicy.validatePassword` only checks 8-128 code points. No breached/common-password check.
- Positive: Argon2id for new hashes with BCrypt fallback and upgrade on login (`SecurityConfig.passwordEncoder`, `UserApplicationService.login` ~`:186`); reset/verify tokens are 256-bit `SecureRandom`, SHA-256 hashed at rest, single-use (`usedAt`), TTL 1 h / 24 h, previous tokens invalidated on re-request, all refresh tokens revoked on reset (`:348`), tokens AES-GCM sealed before outbox/Kafka (`AesGcmTokenSealer`), forgot-password uniform response.
- Fix: optionally add a denylist check; no action required for release.

### SEC-10 - Refresh-token reuse is not treated as compromise - Low
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `UserApplicationService.refresh` (~`:212-232`) rotates and revokes the presented token, but a replay of a revoked token only fails; the token family is not revoked. `logout` revokes only the presented token, other sessions remain. Locked accounts are blocked at refresh (good). Logout/resend are not under `CurrentIdentityAuthorityFilter` by design.
- Fix: on reuse of a revoked token, revoke all of the user's refresh tokens and audit it.

### SEC-11 - Check-in submit: unauthenticated writes for unknown device keys - Low
- Class: DATA_INTEGRITY_DEFECT (bounded) / OPTIONAL_ENHANCEMENT
- Evidence: `SubmitCheckinApplicationService.submitCheckin` persists a `checkin_records` row for `DEVICE_NOT_FOUND` / `DEVICE_REVOKED` with the caller-chosen `idempotencyKey` and decoded ticket/event ids (`persist`, `:~80-90`). `/api/checkin` and `/api/checkin/batch` are `permitAll` by design (X-Device-Key is the credential). Batch limit 500, per-IP bucket 1500/min (shared, see SEC-01).
- Exploitability: any anonymous client can add up to ~1500 rows/min of junk (plus up to 500 items per batch) and, with a validly signed QR in hand, write rows against a real ticket id marked DEVICE_NOT_FOUND. The rows do not affect admission (guarded by `findAuthenticatedByIdempotencyKey`), but they grow the table and the device-less audit trail. Replay lookups are correctly never served to unauthenticated callers.
- Fix: do not persist unauthenticated attempts at row level; count them in a metric/log or a bounded security-event table. Lower the anonymous per-IP bucket for requests whose key does not resolve.

### SEC-12 - Event image upload - Low (well designed)
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `EventImageController.upload` (ADMIN/ORGANIZER via `/api/manage/**`), 5 MB cap plus `spring.servlet.multipart.max-file-size=5MB` and nginx `client_max_body_size 6m`; `ImageNormalizer` decodes with ImageIO, accepts only PNG/JPEG by reader format (not by client content type), enforces max pixels before pixel allocation, re-encodes to JPEG (drops EXIF, polyglot payloads and trailing data); storage key derived from a generated UUID, original filename only sanitised metadata (`safeFilename`); GET sets `nosniff` and the content type from stored metadata; capability URLs are unguessable UUIDs and public by design.
- Residual: no upload rate limit; a 20-megapixel limit decodes to ~80 MB per concurrent upload (heap pressure with several parallel uploads); `ImageIO` plugin vulnerabilities not assessable statically.
- Fix: add a small per-user upload rate/concurrency limit; verify the JVM heap against `max-pixels`.

### SEC-13 - PII in logs - Low
- Class: BACKEND_DEFECT (privacy)
- Evidence: INFO logs include full email: `UserApplicationService.java:123,195,288,319,352`; `AccountLockoutRecorder.java:113,124`; `AdminUserApplicationService.java:106,129`; ticketing `RegisterDeviceApplicationService` logs the device label (free text). No password, token, device key or QR payload was found in log statements by grep. `TicketQrVerifier` logs only the exception string at DEBUG. Check-in conflict logs include the idempotency key.
- Fix: log `userId` instead of email, or mask; restrict log retention/access. Not verifiable: log shipping and retention settings.

### SEC-14 - Internal endpoints and credentials - Low (good)
- Class: none (positive), with one hardening note
- Evidence: `/internal/**` returns 404 at nginx; `CurrentAuthorityController.matches` uses `MessageDigest.isEqual` on UTF-8 bytes, requires >= 32 characters and evaluates both credentials without early exit; the audit source endpoints use `MessageDigest.isEqual` as well. The authority endpoint is `permitAll` in the filter chain and relies solely on the shared secret (reachable directly if SEC-03 is not fixed).
- Hardening: network-isolate the internal port; add rate limiting on failed credential attempts.

### SEC-15 - QR signing and verification - Low (mostly sound)
- Class: OPTIONAL_ENHANCEMENT
- Evidence: `TicketQrSigner` RS256 (`SHA256withRSA`) over the base64url payload string (the signed bytes are exactly the transmitted bytes, so there is no canonicalisation ambiguity); `TicketQrVerifier` splits into exactly 3 parts, verifies the signature before parsing JSON, uses the server's own public key, ignores the `kid` segment (one key). The private key is loaded from a file and ticketing fails closed if it is missing when `require-existing-key=true`. Admission uses the server clock (`serverReceivedAt`) and the DB-held `validFrom/validUntil` window, not the client time or the QR time claims alone (`tryAccept`). Replay is bounded by `maxEntries` under DB locks and by the idempotency key/fingerprint bound to device + payload.
- Weaknesses: (a) no key rotation or multi-key verification, `kid` is ignored, so a rotation would invalidate all issued tickets; (b) `ApiKeyHasher.hash` uses `getBytes()` (platform charset; ASCII input so harmless but should be UTF-8); (c) the QR is a bearer credential, so a screenshot works for the first scan only (accepted by design); (d) `QrClaimsJson` unknown properties handling was not checked.
- Fix: honour `kid` and support a key set before any rotation; use `StandardCharsets.UTF_8`.
- Not verifiable statically: client-side offline verification, clock-skew behaviour and replay across two offline devices (these need the frontend scanner code, `OfflineSyncService` end-to-end tests or a live run).

### SEC-16 - Device key and offline bundle - Low (good)
- Class: none (positive), with notes
- Evidence: device keys are 256-bit `SecureRandom`, returned once, stored only as SHA-256 (`ApiKeyHasher`, `RegisterDeviceApplicationService`); lookup is by hash equality in the database (not constant-time, acceptable for 256-bit random input and unsalted fast hash); the key is never logged (the rate limiter keys by SHA-256 of the header). Revocation: status check on every submit, in `tryAccept` (device re-check under lock) and in `TrustBundleService.issue` (REVOKED -> 403). Offline bundle: JWS RS256 with a dedicated signing key distinct from the QR key (modulus compared, minimum 2048 bits), `kid` required, manual rotation list (`bundle-retiring-keys`), `notBefore` back-dated 60 s, TTL 6 h default, issuance fails closed when unconfigured, and the device pins the key received over the authenticated admin channel.
- Notes: the bundle carries the full denied-ticket id list and the QR public key to any holder of a device key (acceptable); a revoked device keeps a previously downloaded bundle until `notAfter` (max 6 h) and its offline admissions are only reconciled on sync (`afterAuthority` boundary logic in `OfflineSyncService`); a leaked device key remains valid until an organizer revokes it (no expiry or rotation of device keys).
- Fix (optional): add expiry or rotation for device keys and show last-seen anomalies to organizers.

### SEC-17 - SQL injection surface - Low (no exploitable path found)
- Class: none
- Evidence: all `JdbcTemplate` usages with string concatenation append only static column lists or table names (`COLUMNS`, `COLS`, `where` fragments built from fixed clauses with `?` placeholders and an `args` list: `CheckinHistoryJdbcAdapter:43`, `NotificationStatusController:61`, `AdminPaymentQueryJdbcAdapter:55,73`, `FinancialCaseJdbcAdapter:122,130`). Two concatenations take a variable: `CheckinRecordRepositoryAdapter:96` (`"SELECT " + function + "(?, ?)"`) and `IdentityHistoricalBackfill:122,348` (`table`); both depend on internal constants only, assuming the callers pass literals. I did not trace every caller of `where` builders for user-controlled sort or column names.
- Fix: add a static-analysis rule or ArchUnit test forbidding non-constant concatenation in `jdbc.*`.
- Not verified: dynamic `ORDER BY`/sort parameters from Pageable in native or JDBC queries.

### SEC-18 - CORS - Low
- Class: OPTIONAL_ENHANCEMENT
- Evidence: both `CorsConfig` classes use an explicit origin list (`CORS_ALLOWED_ORIGINS`, dev default `localhost:5173,5174`), credentials true, `allowedHeaders=*`; no wildcard origin. Under nginx the browser calls same-origin, so CORS matters only for direct dev access.
- Fix: ensure the production env value contains only the real origin; restrict `allowedHeaders` to the used set.

### SEC-19 - Actuator, errors, mass assignment - Low (good)
- Class: none
- Evidence: actuator exposure defaults to `health,info`, details never shown (identity/ticketing/audit `application.properties`); nginx does not proxy `/actuator`, `/swagger-ui.html` or `/api-docs` (they fall to the SPA shell) but see SEC-03 for direct ports. `GlobalExceptionHandler` returns messages from domain exceptions and a fixed message for authentication failures; the not-found message is used verbatim (`ex.getMessage()`), I did not review each exception message for internal detail. DTOs are records with explicit fields: `RegisterRequest` has no roles/status field (role is forced to `ROLE_USER`), `RegisterDeviceRequest` only label and optional `eventId`; role/status changes are only under `/api/user/admin/**` (ADMIN, with a current-authority re-check).
- Not verified: the catch-all 500 handler and the Spring `server.error.*` defaults (no `server.error.include-*` property was found, so the Spring Boot defaults of no stack trace/message apply).

### SEC-20 - IDOR beyond ManagementAccess - Low (no defect found in sampled controllers)
- Class: none
- Evidence: reservations and tickets use owner-or-ADMIN checks with 404 for not-yours (`TicketController`); ADMIN reading someone else's ticket does not receive the QR (`forManager`); `/api/my/**` is scoped to the JWT subject; payments by reservation are `authenticated()` with use-case ownership per the R2 notes.
- Not verified: ownership checks inside `PaymentController` (`by-reservation`, `vnpay/sync/{txnRef}`), `WaitlistController DELETE /api/waitlist/{entryId}`, and `CouponController`; recommend a focused test per endpoint (call with a second user's id).

### SEC-21 - Authorization filter ordering and route-list duplication - Low
- Class: OPTIONAL_ENHANCEMENT
- Evidence: the list of protected routes is duplicated between `SecurityConfig` rules and `CurrentAuthorityFilter.protectedUserRoutes` (ticketing) and between `SecurityConfig` and `CurrentIdentityAuthorityFilter` (identity: only `/me` and `/admin/**`). A new authenticated route added to one list but not the other is authorised with JWT-snapshot roles (up to 15 min stale) instead of the current role; `anyRequest().permitAll()` makes a forgotten matcher fail open. Authority resolution fails closed (503) when Identity is down.
- Fix: derive the filter's matcher from the same list, or default-deny with `anyRequest().denyAll()` plus an explicit public allow-list (R2 owns the route inventory).

## Not verified statically (summary)
- Real environment values (rate-limit trust flag, CORS origins, require-verified-email, bundle key paths, key volume permissions, TLS termination, log retention).
- Frontend offline scanner verification, device clock skew, and offline replay across devices.
- Dynamic sort/ORDER BY inputs in JDBC and JPA queries; every exception message for information leakage.
- ImageIO/library CVEs and dependency versions (no scan was run).
- Behaviour of the Kafka/outbox email path with the sealed tokens beyond the sealer itself.

## Positive controls observed
RS256-only decoding, Argon2id with upgrade path, hashed single-use tokens with revocation of sessions on reset, uniform forgot-password response, constant-time compare on internal service credentials, hashed device keys, dedicated offline bundle key distinct from the QR key, server-clock admission, re-encoded image uploads, nginx blocking `/internal/` and replacing `X-Forwarded-For`, actuator minimised.

## Suggested priority
1. SEC-01 (trusted proxy / per-client buckets) and SEC-03 (port binding) together.
2. SEC-02 (QR to unverified owner).
3. SEC-04/05 (security headers and token storage).
4. SEC-06, SEC-07, SEC-11; then the Low items.
