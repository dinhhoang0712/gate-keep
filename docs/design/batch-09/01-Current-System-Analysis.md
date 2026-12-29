# 01 — Current System Analysis & Requirement Traceability

Nguồn BA: `docs/ba/functional/CPN.md`, `WLT.md`, `TYP.md`; SRS FR-CPN-01..03, FR-WLT-01..03, FR-TYP-01; BRule-016; PD-01/02/03/07/08/11/16/18.

**Phát hiện nền tảng:** "Bundle" theo BA = `ticket_types.bundle_size` (1..20, đồng nhất một loại vé; V9). **Không có** bundle nhiều thành phần/nhiều ticket type. Prompt BATCH-09 nhắc "components, nhiều ticket type, lock ordering nhiều type" — không có trong BA ⇒ DEC-B09-01 (không tự thêm).

Nhãn: IMPLEMENTED_VERIFIED = có code + test thực thi PASS (kể cả lần chạy BATCH-09 này); IMPLEMENTED_UNVERIFIED = có code, chưa có test thực thi trong BATCH-09 / chỉ đọc code.

| FR / AC | Hành vi BA | Trạng thái | Code | Test (đã có) |
|---|---|---|---|---|
| FR-CPN-01 AC-01-01 tạo/list | code upper, active, redeemed 0 | IMPLEMENTED_VERIFIED | CouponApplicationService.createCoupon, CouponController | CouponApplicationServiceTest; Batch04ApiMatrixIT |
| AC-CPN-01-02 trùng/PERCENT101/type event khác | 409/400, không tạo | IMPLEMENTED_VERIFIED (type event khác → 404 "như không tồn tại": chấp nhận là không tạo, ghi DEC-B09-05) | idem | CanonicalEventApiIT TC_REG_07 |
| AC-CPN-01-03 cùng code khác event | cho phép, không dùng chéo | IMPLEMENTED_VERIFIED | uq(event_id,code) | Batch04ApiMatrixIT |
| **Cửa sổ hiệu lực [from,until)** (CPN-01) | until loại trừ | **DEFECTIVE → FIXED (DEF-CPN-01)** | Coupon.assertUsableFor | PriceCalculatorTest.couponWindowIsHalfOpenAtBothBoundaries |
| FR-CPN-02 bật/tắt | chỉ ảnh hưởng reserve mới; B sửa coupon A → 404 | IMPLEMENTED_VERIFIED | setActive | CouponApplicationServiceTest; QTE_13 |
| FR-CPN-03 AC-01 chia 3334+3334+3333 | integer allocation | IMPLEMENTED_VERIFIED | PriceCalculator | PriceCalculatorQaTest PRC_02 |
| AC-03-02 hết lượt/sai type → 400, không đổi counter | | IMPLEMENTED_VERIFIED | Coupon.assertUsableFor | R01_26..28 |
| **AC-03-03 max=1, 2 buyer đồng thời** | ≤1 redemption (PostgreSQL thật) | IMPLEMENTED_VERIFIED | findByEventIdAndCodeForUpdate | Batch04ConcurrencyMatrixIT INT_01 (chạy lại 12/2026: PASS) |
| AC-03-04 cancel lặp restore đúng 1 lần | | IMPLEMENTED_VERIFIED | CancelReservationApplicationService | R05_22; TC_RES_05_01; TC_RES_03_03 |
| AC-03-05 refund sau issuance không restore | | IMPLEMENTED_UNVERIFIED (cancel chỉ chạm vé RESERVED ⇒ đúng theo code; chưa có test riêng "refund ISSUED ⇒ redeemed_count giữ nguyên") | idem | GAP-B09-01 |
| FR-TYP-01 / BRule-016 bundle 1..20, ticketCount = qty × bundle | | IMPLEMENTED_VERIFIED | TicketTypeApplicationService, V9 CHECK | TC_TYP_01_S5; TC_RES_01_01; R02_06 (60 buyer bundle không vượt quota) |
| Bundle: cấp đủ vé, giá = tổng thanh toán | | IMPLEMENTED_VERIFIED | Batch06MessagingIT TC_TKT_01_S6; LifecycleIT (bundle 100%-discount) |
| Bundle: lock ordering | Event(S) → ticket type (1 type/reserve) → coupon | IMPLEMENTED_VERIFIED (1 type/giao dịch ⇒ không có cặp lock type–type ⇒ không deadlock theo thiết kế) | ReserveTicketApplicationService; support/LockOrderProbe (Batch04/06 ITs) |
| FR-WLT-01 AC-01-01/02 join, trùng, còn vé | 409 | IMPLEMENTED_VERIFIED | WaitlistApplicationService.join | WaitlistApplicationServiceTest; R01_21..24 |
| **AC-WLT-01-03 quantity×bundle > 10 → 400** | | **DEFECTIVE → FIXED (DEF-WLT-01)** | join | WaitlistApplicationServiceTest (2 test mới) |
| AC-WLT-01-03 live cap 5 → 409 | | IMPLEMENTED_VERIFIED | countActiveByOwner | WaitlistApplicationServiceTest |
| AC-WLT-01-04 chưa verify email → 403 | | IMPLEMENTED_UNVERIFIED (controller `requireVerifiedEmail`; chưa test riêng ở BATCH-09) | WaitlistController | GAP-B09-02 |
| FR-WLT-02 leave WAITING/OFFERED/CONVERTED/wrong owner | | IMPLEMENTED_VERIFIED | leave() | WaitlistApplicationServiceTest; R05_24; Wp1205AuditIT |
| AC-WLT-02-03 OFFERED + payment PENDING → 409 | | IMPLEMENTED_VERIFIED (PROTECTED → WaitlistException) | leave() | WaitlistApplicationServiceTest (nhánh PROTECTED); R05_24 (decline thường) |
| FR-WLT-03 first-fitting, TTL 10', hết hạn→EXPIRED, paid→CONVERTED | | IMPLEMENTED_VERIFIED | WaitlistPromotionService/Job | R03_05; LifecycleIT; WaitlistPromotionServiceTest |
| AC-WLT-03-03 hai job đồng thời | 1 offer/entry, không oversell | IMPLEMENTED_VERIFIED | `FOR UPDATE SKIP LOCKED` | INT_03, INT_07, R04_14 (PASS) |
| Direct reserve không chen ngang | | IMPLEMENTED_VERIFIED | sumWaitingQuantityFitting | R01_21/23/24; TC_RES_01_09 |
| Kafka redelivery / restart giữa phân bổ | | PARTIALLY_VERIFIED: offer + entry cùng 1 transaction (restart ⇒ rollback sạch); outbox `waitlist-offered` at-least-once, consumer idempotency thuộc BATCH-10 | promote() | GAP-B09-03 (chưa có test kill-restart) |
| Audit | COUPON_CREATED/UPDATED (không chứa code), WAITLIST_ENTRY_CHANGED, RESERVATION_* | IMPLEMENTED_VERIFIED | AuditPort | Wp1205AuditIT; Batch04 audit asserts |
| Web: organizer coupon, buyer quote/coupon, waitlist, bundle badge | | IMPLEMENTED_UNVERIFIED trong BATCH-09 (không chạy lint/unit/Playwright) | EventDetail.jsx, MyTickets.jsx, ManagementTabs.jsx | NOT_EXECUTED |
| Coupon theo từng user, cộng dồn coupon, percent+fixed kết hợp | | **Không có trong BA** — không triển khai | — | DEC-B09-02/03 |
| Dataset v8 | | MISSING | — | DEFERRED (DEC-B09-06) |

## Source coverage
Đã đọc: toàn bộ Coupon/Reserve/Cancel/Expiry/Waitlist (application, domain, persistence, scheduling, web), V9/V10, GlobalExceptionHandler (mapping lỗi), BA CPN/WLT/TYP/BRule/PD, catalog audit (AE-CAT-002/003/007), Dev Flyway + counts, danh sách test. **Chưa đọc kỹ:** frontend chi tiết, dataset seeder v5–v7, EventDetail waitlist UX, ExpireReservationsJob.

## Cập nhật closure (2026-12-17)
| FR / AC | Trạng thái nay | Test thực thi |
|---|---|---|
| AC-CPN-03-05 refund sau issuance không restore | IMPLEMENTED_VERIFIED | Batch09…IT.aRefundAfterIssuance… |
| AC-CPN-03-04 cancel/expiry/payment-failure restore 1 lần | IMPLEMENTED_VERIFIED | Batch09…IT (expiry, failed payment) |
| AC-WLT-01-04 / 02-06 verified email | IMPLEMENTED_VERIFIED | WaitlistControllerVerifiedEmailTest |
| FR-WLT-02 GET my list (eventName, offerExpiresAt) | IMPLEMENTED_VERIFIED (additive) | Batch09WaitlistApiIT |
| FR-WLT-03 hết hạn offer | IMPLEMENTED_VERIFIED | IT + S9 live |
| Truy vết coupon qua audit | IMPLEMENTED_VERIFIED | ReservationCouponIdContractTest, IT, live Audit Service |
| Crash/restart thật, Kafka redelivery thật | DEFERRED (cổng tích hợp với B10) | — |
