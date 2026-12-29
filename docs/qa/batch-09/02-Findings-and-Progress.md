# BATCH-09 — Findings & Progress

| ID | Mức | Mô tả | Trạng thái |
|---|---|---|---|
| DEF-CPN-01 | TB | Coupon dùng được đúng tại `validUntil`; BA `[from,until)` | FIXED + test (không có RED) |
| DEF-WLT-01 | TB | Join waitlist > 10 vé vật lý trả 201 rồi kẹt; BA 400 | FIXED + test + xác nhận live |
| F-B09-04 | TB | Audit thiếu định danh coupon | **CLOSED (TL-approved delta)**: `metadata.coupon_id` (UUID) thêm vào allowlist của RESERVATION_CREATED và RESERVATION_EXPIRED_OR_CANCELLED; không thêm action; ticketing phát khi có coupon. Contract test 3/3 (77 tổng), IT 6/6, live Audit Service thật: có coupon → `coupon_id`; không coupon / sự kiện cũ → không có khóa; cancel lặp 1 sự kiện; 0 trùng event_id; 0 ingestion failure; 0 mã coupon thô |
| F-B09-05 | TB | `my/waitlist` thiếu eventName/offerExpiresAt | **CLOSED (TL-approved, additive)**: thêm `eventName` + `offerExpiresAt` (hạn hold thật, chỉ khi OFFERED và còn RESERVED); không có `position`; một truy vấn (IT chứng minh ≤2 statement cho 4 entry); authz/phân trang/thứ tự giữ nguyên. Frontend không phát triển thêm (BATCH-13); chỉ giữ việc gỡ "#1" giả |
| F-B09-06 | Thấp | Stack cô lập: listener thông báo `ticket-issued` lặp lỗi (không có mail sink) — thuộc BATCH-10, không ảnh hưởng nghiệp vụ | Ghi nhận |
| F-B09-07 | Thấp | `scripts/qa-isolated-stack.ps1` (B05) lỗi thời với topology PG mới; tạo nó dở rồi đã `down` (chỉ container gắn nhãn qa-b05) | Ghi nhận, không sửa |
| RISK-B09-01..03 | Thấp | settleOffers 1 giao dịch; leave() OFFERED đã lapse → CANCELLED; giveUp ghi message nội bộ vào failure_reason | OPEN |

| F-B09-08 | TB (tích hợp) | Cây làm việc chung đang có refactor BATCH-10 dở: `TicketEmailDeliveryAdapter` bị xóa nhưng `TicketEmailDeliveryIntegrationTest` và `TicketEmailKafkaIT` (test compile) chưa cập nhật nên `mvn test-compile` của `ticketing-platform` đang ĐỎ. IT của BATCH-09 được chạy trên **bản sao** cây (xóa thư mục test `notification`; chỉ ở bản sao, không đụng file B10) | B10 báo ĐÃ XỬ LÝ (test cũ xóa, TicketEmailKafkaIT viết lại, test-compile xanh) — BATCH-09 chưa tự xác minh; xác minh ở cổng tích hợp trên cây đã gộp. B10 dùng migration V27/V28, B09 không dùng migration nên không xung đột |

## Thay đổi file (bổ sung closure)
Shared: `audit-contract/.../payload-allowlist.json`, `ReservationCouponIdContractTest` (mới). Ticketing: `ReserveTicketApplicationService`, `CancelReservationApplicationService` (metadata coupon_id); `WaitlistRepositoryPort/Adapter`, `SpringDataWaitlistJpaRepository`, `WaitlistUseCase`, `WaitlistApplicationService`, `WaitlistController` (eventName/offerExpiresAt). Test: `Batch09WaitlistApiIT` (mới), `Batch09CouponBundleWaitlistIT` (mở rộng). Docs: `docs/api`, catalog doc 07.

## Thay đổi file (Phase 2)
Backend: `Coupon.java`, `WaitlistApplicationService.java`. Test: `PriceCalculatorTest`, `WaitlistApplicationServiceTest`, `WaitlistControllerVerifiedEmailTest` (mới), `Batch09CouponBundleWaitlistIT` (mới, dùng hook MOCK test-only như Wp1205AuditIT). Frontend: `MyTickets.jsx`, `playwright.batch09.config.mjs`, `tests/batch09-…live.spec.mjs`. Hạ tầng QA (file mới, không đổi base): `docker/qa/compose.b09.yml`, `scripts/qa-b09-live.ps1`. Dataset: `backend/ticketing-platform/scripts/seed-coupon-bundle-waitlist-dataset-v8.mjs`. Docs: `docs/api/ticketing-platform.md`.
Không đổi: migration, route/DTO, compose gốc, audit-contract, catalog audit.

## Quality gates
Coupon vượt lượt: PASS (INT_01). Bundle oversell/thiếu vé: PASS (R02_06, TC-BND-01). Waitlist cấp trùng: PASS (INT_03/07, R04_14, replay). Sai giá: PASS (tổng giá = total, dataset validate). Audit mất dữ liệu: Wp1205AuditIT 20/20. Evidence bắt buộc còn thiếu: hồi quy tích hợp đầy đủ; F-B09-04 mở. **Chưa nghiệm thu.**
