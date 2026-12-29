# BA-15 — UAT plan and execution pack

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Status: all scenarios **NOT_RUN**. Use synthetic fixtures and mock/sandbox payment only; native device exercise separate. Role-play by team is labelled as such.

| ID | Actor | Scenario | Expected | Trace |
| --- | --- | --- | --- | --- |
| UAT-01 | Buyer | register/verify/login → find/quote/reserve → mock success → ticket | correct ownership/price, one issued QR, email status | UC-01,10 / CT-01 |
| UAT-02 | Buyers A/B | barrier compete last ticket and cap across types | only eligible requests succeed, no oversell/cap breach | CT-01,02 |
| UAT-03 | Buyer/Admin | duplicate pay, IPN/sync race, timeout, late success | single payment, pending clear, late refund obligation, no false issue | CT-03,09 |
| UAT-04 | Organizer | draft, type, category/banner/schedule, publish/edit, cancel | draft hidden; correct sale boundaries; no new rights after cancel; obligations tracked | UC-02,12 |
| UAT-05 | Staff | valid/duplicate/multi-entry/altered QR; revoked device | distinct outcomes, audit, exact max entries | CT-04,11,12 |
| UAT-06 | Staff | one designated offline device, restart/sync; non-designated device and replacement handover; after-window conflict | only designated prepared device can issue PROVISIONAL; replacement remains online-only until prior authority cessation is confirmed; no lost queue | CT-05 |
| UAT-07 | Organizer/Admin | cross-owner API/CSV and stale JWT; last admin guard | no leak/mutation; current authority; no lock last admin | CT-06 |
| UAT-08 | Buyer | transfer eligible unused, scan old/new; concurrent scan | old rejected, new eligible, quota unchanged | CT-10 |
| UAT-09 | Organizer/Buyer | coupon max1 simultaneous; bundle rounding; cancel hold | at most one redemption, exact sums and release once | FR-CPN-03,RES-05 |
| UAT-10 | Buyer | waitlist first entry large, next fits; offer, decline/expire/payment | first-fitting, cap and priority, actual hold; pending protected | UC-07 |
| UAT-11 | Organizer | guest batch two with quota1 then quota2 fixture | no partial on failure; two GUEST and no QR response on success | FR-GST-01 |
| UAT-12 | Admin | refund eligibility 24h boundary, used case, timeout and full confirm | no early REFUNDED, no repeat external send; rights blocked; correct amount | FR-PAY-07,10 |
| UAT-13 | Buyer/System | SMTP failure and Kafka interruption after payment | rights preserved, recovery once, visible pending, email retry | CT-07,08 |
| UAT-14 | Organizer | report/analytics days/timezones and CSV malicious formula text | correct inventory and verified money, safe CSV, zero-fill | FR-RPT-01..05 |
| UAT-15 | Buyer | voluntary cancel vs payment create simultaneous | cancel or protected payment wins, no lost money/quota | FR-RES-05 |
| UAT-16 | Organizer/Admin | cancel event with unpaid, pending, issued paid, guest | release unpaid, reconcile pending, block entry, obligations and notification | FR-EVT-10,NTF-02 |
| UAT-17 | Staff | same UUID replay same device then different device/payload and revoked key | same result, no duplicate, conflict no leak, revoked reject | FR-CHK-09 |
| UAT-18 (DEFERRED, CR-SCOPE-001) | Native Android/iOS user | camera permissions, local queue restart, VNPay browser resume, secure session and CSV share | capability same as Web, no browser-only evidence counted | PD-09 |
| UAT-19 | Dev/QA | run load workload and daily backup restore in disposable stack | NFR-11/12 targets measured, no hidden skipped run | CT-13,14 |
| UAT-20 | Admin/User | password reset locked account, verify token expiry, role update with stale access | new session correct, old refresh invalid, protected changes denied | FR-IDN-02..12 |
| UAT-21 | Unverified user | login/recovery/profile/logout and attempt reserve, waitlist, new payment | login allowed with false claim; protected new commerce actions denied; existing obligation resolution remains available | FR-IDN-02,04,06,RES-01,PAY-01 |
| UAT-22 | Admin/Operations | unresolved collection at 5m, late callback after 30m and 24h, provider unknown, disposition | durable alert/queue; verified callback deduplicated; no timeout-driven terminal financial status; evidence recorded | FR-PAY-06,10 |
| UAT-23 | Admin/Organizer | designate one offline device, lose network, attempt second device and replacement before/after controlled cessation | no second offline authority; local results remain provisional; no physical uniqueness promise during partition | FR-CHK-01,06,07 |
| UAT-24 | Buyer/Organizer | bundle remainder allocation, coupon race, cancel eligible hold repeatedly, refund issued ticket | exact integer sum; at most one redemption; restore exactly once only for eligible unissued hold | FR-CPN-03,TYP-01 |
| UAT-25 | Buyer/Organizer/Admin | reservation precedence with invalid JWT, unverified/out-of-window, cap, quota, waitlist, coupon | deterministic statuses in decision table; every rejected attempt has zero mutation | FR-RES-01 |
| UAT-28 | Admin/User | tra cứu, xem chi tiết, xuất, thử bằng tài khoản không phải ADMIN, phát lại bản ghi thiếu | đúng quyền; lượt đọc và xuất được ghi; không sửa bằng chứng | UC-13 / FR-AUD-01..05 |
| UAT-29 | Organizer/Staff | xem lịch sử quét theo vai, thử event của người khác và thiết bị thu hồi | đúng phạm vi; 404/401 | FR-CHK-10 |
| UAT-30 | Organizer | xem trạng thái thông báo khi SMTP lỗi rồi phục hồi | trạng thái cập nhật; người nhận được che | FR-NTF-03 |

## Execution record
| Field | Value |
|---|---|
| UAT ID / AC IDs | fill when executed |
| Tester / role / date | NOT_RUN |
| Build SHA / environment / config | NOT_RUN |
| Synthetic fixture IDs | NOT_RUN |
| Actual result + evidence path | NOT_RUN |
| Verdict | NOT_RUN / PASS / FAIL / BLOCKED |
| Defect / PR link | none until observed |
| Follow-up verification | not executed |

Gate: all in-scope FRs verified at applicable layers, critical test protocols and NFR evidence recorded, no unresolved critical defect. Missing external provider credentials/native device is BLOCKED, not PASS. No test run is required to call the BA policy decisions complete; implementation acceptance remains separate.


### CR-IDN-001/002 targeted UAT additions (planned, NOT_RUN)
| ID | Actor | Scenario | Expected | Trace |
| --- | --- | --- | --- | --- |
| UAT-26 | Final ADMIN / attacker | Five consecutive wrong password attempts, repeat during throttle, retry at expiry, then reset | ADMIN stays ACTIVE; 429 Retry-After is fixed and not extended; no new tokens or attacker-triggered session revocation; expiry/reset clears the failure window | FR-IDN-02; AC-IDN-02-06..09 |
| UAT-27 | Guest / USER | Register with ASCII, multibyte, supplementary, composed/decomposed, 8/128/129-code-point passwords and trimmed fullName boundaries | Server and clients agree; exact password preserved; invalid values cause no account/outbox mutation | FR-IDN-01; AC-IDN-01-04..07 |
