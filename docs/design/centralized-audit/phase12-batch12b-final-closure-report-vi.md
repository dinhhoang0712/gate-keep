# BATCH-12B — Báo cáo đóng và bằng chứng WP12-10

Trạng thái đề xuất: **READY_FOR_TL_ACCEPTANCE_REVIEW** (chưa tự nghiệm thu BATCH-12 hay BATCH-07). Không stage/commit/tag/push. Không chạm Development dùng chung.

## 1. Baseline nghiệm thu được cô lập (ruling 5)
- Cây nghiệm thu: bản **sao** `D:/Dev/project/reliable-event-ticketing-acceptance-b12` của working tree dùng chung (không có `.git`, `.env`, `target`), đã **gỡ phần BATCH-08** trong bản sao. Cây dùng chung và công việc của SESSION-B08 không bị sửa/xóa/revert.
- Danh sách gỡ lấy từ manifest do chính SESSION-B08 cung cấp: 12 file production `checkin/Offline*`/`TrustBundleService`, migration V24/V25, 3 IT Batch08/MigrationV24, tài liệu/frontend/PoC của B08; khôi phục về HEAD các file toàn-hunk-B08 (GlobalExceptionHandler, PaymentRecoveryIT, GetReservationPayment*, ReservationPricingPort, CatalogReservationPricingAdapter, VnpaySyncLoadHarnessTest, Checkin.jsx/css, package.json, checkinPwa.js) và gỡ thủ công hunk khóa D-B08-18 + dòng SecurityConfig. Giữ V20/V21 (BATCH-07), V22/V23 (audit ledger).
- Kiểm tra: không còn tham chiếu `OfflineAuthority|OfflineSync|TrustBundle|lockReservationForUsageDecision|D-B08` trong backend/frontend/docker của bản sao.
- Snapshot: `docs/qa/centralized-audit/phase12/acceptance-snapshot-manifest.txt` (commit nền `e686de8`, 880 file có SHA-256, `tree_sha256` tổng).
- **Giới hạn**: `frontend/checkinPwa.js` (sửa F8-21) bị loại khỏi baseline vì lẫn trong gói frontend B08; B08 chuẩn bị bộ file độc lập. Frontend không nằm trong regression backend.
- Không cần thao tác git cần ủy quyền (đã dùng bản sao thư mục thay vì worktree/stash).

## 2. Đóng các ruling
| Ruling | Kết quả |
|---|---|
| 1 Múi giờ | Bằng chứng: cột `TIMESTAMP` không zone; writer ghi `Timestamp.from(Instant.now())` (giờ tường của JVM identity); mặc định cột theo timezone session PostgreSQL. Công cụ nay mặc định `AUTO`: suy offset từ bản ghi tham chiếu (dòng legacy được event live liên kết), chỉ chấp nhận khi mọi cặp đồng ý; nếu không → `UNRESOLVED`, các dòng bị **loại** (`excluded:TIMEZONE_UNRESOLVED`), không chuyển đổi theo phỏng đoán. Zone nhập tay ghi `OPERATOR_CONFIRMED`. 2 test mới. Diễn tập: offset suy ra từ cặp live, timestamp 2025-01-10 giữ nguyên. Với Dev dùng chung trước cutover chưa có bản ghi tham chiếu → cần chủ sở hữu xác nhận zone (runbook 1.1). |
| 2 Actor | `UNKNOWN_LEGACY_ACTOR`, actor id NULL, không suy UUID từ e-mail; resolve-by-email mặc định tắt. |
| 3 Legacy writer | Giữ bật; chống nhập trùng bằng id xác định + liên kết `legacy_source/legacy_id`; kiểm tra chồng lấn có test và diễn tập (C1/C3/C5). Chưa tắt writer nào; chỉ tắt sau verify + xác nhận mọi reader (hiện không có reader trong mã; báo cáo/SQL ngoài repo cần chủ sở hữu xác nhận). |
| 4 Catalog | Không xóa dòng catalog, không giảm phủ MANDATORY. Phân tích LOGIN FAILURE/DEVICE_AUTHENTICATED/ADMISSION_IDEMPOTENT_REPLAY trong `wp12-11-…` §7 (giữ nguyên, không phát theo ngữ nghĩa đã duyệt). **EVENT_IMAGE_UPLOADED SUCCESS** đã có test chạy trên RustFS Testcontainers hiện có (11/11), không thêm dependency. Offline giữ DEFERRED; VNPay tắt + release gate. |
| 6 Toàn vẹn bằng chứng | Giữ nguyên bản gốc: 36 PASS + 1 FAIL harness (`phase11/cutover-rehearsal.log` kèm ghi chú C5), lần build đồng thời lỗi, image lẫn B08, 31/31 sự kiện. **Origin IMPORTED chỉ qua đường tin cậy**: recorder live từ chối `metadata.historical_import`; trung tâm chỉ gán IMPORTED khi marker đúng + `legacy_id` + `legacy_source` thuộc importer của chính service đó, ngược lại **quarantine** `UNTRUSTED_HISTORICAL_MARKER` (3 biến thể giả mạo → không lưu). |
| 8 Ranh giới Dev | Runbook `wp12-13-development-preflight-runbook.md` + script chỉ-đọc `scripts/audit-cutover/preflight*.{sh,sql}` (`BEGIN READ ONLY … ROLLBACK`). **Chưa chạy** trên Dev. Script mới được đối chiếu tĩnh với migration (bảng/cột tồn tại), **chưa thực thi** lần nào. |

## 3. WP12-10 — hồi quy backend sạch, một lần (ruling 7)
Lệnh: `mvnw -B -ntp clean verify -Pintegration-tests` từ `backend/` của cây nghiệm thu → **BUILD SUCCESS** (≈25 phút).
| Module | Surefire | Failsafe |
|---|---|---|
| audit-contract | 72 | — |
| audit-service | 10 | 58 |
| identity-service | 50 | 74 |
| ticketing-platform | 366 | 529 |
| **Tổng** | **498** | **661** |
0 failure, 0 error, **0 skipped** (1159 test chạy). Bằng chứng: `phase12/wp1210-reactor-counts.txt`, `wp1210-reactor-summary.txt`.
Ma trận (action|outcome) quan sát: 77/99 do bộ test có gắn hook + 1 (EVENT_IMAGE_UPLOADED SUCCESS) khẳng định trực tiếp = 78; 21 chưa quan sát có lý do (15 offline, 2 refund VNPay, LOGIN FAILURE, DEVICE_AUTHENTICATED ×2, ADMISSION_IDEMPOTENT_REPLAY): `phase12/observed-pairs-acceptance.txt`.

## 4. E2E tập trung trên image nghiệm thu (build từ cây nghiệm thu, stack cô lập)
- **Triển khai + bảo mật + ingestion + query/export + reconciliation/replay + crash recovery** (`run_deploy.py`): **105 PASS / 0 FAIL** (`final-deploy-e2e.log`). Lịch sử trung thực: lần 1 hỏng ở D0 (harness dùng `--no-build`, image chưa có); lần 2 tiến trình harness dừng sau D11 (100 PASS, không có dòng kết quả — không dùng làm bằng chứng); lần 3 chạy đủ. Hai log đầu được giữ.
- **Cutover/backfill lịch sử** (`run_cutover.py`, offset suy ra từ bản ghi tham chiếu): **37 PASS / 0 FAIL**: dry-run dự đoán đúng, chạy từng phần + hoàn tất, idempotent, verify, restore từ backup, relay → trung tâm 31/31 trùng id + fingerprint, `origin=IMPORTED` đúng, reconciliation sạch, ADMIN query qua NGINX, tắt writer legacy vẫn có audit. Lần chạy 37/37 này là bản chạy mới trên image nghiệm thu; kết quả 36+1 trước đó giữ nguyên.
- Admission BATCH-07 và các kết quả MANDATORY: nằm trong hồi quy reactor (`Wp1205AuditIT` 20, `Batch07*`), E2E deploy chỉ chạm gián tiếp.
- Dọn dẹp: mọi container/network/volume/image `qa-b12*` đã gỡ (kiểm tra = 0). Không động tới container Dev.

## 5. Lỗi/lưu ý mới trong checkpoint này
1. Lớp test IDE-compiled (`Unresolved compilation problem`) trong `target` của cây dùng chung làm IT hỏng giả; `clean` xử lý. Hồi quy nghiệm thu dùng `clean` nên không bị ảnh hưởng.
2. Backfill mặc định đổi từ UTC → AUTO (có chủ ý, theo ruling 1).

## 6. Việc cần quyết định / ủy quyền
1. **Đề xuất của B08 (AE-OFF delta)** — đổi catalog/allowlist/golden/schema (đổi tên TERMINATING→STATE_CHANGED, thay CERTIFICATE_ISSUED→OFFLINE_SNAPSHOT_CREATED, thêm AE-OFF-012, resource type mới): **chưa áp dụng**, chờ TL/Project Owner; B08 giữ phát sự kiện tắt (`audit-enabled=false`).
2. Chủ sở hữu xác nhận múi giờ nguồn của 2 bảng identity cho Dev (hoặc chấp nhận loại các dòng đó).
3. Ủy quyền theo bậc cho Dev dùng chung: AUTH-1 preflight chỉ-đọc, AUTH-2 backup, AUTH-3 migrate/triển khai, AUTH-4 dry-run, AUTH-5 execute, AUTH-6 tắt writer legacy.
4. Chốt cách đưa `checkinPwa.js` (F8-21) vào baseline.

Còn lại ngoài BATCH-12: VNPay audit gate, BATCH-14 (Kafka TLS, Prometheus/Alertmanager), BATCH-08.
