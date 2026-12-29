# Bản đồ dự án: từ đề bài tới mã nguồn và kiểm thử

Trang này là điểm bắt đầu cho người đánh giá và thành viên mới. Mỗi khẳng định đều trỏ tới tệp để kiểm chứng. Mục 6 nêu rõ những gì **chưa** làm hoặc chưa kiểm.

## 1. Dự án giải quyết gì

**EventHub / Reliable Event Ticketing** (đề tài APP-07): bán vé sự kiện mô phỏng và soát vé bằng QR trong điều kiện mạng chập chờn, chống dùng lại vé, có nhật ký kiểm toán.

Bốn điều hệ thống phải giữ đúng kể cả khi nhiều người thao tác cùng lúc hoặc mạng đứt: không bán vượt số vé; không mất tiền hay quyền lợi khi thanh toán chưa rõ; một lượt vào chỉ được dùng một lần; truy được ai đã làm gì.

## 2. Thành phần

| Thành phần | Vai trò | Mã |
| --- | --- | --- |
| identity-service | đăng ký, đăng nhập, phân quyền, JWT | [backend/identity-service](../backend/identity-service) |
| ticketing-platform | modular monolith: `catalog`, `payment`, `checkin`, `notification`, `reporting` | [backend/ticketing-platform](../backend/ticketing-platform) |
| audit-service + audit-contract | kho kiểm toán tập trung và hợp đồng bản ghi dùng chung | [backend/audit-service](../backend/audit-service), [backend/audit-contract](../backend/audit-contract) |
| frontend | React: người mua, tổ chức, quản trị, soát vé (PWA) | [frontend](../frontend) |
| mobile | Expo; hoãn khỏi bản phát hành này | [mobile](../mobile) |
| hạ tầng | PostgreSQL, Kafka, object storage, NGINX | [docker-compose.yml](../docker-compose.yml) |

Sơ đồ và lý do thiết kế: [system/overview.md](system/overview.md), [system/design.md](system/design.md).

## 3. Yêu cầu đề bài → giải pháp → bằng chứng

### 3.1 Bán vé mô phỏng, không bán vượt
- **Cách làm:** khóa dòng loại vé trong transaction, khóa tư vấn theo tài khoản, giữ chỗ 10 phút, giá chốt ở server, trần 10 vé đang giữ.
- **Mã:** [ReserveTicketApplicationService](../backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/ReserveTicketApplicationService.java), [ReservationLockAdapter](../backend/ticketing-platform/src/main/java/com/ticketing/catalog/infrastructure/persistence/ReservationLockAdapter.java), [ExpireReservationsJob](../backend/ticketing-platform/src/main/java/com/ticketing/catalog/infrastructure/scheduling/ExpireReservationsJob.java)
- **Test:** [CanonicalConcurrencyIT](../backend/ticketing-platform/src/test/java/com/ticketing/CanonicalConcurrencyIT.java), [Batch04ReservationConcurrencyIT](../backend/ticketing-platform/src/test/java/com/ticketing/Batch04ReservationConcurrencyIT.java)
- **Yêu cầu:** FR-RES-01..05 trong [đặc tả RES](ba/functional/RES.md)

### 3.2 Thanh toán không mất tiền, không cấp trùng
- **Cách làm:** một yêu cầu thanh toán cho mỗi đặt chỗ; kết quả chưa rõ thì giữ hold và đối soát; vé phát qua sự kiện Kafka, có job bù khi sự kiện chậm hoặc mất; `MOCK` và `FREE`, VNPay tắt mặc định.
- **Mã:** [module payment](../backend/ticketing-platform/src/main/java/com/ticketing/payment), [PaymentReconciliationJob](../backend/ticketing-platform/src/main/java/com/ticketing/payment/infrastructure/scheduling/PaymentReconciliationJob.java)
- **Test:** [ReservationPaymentFlowIT](../backend/ticketing-platform/src/test/java/com/ticketing/ReservationPaymentFlowIT.java), [PaymentRecoveryIT](../backend/ticketing-platform/src/test/java/com/ticketing/PaymentRecoveryIT.java), [CanonicalLateIpnIT](../backend/ticketing-platform/src/test/java/com/ticketing/CanonicalLateIpnIT.java)
- **Sơ đồ:** [luồng nghiệp vụ](system/business-flows.md)

### 3.3 Soát vé QR và chống dùng lại
Nhiều lớp độc lập:

| Lớp | Chặn điều gì | Nơi cài đặt |
| --- | --- | --- |
| QR ký RS256, không chứa thông tin cá nhân | vé giả, sửa nội dung | [TicketQrSigner](../backend/ticketing-platform/src/main/java/com/ticketing/catalog/infrastructure/security/TicketQrSigner.java) |
| Khóa theo vé, đếm lượt trong transaction | hai cổng quét cùng lúc | [CheckinRecordRepositoryAdapter](../backend/ticketing-platform/src/main/java/com/ticketing/checkin/infrastructure/persistence/CheckinRecordRepositoryAdapter.java) |
| Unique `(ticket_id, entry_no)` khi `ACCEPTED` | chốt chặn ở database | [V8](../backend/ticketing-platform/src/main/resources/db/migration/V8__ticket_lifecycle.sql) |
| `idempotencyKey` gắn với thiết bị và nội dung | gửi lại bị đếm hai lần, đọc trộm kết quả | [V19](../backend/ticketing-platform/src/main/resources/db/migration/V19__checkin_idempotency_scoping.sql) |
| Chuyển nhượng hủy vé cũ, phát QR mới | dùng ảnh chụp QR cũ | [V18](../backend/ticketing-platform/src/main/resources/db/migration/V18__ticket_lineage_integrity.sql) |

- **Test:** [CheckinRecordConcurrencyIT](../backend/ticketing-platform/src/test/java/com/ticketing/checkin/infrastructure/persistence/CheckinRecordConcurrencyIT.java), [Batch07ClosureConcurrencyIT](../backend/ticketing-platform/src/test/java/com/ticketing/Batch07ClosureConcurrencyIT.java)

### 3.4 Mạng chập chờn
- **Nguyên tắc:** thiết bị chỉ đoán (`PROVISIONAL`), server quyết định lại từ đầu bằng giờ server.
- **Cách làm:** mỗi sự kiện chỉ một thiết bị được quyền offline; gói tin cậy ký riêng, có hạn; hàng đợi bền trên thiết bị; đồng bộ theo lô, từng mục được xác nhận; mất phản hồi thì gửi lại an toàn.
- **Mã:** [OfflineSyncService](../backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/OfflineSyncService.java), [offlineSession.js](../frontend/src/offline/offlineSession.js), [useOfflineScanner.js](../frontend/src/pages/CheckinPage/useOfflineScanner.js)
- **Test:** [Batch08OfflineAuthorityIT](../backend/ticketing-platform/src/test/java/com/ticketing/Batch08OfflineAuthorityIT.java), [Batch08OfflineSyncIT](../backend/ticketing-platform/src/test/java/com/ticketing/Batch08OfflineSyncIT.java), [offlineSession.test.mjs](../frontend/tests/offlineSession.test.mjs)
- **Giới hạn cố hữu:** thiết bị offline không biết vé vừa bị hủy cho tới khi đồng bộ.

### 3.5 Nhật ký kiểm toán
- **Cách làm:** bản ghi nguồn được viết cùng transaction với hành động, relay qua Kafka, kiểm fingerprint khi nhận, bảng chỉ cho ghi thêm (trigger chặn sửa, xóa), đối soát định kỳ, ADMIN tra cứu và xuất.
- **Mã:** [JdbcAuditRecorder](../backend/ticketing-platform/src/main/java/com/ticketing/shared/infrastructure/audit/JdbcAuditRecorder.java), [schema kho kiểm toán](../backend/audit-service/src/main/resources/db/migration/V1__audit_schema.sql), [API](api/audit-service.md)
- **Test:** [IngestionKafkaIT](../backend/audit-service/src/test/java/com/ticketing/audit/ingest/IngestionKafkaIT.java), [ReconciliationIT](../backend/audit-service/src/test/java/com/ticketing/audit/reconcile/ReconciliationIT.java), [AuditQueryApiIT](../backend/audit-service/src/test/java/com/ticketing/audit/query/AuditQueryApiIT.java)

### 3.6 Bảo mật và phân quyền
JWT RS256 kiểm lại quyền hiện hành, mật khẩu Argon2id, khóa thiết bị chỉ lưu băm, giới hạn tần suất, tài nguyên của người khác trả `404`. Chi tiết: [system/security.md](system/security.md), [system/roles-permissions.md](system/roles-permissions.md).

## 4. Tự kiểm chứng

```powershell
Copy-Item .env.example .env      # thay các giá trị theo hướng dẫn trong setup.md
docker compose up -d --build
```

Mở `http://localhost:5173`. Hướng dẫn đầy đủ: [setup.md](setup.md). Chạy test: [qa/testing.md](qa/testing.md). CI: [ci.yml](../.github/workflows/ci.yml) chạy test ba service backend, lint/unit/build frontend và dựng cả stack.

## 5. Tài liệu theo chủ đề

| Chủ đề | Đọc |
| --- | --- |
| Phân tích nghiệp vụ (BRD, PRD, use case, 77 FR, 333 AC) | [ba/README.md](ba/README.md) |
| Đã xây yêu cầu nào, mã ở đâu | [ba/29-Implementation-Status.md](ba/29-Implementation-Status.md) |
| Truy vết yêu cầu tới test | [ba/08-RTM.md](ba/08-RTM.md) |
| Kiến trúc, thiết kế, dữ liệu | [system/](system/README.md) |
| API | [api/](api/README.md) |
| Cài đặt và chạy từng bước | [getting-started.md](getting-started.md) |
| Phát triển và gỡ lỗi | [development.md](development.md) |
| Vận hành, sao lưu/khôi phục, dữ liệu demo | [operations/runbook.md](operations/runbook.md) |
| Soát vé bằng điện thoại thật | [mobile-checkin-testing.md](mobile-checkin-testing.md) |
| Hồ sơ kiểm thử theo đợt | [qa/README.md](qa/README.md) |

## 6. Chưa làm và chưa kiểm
- Chưa phỏng vấn người dùng thật; nhu cầu được suy ra từ nghiệp vụ.
- Chưa AC nào được nghiệm thu chính thức cho baseline 2.2.0; có test tự động không đồng nghĩa đã phủ mọi AC.
- VNPay chỉ kiểm bằng giả lập; không thu tiền thật.
- Camera và mất mạng trên thiết bị thật: mới có bằng chứng ở iPhone Safari (tab), Android chưa thử ([ma trận](qa/mobile-verification/platform-test-matrix.md)). Tải: đã đo NFR-11 (60 người dùng, p95 ≤ 2 giây) và soak 30 phút ở BATCH-14/15 trên một máy.
- Một broker Kafka, một PostgreSQL, chưa TLS nội bộ: chưa sẵn sàng production.
