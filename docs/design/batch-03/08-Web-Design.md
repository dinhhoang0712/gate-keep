# 08 — Thiết kế Web (WP03-08)

Web-first; Mobile DEFERRED. Không thêm dependency. Giữ `axiosClient` của BATCH-02.

| Màn hình | Thay đổi |
|---|---|
| Home (`Home.jsx`, `eventService.js`) | Phân trang phía server (`page`/`size`), `q` và `category` trong URL, đổi bộ lọc → `page=0`; trạng thái loading/rỗng/lỗi/thử lại; bỏ lọc category phía client |
| Detail (`EventDetail.jsx`) | 404 cho DRAFT/CANCELLED/hết giờ; không đặt vé khi đóng; hiển thị tiền chia 100 |
| Manage (`ManageEvents.jsx`, `ManagementTabs.jsx`) | Phân trang và lọc status/`q`/category phía server; **bỏ badge đếm theo tab** (D-08), hiển thị `totalElements` thật; bỏ N+1 thống kê loại vé; hộp thoại hủy có lý do bắt buộc 1..500 code point |
| Form event (`EventManagement.jsx`) | Category mặc định OTHER; giới hạn PD-18; `buildEventPatch` chỉ gửi trường thay đổi (so giá trị chuẩn hóa) để tránh F03-29 (`localDate()` cắt giây → 409 vô lý); giữ dữ liệu form khi 409; lịch bán một mốc → lỗi client |
| Banner (`BannerUpload.jsx`) | Xem trước cục bộ, upload khi lưu, lỗi upload giữ form; lưu URL tương đối `/api/event-images/{uuid}` (không chuyển thành tuyệt đối); `safeImageUrl` từ chối `http`/`javascript` |
| Form loại vé | Giá bắt buộc, nhập VND nguyên (`parseMoney`), biên L1, bundle ≤ quota, window; vô hiệu khi event hủy/hết giờ |
| Guard route `/manage` | Giữ (ADMIN/ORGANIZER) |

Kiểm thử: unit (`buildEventPatch`, `safeImageUrl`, `parseMoney`, `salesSchedule`) + Playwright live theo TC-WEB-01..15, responsive 375/768/1280. `npm ci`, `lint`, `test:unit`, `build` là điều kiện hoàn thành.
