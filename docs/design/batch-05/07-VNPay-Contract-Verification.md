# BATCH-05 — Official VNPay contract verification (read 2026-12-12)

No provider call was made; only public documentation pages were read. Pages were fetched through a web-fetch helper; where the fetch tool returned only a model-extracted summary of a page tail, the point is marked **LOW** confidence. Nothing here was invented; "not stated" means the page is silent. Documentation shows **no revision date**; footers read 2018/2022; `vnp_Version=2.1.0` is "current" on every page read.

## 1. Sources and evidence limits
| Page | Result | Confidence |
|---|---|---|
| `https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html` | HTTP 200; first ~40k of ~67k characters verbatim (parameter table, samples, IPN section); remainder summarized only | verbatim part HIGH; return-URL and test-card sections LOW |
| `https://sandbox.vnpayment.vn/apis/docs/chuyen-doi-thuat-toan/changeTypeHash.html` | HTTP 200; first ~40k of ~68k verbatim | migration notice HIGH; remainder LOW |
| `https://sandbox.vnpayment.vn/apis/docs/truy-van-hoan-tien/querydr&refund.html` | HTTP 200, read in full | HIGH |
| `https://sandbox.vnpayment.vn/apis/docs/bang-ma-loi/` | HTTP 200, read in full | HIGH |
| `https://sandbox.vnpayment.vn/apis/vnpay-demo/` | HTTP 200, read in full (public sandbox test data) | HIGH |
| `https://sandbox.vnpayment.vn/apis/docs/loai-hang-hoa/` | HTTP 200, read in full (goods codes) | HIGH |
| `https://sandbox.vnpayment.vn/apis/docs/` (index) and `.../huong-dan-tich-hop/` | 403 / 404 | not read |

## 2. Verified facts versus the implementation
| Topic | Official statement | Implementation (`VnpayGateway`, `VnpaySigner`) | Result |
|---|---|---|---|
| Pay endpoint/method | `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html`, GET | same default URL | match |
| Required pay params | version, command, TmnCode, Amount, CreateDate, CurrCode, IpAddr, Locale, OrderInfo, OrderType, ReturnUrl, ExpireDate, TxnRef, SecureHash | all sent | match |
| `vnp_Amount` | numeric 1..12 digits, VND x 100, no decimals | `amountCents` (= VND x 100) sent as-is; IPN regex `\d{1,12}` | match; **ceiling is only checked on IPN, not at quote time (F-14)** |
| Dates | `yyyyMMddHHmmss`, GMT+7 for CreateDate and ExpireDate | `Asia/Ho_Chi_Minh` formatter | match |
| `vnp_TxnRef` | 1..100 alphanumeric, not repeated within the day; scope (per TmnCode or global) not stated | 32-char UUID without dashes | match |
| `vnp_OrderInfo` | 1..255, unaccented Vietnamese, no special characters | "Thanh toan ve <txnRef>" | match |
| `vnp_OrderType` | category code from the goods list; the sample default `other` is **not in the published table** | default `other` (configurable `VNPAY_ORDER_TYPE`) | **discrepancy to verify at Level 3** (a ticket/event code from the table may be safer) |
| Pay/IPN/return signature | HMAC-SHA512 over parameters sorted ascending by name, `vnp_SecureHash` excluded; 2.1.0 does not send `vnp_SecureHashType`; PHP sample URL-encodes keys and values, the Node sample uses no encoding, the Java sample hashes raw names with encoded values | sorted, URL-encoded name=value joined by `&`, empty skipped, HMAC-SHA512 hex, constant-time compare | **sample-code inconsistency**; behavior is correct for the PHP/Java style; must be proven by Level 3 |
| IPN transport | GET, server-to-server, **IPN URL needs SSL**, verify checksum first | GET `/api/payment/vnpay/ipn`, signature first | match; SSL is an exposure requirement (see `08`) |
| IPN response | JSON `RspCode`/`Message`; codes from the sample: 00 confirm success, 01 order not found, 02 already confirmed, 04 invalid amount, 97 invalid signature, 99 unknown error (the page says the sample is a reference, not a complete table) | 00/01/02/04/97 | match |
| IPN retry | RspCode 00 or 02 stops; 01, 04, 97, 99 or timeout retry; max **10** calls, **5 min** apart | n/a | informs reconciliation: a missing IPN is not final |
| Success predicate | `vnp_TransactionStatus == 00` (pay page: "other than 00 = not successful at VNPAY"); the IPN samples disagree: one uses `&&` of ResponseCode and TransactionStatus, the other `||` | requires both `00` | conservative for success; mixed combinations are now **unresolved**, not failure (`02` section 5.1) |
| `vnp_TmnCode` in IPN | listed as required; no instruction to validate it | not validated | add check (F-07, defense in depth) |
| Return URL | (LOW) display and checksum only, "does not update the transaction result here" | Web ignores `vnp_ResponseCode`, calls backend sync | consistent; return parameter table not read verbatim |
| querydr/refund endpoint | `.../merchant_webapi/api/transaction`, POST JSON | same default | match |
| querydr request/response field order for the pipe checksum | request: RequestId\|Version\|Command\|TmnCode\|TxnRef\|TransactionDate\|CreateDate\|IpAddr\|OrderInfo; response: ResponseId\|Command\|ResponseCode\|Message\|TmnCode\|TxnRef\|Amount\|BankCode\|PayDate\|TransactionNo\|TransactionType\|TransactionStatus\|OrderInfo\|PromotionCode\|PromotionAmount | identical lists | match (the page formula has a typo "+" before BankCode) |
| refund request/response field order | per `querydr&refund.html` | identical lists | match |
| **Checksum algorithm for querydr/refund** | the pages name `hashWithSecureType(secretKey, data)` but **no page read defines it**; `vnp_SecureHashType` is absent from the querydr/refund tables; algorithm **not stated** | HMAC-SHA512 over the pipe string | **UNVERIFIED (OI-05)**: a wrong choice yields code 97 from VNPay; must be proven by a Sandbox call. Do not freeze the transition table's query branches as "verified" before then |
| Transaction status codes | 00 success; 01 not completed; 02 error; **04 reversal: customer debited at the bank but not successful at VNPay**; 05 VNPay processing refund; 06 refund sent to bank; **07 suspected fraud**; 09 refund rejected | 02/04/07 -> FAILED; 01 -> PENDING; others -> exception | **04 and 07 must not be FAILED (F-05)**; 05/06/09 are refund-transaction statuses |
| Response codes | 00 success; **07 "money debited, transaction suspected"**; 09, 10, 11 (**payment window expired**), 12, 13, 24 (customer cancelled), 51, 65, 75, 79, 99 | only 00 | classification table in `02` section 5.1 uses these; the definitive-failure allowlist is a proposal (OI-01) |
| querydr API codes | 00 ok; 02 invalid merchant; 03 bad format; **91 transaction not found**; 94 duplicate request in the API window (5 min stated only on the codes page); 97 invalid checksum; 99 other | 91 -> NOT_FOUND; others -> exception | what an expired or never-started order returns (91 versus a record with status 01) is **not stated** -> D-01 treats 91/01 after expiry as unresolved |
| Refund | type 02 full / 03 partial; amount <= original; `vnp_RequestId` unique per day; `vnp_CreateBy` required; time window for refunds **not stated** | type 02, amount x100, request id from `refund_request_id`, `vnp_CreateBy` = admin e-mail | match; sends the admin's e-mail to the provider (consider an opaque admin id) |
| Refund response codes | the two pages **contradict**: code 02 = invalid TmnCode (refund page) vs total refund greater than original (codes page); 94 = already submitted/being processed vs duplicate within 5 minutes; 95 original failed at VNPay (same on both); codes 04, 13, 93, 98 only on the codes page | rejects on 91, 95, 00+09 | **91 must not reject (F-09)**; 02/94/98 are treated as ambiguous |
| Querying a refund | not stated explicitly; the querydr response schema carries `vnp_TransactionType` (01/02/03) | `lookupRefund` uses querydr with type 02 | plausible, **unproven** (OI-08, Level 3) |
| Amount limits | only the 12-digit `vnp_Amount`; no minimum or per-transaction limit stated; the bank-side daily limit appears as response code 65 | no minimum, no quote-time ceiling | D-14: enforce the 12-digit ceiling at eligibility; do not invent other limits |
| Expiry | `vnp_ExpireDate` format only; no min/max window stated; sample uses +15 min | `min(reservation hold, now+15 min)` | match |
| Sandbox test data (public) | NCB card 9704198526191432198, holder NGUYEN VAN A, issue 07/15, OTP 123456 = success; other NCB cards for insufficient balance (9704195798459170488), not activated, locked, expired; international cards and NAPAS groups listed on the demo page | `docs/setup.md` quotes the NCB success card | consistent; for the operator at Level 3 only |
| Merchant-side setup | register IPN URL with VNPay (send it after setup); IP whitelisting for querydr/refund **not stated** | n/a | Project Owner actions in `08` |

## 3. Provider-contract discrepancies and unresolved limitations (carried into the risk list)
1. **Querydr/refund checksum algorithm unverified** (OI-05).
2. **Success predicate in the official IPN samples is inconsistent** (`&&` vs `||`) -> mixed codes are unresolved.
3. **404/403 documentation gaps:** the integration guide and index pages could not be read.
4. **Refund response-code tables contradict each other** (02, 94) -> treated as ambiguous.
5. **`vnp_OrderType=other` is not in the published goods table.**
6. **Not stated:** the querydr result for an expired or never-started order; refund time window; whether refunds are queryable; minimum amount; IP whitelist; TxnRef uniqueness scope.
7. No documentation page states how to simulate failure, timeout or duplicate IPN in the Sandbox; those scenarios belong to Level 2 (simulator), not Level 3.

## 4. Consequence for the transition matrix
The matrix in `02` is deliberately conservative: only a signed 00/00 success and the proposed definitive-failure allowlist change payment status; everything ambiguous stays protected with a durable case. It is **not frozen** until OI-01 (allowlist approval) and OI-05 (checksum proof) are closed.
