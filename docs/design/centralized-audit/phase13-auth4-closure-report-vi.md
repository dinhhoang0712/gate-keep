# AUTH-4 closure — bản sửa importer (cửa sổ bằng chứng) và dry-run lặp lại (2026-12-16)

Căn cứ: "PROJECT OWNER DECISION — AUTH-4 CLOSURE" (phương án 1). Không full regression, không AUTH-5/6, không tắt legacy writer, không migration BATCH-08, không đổi container Development đang chạy, không stage/commit/tag/push.

## 1. Thay đổi (phạm vi tối thiểu — chỉ công cụ import)
- **Identity importer** (`IdentityHistoricalBackfill`, `HistoricalBackfillRunner`): thêm `audit.backfill.evidence-window-from/until` (giờ tường legacy, **cả hai đầu inclusive, chính xác đến micro giây**). Hàng ngoài cửa sổ → `excluded:TIMEZONE_UNRESOLVED`, không bao giờ chuyển đổi. Quy tắc:
  - Zone tường minh + cửa sổ → `OPERATOR_CONFIRMED_WINDOW`; zone tường minh không cửa sổ giữ nguyên `OPERATOR_CONFIRMED`.
  - **AUTO không còn gán UTC âm thầm**: reference chỉ là bằng chứng cho đúng thời điểm nó được ghi. Có cửa sổ → reference ngoài cửa sổ bị **loại** (đếm `timezoneEvidencePairsRejected`); không cửa sổ → zone chỉ có hiệu lực trên khoảng thời gian mà chính các reference phủ (`EVIDENCE_LINKED_LIVE_EVENTS_SPAN`). Reference sau cutover không còn suy ra múi giờ cho lịch sử.
  - Manifest ghi: zone, basis, cửa sổ hiệu lực, số cặp chấp nhận/bị loại.
- **Dry-run chỉ đọc thật**: cả hai recorder chạy dry-run trong **transaction READ ONLY** (`template.setReadOnly(dryRun)`); thêm test chứng minh bằng trigger của chính DB chặn mọi INSERT (dry-run vẫn dự đoán đúng, execute bị chặn).
- **Cô lập import**: `@EnableScheduling` chuyển sang `SchedulingConfiguration` **không đăng ký khi `audit.backfill.mode` được đặt** (Identity và Ticketing) — không outbox/audit relay/expiry/reconciliation job nào được đăng ký (xác định, không phụ thuộc thời điểm hay quyền DB); profile `backfill` tắt web, Kafka consumer, relay, Flyway. Chạy trong **container riêng** từ image `*:auth4-backfill`, tên `auth4-<svc>-<label>`, `--no-deps`; không thay container đang chạy. Script: `scripts/audit-cutover/auth4-dryrun.sh`, `docker/dev/compose.auth4-importer.yml` (chỉ dùng cho `run`, không dùng với `up`).
- Không đổi nghiệp vụ, API, schema, migration hay ingestion. `UNKNOWN_LEGACY_ACTOR` giữ nguyên.

## 2. Snapshot mới
Cây acceptance REV2: 14 file (8 sửa, 6 mới) — `docs/qa/centralized-audit/phase13/auth4-dev/acceptance-snapshot-rev2-delta.txt` (hash trước/sau; đối chiếu toàn bộ manifest gốc: chỉ đúng 8 file đó khác). Manifest gốc (`phase12`) không bị sửa. Cùng thay đổi đã áp vào shared tree (với `JdbcAuditRecorder` chỉ thêm 2 dòng, giữ nguyên delta AE-OFF). **Ghi chú lệch**: container `identity-service`/`ticketing-platform` đang chạy vẫn dùng image AUTH-3 (không bị đổi); thay đổi chỉ ảnh hưởng tiến trình import, sẽ đồng bộ khi có lần triển khai kế.

## 3. Kiểm thử tập trung (không full reactor)
Identity importer IT **19/19** (mới: cửa sổ hợp lệ, biên 1µs trước/sau & hai đầu inclusive, loại ngoài cửa sổ, reject reference sau cutover, AUTO+cửa sổ, zone+cửa sổ, cửa sổ sai thứ tự, dry-run bị DB chặn ghi, manifest/ID ổn định theo batch size; có sẵn: idempotency, conflict, interrupted/limit, bảng legacy không đổi); Ticketing importer IT **7/7**; `SchedulingConfigurationTest` 3+3; hồi quy tập trung (relay metrics, expire job, IdentityAuditIntegrationIT 31, AuditLedgerIT 19, AuditRelayKafkaIT, Batch06LifecycleIT 15) đều đạt. Testcontainers PostgreSQL cô lập. Chi tiết: `rev2-targeted-test-results.txt`.

## 4. Dry-run chỉ đọc lặp lại trên Development (dữ liệu không đổi, delta = 0)
| | Eligible | Unresolved | Already present | Conflict |
|---|---|---|---|---|
| Identity admin_user_audit | **480** | **47** | 1 | 0 |
| Identity security_event | **10** | **2** | 0 | 0 |
| **Identity** | **490** | **49** | 1 | 0 |
| Ticketing checkin_records | 543 | – | 9 | 0 |
| Ticketing checkin_devices | 218 | – | 6 | 0 |
| Ticketing payment_dispositions | 12 | – | 0 | 0 |
| **Ticketing** | **773** | – | 15 | 0 |
| **Tổng import dự kiến** | **1.263** | 49 | 16 | **0** |

Khớp kỳ vọng AUTH-4; không điều chỉnh dữ liệu. Cấu hình: zone `UTC` (bằng chứng AUTH-1: 768/768 outbox↔Kafka khớp ≤91 ms), cửa sổ `2026-12-10T11:34:29.477990` → `2026-12-11T13:01:49.432129` (từ outbox đầu tiên đến outbox cuối cùng đã đối chiếu). Kiểm tra bổ sung: **AUTO + cửa sổ** → reference duy nhất (smoke AUTH-3) bị loại (`Rejected=1`), toàn bộ 539 hàng UNRESOLVED; **AUTO không cửa sổ** → span chỉ là chính reference đó, 539 UNRESOLVED (không còn UTC âm thầm). Manifest/ID sự kiện/fingerprint tạo lại và **giống hệt qua hai lần chạy**; Ticketing trùng byte-by-byte với AUTH-4 (image cũ). Hash manifest: `rev2-manifests.sha256`. Fingerprint tập event ID: identity admin `9122dd48…229d`, security `c73526bc…e5c3`.
Xác nhận không ghi: baseline `auth4-baseline.sh delta` = không đổi (ledger identity 23/ticketing 51, central 77, 0 IMPORTED, 0 marker); consumer group không đổi; log không có lỗi/ tác vụ định kỳ; container tạm đã xóa.

## 5. Backup và AUTH-5
- Backup cũ giữ nguyên (AUTH-2, AUTH-3 final, volume Kafka, baseline đích). **Final backup AUTH-5** sẽ chạy ngay trước execute bằng `backup-target.sh` + `auth4-baseline.sh delta` (so với `pre-rev2-facts` / baseline AUTH-4); mọi chênh lệch phải giải thích trước khi chạy.
- **Cần Owner cung cấp vị trí backup thứ hai** (ngoài máy/ngoài ổ). Tôi không chuyển hay tải backup đi đâu.
- Trình tự AUTH-5 đề xuất (chờ ủy quyền): backup → delta → dry-run lại → `execute` Ticketing (773) → `execute` Identity có cửa sổ (490) → `verify` (Identity vẫn thoát mã ≠ 0 vì 49 UNRESOLVED — đúng thiết kế, báo cáo riêng) → relay đẩy → đối soát central (1.263 IMPORTED; trùng 0) → legacy writer vẫn bật. 49 hàng UNRESOLVED chờ bằng chứng mới (không nhập).
