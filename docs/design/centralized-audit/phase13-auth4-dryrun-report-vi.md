# AUTH-4 — Báo cáo Historical Audit Migration Dry-run (2026-12-16)

Căn cứ: "PROJECT OWNER AUTHORIZATION — AUTH-4". Bằng chứng: `docs/qa/centralized-audit/phase13/auth4-dev/` (manifest + SHA-256, inventory, baseline, SW smoke). Manifest/log gốc: `D:/Dev/project-backups/audit-auth4`. Không full regression; không stage/commit/tag/push; không AUTH-5/6; không tắt legacy writer; không migration BATCH-08; acceptance baseline không đổi.

## 1. Kết luận
Dry-run **thành công, xác định (deterministic) và không ghi gì**. Có **một phát hiện quan trọng về múi giờ** phải được Owner quyết định trước AUTH-5 (mục 3). Khuyến nghị: **AUTH-5 CHƯA nên chạy `execute` cho Identity** cho đến khi quyết định đó; **Ticketing sẵn sàng**.

## 2. Số liệu migration chính xác (từ công cụ import trong từng service)
| Nguồn | Scanned | Eligible | ALREADY_PRESENT (đã có sự kiện live) | **WOULD_INSERT** | CONFLICT | Excluded |
|---|---|---|---|---|---|---|
| identity: admin_user_audit | 528 | 527 | 1 | **527** | 0 | 0 |
| identity: security_event | 12 | 12 | 0 | **12** | 0 | 0 |
| ticketing: checkin_records | 552 | 552 | 9 | **543** | 0 | 0 |
| ticketing: checkin_devices | 203 hàng | 224 sự kiện | 6 | **218** | 0 | 0 |
| ticketing: payment_dispositions | 12 | 12 | 0 | **12** | 0 | 0 |
| **Tổng sự kiện audit mới dự kiến** | | | 16 | **1.312** (Identity 539 + Ticketing 773) | **0** | **0** |

- Số sự kiện dự kiến là kết quả **mapping + khử trùng lặp** (ID sự kiện xác định) của công cụ, không phải đếm bản ghi business. checkin_devices: 203 hàng → 224 sự kiện (đăng ký + thu hồi); 218 là lịch sử (200 đăng ký + 18 thu hồi), 6 đã có sự kiện live do smoke test AUTH-3.
- Hàng "ALREADY_PRESENT": 1 + 9 + 6 = 16, đều là dữ liệu phát sinh sau AUTH-3 (smoke test) có sự kiện live tương ứng; **không bị nhập trùng**. Duplicate legacy reference: 0 (id duy nhất; 0 dấu `historical_import` trong ledger).
- Excluded business-only (không phải audit, không import): payment_requests 357, payment_financial_cases 10, payment_provider_events 0, voided_tickets 350, tickets 1386, users. Không hàng nào bị loại vì action không hỗ trợ/hàng thiếu dữ liệu.
- **Actor**: toàn bộ 527 hàng admin_user_audit lịch sử → `UNKNOWN_LEGACY_ACTOR`, actor ID NULL (nguồn chỉ lưu email, 4 email phân biệt; không suy UUID từ email). 12 security_event → actor SYSTEM theo chính sách. Ticketing giữ actor thực có trong bảng gốc. Mục tiêu 386/528 hàng admin_user_audit trỏ tới user đã không còn tồn tại (ghi nhận, không ảnh hưởng nhập).
- **Fingerprint dự kiến** (sha256 tập event id, ổn định qua 2 lần chạy — manifest byte-identical): admin_user_audit `b93350b0…023e87`, security_event `254b8b41…a5`, checkin_devices `29f1df87…b0`, checkin_records `c936ef48…722e`, payment_dispositions `81c1fbd9…a2`; SHA-256 manifest: identity `ddb2f49c…f3020`, ticketing `f375c6ac…ca4`.
- Đối soát nguồn–đích: ledger identity 23 / ticketing 51 sự kiện live, central 77; 0 sự kiện IMPORTED; 0 ingestion failure.

## 3. Múi giờ — phát hiện cần quyết định
- **TIMEZONE_UNRESOLVED theo quy tắc Owner: 49 hàng Identity** (admin_user_audit 47 + security_event 2, sau 2026-12-11 13:01:49, không có neo). 490 hàng có bằng chứng UTC (outbox↔Kafka, AUTH-1): admin_user_audit 480 + security_event 10. Ticketing dùng TIMESTAMPTZ: không có vấn đề múi giờ. 1 hàng admin_user_audit (id 528) sinh sau AUTH-3.
- **Công cụ đang ở chế độ AUTO suy ra `Z` (UTC) cho toàn bộ 539 hàng** (basis `EVIDENCE_LINKED_LIVE_EVENTS`, `timezoneEvidencePairs=1`). Cặp tham chiếu duy nhất là hàng id 528 do **smoke test của chính tôi ở AUTH-3** (ghi bởi writer hiện tại chạy UTC). Đây là bằng chứng của writer *hiện tại*, **không chứng minh** múi giờ của 49 hàng lịch sử. Nếu chạy `execute` AUTO, 49 hàng sẽ bị nhập với UTC — trái quy tắc "không mặc định UTC".
- `limit` của công cụ không cắt chính xác theo cửa sổ neo (không dùng được để loại đúng 49 hàng). Các phương án (cần Owner chọn):
  1. **Thêm tùy chọn cửa sổ thời gian** (`audit.backfill.timezone-evidence-until`, hàng sau mốc → `excluded:TIMEZONE_UNRESOLVED`) và loại cặp tham chiếu sinh sau cutover khỏi AUTO. Thay đổi backend nhỏ, phải kiểm thử lại; làm lệch acceptance snapshot (cần Owner cho phép và xác nhận không cần hồi quy đầy đủ). **Đề xuất.**
  2. Owner xác nhận bằng văn bản UTC cho cả kỳ (`OPERATOR_CONFIRMED`), nhập cả 539.
  3. Chỉ nhập Ticketing ở AUTH-5; hoãn Identity.
- Tôi **không** thay đổi mã, không tự chọn.

## 4. Overlap và delta
- Overlap legacy ↔ ledger live ↔ central: chỉ 16 hàng smoke (mục 2), đã được công cụ nhận diện bằng ID xác định → không nhập lại. Không sửa/xóa/nhập trùng sự kiện hiện có.
- Cơ chế delta: `scripts/audit-cutover/auth4-baseline.sh capture|delta` (chỉ đọc) ghi và so 23 sự kiện nền (số hàng, max id, fingerprint từng bảng legacy, ledger max_seq, central, marker lịch sử, ingestion failure) và đếm hàng legacy mới sau baseline. Baseline hiện tại: `baseline-facts.txt` (thời điểm dry-run, delta = 0). Quy trình AUTH-5: chạy `delta`, chạy lại dry-run, so manifest/hash với manifest này; chênh lệch phải giải thích trước `execute`.

## 5. Xác nhận dry-run không ghi
Phiên DB read-only (`default_transaction_read_only=on`), Flyway/Kafka/mail/relay tắt trong container một lần. Đếm tuple/ledger/central trước–sau giống nhau; 0 IMPORTED; bảng tài chính lịch sử không đổi; consumer group không đổi (thêm `audit-service-ingest` là của AUTH-3); container tạm đã xóa. Ghi chú: job nền outbox của service cố chạy và bị DB read-only chặn (lỗi `cannot execute SELECT FOR UPDATE` trong log) — đúng như mong đợi; không có publish/ghi.

## 6. Việc vận hành
- Hai PostgreSQL cũ: **Exited, cô lập**; volume cũ và `postgres-data` cũ còn nguyên; không xóa DB thử nghiệm.
- **Kế hoạch backup định kỳ PostgreSQL đích** (`scripts/audit-cutover/backup-target.sh`, bọc `backup-and-verify.sh`: dump -Fc + SHA-256 + restore thử + so số hàng + globals; không tự xóa): hằng ngày 02:00 + trước mọi thay đổi (AUTH-5/6); giữ 7 ngày + 4 tuần + bộ pre-cutover; lưu `D:/Dev/project-backups/audit-target-periodic` (ACL hạn chế) và **bản sao thứ hai ngoài máy** (chưa có — cần Owner chỉ định); kiểm thử restore hằng tuần; cảnh báo nếu backup > 26 giờ. Chưa đăng ký Task Scheduler (chờ chấp thuận). Đã chạy 1 backup baseline: identity 10 bảng, ticketing 19, audit 8 — restore VERIFIED.
- **Browser smoke F8-21** (Chromium thật, không đăng nhập, chỉ GET tĩnh, không chạm dữ liệu): 7/7 PASS — SW `checkin-sw.js` active, precache `gate-keep-gate-3560219270` 15 mục, reload offline `/checkin` phục vụ từ cache, không lỗi JS, 0 yêu cầu API. (Dùng Chromium 1243 sẵn có qua `executablePath`; phiên bản Playwright yêu cầu 1248 chưa cài.)

## 7. Khuyến nghị AUTH-5
Ticketing: sẵn sàng `execute` (773 sự kiện, 0 conflict). Identity: **chờ quyết định múi giờ** (mục 3); sau đó chạy: backup → `delta` → dry-run → `execute` (idempotent, có thể dừng/tiếp) → `verify` → đối soát central. Yêu cầu: giữ legacy writer chạy; không tắt chúng (AUTH-6).
