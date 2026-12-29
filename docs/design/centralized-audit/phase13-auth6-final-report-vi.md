# AUTH-6 — Báo cáo cuối: cutover legacy writer, hợp nhất Compose, đóng BATCH-12

Ngày 2026-12-16 (UTC). Owner đã xác nhận không có reader ngoài repository phụ thuộc `admin_user_audit` / `security_event`.

## 1. Trạng thái vận hành Centralized Audit
Hoạt động đầy đủ trên Dev: ledger → relay → Kafka (SASL/SCRAM) → Audit Service. Reconciliation theo lịch hoàn tất, ingestion failure 0, trùng event ID 0.
**Hoàn tất cutover vận hành ≠ hoàn tất migration lịch sử** (xem mục 3).

## 2. Cutover legacy writer
- Đặt `AUDIT_LEGACY_ADMIN_USER_AUDIT_ENABLED=false`, `AUDIT_LEGACY_SECURITY_EVENT_ENABLED=false` (file secrets ngoài git). Chỉ recreate `identity-service`; PostgreSQL/Kafka/ZooKeeper/service khác không restart.
- Image `identity-service:dev-rev2` (= importer REV2 b4730bd055f6, build từ cây acceptance, khớp 14 file delta; entrypoint chuẩn, không backfill profile). Web, Flyway (không migration mới), relay, scheduled job hoạt động; healthy.
- Giữ nguyên 2 bảng legacy (528 và 12 dòng), không DROP/TRUNCATE/DELETE. Rollback: `identity-service:local` (AUTH-3).
- Kiểm chứng (tài khoản `auth3-smoke-a6*`): đổi role, đổi status, khóa tài khoản (423 sau ngưỡng) rồi mở khóa, đăng nhập, USER bị chặn ở API admin; ledger +16 → central +16; `ROLE_CHANGED`, `ACCOUNT_STATUS_CHANGED`, `ACCOUNT_LOCKED` có mặt; **legacy 528/12 không đổi**. Final-admin throttling không thử trực tiếp (13 admin active gồm admin thật, tránh ảnh hưởng) mà dựa vào test tích hợp.
- Test mục tiêu (cây acceptance, không clean): AccountLockoutRecorderTest, UserApplicationServiceTest, SchedulingConfigurationTest (22) + IdentityHistoricalBackfillIT (19) + IdentityAuditIntegrationIT (31) = 72, 0 lỗi. Không đổi code production, không chạy full regression (baseline 1159 giữ nguyên).
- Sự cố nhỏ: lần chạy kiểm chứng đầu dùng trạng thái `SUSPENDED` không tồn tại (enum chỉ ACTIVE/LOCKED) → lỗi harness, giữ log, chạy lại 17/17 PASS.

## 3. Migration lịch sử
Nhập 1263 (Ticketing 773, Identity 490, cửa sổ UTC đã duyệt). **49 bản ghi `DEFERRED_HISTORICAL_TIMEZONE_UNRESOLVED`** (47 admin_user_audit + 2 security_event, đều sau cửa sổ bằng chứng) giữ nguyên, không bịa timestamp/actor, không tính vào số import thành công (registry: `docs/qa/.../auth6-dev/deferred-historical-timezone-unresolved.txt`). Độ chính xác lịch sử ở central là mili giây; micro giây gốc giữ ở bảng legacy.

## 4. Đối soát cuối
Ledger Identity 546 (56 live + 490 imported), Ticketing 824 (51 live + 773 imported) = 1370; Audit Service 1373 = 1370 + 3 sự kiện tự thân `AUDIT_EXPORT_CREATED`. (Trước cutover: 1337 vs 1340, cùng nguyên nhân; chênh +33 là sự kiện live từ kiểm chứng.) md5(event_id+fingerprint) ledger = central cho IMPORTED (cả 2 service) và LIVE Identity; 0 trùng; 0 delivery chưa PUBLISHED; 0 ingestion failure.

## 5. Docker Compose
Cấu hình chính thức: `docker-compose.yml` (baseline acceptance) + `docker/dev/compose.dev.yml`, chạy qua `scripts/audit-cutover/dev-compose.sh` (guard từ chối down/rm/kill/prune/-v/--remove-orphans; `--selftest` không gọi docker: OK). `up --dry-run` không còn gì cần recreate. Giữ ZooKeeper + Broker + Kafka UI, init jobs, volume (PostgreSQL target, Kafka, ZooKeeper, object storage), ACL, role tách biệt, MOCK/FREE. Ticketing vẫn chạy image AUTH-3 (REV2 không đổi hành vi runtime của Ticketing; đồng bộ khi có đợt triển khai sau).
**Có thể dọn sau (cần Owner cho phép riêng, chưa xóa gì):** container `postgres-identity-service`, `postgres-ticketing-platform`; file `compose.dev-auth3.yml`, `compose.auth4-importer.yml`; volume PG cũ và `reliable-event-ticketing_postgres-data`, `b02-wp01-*`; image `*:pre-auth3`; container one-shot đã Exit 0. Chi tiết: `inventory-stopped-and-rollback.txt`.

## 6. Toàn vẹn dữ liệu & giới hạn
Dữ liệu nghiệp vụ và legacy không đổi. Backup định kỳ restore-verified (`backup-periodic.sh`, chưa đăng ký task lịch). Giới hạn: không có backup ngoài máy; Kafka SASL_PLAINTEXT, chưa TLS; chưa monitoring đầy đủ (BATCH-14); credential cũ trên 2 PG dừng chưa xoay (không bật lại để xoay; xoay trước khi dùng lại); `kafka-security-init` truyền secret qua args trong container.

## 7. Sẵn sàng nghiệm thu BATCH-07 / bàn giao BATCH-08
BATCH-12 đủ điều kiện nghiệm thu: **đề nghị ACCEPT** (kèm các giới hạn trên và 49 bản ghi hoãn). Bàn giao B08: snapshot ổn định = `D:/Dev/project/reliable-event-ticketing-acceptance-b12` + delta REV2 (`auth4-dev/acceptance-snapshot-rev2-delta.txt`); Dev chưa có V24–V26 (không áp dụng), B08 tự chạy `clean verify` trong bản sao riêng, không clean cây chung. Không stage/commit/tag/push.
