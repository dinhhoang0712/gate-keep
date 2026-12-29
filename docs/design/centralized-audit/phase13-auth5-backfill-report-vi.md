# AUTH-5 — Báo cáo Historical Audit Backfill (Dev)

Ngày: 2026-12-16 (UTC). Importer: REV2 (image `identity-service:auth4-backfill`, `ticketing-platform:auth4-backfill`), tách biệt khỏi runtime AUTH-3 (không thay image, không restart dịch vụ Dev).

## 1. Tiền điều kiện
- Checksum backup cũ OK; backup cuối 3 DB: `D:/Dev/project-backups/audit-auth5-final` (restore verified; **không có bản backup thiết bị thứ hai — Owner đã chấp nhận rủi ro**).
- Delta so với AUTH-4 = 0. Dry-run lặp 2 lần: manifest giống từng byte AUTH-4 (identity `470b8513…aa08`, ticketing `f375c6ac…ca4`), 0 conflict.
- UTC là cấu hình tường minh, chỉ trong cửa sổ 2026-12-10T11:34:29.477990 → 2026-12-11T13:01:49.432129; bằng chứng 768/768 outbox↔Kafka khớp dưới UTC, không có bằng chứng mâu thuẫn.

## 2. Kết quả thực thi
| Nguồn | Scanned | INSERTED | Đã có | Loại |
|---|---|---|---|---|
| ticketing checkin_records | 552 | 543 | 9 | 0 |
| ticketing checkin_devices | 203 | 218 | 6 | 0 |
| ticketing payment_dispositions | 12 | 12 | 0 | 0 |
| **Ticketing** | | **773** | | |
| identity admin_user_audit | 528 | 480 | 1 (live) | 47 TIMEZONE_UNRESOLVED |
| identity security_event | 12 | 10 | 0 | 2 TIMEZONE_UNRESOLVED |
| **Identity** | | **490** | | **49 giữ nguyên** |
Tổng nhập: **1263**. Fingerprint tập event ID khớp dry-run (admin `9122dd48…229d`, security `c73526bc…e5c3`).

## 3. Đối soát
- Ledger: identity 23→513, ticketing 51→824; relay PUBLISHED 100%, attempts=1, không lỗi.
- Central: 77 LIVE + 1263 IMPORTED = 1340; ingestion failures 0; origin IMPORTED, có kafka topic/offset đầy đủ.
- md5(event_id+fingerprint) ledger = central (490 / 773); event ID trùng tuyệt đối, không trùng lặp.
- Timestamp: nguồn legacy = ledger = central ở độ chính xác mili giây (0 lệch). **Lưu ý:** envelope/central lưu mili giây, ledger giữ micro giây (hợp đồng envelope, giống sự kiện LIVE) — micro giây gốc vẫn ở bảng legacy.
- Provenance: metadata `historical_import`, `legacy_source`, `legacy_id`; Identity actor NULL (480 USER + 10 SYSTEM) theo UNKNOWN_LEGACY_ACTOR, không suy diễn actor.
- Reconciliation chạy theo lịch 18:07:26Z: identity 513/513/0, ticketing 824/824/0 COMPLETED.
- Idempotency: execute lại → toàn bộ ALREADY_PRESENT, 0 INSERTED. Verify Identity trả exit 1 chỉ vì 49 bản ghi loại (kỳ vọng), không có thiếu/xung đột.
- Dữ liệu nghiệp vụ/legacy: facts trước–sau chỉ khác ledger/central; legacy writer vẫn bật (không đổi).

## 4. Sai lệch / sự cố
- Không conflict, không failure. Một lần gọi script nhầm tên service (`identity`) không chạy gì; một lệnh xoá log bị chặn bởi kiểm tra an toàn (không ảnh hưởng).
- 49 bản ghi UNRESOLVED chưa thuộc diện import; Identity chưa đủ điều kiện cho phần ngoài cửa sổ.

## 5. Nghĩa vụ cutover còn lại (chưa được cấp quyền)
AUTH-6: tắt legacy writer, xác nhận reader ngoài, đối soát cuối; quyết định về 49 bản ghi; xoay credential cũ trên 2 PG dừng; backup thiết bị thứ hai; lịch backup; TLS/Prometheus (BATCH-14). Không stage/commit/tag/push.
