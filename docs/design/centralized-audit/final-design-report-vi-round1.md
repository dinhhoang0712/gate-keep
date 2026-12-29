# Báo cáo thiết kế cuối: Centralized Audit Service

> **Trạng thái: ĐỀ XUẤT, chờ Technical Lead duyệt. Chưa có gì được phê duyệt hay triển khai.** Giai đoạn này chỉ nghiên cứu và thiết kế. Không sửa mã production, không tạo hay áp dụng migration, không tạo topic Kafka, không cài dependency, không đụng dịch vụ đang chạy, không stage/commit/branch. Chỉ ghi file mới trong `docs/design/centralized-audit/` và `docs/qa/centralized-audit/`.
> Quy ước: **VERIFIED** = đã đọc trong repo ở phiên này; **PROPOSED** = đề xuất thiết kế; **UNVERIFIED** = chưa kiểm chứng.

## 1. Hiện trạng đã kiểm chứng

| # | Phát hiện | Bằng chứng |
|---|---|---|
| 1 | Dữ liệu giống audit đã có nhưng rời rạc: `security_event` (chỉ ghi 2 loại: `ACCOUNT_LOCKOUT`, `FINAL_ADMIN_PASSWORD_THROTTLE`), `admin_user_audit` (STATUS/ROLES, actor là **email** không phải id), `payment_dispositions` (append-only bằng trigger), `checkin_records` (append-only **chỉ theo quy ước**, không có trigger) | `V5_security_events.sql`, `V4_identity_integrity.sql`, `V17__...sql`, `V4__add_checkin.sql` |
| 2 | **Thu hồi thiết bị chỉ có log**, không có actor bền vững (comment trong mã nguồn tự xác nhận) | `RevokeDeviceApplicationService` |
| 3 | **Outbox hiện tại không thể làm nguồn audit bền**: `OutboxCleanupJob` xóa hàng đã publish sau 7 ngày; `published_at` chỉ chứng minh broker đã nhận, không chứng minh đã lưu trung tâm; không có actor/correlation/seq | `OutboxRelayPublisher`, `OutboxCleanupJob`, `V2__add_outbox_infrastructure.sql` |
| 4 | Error handler Kafka dùng chung retry tối đa ~30 giây rồi đẩy sang `<topic>.DLT` cùng số partition → nếu dùng cho audit, DB lỗi >30 giây sẽ đẩy event hợp lệ vào DLT | `KafkaConsumerConfig` |
| 5 | Correlation id chỉ có ở ticketing-platform (log + header), identity-service không có filter; outbox không lưu correlation | `CorrelationIdFilter`, grep `backend/*/src/main` |
| 6 | Chưa có cấu trúc offline nào trong mã; B08 mới là thiết kế (M8-1…M8-6) | `docs/design/batch-08/14-Database-Migration-Proposal.md` |
| 7 | `docker/postgres/init.sql` chỉ chạy khi data directory còn trống; healthcheck compose đếm đúng 2 database → volume cũ sẽ không có DB audit | `docker-compose.yml`, `init.sql` |
| 8 | Không có API gateway: nginx proxy theo đường dẫn `/api/user` → identity, `/api/` → ticketing; thêm audit chỉ cần 1 `location` | `frontend/nginx.conf` |
| 9 | Đã có Testcontainers (Kafka, PostgreSQL), `spring-kafka-test`, Actuator + Prometheus registry (ticketing) | `ticketing-platform/pom.xml` |
| 10 | Không có bảng reservation riêng; không có lịch sử trạng thái ticket/event ngoài metadata hủy event | migrations V1…V19 |

Không verify được: cách tạo topic Kafka, retention broker, `acks` thực tế của producer, outbox identity có cleanup hay không, mọi đường từ chối check-in đã commit `checkin_records` trước khi ném exception hay chưa.
Lưu ý: V19 và toàn bộ BATCH-07/08 đang là **untracked/modified** trong working tree; thiết kế không giả định số migration kế tiếp (D-A17).

Chi tiết 28 nguồn dữ liệu: `01-Current-System-Audit.md`, `source-audit-inventory.csv`.

## 2. Kiến trúc đề xuất (tóm tắt)

1. **Source ledger bền** `audit_source_event` trong DB của từng service nguồn, ghi **cùng transaction** với thay đổi nghiệp vụ, append-only, có `source_seq`, envelope đã có fingerprint từ lúc ghi.
2. **Relay riêng** (cùng mẫu relay hiện có) publish lên `audit.events.v1` (key theo tài nguyên), `acks=all`, idempotence bật.
3. **Audit Service** (mỏng): consumer at-least-once, ghi idempotent vào `audit_events` (so sánh fingerprint, không ghi đè, không dùng `ON CONFLICT DO NOTHING` trần), bảng lỗi ingest, error handler riêng (lỗi tạm thời retry vô hạn + pause, lỗi vĩnh viễn → DLT).
4. **Đối soát (reconciliation)** theo từng event: so manifest nguồn (eventId + fingerprint, phân trang, cửa sổ ổn định 120 giây) với kho trung tâm; phân biệt 7 loại lệch; event thiếu được nạp lại từ ledger nguồn qua cùng đường validate.
5. **API đọc** ADMIN-only, keyset pagination, một `location /api/audit/` mới trong nginx; không dùng gateway.
6. Audit **không bao giờ** là nguồn quyết định phân quyền của ticketing; đọc là eventual consistency (mỗi response trả `asOf`).

Không tuyên bố: thứ tự toàn cục, exactly-once end-to-end, hay chống được superuser của database.

## 3. Phương án kỹ thuật đã so sánh

| Chủ đề | Chọn (đề xuất) | Phương án khác | Lý do bác bỏ |
|---|---|---|---|
| Ranh giới | Service độc lập mỏng | Module audit trong ticketing; gộp identity | Module: yếu hơn về tách quyền ghi, không gom được identity (vẫn là fallback, D-A01). Gộp identity: đổi hợp đồng dùng chung, rủi ro với B01–B06 |
| Nguồn bền | Ledger riêng + relay riêng | Dùng lại `outbox_events` miễn cleanup (D-A03); CDC; logical replication | Quá tải ngữ nghĩa/cleanup chung; hai cái sau cần hạ tầng mới hoặc đọc DB nguồn trực tiếp (bị cấm) |
| Idempotency | `INSERT … ON CONFLICT DO NOTHING RETURNING` + so fingerprint | `DO UPDATE`; select-then-insert | Ghi đè lịch sử; race |
| Retry | Handler riêng cho audit | Handler dùng chung | DLT hóa event hợp lệ khi DB lỗi >30 giây |
| Triển khai DB | DB thứ 3 trong instance chung (dev), instance riêng (production-like) | Cùng DB khác schema | Tách quyền yếu |
| Export | Đồng bộ, giới hạn 50.000 dòng, kèm count + SHA-256 | Job bất đồng bộ | Chỉ khi khối lượng đòi hỏi (CONDITIONAL) |

## 4. Trách nhiệm cơ sở dữ liệu chính xác

| Bảng | Phân loại | Trách nhiệm |
|---|---|---|
| `audit_events` | REQUIRED_MVP | Kho trung tâm append-only (cột quan hệ + JSONB có kiểm soát) |
| `audit_ingestion_failures` | REQUIRED_MVP | Message hỏng/xung đột, không bao giờ im lặng bỏ |
| `audit_source_checkpoints` | REQUIRED_MVP | Mốc đã đối soát, dùng làm rào chắn xóa ledger nguồn |
| `audit_reconciliation_runs` / `_items` | REQUIRED_MVP | Bằng chứng đối soát; chỉ lưu phần lệch |
| `audit_access_logs` | CONDITIONAL | Nhật ký ai đã đọc/export (D-A12) |
| `audit_export_jobs` | CONDITIONAL | Chỉ khi export đồng bộ không đủ (D-A13) |
| `audit_integrity_checkpoints` | DEFERRED | Tamper-evidence tùy chọn (D-A11) |
| `audit_retention_runs` | REJECTED | MVP không xóa; hành động retention ghi bằng event tự audit |

Không có FK chéo database, không đọc DB nguồn, không partition (chưa có mô hình tải biện minh). Bốn role: `audit_migrator`, `audit_app`, `audit_maint`, `audit_readonly`. Chi tiết: tài liệu 04, 05, 16.

## 5. Thành phần có sẵn nên tái dùng
Mẫu relay (`OutboxRelayPublisher`, `FOR UPDATE SKIP LOCKED`); mẫu `REQUIRES_NEW` của `AccountLockoutRecorder`; mẫu trigger append-only của `payment_dispositions`; `payment_provider_events` (đã sanitize, fingerprint) làm chuẩn sanitize; quy ước Kafka (JSON dạng chuỗi, topic khai báo trong properties); xác thực JWT qua JWKS của identity; `java.time.Clock` được inject; `CorrelationIdFilter` (sao chép sang identity); Testcontainers + Actuator/Prometheus; phong cách migration guard-and-fail của V14–V18; cấu trúc package `web/application/domain/infrastructure`.

## 6. Quyết định kiến trúc còn lại
18 quyết định mở D-A01…D-A18 trong `23-Technical-Lead-Decision-Register.md`. Quan trọng nhất: D-A01 (service vs module), D-A03 (ledger riêng vs dùng lại outbox), D-A06 (xác thực service-to-service cho manifest API), D-A08 (thời gian lưu giữ), D-A17 (số migration/V19), D-A04 (IP/email), D-A09 (khuếch đại khi bị spam thiết bị lạ).

## 7. Thay đổi mã nguồn cần làm sau này (chưa làm)
- **identity-service**: ledger + relay; sự kiện role/status/lockout kèm actor **id**; sự kiện login (không lưu email); correlation filter.
- **ticketing-platform**: ledger + port ghi audit ở `shared`; sự kiện catalog/payment/checkin; **lưu bền actor khi revoke/register thiết bị** (hiện chỉ log); actor khi void/transfer.
- **audit-service (mới)**: ingest, query, reconciliation, migration Flyway, role DB.
- **Hợp đồng dùng chung (cần duyệt)**: `docker-compose.yml`, `init.sql` + script provision cho volume cũ, `nginx.conf`, `.env.example`, topic Kafka.
- Producer relay audit: đặt rõ `acks=all`, `enable.idempotence=true`.

## 8. Thay đổi phạm vi BA cần làm
1. FR-CHK-03 yêu cầu "audit" thu hồi thiết bị nhưng hiện chỉ có log → cần nêu rõ **actor phải lưu bền**.
2. Thêm FR/NFR cho Audit Center: ai được xem (ADMIN-only hay có Organizer), độ trễ chấp nhận (đề xuất p95 < 30 giây, chưa đo), thời gian lưu giữ, export.
3. Định nghĩa danh mục sự kiện **bắt buộc** (MANDATORY) và **bổ sung** (SUPPLEMENTARY) theo `07-Audit-Event-Catalog.md`.
4. Chính sách dữ liệu cá nhân (email, IP) trong audit.
5. Làm rõ phạm vi import lịch sử (mặc định: không import, không bịa).
6. Ánh xạ APP-07 → tiêu chí nghiệm thu (`requirements-traceability.csv`).

## 9. Tiêu chí nghiệm thu bắt buộc
30 tiêu chí AC-01…AC-30 (`audit-acceptance-criteria.csv`); các điểm sống còn:
- Audit bắt buộc cùng transaction với nghiệp vụ; check-in vẫn chạy khi Audit Service/Kafka/DB audit tắt (AC-01, AC-02).
- Duplicate → đúng 1 dòng; cùng id khác fingerprint → ghi nhận xung đột, **không ghi đè** (AC-03, AC-04, AC-05).
- Crash trước/sau commit đều còn đúng 1 dòng; DB lỗi >30 giây không đẩy event hợp lệ vào DLT (AC-06, AC-07).
- Append-only thực sự (trigger + quyền) (AC-08); đối soát phát hiện đủ 7 loại lệch với event id chính xác (AC-09); replay giữ nguyên danh tính/thời gian (AC-10); khôi phục sau Kafka hết hạn hoặc restore DB (AC-11, AC-12, AC-13).
- Bất biến B07/B08: replay đúng không thêm bản ghi; quan sát offline **không bao giờ** thành ACCEPTED; không nhân đôi `checkin_records` (AC-14, AC-21, AC-24).
- Không có bí mật trong payload (AC-19); 403 cho người không phải ADMIN, audit không là nguồn phân quyền (AC-26).
- Không bịa lịch sử (AC-25).

39 test case (`audit-test-cases.json`), đều **NOT_EXECUTED**, dùng PostgreSQL và Kafka thật qua Testcontainers cô lập; fault injection bằng pause/stop container (Toxiproxy không có trong repo nên không giả định).

## 10. Rủi ro và điều chưa chắc chắn
| Rủi ro | Mức | Ghi chú |
|---|---|---|
| Chi phí ghi ledger trên đường check-in nóng | Trung bình | **Chưa đo**; phải đo ở BATCH-14 |
| Khuếch đại: mỗi lần từ chối thiết bị lạ đều tạo audit (D-A09) | Trung bình | Dựa vào rate limit B07; cần số liệu tải |
| Kafka PLAINTEXT, broker đơn RF=1: ai ghi được vào broker có thể chèn event | Trung bình | Đối soát lộ ra event không có ở ledger nguồn; ký/HMAC envelope là DEFERRED |
| Superuser/owner DB vẫn sửa được lịch sử | Chấp nhận có tài liệu | Checkpoint chống giả mạo là phần mở rộng tùy chọn |
| Volume Docker cũ không có DB audit | Cao nếu quên | Cần script provision idempotent, không xóa volume |
| Số migration phụ thuộc số phận V19 | Chặn đánh số | XB-B08-06 / D-A17 |
| Con số dung lượng/hiệu năng đều là ước tính | — | Công thức + giả định nêu rõ (tài liệu 19) |
| Danh tính actor cũ (`actor_email`) không map được sang id | Thấp | Nếu import: để NULL + `LEGACY_ACTOR_UNKNOWN` |

## 11. Phụ thuộc BATCH-08
XA-04: hợp đồng sự kiện offline (AE-OFF-001…011) phải khớp M8-1…M8-6 và giao thức sync trước khi BATCH-12 bắt đầu. XA-05: bản ghi đóng/ngừng (closure/cessation) là nguồn audit của thiết bị legacy. Quan sát offline dùng `outcome=OBSERVED`, actor DEVICE, schema cấm gán ACCEPTED; kết quả chính thức sau sync là sự kiện riêng, liên kết bằng `causationId`. Giữ nguyên D-15 và mọi bất biến admission: unique ACCEPTED/vé/entry nằm ở `checkin_records`, audit không ghi vào đó.
Phụ thuộc BATCH-07: actor revoke bền (XA-01), giữ ngữ nghĩa `request_fingerprint` V19 (XA-02), chốt đánh số migration (XA-03).

## 12. Gói công việc BATCH-12 (đề xuất)
| WP | Nội dung | Phụ thuộc |
|---|---|---|
| WP12-A | Thư viện hợp đồng (envelope, canonical, sanitizer), sao chép theo từng service (đúng quy ước outbox hiện tại; jar dùng chung cần duyệt) | — |
| WP12-B | Identity: ledger + recorder + relay + sự kiện + correlation filter | D-A17, WP12-A |
| WP12-C | Ticketing: ledger + port + sự kiện catalog/payment/checkin | D-A17, B07–B10, WP12-A |
| WP12-D | Khung audit-service, Flyway V1, role DB, JWKS | D-A02 |
| WP12-E | Consumer ingest + idempotency + failures + handler DLT | A, D |
| WP12-F | Manifest API nguồn + credential service | D-A06, B, C |
| WP12-G | Đối soát + checkpoint + rào chắn cleanup ledger + replay | E, F |
| WP12-H | Query API + export | E |
| WP12-I | Compose, init.sql + script provision, nginx, `.env.example`, topic | duyệt hợp đồng dùng chung |
| WP12-J | Bộ test tài liệu 21 + bằng chứng QA | tăng dần |

Thứ tự gợi ý: A → (D, B, C song song) → E → (F, H) → G → I → J. Sau đó BATCH-13 (Admin Audit Center), BATCH-14 (fault injection, tải, bảo mật, quyết định tamper-evidence), BATCH-16 (kiểm chứng APP-07 cho giảng viên).

## 13. Kiểm chứng đã thực hiện trong giai đoạn này
- JSON Schema (draft-07) được kiểm bằng `ajv` đã có sẵn trong `frontend/node_modules` (không cài thêm): **5/5 fixture hợp lệ** qua schema và khớp fingerprint; **10/10 fixture không hợp lệ** bị từ chối đúng lý do. Fingerprint tính bằng Python và Node trùng nhau.
- Kiểm tra nhất quán các artifact (ID duy nhất, tham chiếu chéo, đủ file yêu cầu): xem `docs/qa/centralized-audit/validation-report.json`.
- **Không** chạy test Java, **không** chạy Docker/compose, **không** thực nghiệm trên runtime dùng chung.

## 14. Cổng duyệt
Dừng tại cổng Technical Lead design review. Tôi **không tự duyệt** kiến trúc và **không bắt đầu triển khai**. Cần TL trả lời tối thiểu D-A01, D-A02, D-A03, D-A06, D-A08, D-A17 trước khi lập kế hoạch BATCH-12 chi tiết.
