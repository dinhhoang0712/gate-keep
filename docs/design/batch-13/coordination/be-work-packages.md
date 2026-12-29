# Backend Work Packages (BATCH-13)

Cập nhật: 2026-12-17. Cả hai WP đều nhỏ, additive, tương thích ngược, **không migration**, không chạm hợp đồng dùng chung ngoài thêm trường. Điều kiện chung trước khi bắt đầu: (a) Owner/TL cho phép sửa backend trong lúc cây còn bẩn; (b) file sửa không giao với tập 105 mục đang bẩn (đã kiểm cho các file nêu dưới — vẫn phải kiểm lại ngay trước khi sửa); (c) test mục tiêu, không chạy full regression; (d) không triển khai Dev (Development Upgrade V27–V29 do deployment control).

## WP-BE-01 — Mã lỗi `COUPON_INVALID` (GAP-11)
- **Căn cứ:** BA `26-Validation-Errors.md` quy định `COUPON_INVALID`; `ErrorResponse` đã có `code` additive; `GlobalExceptionHandler.handleInvalidCoupon` đang để `code = null`.
- **Thay đổi:** `ErrorResponse.of(BAD_REQUEST, ex.getMessage(), "COUPON_INVALID")`. Tuỳ chọn (cần Coordinator xác nhận, additive nhưng vượt BA): phân biệt lý do bằng `reasonCode` — **không làm** nếu chưa có quyết định.
- **File:** `shared/web/error/GlobalExceptionHandler.java`; test: mở rộng test web hiện có của quote/reserve coupon.
- **Contract delta:** `code` đổi từ `null` thành `"COUPON_INVALID"` cho HTTP 400 từ `…/quote` và `POST …/reservations`. Client dựa vào `message` vẫn chạy.
- **Kiểm chứng:** test mục tiêu 400 + `code`; FE chuyển sang phân nhánh theo `code` rồi mới đóng gap.
- **Chủ:** Coordinator. **Migration:** không.

## WP-BE-02 — Tóm tắt sự kiện trong vé (GAP-03)
- **Thay đổi:** thêm `event` (nullable) vào `TicketResponse` — `{eventId, name, venue, startsAt, endsAt, status, bannerUrl, cancelledAt}` — cho `GET /api/my/tickets` và `GET /api/ticket/{id}`.
- **Quyền:** chỉ sau khi lọc theo chủ sở hữu/ADMIN; không organizer email, không `cancelReason` chi tiết; `bannerUrl` qua `safeBanner`.
- **Hiệu năng:** 1 truy vấn `IN (:eventIds)` cho cả trang, theo mẫu `findDetailsByOwner` của waitlist. Xác nhận `max-page-size` hiệu lực; nếu không có, đặt trần trong controller (kiểm tra trước, không giả định).
- **File dự kiến:** `catalog/web/dto/TicketResponse.java`, `catalog/web/TicketController.java`, `catalog/application/service/TicketQueryApplicationService.java`, port/adapter đọc sự kiện theo danh sách id; test: `TicketResponseTest`, `Batch06ClosureIT` (cập nhật), thêm test đếm số truy vấn (không N+1) và test sự kiện đã hủy/đã kết thúc vẫn trả `event` cho chủ vé.
- **Contract delta:** thêm `event` (nullable). Ghi vào `api-contract-register.md` §3, cập nhật `docs/api/ticketing-platform.md`.
- **FE sau đó:** PUBLIC bỏ N+1 `getEventById` và các giá trị dự phòng bịa trong `MyTickets.jsx`; chỉ đóng gap khi FE tích hợp xong.
- **Chủ:** Coordinator (sửa nhỏ) hoặc BE-SUPPORT nếu TL muốn tách. **Migration:** không.

## Chưa tạo WP
- GAP-05 (chờ xác minh), GAP-13 (nghiên cứu DTO), GAP-12 (sửa tài liệu — để sau Backend Finalization).


---
## Kết quả thực hiện (CP-02)

TL duyệt triển khai WP-BE-01/02 ngay. **FIX_IMPLEMENTED — chưa VERIFIED trên môi trường chạy, chưa FE_INTEGRATED, chưa commit, chưa triển khai.**

### Thay đổi (cây thật `backend/ticketing-platform`; không đụng file B09–B11 đang bẩn, đã xác nhận với session B09)
| File | Thay đổi |
|---|---|
| `shared/web/error/GlobalExceptionHandler.java` | `handleInvalidCoupon`: thêm `code="COUPON_INVALID"`; status 400, `message` giữ nguyên |
| `catalog/web/dto/TicketResponse.java` | thêm component cuối `EventSummary event` (nullable) + record `EventSummary` + `withEvent`; `withoutQr`/`build` giữ `event` |
| `catalog/application/port/TicketEventLookupUseCase.java` (mới) | `eventsOf(Collection<UUID>)` |
| `catalog/application/service/TicketQueryApplicationService.java` | cài `eventsOf`: dedupe, bỏ null, **một** `findAllByEventIds` |
| `catalog/application/port/EventRepositoryPort.java`, `infrastructure/persistence/EventRepositoryAdapter.java`, `SpringDataEventJpaRepository.java` | `findAllByEventIds` → `findByEventIdIn` |
| `catalog/web/TicketController.java` | `GET /api/my/tickets` và `GET /api/ticket/{id}` gắn `event` **sau** khi vé đã lọc theo chủ sở hữu/ADMIN; một lần tra cho cả trang |
| Tài liệu | `docs/api/ticketing-platform.md` (event, COUPON_INVALID), `docs/api/README.md` (viết lại) |
| Test | `TicketResponseTest` (+3), `TicketQueryApplicationServiceTest` (+2, ctor mới), `BuyerEndpointsSecurityTest` (+`@MockBean`, +2: sự kiện đã hủy, một lần tra cho 3 vé/2 sự kiện, không lộ organizer/cancelReason, sự kiện không tồn tại → không có `event`) |

### Kiểm tra TL yêu cầu
| Mục | Kết quả |
|---|---|
| Constructor/mapper/consumer của `TicketResponse` | `grep new TicketResponse(` trên `backend/`: chỉ trong chính DTO (2 chỗ, đã cập nhật). Chỗ gọi factory: `GuestController` (`from(...).withoutQr()`), `TicketController`, test — đều giữ nguyên chữ ký. B09 xác nhận không có consumer riêng |
| Query count / N+1 | Đảm bảo bằng thiết kế + test mock: một `eventsOf` cho 3 vé/2 sự kiện; một `findAllByEventIds` bất kể số vé. **Chưa đo số câu SQL thật** (cần IT PostgreSQL) — NOT_EXECUTED |
| Giới hạn phân trang | Không có cấu hình riêng (`max-page-size` không tìm thấy) ⇒ mặc định Spring 2000; trang lớn nhất chạy `IN` ≤ 2000 id. Chưa đặt trần mới (đổi hành vi phân trang là ngoài phạm vi); đã ghi vào docs. Đề xuất đặt `spring.data.web.pageable.max-page-size=100` là việc riêng (cần TL vì đổi hợp đồng) |
| Sự kiện đã kết thúc/hủy | Test `BuyerEndpointsSecurityTest` (CANCELLED) + `TicketResponseTest` |
| Migration | Không |
| Tương thích client | Thêm trường nullable; client cũ bỏ qua. Mobile: chưa kiểm (DEFERRED) |

### Test đã chạy (focused; trên **bản sao** cây tại scratchpad vì B09 báo test-compile cây chung từng hỏng; bản sao biên dịch đầy đủ `test-compile` thành công)
`TicketResponseTest 7, TicketQueryApplicationServiceTest 7, BuyerEndpointsSecurityTest 20, EventApiContractTest 9, ManagementEndpointsSecurityTest 7, ReserveTicketApplicationServiceTest 9, CouponApplicationServiceTest 7` → **66 / 0 lỗi, BUILD SUCCESS**. Lần chạy đầu có 1 lỗi NPE (`List.of(null)` khi vé test không có `eventId`) và 18 lỗi context do thiếu `@MockBean` — cả hai đã sửa rồi chạy lại. **Chưa chạy**: full regression (theo quy tắc), IT có Testcontainers/PostgreSQL, audit-service, audit-contract.

### WP-BE-03 (mới, chưa bắt đầu) — GAP-20 chỉ định offline authority cho Organizer
Không đổi một dòng `SecurityConfig` (an toàn: `OfflineAuthorityController` chưa kiểm `assertCanManage`). Việc: gọi `ManagementAccess.assertCanManage(eventId,…)` trong controller/service cho mọi route designation, kiểm thiết bị thuộc đúng sự kiện, rồi mới nới role thành `ADMIN, ORGANIZER`; test cross-organizer 404. Chạm `SecurityConfig` + `checkin/` đang bẩn (B11) ⇒ phải phối hợp trước. Có tác động quyền ⇒ báo TL khi bắt đầu dù BA đã rõ.
