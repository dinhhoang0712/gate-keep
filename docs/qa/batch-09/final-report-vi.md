# BATCH-09 — Báo cáo bàn giao (tiếng Việt)

**Trạng thái: READY_FOR_INTEGRATED_BACKEND_VERIFICATION.** Chưa nghiệm thu; chờ baseline BATCH-09 + BATCH-10 ổn định rồi chạy một cổng chất lượng tích hợp.

## Kết quả closure
- **F-B09-04 (audit coupon_id) — đóng.** Thêm `coupon_id` (UUID) vào metadata allowlist của `RESERVATION_CREATED` và `RESERVATION_EXPIRED_OR_CANCELLED`; không thêm action, không lưu mã thô, không sửa lịch sử. Contract test 77/77; IT trên PostgreSQL; kiểm tra live với Audit Service thật: có coupon → có `coupon_id`; không coupon và sự kiện cũ (dataset v8 trước thay đổi) → không có khóa nhưng vẫn hợp lệ; cancel lặp chỉ 1 sự kiện; 0 trùng event_id; 0 ingestion failure; 0 mã coupon thô.
- **F-B09-05 (my/waitlist) — đóng.** Thêm `eventName` và `offerExpiresAt` (hạn hold thật, chỉ khi OFFERED); không có `position`; authz/phân trang giữ nguyên; một truy vấn (≤2 statement cho 4 entry). docs/api đã cập nhật. Không phát triển thêm UI (chuyển BATCH-13).
- **Dataset v8:** S9 tự hết hạn đúng giờ server → EXPIRED; inventory trả lại, 1 outbox, audit WAITING→OFFERED→EXPIRED, không oversell. Evidence đã lưu; stack `qa-b09-live` đã gỡ bằng script của mình (Development và tài nguyên B10 không đụng).

## Lưu ý trung thực
- Test boundary coupon không có RED. Test "restart" dùng rollback giao dịch, **không tương đương** kill/restart tiến trình thật; Kafka redelivery thật của `waitlist-offered` sẽ kiểm tra ở cổng tích hợp với BATCH-10.
- **F-B09-08:** cây chung hiện đỏ ở test-compile do refactor notification dở của BATCH-10 (`TicketEmailDeliveryAdapter` bị xóa, `TicketEmailDeliveryIntegrationTest`/`TicketEmailKafkaIT` chưa cập nhật). IT BATCH-09 được chạy trên bản sao cây, không đụng file B10. Cổng tích hợp phải chạy trên cây đã gộp.
- Một lệnh build image đã khởi động trước chỉ thị Local-first nên chạy xong; sau đó không rebuild thêm. Image live có cả mã BATCH-10 dở (chỉ QA cô lập).
- Không chạy full reactor regression, không chạm Development, không migration (không V27), không bật VNPay/Force Outcome (hook MOCK chỉ trong IT test), không stage/commit/push.

## File chia sẻ đã đổi (thông báo SESSION-B10 trước khi sửa)
`audit-contract` allowlist + test, catalog doc 07, `docs/api/ticketing-platform.md`; ticketing: Reserve/Cancel (metadata), WaitlistController/UseCase/Service/Port/Adapter/JpaRepository.

## Việc còn lại cho cổng tích hợp
Hồi quy reactor một lần trên cây BATCH-09+10; Kafka redelivery `waitlist-offered`; crash/restart thật (Testcontainers); chạy lại audit-service module tests cùng allowlist mới.
