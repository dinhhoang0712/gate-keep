# Migration Register (BATCH-13)

Cập nhật: 2026-12-17 · Đọc thư mục `db/migration` + `git ls-files` + `flyway_schema_history` (read-only).

| Service | Số lớn nhất trong cây | Đã commit | Đã áp dụng trên Dev | Chưa áp dụng | Số kế tiếp được phép cấp |
|---|---|---|---|---|---|
| ticketing-platform | V29 | V1..V26 (26 tệp) | V26 | V27 `notification_deliveries`, V28 `guest_invite_requests`, V29 `event_view_log` (chưa commit, chưa nghiệm thu) | **V30** — *chỉ cấp khi có WP cần migration* |
| identity-service | V8 | (chưa đối chiếu từng tệp) | V8 | — | V9 |
| audit-service | V4 | — | V4 | — | V5 |

**Quy tắc cấp phát:** (1) Coordinator là nơi duy nhất cấp số; (2) trước khi cấp, đọc lại bảng này + `ls db/migration` + `git status` vì V27–V29 có thể đổi trạng thái khi Development Upgrade hoàn tất; (3) không sửa V1..V29; (4) không Flyway clean/reset volume.

**Đã cấp:** *(chưa có)*. WP-BE-01 và WP-BE-02 **không cần migration**.
