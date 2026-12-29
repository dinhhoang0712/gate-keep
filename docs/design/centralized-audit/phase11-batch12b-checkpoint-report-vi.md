# BATCH-12B — Báo cáo checkpoint (WP12-11 / WP12-12 / WP12-13)

Trạng thái: **chờ Technical Lead xem xét**. Không stage/commit/tag/push. Không chạm dữ liệu Development dùng chung. Không chạy full reactor regression (để dành WP12-10).

## 1. Kết quả tóm tắt

| WP | Kết quả | Bằng chứng |
|---|---|---|
| WP12-11 Coverage | 77/99 cặp (action, outcome) của catalog **được quan sát trong test đã chạy**; 0 cặp ngoài catalog; 22 cặp chưa quan sát đều có lý do (§4) | `docs/design/centralized-audit/wp12-11-audit-coverage-inventory.md`, `docs/qa/centralized-audit/phase11/observed-pairs.txt` |
| WP12-12 Historical migration | Công cụ backfill (dry-run / execute / verify) cho Identity và Ticketing, idempotent, resume được, phát hiện conflict, manifest + SHA-256. Diễn tập trên stack cô lập: 36 PASS + 1 FAIL do lỗi harness (đã sửa, §3) | `wp12-12-historical-migration-classification.md`, `phase11/cutover-rehearsal.log` |
| WP12-13 Consolidation / cutover | Ranh giới được kiểm chứng bằng test kiến trúc; 2 writer legacy có công tắc (mặc định bật); gói cutover 4.1–4.7 | `wp12-13-cutover-readiness.md` |

## 2. Thực thi thực tế (đã chạy)

- audit-contract: 72 test PASS (gồm `HistoricalImportTest`).
- Identity: `IdentityAuditIntegrationIT` **31/31 PASS** (thêm 4 test ở checkpoint này); `IdentityHistoricalBackfillIT` 9/9 PASS.
- Ticketing: `Wp1205AuditIT` **20/20 PASS** (thêm 2 test); `TicketingHistoricalBackfillIT` 6/6 PASS.
- audit-service: `AuditQueryApiIT` 16/16, `IngestionProcessorIT` 6/6, `AuditSchemaIT` 9/9, `ArchitectureConformanceTest` 5/5 PASS.
- `AuditRelayBacklogMetricsTest` (mỗi service 3 test) PASS; bỏ `strongReference(true)` thì 2/3 FAIL (đã chứng minh test bắt được lỗi).
- Diễn tập cutover trên PostgreSQL + Kafka SASL cô lập (project `qa-b12-wp1212`, đã gỡ sạch container/volume/network/image): C0–C9 gồm dry-run dự đoán đúng, chạy từng phần rồi hoàn tất, chạy lại không sinh thêm, verify, restore backup vào DB tạm, bật relay → trung tâm nhận 31/31 sự kiện **bằng id và fingerprint**, `origin=IMPORTED` chỉ cho sự kiện lịch sử, reconciliation sạch, ADMIN truy vấn qua NGINX thấy sự kiện tháng 1/2025 với thời gian gốc, tắt writer legacy vẫn có sự kiện audit.
- Chưa chạy: full reactor regression (đúng chỉ đạo), các IT khác không thuộc phạm vi.

## 3. Lỗi tìm thấy và đã xử lý

1. `origin` luôn lưu `LIVE` → nay `IMPORTED` khi có `metadata.historical_import` (có test).
2. Vòng phụ thuộc package `query` ↔ `security` trong audit-service → đã gỡ, có test kiến trúc canh giữ.
3. Gauge backlog trả NaN sau GC → `strongReference(true)` + test hồi quy (bằng chứng triển khai gốc giữ nguyên).
4. Thiếu assertion cho `ADMISSION_REJECTED` (thiết bị đã đăng ký) → đã thêm.
5. 10 cặp MANDATORY/SUPPLEMENTARY chưa có test thực thi → đã thêm test (kiểm tra cả việc không lộ token/mật khẩu/e-mail).
6. Lần diễn tập đầu thất bại ở C0: image build đúng lúc phiên B08 đang ghi `OfflineAuthorityJdbcAdapter` (mã của B08, chưa hoàn tất). Không phải lỗi của tôi; chạy lại sau khi cây mã biên dịch được. **Lưu ý**: image diễn tập build từ working tree nên có chứa WIP của B08 (migration V20/V21, offline authority); điều này phải được loại khỏi baseline được chấp nhận.
7. Một check C5 (ticketing "không có 2 event cho cùng một dòng legacy") FAIL do **lỗi harness**: một dòng thiết bị hợp lệ sinh `DEVICE_REGISTERED` + `DEVICE_REVOKED`. Sửa check (nhóm thêm theo action), chạy lại trên cùng stack: 0 trùng. Log gốc giữ nguyên kèm ghi chú.

## 4. Mục chưa quan sát (22 cặp)

15 cặp offline BATCH-08 (DEFERRED); `PAYMENT_REFUND_REQUESTED` SUCCESS/FAILURE chỉ đi qua VNPay (đang tắt) → **release gate**; `LOGIN FAILURE` không bao giờ được phát (dùng LOGIN DENIED); `DEVICE_AUTHENTICATED` ×2 và `ADMISSION_IDEMPOTENT_REPLAY SUCCESS` không phát theo thiết kế; `EVENT_IMAGE_UPLOADED SUCCESS` chưa có test (cần object storage).

## 5. Cần TL quyết định

1. **Múi giờ nguồn** của `admin_user_audit` và `security_event` (cột `TIMESTAMP` không zone): công cụ mặc định UTC, cần xác nhận trong preflight trước khi chạy trên Development.
2. **Resolve actor theo e-mail** mặc định TẮT; actor lịch sử không xác định ghi rõ `UNKNOWN_LEGACY_ACTOR`. Xác nhận giữ mặc định này.
3. **Thời điểm tắt writer legacy** (`admin_user_audit`, `security_event`): đề xuất giữ bật đến sau khi cutover Development được verify, rồi tắt bằng cờ, chưa xóa bảng/mã.
4. `LOGIN FAILURE` không dùng: bỏ khỏi catalog ở lần sửa contract sau (thay đổi hợp đồng dùng chung → cần TL).
5. Cho phép chạy preflight chỉ-đọc rồi backfill trên **Development dùng chung** (cần Project Owner cho phép rõ ràng; hiện chưa làm gì).

## 6. Nghĩa vụ còn lại

WP12-10 (full regression tích hợp sau BATCH-12B); preflight/cutover Development; VNPay phải có audit + test trước khi bật; BATCH-08 offline events (catalog delta do B08 nộp, chưa áp dụng; ticketing V24–V26 dành riêng cho B08); BATCH-14: Kafka TLS, Prometheus/Alertmanager đầy đủ.
