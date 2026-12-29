# WP12-04 — Báo cáo tương thích lịch sử migration Identity (V4/V5)

> **CẬP NHẬT (closure WP12-04): ĐÃ GIẢI QUYẾT theo quyết định của TL (phương án A).** Hai tệp được đổi lại đúng tên đã áp dụng (`V4__batch02_identity_integrity.sql`, `V5__batch02_security_events.sql`), nội dung giữ nguyên byte (md5 trước/sau đổi tên trùng nhau; checksum Flyway -1956759068 và 632350992 được test khẳng định). `spring.flyway.validate-migration-naming=true` đã bật. Không sửa `flyway_schema_history`, không repair, không ignore migration, không áp dụng migration lên DB Dev dùng chung. Chi tiết kiểm chứng ở `phase05-wp1204-final-closure-report-vi.md`. Phần dưới là phân tích gốc (trạng thái trước khi giải quyết).

Trạng thái gốc: **DỪNG theo quy tắc của TL — chờ quyết định.** Không có thay đổi nào được áp dụng lên tệp V4/V5, lên `flyway_schema_history`, hay lên DB Development dùng chung.

## 1. Quy tắc TL áp dụng
"Nếu `V4_identity_integrity.sql` hoặc `V5_security_events.sql` đã từng được áp dụng ở một môi trường được hỗ trợ thì dừng lại và báo cáo vấn đề tương thích. Không sửa lịch sử migration đã áp dụng."

## 2. Bằng chứng (chỉ đọc)
Truy vấn `SELECT` chỉ-đọc trên DB Development dùng chung `identity_service` (container `postgres-identity-service`; thông tin đăng nhập lấy từ biến môi trường của container, không in ra, không ghi lại):

| rank | version | description | checksum | ghi chú |
|---|---|---|---|---|
| 1 | 1 | init | (không đổi) | |
| 2 | 2 | seed admin | | |
| 3 | 3 | rename demo admin | | |
| 4 | 4 | batch02 identity integrity | -1956759068 | `V4__batch02_identity_integrity.sql` |
| 5 | 5 | batch02 security events | 632350992 | `V5__batch02_security_events.sql` |

Các bảng `admin_user_audit`, `security_event` và cột `users.password_throttle_until` đều tồn tại trong DB đó.

CRC32 kiểu Flyway tính từ hai tệp trong repo (`V4_identity_integrity.sql`, `V5_security_events.sql`, tên một dấu gạch dưới) khớp **chính xác** hai checksum đã áp dụng ở Dev: -1956759068 và 632350992. Tức hai tệp này là cùng nội dung đã chạy ở Dev dưới tên hợp lệ `V4__…`/`V5__…`. Lịch sử git: hai tệp được thêm vào repo với tên một dấu gạch dưới tại commit 3684ff8.

## 3. Kết luận
V4 và V5 **đã từng được áp dụng** ở môi trường Development. Do đó:
- KHÔNG lưu trữ/di chuyển hai tệp ra khỏi thư mục quét.
- KHÔNG bật `validateMigrationNaming` (sẽ làm Flyway từ chối hai tệp tên sai trong repo).
- KHÔNG sửa lịch sử đã áp dụng.

## 4. Vấn đề tương thích đã chứng minh bằng test (`IdentityDevHistoryCompatibilityIT`, 3/3 pass)
1. Trên lịch sử giống Dev (V1–V5 đã áp dụng), cấu hình repo hiện tại (`classpath:db/migration`) cho V4/V5 trạng thái MISSING_SUCCESS: Flyway không resolve được chúng vì tên một dấu gạch dưới bị bỏ qua.
2. **`flyway validate`/khởi động Identity thất bại** với "not resolved locally" trên DB Dev hiện tại. Nghĩa là Identity từ nhánh này **không thể khởi động trên DB Dev dùng chung** (và V6/V7 chưa thể áp dụng ở đó) cho tới khi xử lý.
3. Khi khôi phục đúng tên đã áp dụng (`V4__batch02_identity_integrity.sql`, `V5__batch02_security_events.sql`, cùng byte) kèm V6 và V7: migrate chỉ chạy V6 (no-op) và V7 (sổ cái mới); lịch sử, checksum, dữ liệu không đổi; `validate` pass.

## 5. Phương án đề xuất (cần TL quyết định, chưa thực hiện)
- **A (khuyến nghị):** đổi tên hai tệp trong repo về đúng tên đã áp dụng (`V4__batch02_identity_integrity.sql`, `V5__batch02_security_events.sql`; description phải khớp từng ký tự, nội dung giữ nguyên byte). Môi trường sạch sẽ chạy V4, V5 thật rồi V6 (no-op nhờ `IF NOT EXISTS`/kiểm tra tồn tại), V7. Sau đó mới bật `validateMigrationNaming`. Cần chạy lại bộ test clean-install và upgrade (đã có sẵn khung trong `IdentityFlywayMigrationIT`/`IdentityDevHistoryCompatibilityIT`) và kiểm tra các môi trường khác (CI, volume Docker cục bộ) chưa chạy V1–V3 + V6 theo cách cũ.
- **B:** `spring.flyway.ignore-migration-patterns=*:missing` ở Dev. Không khuyến nghị: che lỗi thay vì sửa.
- **C:** repair lịch sử Dev. Bị cấm trừ khi Owner cho phép rõ ràng (đụng tới lịch sử đã áp dụng).

Lưu ý phương án A thay đổi tên tệp migration đã commit nên là thay đổi hợp đồng dùng chung (AGENTS.md) — cần TL/Owner duyệt trước khi làm.

## 6. Ảnh hưởng tới WP12-04
V7 (`audit_source_ledger`) đã được kiểm tra trên cài mới và trên lịch sử giống Dev (với tên đã khôi phục), **chưa áp dụng lên bất kỳ DB dùng chung nào**.
