# Hướng dẫn triển khai Development chính thức

Phạm vi: stack Development (3 backend, một PostgreSQL chứa 3 database, ZooKeeper + Kafka Broker + Kafka UI, object storage, NGINX/frontend). Cài mới làm theo được **không cần container nào có sẵn**. Hướng dẫn chạy nhanh trên laptop vẫn ở `docs/setup.md`.

## 1. Điều kiện
Docker Engine + Docker Compose v2.24+ (cần `!override`/`!reset` cho cấu hình QA), Git Bash hoặc shell POSIX cho các script, ~8 GB RAM trống cho cả stack.

## 2. Cấu hình
1. `cp .env.example .env` (hoặc một file ngoài repo, dùng qua `AUDIT_ENV_FILE`). **Thay mọi mật khẩu**; Kafka ≥ 16 ký tự `[A-Za-z0-9._-]`, các credential service-to-service ≥ 32 ký tự. `.env`, khoá ký và backup **không** vào Git hay build context.
2. Mặc định an toàn của Compose: thanh toán MOCK/FREE, VNPay tắt, Force Outcome tắt, legacy audit writer tắt. `IDENTITY_SERVICE_FLYWAY_LOCATIONS` trong `.env.example` có `classpath:db/dev-seed` (admin demo công khai): **bỏ phần này** ở mọi môi trường dùng chung.
3. Ma trận biến: `docs/design/centralized-audit/phase13-env-matrix.md`.
4. Máy đã có dữ liệu (volume sẵn có): sao `docker/dev/compose.local.example.yml` thành `docker/dev/compose.local.yml` (git-ignored) và điền tên volume/tag image hiện có. Bản cài mới **không** cần file này.

## 3. Build (từ snapshot đóng băng, không từ cây làm việc đang thay đổi)
`scripts/audit-cutover/dev-build.sh <thư-mục-snapshot> <tag>` tạo `identity-service:<tag>`, `ticketing-platform:<tag>`, `audit-service:<tag>`, frontend `:<tag>` (không bao giờ ghi đè `:local`). Cài mới nhanh nhất: `docker compose up -d --build` ở thư mục snapshot đã chấp nhận.

## 4. Khởi động — một quy trình duy nhất
```
scripts/audit-cutover/dev-compose.sh config --quiet    # kiểm tra cấu hình (không in bí mật)
scripts/audit-cutover/dev-compose.sh up -d             # cài mới / đã khớp cấu hình
scripts/audit-cutover/dev-compose.sh ps
```
Wrapper = `docker-compose.yml` (base) + `docker/dev/compose.local.yml` nếu có; từ chối `down`, `rm`, `kill`, `prune`, `-v`, `--remove-orphans`, `build`, `--build`. Kiểm tra guard không gọi docker: `dev-compose.sh --selftest`. Thứ tự do `depends_on` đảm bảo: postgres → `postgres-provision` (role/DB audit, idempotent) → kafka-security-init → broker → `kafka-provision` (topic + ACL, idempotent) → identity → ticketing → audit-service/frontend. Không khởi động PostgreSQL cũ (`postgres-identity-service`, `postgres-ticketing-platform` đã loại khỏi cấu hình; chỉ còn là container dừng).
**Lưu ý đã biết (một lần):** đổi base từ bản snapshot sang repo làm đổi đường dẫn bind-mount nên lần `up -d` *đầy đủ* đầu tiên trên Dev hiện tại sẽ tạo lại `postgres`, `identity-service`, `ticketing-platform` và các job một lần (dữ liệu volume giữ nguyên). Cần Owner cho phép; muốn tránh, tạo lại có chọn lọc: `up -d --no-deps <service>`.

## 5. Kiểm tra sức khoẻ
Mọi dịch vụ `healthy` (`ps`); `curl http://localhost:5173/healthz` → `ok`; `/internal/...` qua NGINX → 404; `/api/admin/audit/events` không token → 401. Sau đăng ký/đăng nhập thử: `audit_source_event` (ledger) = `audit_events` (central) cho service đó (trễ ≤ vài chục giây sau restart), `audit_ingestion_failures` = 0. Cổng quản lý (`9087`, `9091`, `8093`) không publish.
Kafka UI chỉ `127.0.0.1:8086`; PostgreSQL `127.0.0.1:5436`; broker `127.0.0.1:9092`; object storage `127.0.0.1:9000/9001`. `audit-service` và ZooKeeper không publish cổng. Identity (8087) và Ticketing (8091) publish ra LAN cho thiết bị di động — endpoint `/internal/**` vẫn đòi credential riêng.

## 6. Backup / khôi phục
`scripts/audit-cutover/backup-periodic.sh` (3 DB + globals, mỗi bản restore thử và so số dòng, SHA-256; mặc định `D:/Dev/project-backups/audit-target-periodic`, không tự xóa). Bản đơn lẻ: `backup-and-verify.sh`. Khôi phục: `pg_restore` vào database tạm, so sánh, rồi mới thay thế (xem `docs/postgres-migration.md`). **Hạn chế:** backup chỉ cùng máy; chưa đăng ký lịch; chưa có bản ngoài máy.

## 7. Bảo trì và dừng an toàn
Dừng tạm: `dev-compose.sh stop` (giữ container + dữ liệu); khởi động lại `start`/`restart <service>`. KHÔNG dùng `down -v`, `docker volume prune`, `docker system prune`. Volume cần giữ: PostgreSQL (`postgres-data`), `kafka-data/kafka-secrets`, `zk-data/zk-log/zk-secrets`, `object-storage-data`, `*-keys`. Đổi mật khẩu Kafka: sửa `.env` rồi chạy lại `kafka-security-init`; đổi mật khẩu DB: chạy lại `postgres-provision` (cả hai idempotent).
Importer lịch sử (đã hoàn tất AUTH-5): `scripts/audit-cutover/auth4-dryrun.sh` với `docker/dev/compose.dev-importer.yml`, chỉ `run --no-deps`.

## 8. Xử lý sự cố
| Triệu chứng | Nguyên nhân / cách xử lý |
|---|---|
| `config` báo thiếu `X` | biến bắt buộc chưa có trong env-file (`:?`) |
| broker không healthy | `kafka-security-init` chưa xong hoặc ZooKeeper volume khác; xem `logs kafka-security-init` |
| ticketing/audit chờ mãi | cần identity healthy; xem `logs identity-service` |
| central chậm hơn ledger sau restart | consumer group đang re-join (≤ ~3 phút); không phải mất dữ liệu |
| `up` báo "orphan containers" | hai PostgreSQL cũ đang dừng; bỏ qua, không dùng `--remove-orphans` |
| mất dữ liệu sau `up` | kiểm tra `docker/dev/compose.local.yml` trỏ đúng volume cũ trước khi `up` |

## 9. Dọn dẹp triển khai cũ
Chỉ sau khi Owner cho phép từng nhóm. Phân loại đầy đủ: `docs/design/centralized-audit/phase13-infra-cleanup-report-vi.md` §6. Không xoá khi chưa có phê duyệt: container PostgreSQL cũ, volume PG cũ, image `*:pre-auth3`, backup.

## 10. Soát vé offline và nâng phiên bản

> BATCH-14/15 thêm: dịch vụ `object-storage-provision`, `offline-key-init`, `mailpit` và `demo-seed` trong `docker-compose.yml`; `.env.example` mới có `DEMO_SEED_*`, `MAIL_HOST=mailpit`, `TICKETING_CHECKIN_OFFLINE_BUNDLE_*`. Trên Development giữ `DEMO_SEED_ENABLED=false` (mặc định Compose cũng là `false`) và để `MAIL_*` của môi trường. Danh sách kiểm trước khi deploy: [qa/batch-15/final-report-vi.md](../qa/batch-15/final-report-vi.md) mục 7. Sự cố và khôi phục: [runbook.md](runbook.md).

- Offline cần khóa ký bundle RS256 riêng, nằm ngoài git, mount chỉ đọc: `TICKETING_CHECKIN_OFFLINE_BUNDLE_SIGNING_KEY_PATH`, `TICKETING_CHECKIN_OFFLINE_BUNDLE_KEY_ID` (tùy chọn `…_RETIRING_KEYS`, `…_TTL_SECONDS`). Cách tạo khóa: `docs/setup.md` mục "Soát vé offline".
- Trước khi nâng phiên bản: backup cả ba database và kiểm tra khôi phục được; Flyway áp dụng migration mới khi service khởi động và không có đường lùi ngoài khôi phục backup.
- Dùng `docker/qa/compose.b08.yml`, `compose.b09.yml` cho kiểm thử cô lập.
