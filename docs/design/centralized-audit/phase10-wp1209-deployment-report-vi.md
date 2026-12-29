# WP12-09 — Báo cáo Hạ tầng, Triển khai và Bảo mật

Ngày: 2026-12-16 · Trạng thái: **CHỜ TECHNICAL LEAD NGHIỆM THU** (chưa stage, commit, tag hay push) · Phạm vi: `docker-compose.yml`, `docker/`, `frontend/nginx.conf`, `.env.example`, `backend/audit-service`, hook nhỏ trong `identity-service`/`ticketing-platform`/`audit-contract`, tài liệu.

Chi tiết vận hành: `wp12-09-deployment-and-operations.md` (kèm gói preflight cho Development dùng chung). Bằng chứng: `docs/qa/centralized-audit/phase10/`.

## 1. Đã triển khai (theo 12 yêu cầu)

| # | Yêu cầu | Kết quả |
|---|---|---|
| 1 | Build reactor tái lập, gồm audit-contract | Dockerfile của cả ba service build từ context `backend/` theo reactor (copy đủ 4 pom + nguồn audit-contract); không dùng artifact cài tay. |
| 2 | Build image thật | Đã build 3 image backend + frontend và chạy stack từ chính các image này. |
| 3 | Compose cho service thứ ba | `audit-service` (8092 API, 8093 management), **không publish host port**. |
| 4 | Provisioning `audit_service` idempotent | Job một lần `postgres-provision`; chạy được trên volume mới và volume cũ; mật khẩu áp lại mỗi lần chạy (đây là quy trình xoay mật khẩu). |
| 5 | Tách quyền migration / runtime | Owner `identity_app`/`ticketing_app`/`audit_migrator` chỉ dùng cho Flyway; runtime `identity_runtime`/`ticketing_runtime`/`audit_app`/`audit_readonly`. Ledger nguồn: runtime chỉ SELECT/INSERT (V8, V23 + provisioning). `audit_events` append-only với `audit_app`. |
| 6 | Kafka: topic, partition, DLT, SASL/SCRAM, ACL | SCRAM-SHA-512, `AclAuthorizer`, tự tạo topic tắt, super user chỉ `broker-admin`; `kafka-provision` tạo topic/DLT và ACL tối thiểu cho từng principal (`identity-service`, `ticketing-platform`, `audit-service`, `kafka-ui` chỉ metadata). |
| 7 | Credential service-to-service riêng | `AUDIT_AUTHORITY_SECRET` (Audit→Identity authority check, tách khỏi secret của Ticketing), `AUDIT_RECONCILIATION_CREDENTIAL_IDENTITY/_TICKETING`. |
| 8 | NGINX | `/api/admin/audit/**` → audit-service; `/internal/` trả 404 tại proxy; management listener không bao giờ được proxy/publish. |
| 9 | Cấu hình env + `.env.example` | Chỉ placeholder demo; secret thật nằm trong `.env` bị ignore. |
| 10 | Health/readiness/metrics/cảnh báo | Readiness gồm `db` + `ingest`; metrics: backlog relay, tuổi event cũ nhất, lag consumer, giây từ lần poll cuối, item reconciliation mở, tuổi lần reconcile hoàn tất cuối, lần chạy gần nhất lỗi, số lỗi ingest chưa xử lý (DLT). Giá trị `-1` = không xác định. |
| 11 | Điều phối reconciliation đa instance | Bảng `audit_leases` (PostgreSQL, đồng hồ DB, fence, không giữ transaction qua gọi mạng, không Redis) cho `reconcile:<source>`, `replay`, `export:<adminId>`; chống stale-worker bằng `finishRunGuarded` + `LEASE_LOST`; run mồ côi bị đóng `FAILED`. |
| 12 | Start/stop/phục hồi | Graceful shutdown (25s), dừng 1,2s trong thử nghiệm; khởi động lại tiếp tục từ offset đã commit, không trùng event. |

Bổ sung theo quyết định WP12-08: workflow xem xét discrepancy không phá hủy (`POST/GET …/reconciliation/items/{id}/reviews`, bảng append-only `audit_discrepancy_reviews`, V4); metadata self-audit có giới hạn (allowlist trong audit-contract); kiểm thử đồng thời export/replay.

## 2. Bằng chứng thực tế

### 2.1 Triển khai cô lập bằng image thật (project `qa-b12-wp1209`, cổng 127.0.0.1)
`deploy-evidence.log`: **104 PASS, 1 FAIL** (lần chạy đầy đủ D0–D12). FAIL duy nhất là lỗi sản phẩm thật, đã sửa và kiểm chứng lại (mục 2.4).

| Nhóm | Kết quả |
|---|---|
| D0 | 3 backend + frontend healthy; 3 job một lần exit 0; audit-service không có host port; broker chỉ lắng nghe loopback. |
| D1 | Ứng dụng thực sự kết nối bằng role runtime (không có owner trong `pg_stat_activity`); runtime không UPDATE/DELETE/TRUNCATE/DROP ledger; `audit_app` không sửa được `audit_events`. |
| D2–D5 | Chức năng Identity/Ticketing còn hoạt động; hai relay publish qua Kafka có xác thực; Audit consume và lưu; ADMIN query/export/replay qua NGINX; USER/ORGANIZER 403; role cũ (stale) bị từ chối; `/internal/*` qua proxy 404; credential dùng chéo bị 401. |
| D6 | ACL: identity không ghi được topic ticketing và ngược lại (không giả danh nguồn khác); audit-service không ghi được topic nguồn; kafka-ui không đọc/ghi dữ liệu; sai mật khẩu và client ẩn danh bị từ chối; không principal ứng dụng nào là super user. |
| D7 | Liveness/readiness UP; metrics có mặt trên cổng management. |
| D8 | Hai instance audit: không có run reconcile chồng nhau, lease có fence; export/replay đồng thời chỉ ra 200/409, không rò lease. |
| D9 | Kill cứng instance đang giữ lease: instance còn lại đóng run mồ côi (`FAILED`), reconcile tiếp tục, API ADMIN vẫn chạy qua NGINX. |
| D10 | Broker ngừng: audit-service vẫn up và truy vấn được; sau khi broker về mọi dòng ledger `PUBLISHED`, kho trung tâm bắt kịp, không MISSING/CONFLICT/ORPHAN. |
| D11 | Dừng trong thời gian ân hạn (1,2s), log shutdown; khởi động lại khỏe, không trùng `event_id`. |
| D12 | `up` lại chạy 3 job một lần thành công trên cùng volume; dữ liệu nguyên vẹn; ledger vẫn append-only với role runtime. |

### 2.2 Volume cũ (kịch bản “đã tồn tại”)
`existing-volume-provisioning.log`: **24 PASS, 0 FAIL**. Volume chỉ do `init.sql` tạo (topology cũ, bảng thuộc owner cũ, ledger giả có dữ liệu). Chạy provisioning 3 lần (có xoay mật khẩu): số dòng được giữ nguyên, owner bảng không đổi (không REASSIGN), mật khẩu cũ bị từ chối sau khi xoay, role runtime không phải superuser/không sở hữu đối tượng, ledger chỉ INSERT/SELECT, runtime không kết nối được DB của service khác, bảng owner tạo sau đó vẫn đọc được nhờ default privileges. (Kiểm tra mật khẩu phải đi qua địa chỉ không phải loopback vì image postgres cho phép `trust` trên localhost — đã ghi vào kịch bản.)

### 2.3 Test mục tiêu
`AuditSchemaIT` 9/9; toàn bộ integration test của audit-service **57/57** (gồm `AuditQueryApiIT` 16, `ReconciliationIT` 16 với 5 test lease/đồng thời mới, `IngestionKafkaIT` 7, `IngestionProcessorIT` 5, `TransactionRulesIT` 4). Trước đó: `CurrentAuthorityControllerTest` 6, `AuditLedgerIT` 19, `AuditRelayKafkaIT` 1, `IdentityDevHistoryCompatibilityIT` 4, `IdentityFlywayMigrationIT` 6, `MigrationV22AuditSourceLedgerIT` 2, `AuditSourceEndpointIT` 2. `docker compose --env-file .env.example config --quiet` OK.

### 2.4 Lỗi tìm thấy và đã sửa nhờ triển khai thật
Gauge `audit_relay_backlog_events` / `audit_relay_oldest_unpublished_age_seconds` (Identity và Ticketing) trả `NaN`: Micrometer giữ đối tượng lấy mẫu bằng weak reference nên bị GC. Sửa bằng `Gauge.builder(...).strongReference(true)`. Build lại image và chạy lại (`d10-gauge-fix-rerun.log`, **5 PASS**): ở trạng thái nghỉ = 0; khi broker ngừng backlog 5 và 9, tuổi event cũ nhất ≈28s; sau khi broker về, backlog về 0.

## 3. Chưa làm / giới hạn

1. **Full reactor regression chưa chạy** (bắt buộc ở WP12-10 và sau cutover).
2. **Chưa áp dụng bất kỳ migration nào và chưa thay service nào trên Development dùng chung.** Flyway Identity V6–V8, Ticketing V20–V23, Audit V1–V4 và topology Kafka/Postgres mới chờ preflight được duyệt riêng (gói preflight, trình tự và ranh giới rollback trong tài liệu vận hành). Dev hiện chạy hai container Postgres cũ và broker PLAINTEXT; không xóa volume nào.
3. Test unit riêng cho bản sửa gauge chưa có (đã kiểm chứng bằng triển khai thật); nên bổ sung ở WP12-10.
4. Kafka dùng `SASL_PLAINTEXT` (xác thực + ACL nhưng **không mã hóa đường truyền**); TLS cần quyết định hạ tầng riêng.
5. Chưa có Prometheus/Alertmanager trong stack: chỉ có metric và gợi ý ngưỡng cảnh báo.
6. `kafka-provision` mất vài phút (số lượng ACL lớn); `up` đầu tiên chậm tương ứng.
7. Thay đổi ảnh hưởng người chạy cục bộ: app chạy ngoài Docker nay cần SASL khi nối `localhost:9092`; cổng host của ZooKeeper bị bỏ; cổng management đổi (audit 8093, identity 9087, ticketing 9091).
8. Tên role owner kiểu cũ (`identity_app`, `ticketing_app`) được giữ để không phải REASSIGN trên volume sẵn có.
9. Workflow review discrepancy không phát self-audit event (catalog hiện chưa có action tương ứng); self-event replay vẫn được ghi cả khi replay sau đó trả 409.
10. Thêm `micrometer-registry-prometheus` vào audit-service (cùng mẫu với các service anh em) và `spring-boot-starter-oauth2-resource-server` (đã được TL duyệt).
11. Chưa đo benchmark (BATCH-14), trần export 10.000 dòng vẫn là giá trị tạm.

## 4. Nghĩa vụ nghiệm thu còn lại
- WP12-10: full reactor regression, bổ sung test cho gauge, kiểm chứng baseline sau thay đổi.
- Preflight triển khai Development được duyệt riêng (inventory đã lọc, kiểm tra lịch sử migration, kế hoạch backup, trình tự, rollback).
- BATCH-12B (bắt buộc): migrate audit cũ, kiểm tra kiến trúc toàn hệ thống, cutover, dọn dẹp. BATCH-08 giữ đóng băng; BATCH-13 (UI/UX toàn hệ thống) sau khi nghiệp vụ hoàn tất và backend ổn định.
- 70 outcome record và mục R6 vẫn chưa được xác minh.

Môi trường kiểm thử đã gỡ (`down -v` chỉ project `qa-b12-wp1209`, các image `qa-b12/*:wp1209` đã xóa; không còn container/network/volume `qa-b12*`). Container và volume Development không bị động tới. Không VNPay, không dữ liệu tài chính bị đổi, cấu hình thanh toán giữ MOCK.
