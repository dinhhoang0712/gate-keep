# Backend Capability Matrix — chỉ mục điều phối (BATCH-13)

Cập nhật: 2026-12-17 · Chủ sở hữu: SESSION-FE-COORDINATOR

**Không sao chép lại.** Ma trận chi tiết 54 dòng (A–E: endpoint, quyền, request/response, lỗi, ràng buộc) nằm ở
[`../phase-01/05-backend-capability-matrix.md`](../phase-01/05-backend-capability-matrix.md) (Phase 01, suy từ mã). Tệp này chỉ thêm
**lớp xác minh của Coordinator** và **trạng thái triển khai thực tế trên Development**, vì Phase 01 không chạy ứng dụng.

Nhãn: `VERIFIED` = đã đối chiếu trực tiếp trong phiên này · `PHASE01` = lấy từ Phase 01, chưa kiểm lại · `NOT_EXECUTED` = chưa làm.

## 1. Baseline thực tế (VERIFIED, 2026-12-17)

| Thành phần | Mã trong working tree | Đang chạy trên Dev | Chênh lệch |
|---|---|---|---|
| ticketing-platform | Flyway tới **V29** (`V27__notification_deliveries`, `V28__guest_invite_requests`, `V29__event_view_log` chưa commit) | image `ticketing-platform:b08`; `flyway_schema_history` tối đa **V26** | **B09, B10, B11 chưa triển khai** |
| identity-service | Flyway tới V8; có sửa chưa commit (`UserApplicationService`, event DTO, `TokenSealerPort`, `AesGcmTokenSealer`) | image `identity-service:dev-rev2`; Flyway tối đa **V8** | Thay đổi B10 trong cây chưa tới Dev |
| audit-service | Flyway tới V4 | image `audit-service:b08`; Flyway tối đa **V4** | Khớp về schema |
| frontend | HEAD + sửa nhẹ `MyTickets.jsx` | image `reliable-event-ticketing-frontend:b08` cổng 5173 | — |
| Hạ tầng Dev | — | postgres, broker, zookeeper, object-storage, kafka-ui: healthy | Ngoài ra có nhiều container `qa-b10-*`, `qa-b11-rehearsal-pg`, Testcontainers của phiên khác — **không đụng** |

Bằng chứng thăm dò ẩn danh qua `http://localhost:5173` (chỉ GET/POST không mang dữ liệu thật):

| Thăm dò | Kết quả | Diễn giải |
|---|---|---|
| `GET /api/event?page=0&size=1` | 200 | catalog công khai hoạt động |
| `GET /api/checkin/events/{id}/analytics` | **404** (các route đã bảo vệ khác trả 401) | route B11 **không có** trên Dev |
| `POST /api/event/{id}/views` với sự kiện không tồn tại | **204** | hành vi cũ; B11-D08 yêu cầu 404 → B11 chưa triển khai |
| `/api/manage/events/{id}/notifications`, `/analytics` | 401 | **không kết luận được** (bảo mật chặn trước định tuyến); cần token để phân biệt |
| `/api/admin/audit/events` | 401 | đường đi nginx → audit-service có; cổng cutover AUTH-1..6 còn do TL |

Kết luận: **Dev = baseline B08; B09–B11 chỉ tồn tại trong working tree.** Chưa thể tích hợp live với các trường/route của B09–B11 cho tới khi
baseline được triển khai qua *deployment control hiện hành* (xem DEP-01, DEC-C01).

## 2. Trạng thái nhóm năng lực theo khả năng tích hợp live

| Nhóm (mã Phase 01) | Nguồn batch | Trên Dev b08 | Ghi chú tích hợp |
|---|---|---|---|
| A1–A4, A6–A7 catalog, báo giá, auth | B02–B06 | **Có** (A1 `PHASE01` + probe 200) | FE tích hợp live được |
| A5 ghi lượt xem | B11 | Hành vi cũ (204 với id lạ) | Không dùng `viewId` đến khi B11 triển khai |
| B1–B3, B5–B8, B9–B11 đặt giữ, thanh toán, vé, chuyển nhượng | B03–B06 | Có (`PHASE01`) | `SecurityConfig` xác nhận refund = ADMIN-only (VERIFIED) |
| B12 (mã ma trận) waitlist | B09 (sửa `WaitlistController` chưa commit) | Có route cơ bản (`/api/my/waitlist` → 401); trường mới `eventName`, `offerExpiresAt` **chưa chắc** | Chờ B09 triển khai |
| C1–C10 quản lý sự kiện/coupon/thiết bị | B03–B08 | Có (`PHASE01`) | — |
| C11 designation offline, D4 sync | B08 | Có (migration V24–V26 đã áp dụng) | Chưa đọc DTO (GAP-13) |
| C12–C13 báo cáo/analytics | B11 | **Không đầy đủ** | Chờ B11 |
| C14 `analytics`, `records` | B11/B07 | `analytics` **404** (VERIFIED); `records` chưa rõ | Chờ B11 |
| C16 trạng thái email | B10 | **Không** (migration V27 chưa áp dụng) | Chờ B10 |
| E1–E6 admin users/payments/devices | B02–B06 | Có (`PHASE01`) | — |
| E7 Audit Center | B12 | Có dịch vụ `audit-service:b08`, quyền kiểm tra lại mỗi request | Hợp đồng chờ TL |

## 3. Route backend đã xác minh trong mã (VERIFIED — đọc `@*Mapping`)

Danh sách controller thực tế, dùng làm đối chứng với Phase 01:
- **identity**: `UserController` (`register, login, refresh, logout, me, email/verify[+resend], password/forgot|reset`), `AdminUserController` (list, get, `status`, `roles`), `JwksController`, `CurrentAuthorityController` (nội bộ), `AuditSourceController` (nội bộ).
- **ticketing**: `EventController`, `EventImageController`, `TicketTypeController`, `TicketController`, `CouponController`, `GuestController`, `WaitlistController`, `PaymentController`, `AdminPaymentController`, `CheckinController`, `CheckinDashboardController`, `CheckinDeviceController`, `CheckinHistoryController`, `OfflineAuthorityController`, `OfflineSyncController`, `ReportController`, `EventAnalyticsController`, `NotificationStatusController`, `JwksController`, `AuditSourceController` (nội bộ).
- **audit**: `AuditQueryController`, `AuditExportController`, `AuditReplayController`, `AuditReviewController`.
- **Vắng mặt (VERIFIED)**: không có `GET /api/my/reservations` (GAP-01); không có endpoint tổng hợp liên sự kiện cho Admin (GAP-02); không có endpoint yêu cầu hoàn tiền của người mua (GAP-08) và `POST /api/payment/requests/*/refund` bị `SecurityConfig:126` giới hạn `ROLE_ADMIN`; `TicketResponse` không có `eventName/venue/banner` (GAP-03).

## 4. Việc chưa làm (NOT_EXECUTED)

- Đọc từng DTO Java (đặc biệt `EventResponse`, DTO offline/designation/analytics/notification) để chốt tên trường — giao cho SESSION-DESIGN Phase 02 đầu vào, Coordinator rà lại.
- Gọi API có token thật để kiểm tra phân quyền và hình dạng response.
- Đọc BA FSD/AC/RTM để gắn tham chiếu AC cho từng gap.
- Đối chiếu `docs/api/ticketing-platform.md`/`identily-service.md` với controller (mới biết `docs/api/README.md` lệch theo Phase 01).
