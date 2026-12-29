# Deferred work package DWP-EXT-PAY — external payment integration (registered, not started)

Registered by SCR-05-01. Owner: Project Owner (merchant) + Technical Lead (scope). Not implemented in BATCH-05.

## Trigger / reassessment
Reassess **before final release**, or earlier when the Owner provides working merchant credentials for any provider (VNPay terminal approved, or a provider with a self-service sandbox). A new provider (ZaloPay/MoMo/Stripe) is a new batch needing Technical Lead approval for scope, any V18 migration, and dependencies (see `docs/design/zalopay/`).

## Scope
| Item | Exit evidence |
|---|---|
| 1. Merchant approval | Provider confirms the terminal/account is approved; unsigned probe no longer returns an "unapproved" error (VNPay code 71) |
| 2. Actual Sandbox payment | Operator-driven payment (card/OTP by the Owner); IPN received; one COMPLETED, tickets issued exactly once (G5-A) |
| 3. IPN / webhook | Public route reachable through the restricted proxy or provider-recommended path; signature, amount, TMN checks; idempotent (OI-06) |
| 4. Query interoperability | Signed `querydr` response verified (OI-05, OI-08); no settlement from unsigned/ambiguous replies (G5-B) |
| 5. Refund interoperability | Resolve D-15 offline-usage rule first; then one approved Sandbox refund end to end; `refund-enabled` stays off until then (G5-C, F-09) |
| 6. Provider-specific security acceptance | Secret handling, TLS truststore, IP allow-list, replay, signature negative tests |
| 7. Production readiness | Production merchant, `VNPAY_PRODUCTION` refusing MOCK/forceOutcome, monitoring and alerting, runbook, rollback |
| 8. Official SIT cases (G5-D) | Owner-run VNPay SIT test cases, sanitized results to QA |

## Reactivation checklist
1. Re-run an unsigned probe; confirm not code 71/72.
2. Set `vnpay.initiation-enabled=true` and `recovery-enabled=true` only after steps 1–4 of the table; re-register IPN URL (new tunnel hostname).
3. Start the tunnel/proxy (`scripts/vnpay-ipn-proxy.mjs`), keep the routes restricted to GET `/api/payment/vnpay/ipn`.
4. Resolve the historical PENDING payment first (SCR-05-01 §5).
5. Re-run `VnpayGatewayTest`, `VnpayPaymentFlowIT`, `PaymentRecoveryIT`, `PaymentProviderRegistryIT`.

## Công việc hoãn bổ sung — DWP-TC-MAP (hoãn theo thông báo của người dùng; chờ Technical Lead xác nhận bằng văn bản)
Ánh xạ 131 test case đang ở `NO_PER_TC_EVIDENCE_NOT_CLAIMED` (`docs/qa/batch-05/tc-disposition-mock-scope.csv`) sang test tự động đã chạy (IT/unit) hoặc bổ sung test còn thiếu, rồi cập nhật `implementation-evidence.csv` và `test-execution-results.csv` chỉ khi có lần chạy thực. Không chuyển sang PASS nếu chưa thực thi. Thời điểm: lên lịch trong kế hoạch QA sau, trước bản phát hành cuối; không chặn BATCH-06.
