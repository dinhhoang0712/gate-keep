# 05 — API Specification (BATCH-11)

Chi tiết schema/ví dụ: [docs/api/ticketing-platform.md](../../api/ticketing-platform.md) (mục Báo cáo, Analytics, Check-in `/analytics`).

| Endpoint | Quyền | Query | Ghi chú |
|---|---|---|---|
| `GET /api/manage/events/{id}/report` | ADMIN / ORGANIZER chủ sự kiện | — | tiền, vé, no-show, `payments[]`, `revenue` |
| `GET /api/manage/events/{id}/attendees.csv`, `payments.csv` | như trên | — | stream, BOM, chống formula, audit `REPORT_EXPORTED` |
| `GET /api/manage/events/{id}/analytics` | như trên | `days=7|30|90`, `timezone` (IANA), `compare` | series theo ngày, `totals`, `previousTotals`, `asOf` |
| `POST /api/event/{id}/views` | công khai | body `{viewId?}` | 204; 404 nếu sự kiện không mở; viewId trùng không tăng |
| `GET /api/checkin/events/{id}/stats` | như trên | — | không đổi |
| `GET /api/checkin/events/{id}/timeline` | như trên | `bucketMinutes` 1..1440 | ngoài khoảng → 400 |
| `GET /api/checkin/events/{id}/analytics` | như trên | — | mới |

Lỗi: `400` tham số sai, `401` chưa đăng nhập, `403` thiếu vai trò, `404` sự kiện không tồn tại hoặc không thuộc quyền.
Sắp xếp: series theo ngày tăng dần, timeline tăng dần, devices theo số lượt giảm dần rồi `device_id`; phân trang: không có danh sách nào lớn cần phân trang (CSV là kênh liệt kê đầy đủ).

## Ánh xạ sang dashboard BATCH-13 (không làm giao diện ở BATCH-11)
| Dashboard | Dữ liệu |
|---|---|
| **Organizer** | `report` (KPI vé/tiền, theo loại vé, nghĩa vụ hoàn), `analytics?compare=true` (xu hướng + so kỳ trước), CSV |
| **Admin** | cùng API theo từng sự kiện (ADMIN xem mọi sự kiện, danh sách qua `GET /api/manage/events`); tổng hợp liên sự kiện = OPTIONAL, chưa có |
| **Check-in Operations** | `checkin/analytics` (+ làm mới 5 s), `timeline`, `stats`, danh sách thiết bị/offline hiện có |

Hiển thị nhãn bắt buộc: tiền mô phỏng ≠ tiền thật (`revenue`), `asOf`, mẫu số tỷ lệ tham dự, ghi chú "quan sát offline chưa đồng bộ không được biết".
