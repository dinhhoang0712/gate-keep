# BATCH-08 — Báo cáo triển khai môi trường Development

Ngày: 2026-12-17 · Người thực hiện: SESSION-B08 · Căn cứ: Project Owner Authorization — BATCH-08 Development Deployment.
Trạng thái đề xuất: **ACCEPTED_WITH_DEFERRED_DEPENDENCIES** (chờ Owner/Technical Lead phê duyệt; SESSION-B08 không tự phê duyệt, không bắt đầu BATCH-09).

## 1. Kết quả tóm tắt

| Giai đoạn | Kết quả |
|---|---|
| Phase 1 — Preflight | PASS: manifest snapshot 208/208; checksum Flyway ticketing 23/23, identity 8/8, audit 4/4 khớp; chỉ V24–V26 chờ áp dụng; MOCK bật, VNPay và Force Outcome tắt; baseline nghiệp vụ/audit đã ghi. |
| Backup | PASS: 3 CSDL (ticketing, identity, audit) sao lưu tại `D:/Dev/project-backups/batch08-pre-deploy/`, khôi phục thử thành công (số hàng từng bảng khớp). |
| Phase 2 — Build & Deploy | PASS: build `ticketing-platform:b08`, `audit-service:b08`, `reliable-event-ticketing-frontend:b08` từ snapshot `acceptance-b08`; triển khai bằng wrapper chính thức với `up -d --no-deps`; Flyway "validated 26 migrations", áp dụng V24, V25, V26; số hàng trước/sau giữ nguyên (chỉ `flyway_schema_history` 23→26); mọi container healthy. |
| Phase 3 — Xác minh trực tiếp | PASS (xem §3). |
| Phase 4 — Dataset v7 | PASS: apply + validate + từ chối apply lần hai; Offline Scanner Lab `pending` + `flush` chạy trên Dev. |
| Phase 5 — Đóng gói | Đã cập nhật progress.json, findings (F8-30), test-execution-results, traceability, manifest, validation-report. |

## 2. Thay đổi trên Dev

- Image mới: `ticketing-platform:b08`, `audit-service:b08`, `reliable-event-ticketing-frontend:b08`. `identity-service` **giữ nguyên** `dev-rev2` (image `identity-service:b08` đã build nhưng chưa triển khai vì không cần).
- Khóa ký Trust Bundle (RSA-3072) nằm ngoài git tại `D:/Dev/project-secrets/batch08/bundle-key.pem`, mount chỉ đọc vào `/run/b08-keys`; kid `dev-b08-bundle-1`. `TICKETING_CHECKIN_OFFLINE_AUDIT_ENABLED=true`.
- `docker/dev/compose.local.yml` (git-ignored) chỉ được **thêm** cấu hình; bản trước lưu tại `D:/Dev/project-secrets/batch08/compose.local.yml.before-b08`.
- Không xóa volume, container cũ, backup hay image rollback (`*:local`, `*:pre-auth3`, `identity-service:dev-rev2`). PostgreSQL, Kafka, ZooKeeper giữ nguyên volume; Kafka không bị reset.

## 3. Xác minh trực tiếp trên Dev

- **LIVE-1..4** (prepare/scan offline/reload/sync/replay/đóng; mất phản hồi sau commit; thiết bị bị thu hồi + recovery; hết hạn): Edge 4/4, Firefox 4/4, WebKit 4/4. Đây là trình duyệt desktop, **không phải** bằng chứng thiết bị thật.
- **Mua vé:** FREE → ISSUED → check-in online ACCEPTED, gửi lại cùng khóa → ACCEPTED (entry 1), quét lần hai → DUPLICATE. MOCK → COMPLETED (gọi lại thanh toán idempotent) → ACCEPTED/DUPLICATE. Một lần MOCK trả FAILED theo tỉ lệ thành công ngẫu nhiên của MOCK → vé CANCELLED đúng tài liệu (không phải lỗi).
- **Authentication/authorization:** không token → 401; khóa thiết bị gọi route ADMIN → 401; token ADMIN đã bị hạ quyền (stale) → **403** trên `/api/checkin/offline/designations` và tạo sự kiện (sửa F8-29 có hiệu lực).
- **Bất biến tài chính D-15:** vé ACCEPTED vượt `maxEntries` = 0; dữ liệu thanh toán lịch sử không đổi (chênh lệch chỉ do hoạt động thử có nhãn LIVE-B08/Dataset v7); LIVE-1 khẳng định `USAGE_UNCERTAIN` khi void/transfer sau khi có thiết bị.
- **AE-OFF:** `audit_source_event` 1342 = `PUBLISHED` 1342 = `audit_events` (ticketing) 1342; chênh lệch (event_id, fingerprint) = 0; `audit_ingestion_failures` = 0; miền OFFLINE có đủ AE-OFF-001..012, gồm `OFFLINE_OBSERVATIONS_RECOVERED`. Đã đối chiếu cả ledger nguồn → Kafka → Audit Service.
- **Service Worker (Edge desktop):** `/checkin-sw.js` đăng ký, có cache cổng, tải lại offline vẫn hiện shell, API không bị cache. Giới hạn: chưa kiểm vòng đời mobile.
- Không chạy fault-injection (OUT-*) trên Dev: không dừng Kafka/Audit Service của Dev.

## 4. Dataset v7 trên Dev

- Công cụ: `node backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs apply --target dev --owner-authorized` (chỉ cổng 5173; chỉ qua API công khai, không ghi SQL, không sửa/xóa dữ liệu hiện có; chặn trùng tên; chặn apply lần hai).
- 5 sự kiện tên tự nhiên (Đêm nhạc Sài Gòn, Hội thảo Công nghệ Đà Nẵng, Lễ hội Ẩm thực Hà Nội, Giải chạy Hồ Tây, Triển lãm Nghệ thuật Huế) bao phủ: quyền offline đang hoạt động, hết hạn, chỉ online, thiết bị bị thu hồi + recovery (đóng bằng E2), chuyển nhượng/void trước khi đăng ký thiết bị (D-15), vé đã vào online rồi bị claim offline.
- Manifest: `docs/qa/batch-08/evidence/dataset/seed-manifest-v7-dev.json`. Khóa thiết bị chỉ nằm trong `output/local-runtime/dataset-v7-dev-devices.private.json` (git-ignored).
- **Sự cố lần apply đầu (F8-30):** bước mua vé dùng holder chưa xác minh email nên đặt chỗ bị 403, script dừng giữa chừng sau khi tạo 5 sự kiện (khóa thiết bị chưa kịp lưu). Xử lý không xóa dữ liệu: hủy 5 sự kiện dở (đổi tên tiền tố "[Hủy - seed gián đoạn]", có lý do), thu hồi 4 thiết bị mồ côi; sửa script (người mua là admin đã xác minh) rồi apply lại thành công. Năm sự kiện bị hủy vẫn hiện trong danh sách sự kiện Dev — Owner có thể yêu cầu dọn riêng nếu muốn.

## 5. Điều cần Owner biết

1. **Lộ thông tin xác thực:** khi kiểm tra biến môi trường runtime của ticketing-platform, lệnh grep của tôi không loại trừ `AUDIT_RECONCILIATION_CREDENTIAL_TICKETING`, nên giá trị credential Dev này xuất hiện trong output công cụ của phiên làm việc (không ghi vào file nào). Đề nghị Owner cân nhắc xoay (rotate). SESSION-AUDIT cũng đã báo từng lộ mật khẩu broker của stack QA (stack đó đã hủy).
2. **F8-25 (chưa chứng minh nguyên nhân):** `npm ci` trong docker build treo gián đoạn một lần; Dockerfile không đổi build lại 15 giây.
3. Hồi quy tích hợp cuối (1 lần, `mvnw clean verify -Pintegration-tests`): audit-contract 74, ticketing unit 370/370, integration 569/569 — PASS. Không chạy lại hồi quy đầy đủ vì không có thay đổi mã production sau snapshot (chỉ thay đổi công cụ/test: seeder, lab, hỗ trợ Playwright).

## 6. Rollback

- Ứng dụng: đổi pin image trong `docker/dev/compose.local.yml` về `*:local` (hoặc khôi phục `compose.local.yml.before-b08`) rồi `dev-compose.sh up -d --no-deps <service>`.
- Dữ liệu: V24–V26 chỉ **thêm** bảng `offline_*` và grant; mã cũ bỏ qua các bảng này. Không xóa bảng. Nếu cần khôi phục CSDL: dùng dump đã kiểm chứng ở `D:/Dev/project-backups/batch08-pre-deploy/` (cần quyết định riêng của Owner vì mất dữ liệu phát sinh sau đó).

## 7. Phụ thuộc còn hoãn (DEFERRED)

Kiểm thử phần cứng Android/iOS, camera thật, vòng đời ứng dụng mobile, HTTPS cho điện thoại (D-B08-11) — không được tuyên bố là đã đạt. Mã nguồn đã sẵn sàng cho các bài kiểm này khi có thiết bị.

## 8. Bàn giao baseline cho BATCH-09

Baseline ổn định: snapshot `acceptance-b08` (manifest `ACCEPTANCE-SNAPSHOT-B08.txt`, 208 tệp) + Dev chạy `ticketing-platform:b08`/`audit-service:b08`/frontend `b08`, Flyway v26. BATCH-09 **chưa** được bắt đầu. Chưa có thay đổi nào được stage/commit.
