# BATCH-12 — Đóng: ACCEPTED_WITH_DEFERRED_OBLIGATIONS

Phạm vi: Development đã duyệt. AUTH-1…AUTH-6 hoàn tất (báo cáo `phase13-auth1…auth6-*-vi.md`, bằng chứng `docs/qa/centralized-audit/phase13/auth1-dev…auth6-dev`). Không còn phát triển BATCH-12 đang hoạt động; không KRaft; không chạy full regression bổ sung.

## 1. Nghĩa vụ vận hành còn lại (follow-up)
| # | Nghĩa vụ | Hiện trạng | Chủ |
|---|---|---|---|
| F1 | Đối tượng hoãn migration lịch sử: 49 bản ghi `DEFERRED_HISTORICAL_TIMEZONE_UNRESOLVED` (47 admin_user_audit, 2 security_event) | Giữ nguyên, registry `auth6-dev/deferred-historical-timezone-unresolved.txt`; chỉ xử lý khi có bằng chứng múi giờ mới | Owner/TL |
| F2 | Backup theo lịch | `scripts/audit-cutover/backup-periodic.sh` đã verify; CHƯA đăng ký task lịch, chưa có chính sách giữ lại | Owner |
| F3 | Backup ngoài máy | Chưa có vị trí; mọi backup cùng máy/ổ D: | Owner |
| F4 | Kafka TLS | SASL_PLAINTEXT | BATCH-14 |
| F5 | Monitoring/Prometheus/alert | Chưa có | BATCH-14 |
| F6 | Xoay credential cũ trên 2 PostgreSQL đã dừng | Không bật lại để xoay; xoay trước khi dùng lại | Owner |
| F7 | `kafka-security-init` truyền SCRAM secret qua args trong container | Cải tiến | BATCH-14 |
| F8 | Ticketing Dev vẫn image AUTH-3 (REV2 không đổi runtime) | Đồng bộ ở đợt triển khai sau | TL/B08 |
| F9 | BATCH-08 migration V24–V26 | KHÔNG áp dụng lên Dev khi chưa có ủy quyền | Owner |

## 2. Danh sách dọn dẹp an toàn (chưa xóa gì; cần Owner cho phép từng nhóm)
**Có thể dọn:** container `postgres-identity-service`, `postgres-ticketing-platform` (Exited, đã cô lập); container one-shot Exit 0 `kafka-security-init`, `kafka-provision`, `postgres-provision` (tạo lại khi `up`, an toàn nhưng không cần dọn); file `docker/dev/compose.dev-auth3.yml`, `docker/dev/compose.auth4-importer.yml` (đã thay bởi `compose.dev.yml`, `compose.dev-importer.yml`); volume mồ côi `reliable-event-ticketing_postgres-data` (bản chụp cũ), `b02-wp01-20261210_*`.
**Phải giữ:** volume PG target `reliable-event-ticketing_postgres-audit-target-data`; volume Kafka/ZooKeeper/object-storage/keys đang dùng; volume PG cũ `postgres-identity-data`, `postgres-ticketing-platform-data` (rollback); image `*:pre-auth3`, `identity-service:local` (rollback), `:auth4-backfill`/`:dev-rev2`; toàn bộ `D:/Dev/project-backups/*` và `audit-auth3/rollback`.
**Không thuộc dự án (không đụng):** `techradar-*`, `test_postgres_data`, `qa-b08-*`, volume ẩn danh.
Chi tiết: `docs/qa/centralized-audit/phase13/auth6-dev/inventory-stopped-and-rollback.txt`.

## 3. Bàn giao SESSION-B08
Đã gửi: snapshot ổn định `D:/Dev/project/reliable-event-ticketing-acceptance-b12` + delta REV2 (`auth4-dev/acceptance-snapshot-rev2-delta.txt`, 14 file); không chạm đường check-in offline/AE-OFF; Dev chưa có V24–V26; B08 tự `clean verify` trong bản sao riêng.
