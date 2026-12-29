# INFRA-CLEANUP — Báo cáo hợp nhất cấu hình triển khai (Development)

Ngày 2026-12-16/17. Phạm vi: cấu hình, không đổi kiến trúc, không đổi mã production, **không đụng service Dev đang chạy** (Dev vẫn `healthy`, không `up/restart/recreate`). Không stage/commit/tag/push.

## 1. Before / after
| Hạng mục | Trước | Sau |
|---|---|---|
| Điểm vào Dev | base trong bản snapshot + `compose.dev.yml` (volume hash cố định) + 2 override cũ; dễ gọi nhầm | **một** quy trình: `scripts/audit-cutover/dev-compose.sh` = `docker-compose.yml` (base duy nhất) + `compose.local.yml` tuỳ chọn (riêng máy, git-ignored) |
| Cài mới | không tái lập được (override phụ thuộc volume có sẵn) | chỉ cần base + `.env`; đã chứng minh bằng cài sạch cô lập |
| Volume Kafka/ZooKeeper | ẩn danh (mất khi tạo lại container nếu không gắn tay) | có tên (`kafka-data`, `kafka-secrets`, `zk-data`, `zk-log`, `zk-secrets`) |
| Job một lần | mỗi lần chạy để lại volume ẩn danh (104 volume mồ côi trên máy) | `tmpfs`, không rò volume |
| Cờ payment / legacy writer / rate limit | payment & legacy chỉ ở override cố định; `SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS` có trong env nhưng **không được truyền** | truyền qua base với mặc định an toàn (MOCK/FREE, VNPay tắt, legacy tắt, rate limit 5) |
| `.env.example` | thiếu 14 biến; comment payment lỗi thời; `ALLOW_FORCE_OUTCOME=true` | đủ biến, comment đúng, `ALLOW_FORCE_OUTCOME=false`, 2 cờ legacy = false |
| Build context frontend | 276 file, gồm 166 file QA/log/kết quả test (`tmp/`, `test-results/`) | 109 file; không còn `.log/.pem/tmp/test-results` |
| Build context backend | 811 file, sạch | 811 file; thêm loại trừ `.p12/.jks/.dump/.bak/.zip/...` phòng ngừa |
| Build image Dev | từ cây làm việc đổi liên tục | chỉ từ snapshot đóng băng (`dev-build.sh`); wrapper từ chối `build` |

## 2. Sai lệch thực tế đã phát hiện và sửa
1. `.env.example` bật Force Outcome mặc định (cài mới theo ví dụ sẽ vi phạm "Force Outcome disabled") → `false`.
2. Biến `SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS` nằm trong `.env.example` và file secrets Dev (=30) nhưng Compose không truyền → vô tác dụng âm thầm. Nay được truyền (mặc định 5). Để cấu hình hiệu lực **không đổi** (đang chạy = 5), dòng `=30` trong file secrets Dev (ngoài repo) đã được **comment**.
3. Cờ payment/legacy ở override cố định giá trị → biến trong `.env` bị bỏ qua. Nay là biến có mặc định.
4. Comment `.env.example` nói "pass-through sẽ thêm khi duyệt Sandbox" nhưng đã có override → viết lại.
5. 14 biến Compose không có trong `.env.example` → bổ sung (đã kiểm: 0 thiếu).
6. Volume Kafka/ZooKeeper ẩn danh + job rò volume ẩn danh (xem trên).
7. Build context frontend chứa artefact QA (xem trên). `.dockerignore` cấp module (`backend/*/.dockerignore`) **không có tác dụng** vì context là `backend/` — chỉ `backend/.dockerignore` được dùng (giữ nguyên, ghi nhận).
8. Dev-seed Flyway (`classpath:db/dev-seed`: admin demo công khai) đang bật trong `.env.example` và trong env Dev → **giới hạn bảo mật**, nêu ở mục 7; không sửa dữ liệu/service Dev.
Không có biến dead trong 3 service (kiểm theo tên thuộc tính trong mã; chỉ còn biến framework Spring).

## 3. Topology Compose cuối (không đổi kiến trúc)
postgres (1 instance, DB `identity_service`, `ticketing_platform`, `audit_service`, role owner/runtime/read-only tách biệt) + `postgres-provision`; zookeeper; kafka-security-init → broker (SASL/SCRAM-SHA-512 + ACL) → kafka-provision; kafka-ui; object-storage; identity-service, ticketing-platform, audit-service; frontend (NGINX). Một mạng mặc định. Cổng host: frontend 5173, identity 8087, ticketing 8091 (LAN, cho thiết bị di động); `127.0.0.1` only: PostgreSQL 5436, broker 9092, Kafka UI 8086, object storage 9000/9001; **không publish**: audit-service, ZooKeeper, cổng quản lý.

## 4. Ma trận biến môi trường
`docs/design/centralized-audit/phase13-env-matrix.md` (60 biến: thành phần, bắt buộc/tuỳ chọn, mặc định, nhạy cảm, có trong `.env.example`/secrets Dev, tham chiếu mã, nguồn triển khai, thứ tự ưu tiên). Không chứa giá trị bí mật.

## 5. Kiểm chứng (bằng chứng: `docs/qa/centralized-audit/phase13/infra-cleanup/`)
- `docker compose config --quiet`: base + `.env.example` OK; Dev (wrapper) OK; stack cô lập OK. So sánh cấu hình đã resolve **cũ vs mới** của Dev: chỉ khác đường dẫn bind-mount/build context và tên khoá volume ZooKeeper (cùng volume thật); hai cờ không đổi giá trị hiệu lực.
- **Cài sạch cô lập** (project `ret-infra-verify`, cổng 55xxx, volume riêng, secrets sinh ngẫu nhiên, không `compose.local.yml`, image tái dùng từ bản đã chấp nhận — không build lại): 8 dịch vụ `healthy`, 3 job một lần Exit 0; Flyway identity V8 / ticketing V23 / audit V4; chỉ MOCK được cung cấp; VNPay tắt; legacy writer tắt; `/internal/*` qua NGINX → 404; audit API không token → 401; chuỗi ledger → Kafka → central hoạt động (central == ledger).
- **Idempotency**: chạy lại `kafka-security-init`, `kafka-provision`, `postgres-provision` 2 lần → topic (25), ACL (69 mục/28 tài nguyên), role/owner/grant PostgreSQL **giống hệt**; không phát sinh volume mồ côi (104 → 104).
- **Restart & volume có sẵn**: `restart` toàn stack; sau đó `--force-recreate` zookeeper + postgres + broker: dữ liệu người dùng, Flyway, topic/ACL còn nguyên, central == ledger, kiểm thử đăng nhập/sự kiện đạt. Lưu ý thời điểm: sau restart consumer group cần ~1–3 phút re-join; lần chạy đầu của kiểm tra "PUBLISHED" fail do assert chạy sớm 1 giây — đã ghi chú trong log, chạy lại đạt.
- Stack cô lập đã gỡ bằng `down -v` **chỉ của project `ret-infra-verify`** (0 container, 0 volume còn lại); 4 tag `qa-infra/*:verify` đã bỏ. Dev không bị ảnh hưởng.
- Reproducible build: **không build lại** (tái dùng bằng chứng AUTH-3/AUTH-4 và khớp 14 file delta REV2); bổ sung `dev-build.sh` + chỉ dùng snapshot. Không chạy regression backend (không đổi mã).
- Selftest wrapper (không gọi docker): từ chối `down/rm/kill/prune/-v/--remove-orphans/build/--build`, cho phép `config/ps/up --no-deps/logs/restart`.

## 6. Phân loại dọn dẹp (CHƯA xóa gì; mọi xóa cần Owner cho phép)
| Tài nguyên | Phân loại |
|---|---|
| Container chạy: postgres, zookeeper, broker, kafka-ui, object-storage, identity-service, ticketing-platform, audit-service, frontend | KEEP |
| Job một lần Exit 0: `postgres-provision`, `kafka-security-init`, `kafka-provision` (và định nghĩa trong Compose) | KEEP (định nghĩa DO_NOT_REMOVE; container tự tạo lại khi `up`) |
| Container dừng `postgres-identity-service`, `postgres-ticketing-platform` | ARCHIVE → SAFE_TO_REMOVE_AFTER_APPROVAL sau khi Owner xác nhận không rollback về 2 PG |
| Volume `reliable-event-ticketing_postgres-audit-target-data` | DO_NOT_REMOVE (PG đang dùng) |
| Volume Kafka/ZooKeeper đang gắn (5 volume hash: `a0294a8d…`, `6e15ed1d…`, `1e65b464…`, `76e10d60…`, `f3ac63c8…`), `…object-storage-data`, `…identity-service-keys`, `…ticketing-platform-keys` | DO_NOT_REMOVE |
| Volume `…postgres-identity-data`, `…postgres-ticketing-platform-data` (PG cũ, rollback) | DO_NOT_REMOVE (rollback) |
| Volume `…postgres-data` (bản chụp cũ, không container nào dùng) | OPTIONAL → SAFE_TO_REMOVE_AFTER_APPROVAL sau khi Owner xác nhận không còn cần |
| `b02-wp01-20261210_*` (3 volume, stack WP01 cũ), `test_postgres_data` | OPTIONAL (Owner xác nhận nguồn gốc) |
| 104 volume ẩn danh mồ côi (phân loại theo nội dung, đọc-only): 55 rỗng (rác job), 44 thư mục PostgreSQL (≈3,3 GB, chưa rõ chủ: QA/stack cũ), 1+2 dữ liệu Kafka, 1 cache Maven, 1 Redis | 55 rỗng: SAFE_TO_REMOVE_AFTER_APPROVAL (xoá từng volume theo tên); 44 PG + Kafka: OPTIONAL/KHÔNG xoá đến khi từng volume được xác định chủ; **không dùng prune** |
| Image rollback `identity-service:pre-auth3`, `ticketing-platform:pre-auth3`, `reliable-event-ticketing-frontend:pre-auth3`; `identity-service:local` (AUTH-3) và `ticketing-platform:local`, `audit-service:local`, frontend `:local` (đang chạy) | DO_NOT_REMOVE |
| `identity-service:dev-rev2`, `identity-service:auth4-backfill`, `ticketing-platform:auth4-backfill` | KEEP (runtime REV2 / importer) |
| `qa-b08/*`, `test-frontend:latest`, tài nguyên `techradar-*` | không thuộc dự án này / do SESSION-B08 quản lý — không đụng |
| Backup `D:/Dev/project-backups/*` (auth2, auth3 gồm rollback/kafka-volumes, auth4, auth5, auth5-final, auth6, target-periodic) | DO_NOT_REMOVE (ARCHIVE khi có bản ngoài máy) |
| Cấu hình repo: `compose.dev-auth3.yml`, `compose.auth4-importer.yml`, `compose.dev.yml` | ARCHIVED (đã chuyển vào `docs/qa/centralized-audit/phase13/archive-compose/`, không còn tham chiếu hoạt động) |
| `docker/dev/compose.dev-importer.yml`, `docker/qa/compose.isolated.yml`, `docker/qa/compose.b08.yml`, `docker/postgres/init.sql` | KEEP |

## 7. Giới hạn vận hành còn lại
Chưa có lịch backup tự động và backup ngoài máy; Kafka SASL_PLAINTEXT (chưa TLS); chưa Prometheus/alert (BATCH-14); `kafka-security-init` truyền SCRAM secret qua tham số trong container; identity/ticketing chạy root trong container (audit-service đã non-root) — cải tiến BATCH-14; Identity/Ticketing publish ra LAN (cần cho thiết bị di động; `/internal/**` có credential riêng và NGINX chặn); **Dev đang bật `db/dev-seed` (admin demo công khai) — cần Owner quyết định vô hiệu hoá/đổi mật khẩu**; lần `up -d` đầy đủ kế tiếp trên Dev sẽ tạo lại postgres/identity/ticketing một lần (đường dẫn bind-mount đổi) — cần phê duyệt; credential cũ trên 2 PG dừng chưa xoay; Ticketing Dev vẫn image AUTH-3.

## 8. Sẵn sàng tích hợp BATCH-08 và delta cấu hình
Dev **chưa** nhận chức năng BATCH-08 và **không** áp dụng V24–V26. Khi triển khai tích hợp (cần ủy quyền): (1) backup ticketing; (2) build image từ snapshot B08 đã chấp nhận bằng `dev-build.sh`; (3) khoá ký trust-bundle RS256 riêng, ngoài git, mount read-only: `TICKETING_CHECKIN_OFFLINE_BUNDLE_SIGNING_KEY_PATH`, `TICKETING_CHECKIN_OFFLINE_BUNDLE_KEY_ID` (+ tuỳ chọn `…_RETIRING_KEYS`, `…_TTL_SECONDS` mặc định 21600) — thêm volume mount cho `ticketing-platform` trong `compose.local.yml`, không sửa base; (4) `TICKETING_CHECKIN_OFFLINE_AUDIT_ENABLED=true` (mặc định đã là true trong code B08); (5) Flyway ticketing áp dụng V24–V26 khi khởi động (runtime role không DDL; owner role `ticketing_app` chạy Flyway); (6) tạo lại `ticketing-platform` (+ frontend nếu đổi). Tài nguyên QA của B08 giữ cô lập (`docker/qa/compose.b08.yml`, project `qa-b08-live`, cổng 56xxx). Không cần đổi base compose cho B08 ngoài mount khoá.

## 9. Tệp đã sửa/tạo
Sửa: `docker-compose.yml`, `.env.example`, `.gitignore`, `backend/.dockerignore`, `frontend/.dockerignore`, `docs/setup.md`, `scripts/audit-cutover/dev-compose.sh`, `scripts/audit-cutover/auth4-dryrun.sh`. Tạo: `docker/dev/compose.local.example.yml`, `docker/dev/compose.local.yml` (git-ignored, riêng máy), `docker/dev/README.md` (viết lại), `scripts/audit-cutover/dev-build.sh`, `docs/dev-deployment.md`, `docs/design/centralized-audit/phase13-env-matrix.md`, báo cáo này, `docs/qa/centralized-audit/phase13/infra-cleanup/*`, `docs/qa/centralized-audit/phase13/archive-compose/*` (3 override cũ đã chuyển vào). Ngoài repo: `D:/Dev/project-secrets/dev-auth3.env` (comment 1 dòng rate limit).

## 10. Cập nhật sau triển khai BATCH-08 lên Dev (SESSION-B08, đã được Owner cho phép)
Dev nay chạy `ticketing-platform:b08`, `audit-service:b08`, `reliable-event-ticketing-frontend:b08` (identity vẫn `dev-rev2`); Flyway ticketing v26. `docker/dev/compose.local.yml` được B08 bổ sung (bản sao lưu: `D:/Dev/project-secrets/batch08/compose.local.yml.before-b08`). Kiểm tra độc lập của audit (chỉ đọc): tất cả container healthy; ledger ticketing 1342 = PUBLISHED 1342 = central 773 IMPORTED + 569 LIVE; ingestion failure 0; legacy 528/12 không đổi. Phân loại tài nguyên: image `:b08` = KEEP (đang chạy); image `:local` (AUTH-3) = DO_NOT_REMOVE (rollback, nay không còn container dùng). Dev chứa dữ liệu test `LIVE-B08-*` và Dataset v7. B08 báo `AUDIT_RECONCILIATION_CREDENTIAL_TICKETING` của Dev đã lộ trong output công cụ của họ (không ghi vào file): cần Owner quyết định xoay (phải đặt lại biến ở file secrets Dev và tạo lại ticketing-platform + audit-service).
