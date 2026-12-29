# 06 — Cơ sở dữ liệu và kế hoạch migration

## 1. Hiện trạng đã xác minh (baseline `e9d5445`, DB chính)
- Flyway đã áp: V1..V13 (đủ 13, `success=t`). Phiên bản kế tiếp khả dụng: **V14**. BATCH-02 không thêm migration.
- `events`: 14 cột (không có cột hủy); `category` nullable; `status` default `DRAFT`; chỉ có `event_sales_window` CHECK, `idx_events_organizer`, `idx_events_public`.
- `ticket_types`: có `chk_bundle_size (1..20)`, `chk_max_entries (1..50)`, `chk_quota_nonneg`, `chk_reserved_nonneg`, `chk_issued_plus_reserved_le_quota`; **không có** CHECK cho giá hay cửa sổ hiệu lực; `name` VARCHAR(100).
- Không có trigger do người dùng định nghĩa trên `events`/`ticket_types`.

## 2. Nguyên tắc
Forward-only; không sửa migration đã áp; guard-and-fail cho dữ liệu cũ không tương thích; không sửa âm thầm dữ liệu tài chính; **không `NOT VALID`** trên `ticket_types` (PostgreSQL vẫn kiểm tra ràng buộc NOT VALID ở mọi `UPDATE` dòng, làm hỏng các luồng confirm/cancel/refund cập nhật `ticket_types` trên dữ liệu cũ vi phạm — F03-30); không tạo `catalog_backfill_log` (U-02) — dùng artifact sao lưu/bằng chứng migration ghi đúng ID và giá trị gốc; không bịa metadata hủy cũ.

## 3. Nội dung migration đề xuất (V14, bản nháp đã chạy thử trên bản sao)
Bản nháp: `output/system-audit/ba-v2.1/remediation/BATCH-03/evidence/preflight/draft-V14__event_lifecycle_integrity.sql.txt`.
1. Khối `DO` guard: dừng nếu có status ngoài `{DRAFT,PUBLISHED,CANCELLED,COMPLETED}`, category ngoài `{MUSIC,SPORTS,SEMINAR,ARTS,COMMUNITY,OTHER}`, `ends_at<=starts_at`, giá âm, hoặc cửa sổ loại vé rỗng.
2. `events`: thêm `cancelled_at timestamptz`, `cancel_reason varchar(500)`, `cancelled_by varchar(255)`; `UPDATE category='OTHER' WHERE category IS NULL`; `category` default `OTHER` và `NOT NULL`; CHECK `status`, `category`, `ends_at>starts_at`, và `chk_events_cancel_metadata` (chỉ chiều âm: metadata chỉ khi CANCELLED; "CANCELLED phải có lý do" do service đảm bảo).
3. `ticket_types`: `name varchar(120)`; CHECK validated `price_cents>=0`, `valid_until>valid_from`.
4. Chỉ mục hàm `idx_events_organizer_lower (lower(organizer_id))`.
Không lowercasing dữ liệu `organizer_id`.

## 4. Kết quả preflight trên DB chính (xem `evidence/preflight`)
Dữ liệu chính hiện có 3 event, 6 loại vé, 29 vé (12 ISSUED, 17 CANCELLED), 10 payment (8 MOCK COMPLETED, 2 MOCK FAILED), 0 ảnh, 0 coupon, 0 waitlist. Không có bản ghi vi phạm nào ở các kiểm tra P01..P14 (0 category NULL, 0 status/category ngoài tập, 0 event CANCELLED cũ, 0 giá âm, 0 cửa sổ rỗng, 0 owner sai định dạng, 0 banner không an toàn, tên dài nhất 26/13 ký tự). Thông tin (không phải vi phạm BA): 6/6 loại vé có cửa sổ hiệu lực vượt ra ngoài cửa sổ event; không có AC yêu cầu lồng nhau nên không chặn.
Bản nháp V14 đã **áp thành công trên bản sao cô lập** (11 ràng buộc `convalidated=true`, `UPDATE` kiểu tài chính trên `ticket_types` thành công, CHECK mới chặn dữ liệu xấu) và **guard-and-fail đã được chứng minh** bằng một dòng giá âm cố ý chèn vào bản sao thứ hai (`BATCH-03 guard: 1 ticket type(s) with negative price`, giao dịch dừng, không đổi gì). Cả hai bản sao đã được xóa; DB chính không bị áp migration.

## 5. Sau migration và triển khai
Tiếp tục kiểm tra `pg_constraint.convalidated`, số dòng, không đổi dữ liệu tài chính (TC-DB-01..12). Triển khai một instance: dừng → backup → migrate → khởi động (U-13). Phiên bản migration được gán lại khi baseline thay đổi.
