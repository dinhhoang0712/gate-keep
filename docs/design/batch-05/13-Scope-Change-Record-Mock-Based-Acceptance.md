# BATCH-05 — Scope Change Record SCR-05-01: mock-based final acceptance (2026-12-12)

Status: **APPROVED** by the Project Owner and the Technical Lead (directive "BATCH-05 — SCOPE ADJUSTMENT AND FINAL MOCK-BASED ACCEPTANCE").
Target acceptance status: `ACCEPTED_WITH_DEFERRED_DEPENDENCIES`, subject to the local scope below. This record does not rewrite the BA baseline, the canonical requirements (FR-PAY-01…10, AC-PAY, 188 test cases) or the traceability files; it only changes *what evidence is required for this batch* and records what is deferred.

## 1. Decision
External payment gateway integration is deferred. Development and Demo use MOCK (customer-facing, simulated) and server-controlled FREE. ZaloPay, MoMo, Stripe and other providers are **not** implemented now (design drafts only: `docs/design/zalopay/`). No further effort is spent on VNPay merchant approval in this batch.

## 2. Why (evidence, no secrets)
| Item | Fact |
|---|---|
| Blocker | The only controlled G5-A attempt (reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`, 120,000 VND) stopped at VNPay `Error.html` "Website này chưa được phê duyệt" before any card/OTP step. |
| Terminal approval | Unsigned probes: unknown TMN → `code=72`; configured TMN `CPQT9H9Q` → `code=71`. Reading: the terminal is recognised but not approved. This is an **inference**; VNPay never stated the reason. |
| Account | VNPAY ID / merchant portal login reports "Tài khoản không tồn tại" (phone and e-mail); re-registration reports "Email hoặc website đã được đăng ký". The 2025 terminal may not have been migrated (inference). |
| Query interoperability | `querydr` returned HTTP 200 `vnp_ResponseCode=99 "Unexpected error"` with two fields and **no secure hash**. The application correctly refuses to act on an unsigned reply (D-01). The cause (checksum scheme OI-05, merchant querydr enablement/IP whitelist OI-08, or terminal state) is **not established**. |
| Not a code defect | TLS truststore (Sectigo R46) was fixed (`docs/setup.md` §2b); URL parameters follow VNPay v2.1.0; no signature verification or TLS verification was ever bypassed. Details: `docs/qa/batch-05/g5a-first-attempt-evidence.md`. |

## 3. Deferred obligations (not PASS, not waived)
| Gate / obligation | State |
|---|---|
| G5-A first Sandbox payment (card + OTP) | DEFERRED — external merchant approval |
| G5-B querydr interoperability / OI-05 | DEFERRED |
| G5-C refund interoperability / OI-08 | DEFERRED; also D-15 offline-usage refinement must be resolved first (blocker before G5-C, not before mock acceptance) |
| G5-D official VNPay SIT test cases / OI-06 | DEFERRED |
| 9 Sandbox TCs (`acceptance_stage=SANDBOX_GATE`) | DEFERRED_EXTERNAL_DEPENDENCY |
Unexecuted VNPay assertions stay NOT_RUN; none is converted to PASS.

## 4. Revised BATCH-05 acceptance criteria (local)
1. Payment architecture preserved (provider registry, VNPay adapter, state machine, durable reconciliation, financial cases, provider event history, refund claim, V17 constraints, buyer/admin APIs, UI). No return to a mutually exclusive provider model; no VNPay code or historical VNPay record removed.
2. Runtime: new VNPay initiation disabled; MOCK customer checkout enabled for Development/Demo only; FREE unchanged; production MOCK/forceOutcome stay refused at startup (`PaymentCapabilities`); verified-email required.
3. Buyer-visible notice for MOCK: "Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật."; unavailable external methods are not offered.
4. The unresolved historical VNPay payment is preserved and visible (section 5).
5. Financial invariants re-verified by focused tests (see final report §7, §9).
6. Dataset v4.0 created through public APIs only (MOCK COMPLETED/FAILED, FREE, cancel, expiry), additive, manifest-driven.
7. Evidence reported honestly: Verified / Partially verified / Deferred external / Deferred isolated regression / No per-TC evidence.

## 5. Unresolved VNPay payment (disposition)
- Payment: provider `VNPAY`, environment `VNPAY_SANDBOX`, status `PENDING`, 120,000 VND (12,000,000 minor units), reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`, one ticket `RESERVED`. Not deleted, not forced FAILED, identity untouched, inventory not released (no authoritative evidence).
- Provider recovery is **suspended** (`ticketing.payment.vnpay.recovery-enabled=false`): the provider cannot currently give a signed answer, so scheduled `querydr` would only repeat a safe refusal and call a merchant not known to be approved. The obligation is not abandoned.
- Visibility: the admin payments page shows a warning banner while any VNPAY `PENDING` payment exists, the payment stays filterable by provider/status/reconciliation state, and its history remains in `payment_provider_events`/financial cases.
- Next action / recovery procedure: when a working merchant exists (or VNPay confirms the outcome), set `recovery-enabled=true`, restart the ticketing service, let the reconciliation job run `querydr`; settle only on an authoritative signed result (D-01). If VNPay confirms the transaction never completed, record the evidence through the admin case flow; do not edit the row by SQL.

## 6. Tunnel and proxy
Cloudflare Quick Tunnel and the restricted IPN proxy were stopped after verifying process identity (cloudflared bound to `127.0.0.1:8095`, `node scripts/vnpay-ipn-proxy.mjs`). Scripts and the restricted-route design (`scripts/vnpay-ipn-proxy.mjs`, `g5-connectivity-evidence.md`) are preserved. The old `*.trycloudflare.com` hostname is no longer usable; a new tunnel produces a new hostname and the IPN URL must be re-registered.

## 7. Configuration contract (verified against `PaymentCapabilities`)
`ticketing.payment.mock.enabled=true`, `ticketing.payment.mock.customer-checkout-enabled=true`, `ticketing.payment.vnpay.enabled=true` (beans for history/IPN/lookup remain), `…vnpay.initiation-enabled=false`, `…vnpay.recovery-enabled=false`, `…vnpay.refund-enabled=false`, `ticketing.payment.allow-force-outcome=false` (enabled only for the duration of the dataset run), `ticketing.require-verified-email=true`. Merchant values stay in the git-ignored `.env`.

## 8. Future external provider requirements
See `14-Deferred-External-Payment-Integration-WP.md`.

## 9. Cross-batch dependencies
BATCH-06 handoff and the D-15 / F-09 obligations are listed in `docs/qa/batch-05/final-report-vi.md` §29. BATCH-06 does not start before Technical Lead acceptance.

## 10. Ghi nhận bổ sung (2026-12-12)
Nguồn: thông báo của người dùng trong phiên; chưa có văn bản quyết định riêng của Technical Lead. Chấp nhận 131 TC chưa có chứng cứ riêng (ánh xạ hoãn: DWP-TC-MAP) và việc đình chỉ recovery VNPay cho payment PENDING lịch sử. Trạng thái: ACCEPTED_WITH_DEFERRED_DEPENDENCIES.
