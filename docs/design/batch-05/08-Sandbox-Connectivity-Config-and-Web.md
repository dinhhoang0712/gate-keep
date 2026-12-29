# BATCH-05 — Sandbox configuration readiness, restricted IPN connectivity and Web workflow (design only)

No value of any credential, URL or secret appears here. Nothing was installed, started or changed; `.env` was only inspected for presence and shape.

## 1. Configuration readiness (presence/shape only)
| Item | State | Note |
|---|---|---|
| `TICKETING_PAYMENT_PROVIDER` | `mock` | must stay `mock` until gate G5 |
| `VNPAY_TMN_CODE` | set | not printed |
| `VNPAY_HASH_SECRET` | set | not printed; never logged; rotate if ever exposed |
| `VNPAY_RETURN_URL` | set, public `https`, not localhost | **path equals neither registered Web route** (`/payment/result`, `/payment-result`) |
| Return-URL origin vs `CORS_ALLOWED_ORIGINS` | **not listed** (list = local dev origin only) | browser calls from that origin would fail CORS |
| `VNPAY_PAY_URL`, `VNPAY_API_URL` | absent from `.env` | compose/application.properties default to the Sandbox hosts; acceptable |
| `.env.example` | lacks PAY_URL, API_URL, ORDER_TYPE, SERVER_IP and reconciliation variables | add placeholders in WP05-01 (no real values) |
| IPN URL registered in merchant portal | **unverifiable offline** | Project Owner must confirm |
| `.env` ignored by Git | yes (`.gitignore:78`) | |
| Merchant has querydr/refund enabled, any IP whitelist | unknown | Project Owner must confirm |

Required before Level 3: Return URL path aligned with a registered Web route (or a route added), its origin added to CORS and to the Web build's base URL, IPN URL registered and reachable, `vnpay.environment=SANDBOX` declared.

## 2. Is a tunnel necessary?
- Level 1 (MOCK) and Level 2 (signed simulator): **no**.
- Level 3, Return URL + synchronous confirm + reconciler (querydr): **no inbound path to the backend is required**; the buyer's browser carries the Return URL.
- Level 3, real IPN delivery (scenario S7): **yes** — VNPay calls the IPN URL server-to-server over HTTPS. Without it IPN stays covered only by the simulator.

## 3. Restricted IPN exposure proposal (not installed)
1. A tiny allow-list reverse proxy bound to `127.0.0.1:<proxy-port>`, separate from the backend. It forwards **only** exact `GET /api/payment/vnpay/ipn` (query string preserved) to the backend; every other method/path returns 404 without contacting the backend. No Host-header or path rewriting beyond that.
2. The tunnel (any provider the Owner approves) points at the **proxy**, never at the backend port (8091), never at the web dev server, never at PostgreSQL, Kafka, Kafka UI, RustFS admin or Identity.
3. Tunnel auth token and any tunnel configuration live outside the repo (user-level config or ignored `.env`), never in tracked files, logs or screenshots.
4. Lifecycle: started only for the duration of an approved Level 3 session by an operator; stopped and the registered IPN URL reviewed afterwards. If the tunnel hostname changes per session, the Owner updates the IPN URL in the merchant portal (manual).
5. Proxy access log records method, path-without-query, status, timestamp only (the query holds signed payment data — never logged).
6. Rollback: stop the tunnel, stop the proxy; backend remains unreachable from outside.
7. Negative tests (`SUP-SX-08`): through the public hostname `/actuator`, `/api/**` other than the IPN path, `POST` on the IPN path, path-traversal variants, and the Kafka UI/RustFS/Identity ports must all be unreachable (404/connection refused).
8. The backend still verifies signature, `vnp_TmnCode`, amount and replay (`provider events`) — the proxy is a reachability reducer, not an authenticator.
9. A tunnel is a third party seeing IPN traffic: acceptable only for Sandbox data, never production.

## 4. Web workflow design (frontend contract, additive)
- **Method selection** from `GET /api/payment/capabilities`: MOCK shown only when `mock.enabled`; VNPAY only when initiation is enabled; no hard-coded provider.
- **Checkout** keeps the server-clock countdown; creating a payment request and redirecting use the response `method`; buyer-by-reservation lookup no longer depends on the provider (F-16), so a refreshed page resumes correctly.
- **Result page** (`PaymentResult`): the URL's `vnp_*` values are display only; it calls the backend sync and renders `statusDetail`:
  - `PROCESSING` ("we are confirming with the bank", auto-poll with backoff, never "failed"),
  - `COMPLETED`, definitive `FAILED` (with retry for a new payment while the hold lasts),
  - `UNDER_REVIEW` for reconciliation cases (support message, no re-pay prompt that could double charge),
  - `REFUND_REQUIRED`/`REFUNDING`/`REFUNDED`/`REFUND_REJECTED` with plain wording; MOCK obligations never say "refunded".
- **Buyer refund request** requires a `reason` (breaking change, additive on the Web side; documented in `05`); eligibility errors map to the error-contract `code`.
- **Admin** (`AdminPayments`): status filters including reconciliation and case states, payment detail with provider events (sanitized), financial-case list with acknowledge/disposition actions (idempotent, reason required, append-only history), refund execution with confirm dialog showing eligibility result.
- **Sanitization:** no hash secret, no full provider payload, no card data in the Web or in traces.
- Web tests: unit (utils/status mapping), Playwright against MOCK (L1) and the simulator (L2); Level 3 only manually operated.
