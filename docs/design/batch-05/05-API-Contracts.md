# BATCH-05 — Buyer and Admin API contracts (design, not implemented)

Conventions followed (verified in source): `/api/...` routes; JWT subject = account; `CurrentAuthorityFilter` re-checks Identity (403 locked/stale, 503 outage); `SecurityConfig` role rules; error body = `ErrorResponse {timestamp, status, error, message}`; not-owner looks like not-found; validation errors 400; UUID path variables.
Changes to existing routes are **additive** unless marked BREAKING. All changes below are shared-contract changes and need Technical Lead approval at G0 (they are listed, not made).
A machine-readable `code` field is proposed as an *additive* member of `ErrorResponse` for payment/financial endpoints only (`PAYMENT_METHOD_NOT_AVAILABLE`, `REFUND_NOT_ELIGIBLE`, `CASE_CLOSE_FORBIDDEN`, ...).

## 1. Buyer routes
### GET /api/payment/capabilities?reservationId={uuid}  (NEW)
Auth: authenticated + Current Authority; owner only (404 otherwise; ADMIN has no bypass); active unverified owners may read.
200: `{ reservationId, amountCents, methods:[{ method:"VNPAY"|"MOCK"|"FREE", available:boolean, reason:null|"NOT_CONFIGURED"|"AMOUNT_NOT_SUPPORTED"|"NOT_APPLICABLE", environment:"VNPAY_SANDBOX"|... }], defaultMethod }`. Never reveals configuration values or secrets. 404 unknown/foreign; 409 reservation not payable.

### POST /api/payment/requests  (existing; additive)
Request: `{ reservationId, method? , forceOutcome? }` (`amountCents` is ignored if sent; never trusted).
- `method` omitted -> `defaultMethod` (backward compatible with today's Web).
- `method` not offered by capabilities -> 409 `PAYMENT_METHOD_NOT_AVAILABLE`; FREE for a positive total -> same 409.
- `forceOutcome` stays MOCK-only (400 otherwise, as today).
- New-payment email-verification gate unchanged (403); replay of an existing payment is never gated (AC-PAY-01-05, 02-04).
Response 201 (unchanged fields `paymentRequestId, reservationId, amountCents, status, createdAt, completedAt, provider, txnRef, paymentUrl, failureReason`) plus additive `statusDetail` (enum, section 1.1) and `reconciling:boolean`. `failureReason` stays for compatibility but the Web must render `statusDetail`.
Status codes: 201, 400, 401, 403, 404, 409, 429 (existing limiter), 503 (authority).

### GET /api/payment/requests/by-reservation/{reservationId}  (existing; FIXED, D-12/F-16)
Owner reads the stored payment for **any** provider (MOCK, FREE, VNPAY) whether or not an online provider bean exists. 200 payment DTO; 404 none or not owner. Active unverified owners allowed; locked/stale authority 403/503 before the use case. No ADMIN bypass.

### POST /api/payment/vnpay/sync/{txnRef}  (existing)
Available whenever `vnpay.recovery-enabled=true`, independent of `initiation-enabled`. Owner only. 200 payment DTO (state as persisted after a verified query); never reports success on an unverified/failed query (AC-PAY-05-02). Does not release or fail anything on uncertainty (D-01).

### GET /api/payment/vnpay/ipn  (existing, public)
Unchanged route; authenticity = HMAC signature + merchant code + amount (no buyer JWT). Behavior per `02-State-Machine...` section 5.1. HTTP 200 with `{RspCode, Message}` for processed outcomes; 5xx on persistence failure so VNPay retries.

### 1.1 `statusDetail` (buyer-facing, localisable)
`AWAITING_PROVIDER_CONFIRMATION` (PENDING), `PAID_ISSUING_TICKETS` (COMPLETED, tickets RESERVED), `PAID` (COMPLETED, ISSUED), `DECLINED` (FAILED definitive), `UNDER_REVIEW` (reconciling/unresolved or possible capture), `REFUND_PENDING` (REFUND_REQUIRED, no claim or claim active), `REFUND_REJECTED_REVIEW` (REFUND_REQUIRED with rejected refund), `REFUNDED`.

## 2. Admin routes (all under `/api/admin/...`; `SecurityConfig` already has `/api/admin/payments/**` -> ADMIN; `/api/admin/financial-cases/**` must be added to SecurityConfig **and** CurrentAuthorityFilter and covered by a route-policy matrix test, `XB-B14-01`)
Auth: ADMIN with current authority (stale JWT role rejected; outage 503). ORGANIZER/USER 403 with no data. Not-found/malformed IDs: 400 or 404, no provider call. ADMIN actor identity comes from the authenticated principal.

| Route | Purpose | Notes |
|---|---|---|
| `GET /api/admin/payments` | server-side list/search | query: `status, provider, environment, reservationId, paymentRequestId, txnRef, from, to, hasOpenCase, page (0..), size (1..100, default 20), sort` (whitelisted: `createdAt, amountCents, status`); response `{items[], page, size, totalElements}`; no N+1 |
| `GET /api/admin/payments/{paymentRequestId}` | detail | extended DTO below |
| `GET /api/admin/payments/by-reservation/{reservationId}` | lookup by reservation | same DTO |
| `GET /api/admin/payments/{paymentRequestId}/provider-events` | sanitized event history | paged |
| `GET /api/admin/financial-cases` | case queue | query: `state, caseType, severity, overdue (ack|action), paymentRequestId, from, to, page, size, sort` |
| `GET /api/admin/financial-cases/{caseId}` | case detail with dispositions and SLA | |
| `POST /api/admin/financial-cases/{caseId}/acknowledge` | acknowledge | body `{note?}`; idempotent (second call returns the existing acknowledgement); 409 when CLOSED |
| `POST /api/admin/financial-cases/{caseId}/dispositions` | append a disposition | body `{action, reason, evidenceType, evidenceReference}`; actions per `04` section 2.3; 400 missing reason/evidence where required; 409 not allowed for the case type/provider (e.g. closing a real VNPay case by note) |
| `POST /api/payment/requests/{paymentRequestId}/refund` | refund request (existing route) | **BREAKING:** body `{reason (required), kind? }`; eligibility errors 409 `REFUND_NOT_ELIGIBLE` with `message` naming the failed rule; 403 non-admin; 404 unknown; response 200 only when provider-confirmed REFUNDED, 202-style "awaiting confirmation" is today's 409 contract and is kept to avoid a client break |
There is **no** route that sets a payment status, refund state or reconciliation state directly (`SUP-AD-04`).

### 2.1 Extended admin payment DTO (additive to today's fields)
`paymentRequestId, reservationId, amountCents, status, provider, providerEnvironment, createdAt, completedAt, payExpiresAt, txnRef, providerTxnNo, providerPaidAt, failureReason, refundedAt, refund:{ state, kind, requestedAt, requestedBy, submitStartedAt, rejected, lastResponseCode }, reconciliation:{ state, nextQueryAt, queryAttempts, lastQueryAt, lastOutcome, unresolvedSince }, openCases:[{caseId, caseType, severity, state, ackDueAt, actionDueAt}]`. No secrets, signatures, raw provider bodies or buyer PII beyond what the current response already carries.

### 2.2 Error contract (admin and refund)
| Status | When |
|---|---|
| 400 | malformed UUID, bad paging/sort/enum, missing reason/evidence |
| 401 | no/invalid token |
| 403 | non-admin, stale authority |
| 404 | unknown id (no existence oracle for foreign buyer routes) |
| 409 | case closed, action not allowed, refund not eligible, claim active, method unavailable |
| 503 | Current Authority unavailable; lock timeout with `Retry-After` where applicable |

## 3. Compatibility and rollout notes
- The Web's existing calls keep working with `method` omitted; the only breaking item is the refund `reason` (WP05-06 updates `adminPaymentService.refund`).
- Route-policy: new routes require entries in all three hand-maintained lists plus an executable matrix (BATCH-14 will centralise later; not done here).
- Rate limiting: IPN stays unthrottled by the buyer limiter; admin list endpoints rely on bounded page sizes.
