# BATCH-15: báo cáo cuối

Ngày 2026-12-18. Nhánh `feat/batch-14-hardening`, **toàn bộ chưa commit**. Chưa deploy, chưa đụng Development.
Mục tiêu: `BATCH_15_READY_FOR_APP07_FINAL_VERIFICATION`. Kết luận ở mục 8.

## 1. Tóm tắt

| WP | Nội dung | Trạng thái | Bằng chứng |
|---|---|---|---|
| WP15-01 | Kiểm kê QA | Xong | bảng này, [evidence/MANIFEST.md](evidence/MANIFEST.md) |
| WP15-02 | CI/CD | Một phần: giữ `ci.yml` (job docker xây `demo-seed`, `DEMO_SEED_ENABLED=false`); **không** thêm job `-Pintegration-tests`/Trivy (trùng PR CI đã mở, cần duyệt) | mục 6 |
| WP15-03 | Compose/env nhất quán | Xong: `docker compose --env-file .env.example config --quiet` OK; thêm `object-storage-provision`, `demo-seed`, `DEMO_SEED_*` | [fresh-clone-verification.md](../../operations/fresh-clone-verification.md) |
| WP15-04 | Backup/restore | Xong: diễn tập khôi phục ba database PASS | [evidence/restore/](evidence/restore/) |
| WP15-05 | Runbook | Xong | [runbook.md](../../operations/runbook.md) |
| WP15-06 | Cảnh báo | Một phần: 8/8 rule qua `promtool test rules`; 2/8 đã cháy thật ở B14 (ServiceDown, OutboxBacklog); metric tồn tại ở service thật | [evidence/alert-rules-unit-tests.txt](evidence/alert-rules-unit-tests.txt), [evidence/alert-metrics-presence.txt](evidence/alert-metrics-presence.txt) |
| WP15-07 | Build tái lập | Một phần: build từ nguồn sạch OK (6 phút 46 giây); tag image nền là tag trôi (xem mục 6) | fresh-clone |
| WP15-08 | Bộ dữ liệu demo thống nhất | Xong, có giới hạn đã nêu | [fresh-clone-verification.md](../../operations/fresh-clone-verification.md) |
| WP15-09 | REL-01, NOTIF-01, httpcore5, transaction | Xong | [risk-assessments.md](risk-assessments.md) |
| WP15-10 | Hồi quy cuối | Không chạy lại toàn bộ (mục 5) | mục 5 |
| WP15-11 | Sẵn sàng deploy Dev | Danh sách kiểm (mục 7), không deploy | mục 7 |
| Bắt buộc | Fresh Clone + Compose + Demo Dataset | **PASS có bằng chứng thực thi** (sau khi sửa 5 lỗi tìm thấy) | [fresh-clone-verification.md](../../operations/fresh-clone-verification.md) |

## 1b. Bổ sung sau yêu cầu bàn giao đầy đủ (2026-12-18)

Thêm Mailpit mặc định (hết `FAILED SMTP_AUTH`), `offline-key-init` (offline check-in chạy ngay), kịch bản dữ liệu "Soát vé thử trên điện thoại" (12 vé), tham số hóa `mobile-up/down.ps1`, kiểm tra trước trong `mobile-prepare`, và hướng dẫn đầy đủ [../../mobile-checkin-testing.md](../../mobile-checkin-testing.md). Kiểm chứng lại bằng clone sạch lần hai: [fresh-clone-verification.md](../../operations/fresh-clone-verification.md#vòng-2-dữ-liệu-hoàn-chỉnh-và-thử-soát-vé-điện-thoại-2026-12-18). Quyết định 1 ở mục 8 (Mailpit) vì thế đã được thực hiện. **Chưa có**: thử trên điện thoại thật cho bản clone này (chỉ iPhone Safari tab của SESSION-MOBILE có bằng chứng phần cứng).

## 2. Kết quả đo và kiểm thử trong B15

- **NFR-11 trên image cuối** (`eh-b15`, 4 vCPU, 60 người dùng): warm-up, tìm kiếm, đặt/thanh toán, soát vé đều PASS; bất biến = 0; 0 dòng log `ERROR`. Thanh toán → vé: p50 12,97 giây, p95 14,65 giây (B14: khoảng 7–10 giây; máy đang bận hơn, không có ngưỡng).
- **Khôi phục:** identity 10 bảng/4008 dòng (Flyway 8), ticketing 27 bảng/47.720 dòng (V30), audit 8 bảng/16.934 dòng (4). Schema, owner/quyền, số constraint/index/sequence/trigger, checksum Flyway, số dòng từng bảng đều khớp; bất biến nghiệp vụ trên bản khôi phục = 0.
- **Auth/authz và soát vé online:** `sec02-live.mjs` 28/28 PASS trên image cuối (email chưa xác minh bị chặn 403, QR không lộ, reset mật khẩu không xác minh email, thiết bị quét `ACCEPTED` rồi `DUPLICATE`) → [evidence/authz/](evidence/authz/sec02-live-result.json).
- **Soát vé offline:** 10 cổng đồng thời, 1870 mục: 800 chấp nhận, 10 từ chối do chữ ký sai, 10 trùng, 10 quan sát; `outcome_unexpected=0`, 0 lỗi máy chủ, p95 1,33 giây (ngưỡng 2 giây); bất biến SQL offline và online đều 0 → [evidence/offline/](evidence/offline/).
- **Bộ dữ liệu demo:** idempotent kiểm hai lần (stack B15 và stack sạch), restart và tạo lại container không nhân đôi dữ liệu.
- **CVE Spring (Identity, Audit):** `ViewRenderingSurfaceIT` 2/2 PASS mỗi service (ticketing 3/3 ở B14) → NOT_AFFECTED có bằng chứng runtime cho cả ba.
- **NOTIF-01:** sửa thứ tự claim; `Batch10NotificationIT` 28/28 PASS (gồm test mới N14b).

## 3. Lỗi và rủi ro tìm thấy trong B15

1. Stack mới không có bucket/tài khoản object storage → tải ảnh 503. **Đã sửa** (`object-storage-provision`).
2. Job demo bị giới hạn auth 5 yêu cầu/phút/IP; lần chạy lỗi giữa chừng bị coi là dữ liệu lạ; chuyển vé/soát vé chạy trước khi vé phát hành; `seed.sh` bị Git Bash đổi đường dẫn. **Đã sửa**, chi tiết ở fresh-clone-verification.
3. `restore-drill.sh`: so sánh schema bị nhiễu do token `\restrict` và cách PostgreSQL in lại CHECK. **Đã xử lý** bằng chuẩn hóa có chú thích.
4. Thư không giao được trên stack mặc định: `MAIL_HOST` mẫu là Mailtrap sandbox không có tài khoản (không có thư nào rời máy). **Chưa sửa**, cần quyết định của Owner (mục 8).
5. Mật khẩu ADMIN demo cố định `Admin@12345` (Flyway `db/dev-seed`), `SEED_ADMIN_PASSWORD` không có tác dụng với tài khoản này. Ghi trong tài liệu.

## 4. Quyết định rủi ro (chi tiết ở [risk-assessments.md](risk-assessments.md))

- REL-01: không cần claim/lease; `SKIP LOCKED` an toàn cho mất/trùng; thứ tự giữa bản sao không bảo đảm → chạy một bản sao `ticketing-platform`.
- httpcore5: theo dõi, không ghim thủ công.
- Transaction boundary: không thêm `@Transactional`.
- NOTIF-01: đã sửa.

## 5. Hồi quy cuối (WP15-10)

Không chạy lại hồi quy toàn bộ, vì nền mã nguồn không đổi so với lần hồi quy B14 đã được chấp nhận, ngoài một dòng `ORDER BY` (NOTIF-01) và các test/script/compose/docs. Đã chạy có chọn lọc: `Batch10NotificationIT` 28/28; `PaymentRecoveryIT` 43/43 và 12 test đơn vị gói `notification` (mục 9); `ViewRenderingSurfaceIT` hai service mới; `docker compose --env-file .env.example config --quiet`; kiểm tra cú pháp script; build và chạy lại toàn bộ stack từ nguồn sạch (có chạy tích hợp end to end qua giao diện web, thay cho hồi quy giao diện). Không chạy: frontend lint/test/build (không đổi mã frontend ở B15).

## 6. Giới hạn và việc còn lại (có theo dõi)

- 6/8 cảnh báo mới chỉ kiểm bằng `promtool` (logic rule) và sự tồn tại của metric, chưa cháy thật (cần `for` 2 đến 15 phút mỗi rule). Đã cháy thật ở B14: ServiceDown, OutboxBacklog.
- Chưa chạy hai container `ticketing-platform` cùng lúc (REL-01 dựa trên đọc mã và kiểm chứng ngữ nghĩa ở mức cơ sở dữ liệu).
- Image nền dùng tag trôi (`eclipse-temurin:21-jre-alpine`, `node:22-bookworm-slim`, `nginxinc/nginx-unprivileged:stable-alpine`, `postgres:16-alpine`, Kafka 7.5.0); phụ thuộc Maven/npm được khóa bằng BOM và `package-lock.json`. Ghim theo digest làm mất bản vá bảo mật tự động; cần quyết định chính sách.
- CI chưa chạy `-Pintegration-tests` (52 + 7 + 6 lớp IT cần Testcontainers) và chưa quét Trivy; đề xuất thêm sau khi PR CI hiện có được hợp nhất.
- Backup chỉ cùng máy, chưa có lịch, chưa có bản ngoài máy.
- Bộ dữ liệu demo không có kịch bản offline sync, đối soát tài chính và báo cáo; các luồng này được kiểm riêng (mục 2). Lần nạp đầu mất khoảng 15 phút.
- Kiểm tra bản sạch mới chạy trên một máy (Windows 11, Docker Desktop); chưa chạy trên Linux/macOS.
- B14 còn lại: Lighthouse TBT không chứng minh cải thiện; CLS/bundle của Admin Audit Overview thuộc backlog frontend.

## 7. Danh sách kiểm sẵn sàng deploy Development (WP15-11, chưa thực hiện)

1. Build image từ snapshot đóng băng với tag riêng (`scripts/audit-cutover/dev-build.sh`), không ghi đè `:local`.
2. Flyway ticketing sẽ áp `V30` (chỉ tạo index, cộng thêm); identity và audit không có migration mới trong B14/B15. Chạy `restore-drill.sh` hoặc `backup-periodic.sh` ngay trước khi deploy.
3. `.env` Dev: `API_BIND_ADDRESS` mặc định là `127.0.0.1`; **đặt `0.0.0.0` nếu thiết bị di động trong LAN cần gọi 8087/8091**. `*_TRUSTED_PROXY_HOST=frontend` đã mặc định trong compose.
4. Dịch vụ mới `object-storage-provision` (idempotent, dùng cùng khóa `OBJECT_STORAGE_APP_*` đã có); `ticketing-platform` chờ nó nên lần `up` đầu tạo lại container.
5. `demo-seed`: giữ `DEMO_SEED_ENABLED=false` trong `.env` Dev (mặc định của compose cũng là `false`); ngay cả khi bật, job từ chối nạp vào stack đã có dữ liệu.
6. Image chạy `app` không phải root; volume khóa cũ được chown khi khởi động (đã kiểm trên volume do root tạo ở B14). Sao lưu khóa QR/JWT trước.
7. Chạy `docker compose config --quiet`, health, `reconciliation/status`, `verify.sql` sau deploy.
8. Cần Owner cho phép trước khi `up -d` đầy đủ trên Dev (xem `dev-deployment.md`, mục 4).

## 8. Kết luận và quyết định cần Owner

Trạng thái: `BATCH_15_READY_FOR_APP07_FINAL_VERIFICATION` với các giới hạn ở mục 6.

Cần quyết định (không chặn):
1. Thêm profile Compose tùy chọn chạy Mailpit để demo xem được thư (thêm một image mới, cần duyệt theo `AGENTS.md`).
2. Chính sách ghim digest image nền.
3. Thêm job CI cho `-Pintegration-tests` và Trivy.
4. Có chạy hai replica `ticketing-platform` thật để đóng REL-01 ở mức thực nghiệm hay không.

## 9. Kết quả chạy chọn lọc cuối

Sau thay đổi NOTIF-01: `Batch10NotificationIT` 28/28, `PaymentRecoveryIT` 43/43, các test đơn vị gói `notification` 12/12 (tổng 83, BUILD SUCCESS, `-Pintegration-tests`). Chi tiết: [evidence/MANIFEST.md](evidence/MANIFEST.md).
