# API Contract Register (BATCH-13)

Cập nhật: 2026-12-17. Đây là **hợp đồng tạm thời cho Frontend** vì không có Backend Finalization/Frontend Handoff (GAP-15). Nó là *chỉ mục có trạng thái*, không phải bản chép request/response.

**Nguồn sự thật theo thứ tự ưu tiên:** (1) DTO/controller trong mã; (2) `docs/api/ticketing-platform.md`, `docs/api/identily-service.md` (lưu ý tên tệp có chính tả `identily`); (3) README/05-API-Specification của batch (B11: `docs/design/batch-11/05-API-Specification.md`). **Không dùng** `docs/api/README.md` (lệch route — GAP-12).

## 1. Trạng thái hợp đồng theo miền

| Miền | Chuẩn tham chiếu | Ổn định | Có trên Dev (b08)? | Ghi chú FE |
|---|---|---|---|---|
| Auth/User (`/api/user/*`) | `identily-service.md`, `UserController` | S | Có | token: access 900s, refresh 7d (Phase 01); 423 khóa, 429 + `Retry-After` |
| Admin users (`/api/user/admin/users*`) | `AdminUserController` | S | Có | role đổi hiệu lực ở lần cấp token kế |
| Catalog (`/api/event*`, `ticket-types`, `quote`) | `ticketing-platform.md`, `EventController`, `TicketTypeController`, `CouponController` | S | Có (probe 200) | luôn gửi `page`; `priceCents` = 1/100 VND; `GET /api/event` thiếu giá/còn vé (GAP-06) |
| Reservation/Ticket (`/api/reservations*`, `/api/my/tickets`, `/api/ticket/*`) | `TicketController`, `TicketResponse` | S | Có | `qrPayload` chỉ khi `canDisplayQr`; thiếu thông tin sự kiện (GAP-03) |
| Payment (`/api/payment/*`) | `PaymentController` | S | Có | phương thức lấy từ `capabilities`; refund ADMIN-only (VERIFIED) |
| Admin payments (`/api/admin/payments/*`) | `AdminPaymentController` | S | Có | chỉ đọc + financial cases |
| Waitlist | `WaitlistController` | **U** (B09) | Route cơ bản có; trường mới chưa chắc | `eventName`, `offerExpiresAt` có thể đổi |
| Check-in thiết bị (`/api/checkin`, `/batch`, `device/*`) | `CheckinController`, `CheckinHistoryController` | S/U | Có (B07/B08) | HTTP 200 kể cả key sai → đọc `outcome` |
| Offline (`/api/checkin/offline/*`) | `OfflineAuthorityController`, `OfflineSyncController` | U (B08) | Có | DTO chưa đọc (GAP-13) |
| Check-in dashboard | `CheckinDashboardController` | S (stats, timeline) / **U** (`analytics`) | `analytics` = **404** | chờ B11 |
| Report/Analytics | `ReportController`, `EventAnalyticsController` | **U** (B11) | Một phần | `days` ∈ {7,30,90}; `asOf`; `real/simulated/unknown` |
| Notification status | `NotificationStatusController` | **U** (B10) | **Không** (V27 chưa áp dụng) | filter `status`, `type` |
| Guests | `GuestController` | S/U (B10) | Có | `Idempotency-Key` 1..64 |
| Event view | `EventAnalyticsController` | U (B11) | Hành vi cũ | không gửi `viewId` đến khi B11 triển khai |
| Audit (`/api/admin/audit/*`) | `Audit*Controller` | **U** (B12; chờ TL) | Có dịch vụ (401) | 503 = không trả dữ liệu một phần; `limit ≤ 200`, keyset |

## 2. Quy ước thay đổi hợp đồng

1. Thay đổi bổ sung tương thích ngược (thêm trường, thêm endpoint) → ghi một dòng ở §3, thông báo session liên quan qua `session-work-register.md`.
2. Thay đổi không tương thích → **dừng**, ghi `decision-register.md` mục TL.
3. FE không tự suy ra trường: tham chiếu DTO. Trường không có trong DTO → gap, không phải "mặc định".

## 3. Nhật ký thay đổi hợp đồng

| Ngày | Contract delta | Gap | Tương thích ngược | Client bị ảnh hưởng | Trạng thái |
|---|---|---|---|---|---|
| 2026-12-17 | `GET /api/my/tickets`, `GET /api/ticket/{id}`: thêm `event` nullable `{eventId,name,venue,startsAt,endsAt,status,bannerUrl,cancelledAt}` (mọi trạng thái sự kiện) | GAP-03 / WP-BE-02 | Có (trường thêm) | FE `MyTickets` (chưa tích hợp); mobile chưa kiểm | FIX_IMPLEMENTED, chưa có trên Dev |
| 2026-12-17 | `POST …/reservations`, `GET …/quote`: lỗi coupon 400 có `code: "COUPON_INVALID"` (trước là `null`) | GAP-11 / WP-BE-01 | Có | FE `EventDetail` (đang ánh xạ theo chuỗi; chưa tích hợp) | FIX_IMPLEMENTED, chưa có trên Dev |
| 2026-12-17 | `docs/api/README.md` viết lại theo controller | GAP-12 | n/a | tài liệu | DONE (cần rà lại sau Dev Upgrade) |
| 2026-12-17 | `GET /api/checkin/offline/designations` (ADMIN): danh sách phân trang `{content[Designation],page,size,totalElements,totalPages,first,last}`, mới nhất trước; lọc `eventId`, `status`; size ≤100; mã mới `OFFLINE_INVALID_REQUEST` (400) | WP-BE-07a | Có (endpoint thêm) | FE admin offline authority (chưa tích hợp) | FIX_IMPLEMENTED, chưa có trên Dev |
| 2026-12-17 | `GET /api/user/admin/users`: thêm query tùy chọn `q`, `role`, `status` (sai → 400); mặc định không đổi | WP-BE-07b | Có | FE admin users (chưa tích hợp) | FIX_IMPLEMENTED, chưa có trên Dev |
| 2026-12-17 | `GET /api/event`, `GET /api/event/{id}`: thêm `minPriceCents` nullable (giá thấp nhất loại vé còn chỗ; 1 truy vấn nhóm/trang) | WP-BE-08 | Có (trường thêm) | FE trang chủ/EventCard (chưa tích hợp) | FIX_IMPLEMENTED, chưa có trên Dev |
