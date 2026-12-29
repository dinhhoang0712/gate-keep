# BATCH-12 — Báo cáo hợp nhất WP12-04/WP12-05 và WP12-06 (Kafka ingestion)

Trạng thái: **chờ checkpoint điều phối tiếp theo**. Chưa stage, commit, tag hay push. Không chạy migration nào lên Development dùng chung.

## 1. Phạm vi đã thực hiện
1. **Thư viện hợp đồng dùng chung** `backend/audit-contract` (module Maven nội bộ): canonical JSON, fingerprint, schema, allowlist payload gộp (59 action), catalog, `PartitionKeys`, enum outcome/actor, golden vectors. Mã trùng lặp ở Identity, Ticketing, audit-service đã bị xóa; file delta allowlist của Ticketing đã gộp vào allowlist trung tâm. Build tái lập từ clean checkout bằng aggregator `backend/pom.xml`: `.\mvnw.cmd -pl <service> -am verify` (đã cập nhật AGENTS.md).
2. **Catalog**: thêm AE-IDN-011 `EMAIL_VERIFICATION_REQUESTED`, AE-IDN-012 `TOKEN_REFRESHED`; `USER_REGISTERED`, `PASSWORD_RESET_REQUESTED` cho phép DENIED; `RESERVATION_CREATED` thành MANDATORY; **`EVENT_CREATED` cho phép DENIED** (cần TL xác nhận, vì là thay đổi hợp đồng dùng chung). Bảng phân loại 59 action: `docs/qa/centralized-audit/phase06/catalog-coverage-classification.csv`.
3. **Ngữ nghĩa giao dịch**: SUCCESS ghi trong giao dịch nghiệp vụ (MANDATORY); DENIED/FAILURE ghi sau khi giao dịch ngoài kết thúc, PROPAGATION_REQUIRED có guard từ chối khi đang có giao dịch (Identity đã đổi từ REQUIRES_NEW).
4. **Khóa partition Kafka**: `resourceType|percentEncode(resourceId)`, dự phòng `eventId`; cả hai relay dùng `PartitionKeys`. Không có tuyên bố thứ tự commit toàn cục.
5. **Mục nguồn còn tồn đọng**:
   - Identity: DENIED cho register / forgot / resend / refresh, rate-limit, 403 admin (`IdentityRefusalAuditor`, `AnonymousDenialBudget` theo từng action, chỉ cho SUPPLEMENTARY).
   - Ticketing: `RESERVATION_CREATED` DENIED (`EMAIL_NOT_VERIFIED`, `ACTIVE_RESERVATION_LIMIT`, …); `AccessDeniedAuditor` ghi HTTP 403 cho 13 route ghi dữ liệu, không đổi quyết định 403, lỗi audit chỉ đếm và log; `PAYMENT_REFUND_REQUESTED` DENIED.
   - `DEVICE_AUTHENTICATED`: hoãn có chủ đích (supplementary, không có bằng chứng nghiệp vụ mới). `ADMISSION_IDEMPOTENT_REPLAY`: loại trừ có lý do (replay không tạo sự thật mới; quét trùng độc lập là `ADMISSION_DUPLICATE`, MANDATORY, đã có). JSON `/report` chỉ đọc: không audit.
   - BATCH-08 giữ nguyên đóng băng; VNPay vẫn tắt; không sinh event từ truy cập chỉ đọc.
6. **WP12-06 ingestion** (`audit-service`, gói `com.ticketing.audit.ingest`): `IngestionConsumer` (KafkaConsumer thuần, commit thủ công sau khi xử lý bền vững, tạm dừng riêng từng partition với backoff lũy tiến, giữ offset chưa commit để retry), `IngestionProcessor` (kiểm tra schema/allowlist/catalog/fingerprint, ánh xạ topic→sourceService, insert idempotent, phân loại DUPLICATE/CONFLICT/SEQ_COLLISION, ghi lỗi bền vững vào `audit_ingestion_failures`, rồi publish DLT), `KafkaDeadLetterPublisher` (acks=all, idempotent). Tắt mặc định (`audit.ingest.enabled=false`).
7. **Docker**: build context đổi sang `./backend`, Dockerfile build `-pl <svc> -am`; `docker compose --env-file .env.example config --quiet` exit 0. **Chưa build image thật.**

## 2. Kết quả test thực tế
| Thành phần | Kết quả |
|---|---|
| audit-contract + audit-service (`verify`) | exit 0; thư viện 70 test; audit-service gồm IngestionProcessorIT 5, IngestionKafkaIT 6 (broker Kafka thật), AuditSchemaIT 9, TransactionRulesIT 4 |
| identity-service (`verify -Pintegration-tests`) | exit 0; 46 test đơn vị + 53 test tích hợp |
| ticketing-platform (`verify -Pintegration-tests`) | exit 0; 70 test đơn vị + 363 test tích hợp (tổng 513 theo Maven), 21m52s |
Các lần chạy trên là hồi quy đầy đủ trước khi thêm `PAYMENT_REFUND_REQUESTED` DENIED; sau đó chỉ chạy lại tập trung (xem mục 5).

Kịch bản lỗi đã kiểm chứng trên Kafka thật (`IngestionKafkaIT`): trùng lặp publish; xung đột fingerprint và sai nguồn → quarantine + DLT thật, không chặn event sau cùng partition; mất DB trung tâm → tạm dừng và nạp lại đủ sau khi phục hồi; mất DLT → bản ghi lỗi vẫn bền vững, giữ partition đến khi DLT nhận lại; consumer dừng/khởi động lại không mất; broker dừng/khởi động lại tiếp tục nạp.

## 3. Giới hạn và mục chưa hoàn thành (không che giấu)
- **Chưa chạy E2E với cả hai relay thật đẩy sang audit-service**, và **chưa lặp lại E-01, E-07, E-07b** bằng bản production. Thay thế hiện có: IT Kafka của audit-service dùng envelope từ fixture QA; `AuditRelayKafkaIT` của Identity xác minh bằng cùng verifier. Relay của Ticketing chưa có IT Kafka thật. Đây là việc đầu tiên của checkpoint sau.
- Chưa thử các kịch bản "relay nguồn crash" và "DB trung tâm outage" ở mức đa dịch vụ.
- DENIED do quy tắc nghiệp vụ chưa nối cho `TICKET_REFUNDED` và `EVENT_IMAGE_UPLOADED`; `REPORT_EXPORTED` chưa ghi DENIED cho 403 của route export. Không thể tuyên bố 100% độ phủ DENIED của các action MANDATORY.
- Độ phủ MANDATORY: 9 action OFFLINE hoãn theo BATCH-08 và 3 action AUDIT_* chờ tính năng query/replay/export, nên **không** tuyên bố 100% độ phủ mandatory. Cột `status` trong CSV là theo action, chưa kiểm từng outcome.
- Mất DLT giữ partition cho đến khi DLT phục hồi (bản ghi lỗi đã bền vững nên không mất dữ liệu). Phân biệt "đã ghi lỗi nhưng chưa vào DLT" cần cột/migration mới, để WP12-07+.
- Giới hạn ngân sách từ chối ẩn danh (theo instance, trong bộ nhớ, cửa sổ cố định) vẫn như đã ghi tại tài liệu handoff; xác minh rate-limit ingress chuyển WP12-09/BATCH-14.
- Chỉ at-least-once; không tuyên bố exactly-once. Kafka test broker không xác thực chỉ dành cho test.
- Chưa có migration BATCH-12B (dữ liệu lịch sử, kiểm tra kiến trúc, cutover, dọn dẹp): vẫn thuộc phạm vi bắt buộc.
- Artifact đã `install` vào `~/.m2` cục bộ trong quá trình làm việc; build tái lập dựa vào reactor, không phụ thuộc chúng.

## 4. Câu hỏi cần TL quyết định
1. Chấp nhận thêm DENIED cho `EVENT_CREATED` (hay bỏ route 403 tương ứng)?
2. Chấp nhận hành vi giữ partition khi DLT ngừng, hay yêu cầu migration cho trạng thái "chưa vào DLT" để không chặn?
3. E2E hai relay thật + E-01/E-07/E-07b: cho thực hiện ở checkpoint kế tiếp?

## 5. Kiểm chứng sau thay đổi cuối
Xem mục cập nhật cuối tệp (kết quả chạy tập trung `Wp1205AuditIT` và `Batch04RoutePolicyIT`).

**Kết quả:** sau khi nối `PAYMENT_REFUND_REQUESTED` DENIED vào `PaymentController`, chạy tập trung `Wp1205AuditIT` (13) + `Batch04RoutePolicyIT` (5) = 18 test, BUILD SUCCESS. Chưa chạy lại toàn bộ hồi quy sau thay đổi cuối này; thay đổi chỉ gồm một controller và không đụng contract.
