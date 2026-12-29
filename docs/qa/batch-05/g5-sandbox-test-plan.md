# BATCH-05 — G5 VNPay Sandbox test plan (prepared, NOT executed)

Terminal Code registered by the Owner: `CPQT9H9Q` (matches `VNPAY_TMN_CODE` in `.env`; the hash secret is never shown). Public IPN: `https://<tunnel-host>.trycloudflare.com/api/payment/vnpay/ipn` (temporary hostname) → restricted proxy `127.0.0.1:8095` → backend `8091`. Return URL (approved by the Technical Lead; sent per transaction, no portal field): `http://localhost:5173/payment/result`. Sandbox endpoints are the code defaults (`sandbox.vnpayment.vn`). No commercial funds or real cards; the Owner operates test cards and OTP.

## Activation preconditions (none is granted by this document; initiation and recovery are DISABLED)
1. Technical Lead accepts the local closure report (`g5-gate-disposition.md`).
2. Tunnel (PID 28632) and restricted proxy (PID 18244) revalidated immediately before the session: assigned hostname, exact IPN route, invalid-signature rejection, forbidden-route rejection, Terminal Code `CPQT9H9Q` matches `VNPAY_TMN_CODE`, callback logs contain no query strings. If the temporary hostname changed, the Owner must update the IPN URL in VNPay SIT.
3. A verified buyer exists (65 ACTIVE verified USER-only accounts; `TICKETING_REQUIRE_VERIFIED_EMAIL=true`).
4. OI-05 (querydr/refund checksum), OI-06 (merchant accepts the localhost Return URL) and OI-08 (merchant querydr/refund authorization and IP whitelist) are **G5 interoperability assertions verified during controlled execution**, not conditions to be confirmed in advance. The merchant SIT screen has an IPN URL field and no Return URL field: `vnp_ReturnUrl` is sent with every payment request. Actual refund submission stays conditional on merchant capability and financial eligibility.

## Activation (only after 1–4)
In `.env` set `TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED=true` and `TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED=true`; leave `ALLOW_FORCE_OUTCOME=false`, MOCK checkout off, environment `VNPAY_SANDBOX`; restart with `scripts/start-local.ps1 -Services ticketing`; confirm the capabilities log line shows initiation/recovery true.
Rollback: set both back to `false` and restart. Existing payments, cases and provider events stay in the database; with recovery off, unresolved VNPay payments are visible in the admin list (filter `reconciliationState`) and cases.

## Stages (none executed, none marked PASS)
| Stage | Scope | Assertions |
|---|---|---|
| **G5-A** | Actual payment, browser return, verified IPN | payment URL generated with `vnp_ReturnUrl` accepted by the merchant (OI-06); test-card payment by the Owner; browser lands on `/payment/result` showing only server-confirmed state; real IPN through the tunnel passes signature, TmnCode and amount x100 checks; payment `COMPLETED`; tickets `ISSUED`; buyer lookup, admin detail, provider events |
| **G5-B** | Actual `querydr`, response checksum, reconciliation | `querydr` authorized for the terminal and the checksum accepted both ways (OI-05); recovery settles a payment whose IPN was missed (tunnel stopped); D-01: absence/timeout/NOT_FOUND never becomes FAILED; alert and case when overdue |
| **G5-C** | Actual refund interoperability and settlement | only if G5-B shows the merchant is authorized and eligibility holds (OI-08); mandatory reason; claim -> provider -> outcome; refund checksum; `querydr` 91 never allows a second refund id; one provider command per claim |
| **G5-D** | Official VNPay SIT test cases | the cases listed in the VNPay SIT portal, executed by the Owner; sanitized results mapped to canonical TC ids; failures recorded, not hidden |

Operator-assisted scenario list (shared by the stages): 1 create a priced reservation and see VNPay only at checkout; 2 pay with a test card; 3 real IPN; 4 buyer cancels at VNPay (stays unresolved, never FAILED by absence); 5 close the tab after paying (IPN only); 6 stop the tunnel, pay, restart (recovery settles it); 7 buyer lookup / admin detail / provider events / case visibility; 8 refund with reason (only if OI-08 holds); 9 merchant contract checks (HMAC-SHA512 request/IPN, TmnCode, amount, checksums). Evidence is sanitized: no secrets, tokens, OTPs, card data or complete signed URLs.

Stop and roll back on: an exposed unrelated route, an unexplained signature failure, a production endpoint, duplicate payment, or inconsistent merchant configuration. Do not leave unresolved financial fixtures in the main dataset; record exact payment ids used.
