# 04 — Reporting Architecture

**Không thêm service, Redis, Elasticsearch, kho dữ liệu hay materialized view.** Reporting vẫn là module `reporting` của modular monolith, đọc trực tiếp PostgreSQL bằng `JdbcTemplate` (một giao dịch `readOnly`). Lý do: dữ liệu catalog/payment/check-in cùng một database; ở volume 56.000 vé / 28.000 payment / 40.000 lượt quét mọi truy vấn < 300 ms (06).

| Thành phần | Module | Việc |
|---|---|---|
| `EventReportService` | reporting | báo cáo sự kiện + CSV (tiền, vé, no-show) |
| `EventAnalyticsService` | reporting | lượt xem (viewId) + series theo ngày + so sánh kỳ |
| `GetCheckinAnalyticsApplicationService` | checkin | check-in operations (đọc `checkin_records`, `offline_observations`) — logic check-in ở lại module check-in |
| `ReportExportAudit` | reporting | AE-RPT-001 (không đổi) |
| V29 `event_view_log` | DB | (event_id, view_id) PK + index theo thời gian; additive |

## Phân quyền & cô lập dữ liệu
- `SecurityConfig`: `/api/manage/**` và `/api/checkin/events/*/{stats|timeline|records|analytics}` → ADMIN/ORGANIZER; thêm đúng một matcher cho `…/analytics`.
- Mọi endpoint quản trị gọi `ManagementAccess.assertCanManage(eventId, …)` **trước** khi truy vấn (authority hiện hành qua cơ chế sẵn có); organizer khác → 404 (không lộ tồn tại), USER → 403.
- Mọi truy vấn đều lọc `event_id` (hoặc đi qua reservation của vé thuộc sự kiện); dòng check-in không có `event_id` không bao giờ vào số liệu của sự kiện nào.
- Endpoint công khai duy nhất: `POST /api/event/{id}/views` — không PII, chỉ viewId ngẫu nhiên của client.

## Nhất quán & freshness
- Một lời gọi = nhiều câu SELECT trong một transaction `readOnly` (READ COMMITTED). Có thể chênh vài giao dịch đang diễn ra giữa các câu; không có số liệu nào là phép trừ giữa hai câu truy vấn khác thời điểm ngoài `noShow`/`net`, vốn cộng từ cùng một lần đọc trong Java. Mọi response mang `generatedAt`/`asOf` (thời điểm server dựng response). Không cache → dữ liệu tươi theo từng request; dashboard tự chọn chu kỳ refresh (FR-RPT-03: 5 s ở live view).
- Số liệu không được tính từ Audit Log; không replay event: số vé/tiền đọc từ trạng thái đã commit nên replay Kafka (đã idempotent ở module sở hữu) không làm đếm trùng. Concurrent purchase: quota bảo vệ bởi ràng buộc DB (`issued+reserved ≤ quota`); báo cáo chỉ đọc.

## Tương thích
API hiện có chỉ **thêm** trường; hành vi đổi có chủ đích (đều nêu trong 07): `/views` 404 thay vì 204 cho sự kiện không mở; `timeline` 400 ngoài khoảng; `analytics.ticketsSold` chỉ vé trả tiền (vé FREE sang `freeTickets`); `collectedCents/netRevenueCents` nay gồm `REFUND_REQUIRED`; `couponDiscountCents` sửa cho bundle.
