# 02 — Kiến trúc và cấu trúc thay đổi

Modular monolith `backend/ticketing-platform` (module `catalog` là trọng tâm; `payment`, `checkin` không thay đổi trong BATCH-03 trừ ba điểm liên module ở `04-…`). Frontend React/Vite; Playwright hiện có.

## 1. Thành phần backend (dự kiến, sau khi được ủy quyền)
| Thành phần | Thay đổi |
|---|---|
| `shared/config` | Bean `Clock` dùng chung (hiện chỉ `ratelimit/*` dùng `Clock`) |
| `catalog/domain` | `Event` (cancel metadata, `isTimeEligible(Clock)`), `InvalidEventInputException` |
| `catalog/application` | `EventApplicationService` (ma trận vòng đời, hủy idempotent, khóa ngày), `TicketTypeApplicationService` (guard, checked arithmetic), `ReserveTicketApplicationService`/`InviteGuests…` (đổi thứ tự khóa), `ConfirmReservationApplicationService`, `GetReservationPaymentApplicationService` |
| `catalog/infrastructure` | `EventRepositoryPort/Adapter` (khóa NKU/SHARE, trang + count dùng chung predicate), `TicketRepositoryPort` (`existsByEventId`, projection `eventId` của reservation) |
| `catalog/web` | `EventController`, `ManageEventController`, DTO trang, `CreateTicketTypeRequest` (`Long` + `@NotNull`) |
| `shared/web/error` | Handler 400 (JSON hỏng, tham số sai kiểu) |
| `db/migration` | V14 (xem 06) |

Không thêm framework/dependency. Không đổi shared contract ngoài các bổ sung additive đã nêu ở 07.

## 2. Phân quyền
Giữ `CurrentAuthorityFilter` (BATCH-02, commit `9e403dd`) như một phụ thuộc đã chấp nhận. Chỉ ba route ghi event/loại vé và `/api/manage/**` nằm trong `protectedUserRoutes` (23 matcher viết tay); GET detail DRAFT/CANCELLED dùng `ManagementAccess.canManageWithCurrentAuthority` không qua filter. BATCH-03 **không thêm route mới** (hủy qua PATCH; danh sách quản lý qua `/api/manage/events`; ảnh qua `/api/manage/event-images`). Mọi route mới/đổi phải qua TC-AUTH-05 (F03-19). Bằng chứng BATCH-02 (CatalogWriteStaleAuthorityTest 5 test; stale-authority-live.json 18/18) là **baseline**, không phải kết quả TC BATCH-03, và không phủ `/api/manage/**` hay GET detail (→ TC-AUTH-06/07, U-14).

## 3. Tiền
Giữ `priceCents` = VND×100 (xác minh: `VnpayGateway` gửi `vnp_Amount = amount_cents`; Web chia 100 ở Checkout, PaymentResult, PaymentGateway, EventDetail, Admin Payments). Web nhập VND nguyên qua `parseMoney` (chuỗi/BigInt, chỉ nhận số nguyên VND, từ chối dấu thập phân, mũ, số âm và mọi làm tròn). Chi tiết ở 07 mục 6.

## 4. Thời gian
`Clock` tiêm vào mọi chỗ đánh giá biên; chuẩn hóa `truncatedTo(MICROS)` tại biên command; so sánh ngày theo instant (TC-DB-10).

## 5. Web
Tách trong `08-Web-Design.md`. Phụ thuộc `axiosClient` đã đổi ở BATCH-02 (epoch phiên, retry sau refresh); BATCH-03 không sửa `axiosClient`.
