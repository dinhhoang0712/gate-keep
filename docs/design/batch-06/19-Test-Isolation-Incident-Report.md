# 19 — Báo cáo sự cố cô lập môi trường kiểm thử (F6-12, P0)

Trạng thái: **đã khắc phục và đã xác minh bằng chạy thật** (xem §5). Dọn dữ liệu lịch sử **chưa** được cấp phép và **chưa** thực hiện.

## 1. Hiện tượng
Bảng `voided_tickets` của DB dev chính tăng từ 274 → 326 (+52) trong ngày 2026-12-12 khi chạy các bài Integration Test của BATCH-06. Toàn bộ 326 dòng đều có lý do `transferred to another account`, không có dòng nào khớp một vé trong `tickets`.

## 2. Topology thực tế (quan sát, không suy đoán)
| Thành phần | Cổng | Ghi chú |
|---|---|---|
| Identity Service | 8087 | pid 3492 (khởi động 2026-12-11) — **không** phải Ticketing; đính chính nhận định sai trước đó |
| Ticketing Platform | 8091 | `mvnw spring-boot:run` (pid con 35408, khởi động 19:15 ngày 12/12), DB `localhost:5437/ticketing_platform`, Kafka `localhost:9092` |
| Kafka (Docker `broker`) | 9092 | dùng chung cho dev **và** cho bất kỳ test nào trỏ về `localhost:9092` |
| Postgres ticketing / identity | 5437 / 5436 | legacy split |
| Frontend | 5173 | Vite |

## 3. Nguyên nhân gốc (đã xác nhận bằng bằng chứng)
1. `backend/ticketing-platform/src/test/resources/application.properties` đặt mặc định `spring.kafka.bootstrap-servers=localhost:9092` — **chính là broker dev**. Chỉ các IT có Testcontainers Kafka (`@ServiceConnection`) mới ghi đè.
2. 11 lớp test `@SpringBootTest` không có Kafka container (liệt kê ở §4) vẫn chạy `OutboxRelayPublisher` theo lịch; `spring.kafka.listener.auto-startup=false` chỉ tắt **consumer**, không tắt **producer**. Các outbox row (`ticket-voided`, `ticket-issued`, `ticket-reserved`…) do test sinh ra được xuất bản **lên broker dev**.
3. Ticketing dev (8091) đang chạy các consumer group `ticketing-platform-catalog/checkin/notification`; `VoidedTicketCacheListener` tiêu thụ `ticket-voided` và upsert vào `voided_tickets` của **DB dev chính**.

Bằng chứng quan sát:
- Topic `ticket-voided` trên broker dev có đúng **326** bản ghi = 326 dòng `voided_tickets`; **52/52** `ticket_id` của các dòng mới (`voided_at ≥ 2026-12-12 13:00Z`) xuất hiện trong topic (đối chiếu bằng `kafka-console-consumer` đọc từ đầu).
- 52 dòng rơi vào 3 đợt theo thời gian: 13:50Z (22), 13:54Z (18), 14:04Z (12) — phù hợp về thời gian với các lần chạy IT trong phiên (lớp duy nhất vừa thực hiện chuyển nhượng vừa không có Kafka container là `CanonicalConcurrencyMatrixIT`, M4/M5); tôi chưa gắn từng đợt với đúng một lần chạy vì không ghi mốc giờ từng lần chạy.
- Các topic khác cũng bị nhiễm bởi test (số bản ghi từ 13:00Z): `ticket-reserved` 1176, `ticket-issued` 156, `payment-completed` 11, `payment-failed` 1, `waitlist-offered` 14. Chúng được consumer dev đọc nhưng **không làm đổi dữ liệu nghiệp vụ** của DB dev: md5 của 753 vé nền và 304 payment nền không đổi (`evidence/post-dataset-preservation.txt`). Email do consumer notification gửi đi vào bộ thu SMTP cục bộ (`dev-mail-capture`), không ra ngoài.

**Chưa chứng minh được**: nguồn gốc của 274 dòng ban đầu. Chúng cũng có bản ghi tương ứng trong topic, và cơ chế trên đã tồn tại từ khi `CanonicalConcurrencyMatrixIT` được thêm (BATCH-03), nên đây là *giả thuyết hợp lý*, không phải kết luận.

## 4. Lớp test bị ảnh hưởng
`CanonicalConcurrencyMatrixIT` (có chuyển nhượng → trực tiếp sinh `ticket-voided`), `CanonicalConcurrencyIT`, `CanonicalEventApiIT`, `CanonicalEventImageIT`, `CanonicalReservationApiIT`, `CanonicalUploadLimitIT`, `EventImageStorageIT`, `Batch04RateLimitIT`, `Batch04ItSupport` (hạ tầng), `CheckinRecordConcurrencyIT`, `TicketingPlatformApplicationTests` (H2 smoke).
Bằng chứng kiểm thử về **DB/Kafka nội bộ test** vẫn hợp lệ: các IT dùng PostgreSQL Testcontainers riêng, nên kết quả đạt/không đạt của chúng không phụ thuộc vào broker dev. Chỉ có **tác dụng phụ ra ngoài** (ô nhiễm dev) là lỗi; không có bằng chứng nào cần hủy vì lý do này. Mọi bằng chứng cuối cùng đều được chạy lại sau khi sửa.

## 5. Khắc phục và xác minh
- `src/test/resources/application.properties`: `spring.kafka.bootstrap-servers=localhost:1` (trơ, không phải dev), `max.block.ms=2000`. IT cần Kafka vẫn dùng Testcontainers `@ServiceConnection`/`DynamicPropertySource` (ghi đè).
- Chốt chặn hồi quy: `com.ticketing.support.TestInfrastructureIsolationGuard` (`@Component` trong test classpath) kiểm tra **endpoint hiệu lực** (`KafkaConnectionDetails`, `JdbcConnectionDetails`) khi context khởi động và **làm hỏng context** nếu trỏ về cổng dev (9092, 29092, 5432, 5436, 5437, 8086, 8087, 8091, 9000, 9001). Quy tắc thuần được kiểm bằng `InfrastructureIsolationTest` (2 test).
- Xác minh chạy thật (`evidence/isolation-snapshot.sh`, trước/sau): chạy lại đúng các IT từng gây nhiễm (`CanonicalConcurrencyMatrixIT` 6 test, `CanonicalReservationApiIT` 33 test, `InfrastructureIsolationTest`, smoke) → `isolation-before.txt` và `isolation-after.txt` **giống hệt**: các bảng, md5 và end-offset Kafka (`ticket-reserved` 11595, `ticket-issued` 1672, `ticket-voided` 326, `payment-completed` 378, `payment-failed` 42) không đổi.
- Không giải quyết bằng cách dừng consumer dev.

## 6. Dữ liệu lịch sử
326 dòng `voided_tickets` và 8 dòng `checkin_records` mồ côi được **giữ nguyên**. Đề xuất dọn (cần cấp phép riêng): xuất bản sao lưu → xác nhận không dòng nào tham chiếu vé thật → xóa theo danh sách id đã đối chiếu với topic. Không ảnh hưởng an toàn vào cổng hay tài chính hiện tại (id mồ côi không thể được nhận vào cổng). Đăng ký cho BATCH-12.

## Cập nhật đóng sự cố (lượt đóng assertion cuối)

* Hồi quy đầy đủ cuối (803 test, Testcontainers) chạy với ảnh chụp trước/sau **giống hệt** (`evidence/isolation-diff-final-closure.txt` rỗng); thanh toán VNPay bảo vệ không đổi.
* Phân loại Category A/B và bằng chứng messaging thật: `20-Kafka-Isolation-And-Messaging-Audit.md`.
* Danh sách định danh 274 + 52 dòng `voided_tickets` và 8 `checkin_records` mồ côi (kèm sha256, không dọn dẹp): `docs/qa/batch-06/evidence/anomalies/`. Không có dòng nào trong 326 khớp một vé hiện tại; không dòng nào có thể cho phép vào cổng. Nguồn gốc 274 dòng vẫn **chưa chứng minh**. Khắc phục có kiểm soát đăng ký cho BATCH-12 (XB-B06-ISO-01).
