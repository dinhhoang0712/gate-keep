# BATCH-06 — Kiểm toán cô lập Kafka/PostgreSQL và bằng chứng messaging thật

Trạng thái: bằng chứng thực thi, không phải quyết định chấp nhận. Tài liệu bổ sung cho `19-Test-Isolation-Incident-Report.md`.

## 1. Hai loại kiểm thử

| Loại | Hạ tầng Kafka | Được phép chứng minh | Không được dùng để chứng minh |
|---|---|---|---|
| **A** – unit / slice / DB | Kafka *inert* (`spring.kafka.bootstrap-servers=localhost:1`, `TestInfrastructureIsolationGuard` làm hỏng context nếu endpoint hiệu dụng là cổng dev) hoặc mock | Logic nghiệp vụ, ràng buộc DB, khóa, HTTP contract | Xuất bản outbox, producer/consumer, giao trùng, retry, serialization, idempotency qua broker, hồi phục messaging |
| **B** – messaging | Kafka thật, cô lập bằng Testcontainers (broker + PostgreSQL riêng cho từng lớp IT) | Mọi khẳng định messaging bắt buộc | — |

Cô lập không dựa vào consumer-group duy nhất: endpoint runtime thực tế được kiểm tra bằng guard khởi động (JDBC và Kafka đều bị từ chối nếu trỏ cổng dev 5436/5437/9092) và bằng ảnh chụp trước/sau (xem §4).

## 2. Phân loại các lớp IT (Category B = có container Kafka thật)

Category B: `Batch06LifecycleIT`, `Batch06MessagingIT` (mới), `Batch06ClosureIT` (mới), `CanonicalLateIpnIT`, `LifecycleIT`, `ReservationPaymentFlowIT`, `VnpayPaymentFlowIT`, `PaymentRecoveryIT`, `TicketEmailKafkaIT`, `EventLifecyclePostgresIT`.

Category A (Kafka inert): các `@SpringBootTest` còn lại không có container Kafka (ví dụ `CheckinRecordConcurrencyIT`, các lớp `Canonical*` không nêu ở trên, `MigrationV18LineageIT`) và mọi unit/slice test.

## 3. Bằng chứng trước đây có bị làm mất hiệu lực không?

* Các khẳng định "giao trùng" cũ ở `Batch04ClosureIT` INT_13/INT_14 gọi use case hai lần trực tiếp — đó là bằng chứng mức A, **không** phải bằng chứng broker. Chúng không còn được dùng cho FR-TKT-01/02.
* Được thay bằng `Batch06MessagingIT` (5/5 PASS, broker thật + PostgreSQL thật):
  * `TC_TKT_01_S4_TC_QR_05` — payment-completed giao hai lần qua broker: vé, QR, bộ đếm, outbox không đổi; signer không được gọi lại.
  * `TC_TKT_01_S5_TC_QR_06` — signer lỗi ở vé thứ hai: không có vé ISSUED một phần, bộ đếm không đổi; retry của broker cấp đủ.
  * `TC_CR_03_TC_TKT_08_03` — dừng consumer, thanh toán, khởi động lại consumer đồng thời với 4 lời gọi `confirmReservation` đua nhau: đúng một lần.
  * `TC_TKT_02_02` — payment-failed cũ sau COMPLETED không hủy/giải phóng gì.
  * `TC_TKT_01_S6` — bundle 3×2 vé, giá 1.000.001: 6 vé, tổng `price_cents` = số tiền thanh toán = tổng đặt chỗ, chênh lệch phân bổ ≤ 1.
* `Batch06ClosureIT` (13/13) dùng broker thật cho hủy sự kiện, replay chuyển nhượng, thăm dò thứ tự khóa.
* Các khẳng định "admission invalidation events" và "cancellation propagation" vẫn được `Batch06LifecycleIT` (Category B) bảo chứng.

## 4. Ảnh chụp cô lập (`docs/qa/batch-06/evidence/isolation-snapshot.sh`, chỉ đọc)

* Trước toàn bộ hồi quy cuối: `isolation-before-final-closure-regression.txt`.
* Sau hồi quy: `isolation-after-final-closure-regression.txt` và `isolation-diff-final-closure.txt`.
* Chênh lệch giữa ảnh chụp `after-final-regression-2` và ảnh chụp trước hồi quy cuối được giải thích hoàn toàn bởi các fixture QA live (14 sự kiện `QA-B06-LIVE *`, 29 vé, +14 dòng `voided_tickets` hợp lệ gắn vé thật); 326 dòng bất thường không đổi (manifest băm trong `evidence/anomalies/manifest.txt`).
* Thanh toán VNPay được bảo vệ `d6344a95-…`: không đổi (`protected-payment-before-final-closure.txt`, `protected-payment-after-final-closure.txt`).

## 5. Giới hạn trung thực

* Kafka thật ở đây là broker Testcontainers; không có tuyên bố về interop với nhà cung cấp thanh toán ngoài.
* Không tắt messaging production; cấu hình inert chỉ nằm trong `src/test/resources`.
