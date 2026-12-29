# Backend Gap Register (BATCH-13)

Cập nhật: 2026-12-17 · **CP-02** · Kế thừa GAP-01..13 từ [`../phase-01/05-backend-capability-matrix.md`](../phase-01/05-backend-capability-matrix.md) §F; kết quả xác minh của Coordinator ghi bên dưới.

Nhãn bằng chứng: `CODE` (đã đọc mã trong phiên này) · `BA` (đã đọc tài liệu BA) · `LIVE` (đã gọi hệ thống chạy) · `PHASE01` (kế thừa, chưa kiểm lại).
**Chưa có API gọi có token thật** (không có tài khoản/phiên được cấp) → mọi kết luận về hành vi runtime có token là `NOT_EXECUTED`. **Chưa có thay đổi backend nào được thực hiện. 0 gap RESOLVED.**

## 1. Tổng hợp phân loại (theo yêu cầu TL: bắt buộc / lỗi tích hợp FE / tùy chọn)

| Nhóm | Gap |
|---|---|
| **Backend bắt buộc (BA/đúng đắn)** | GAP-03 (tên sự kiện trong vé), GAP-11 (mã lỗi `COUPON_INVALID` BA đã quy định nhưng backend không phát) |
| **Lỗi tích hợp / nội dung Frontend** | GAP-01 (không phải gap backend; việc FE là bảo vệ route + dùng luồng resume), GAP-08 (nội dung điều khoản sai; không phải gap backend) |
| **Tùy chọn / ngoài BA** | GAP-02, GAP-06, GAP-07, GAP-09, GAP-10 |
| **Tài liệu** | GAP-12, GAP-15 |
| **Chờ nâng cấp môi trường** | GAP-14 |
| **Chờ xác minh tiếp** | GAP-05, GAP-13 |

## 2. Chi tiết

### GAP-01 — "Đơn đang giữ" / phục hồi checkout (DEC-C07) · `VERIFIED_NOT_BACKEND_GAP` (mức mã) 
- **Phân loại:** FE_INTEGRATION_ERROR (route) + OPTIONAL (endpoint danh sách). Không phải MISSING_ENDPOINT bắt buộc.
- **Bằng chứng:** `BA` SCR-08 "recover pending", SCR-10 "continue payment if eligible" — BA mô tả khôi phục qua **Vé của tôi**, không yêu cầu endpoint danh sách đơn. `CODE` `TicketResponse` có `status`, `reservationId`, `reservationExpiresAt`; `GET /api/my/tickets` trả vé theo chủ sở hữu; `MyTickets.jsx:50,403,714` đã xử lý `RESERVED` và liên kết `/checkout/{reservationId}`. Checkout đọc lại đơn qua `GET /api/reservations/{id}` (đúng chủ).
- **Còn thiếu (FE):** `/my-tickets` **không được bọc `PrivateRoute`** (`AppRoutes.jsx`) — lỗi thật, giao cho DESIGN (route) + PUBLIC.
- **Chưa kiểm:** `findByOwner` có trả cả vé `RESERVED` hay không (đọc `TicketRepositoryAdapter`/JPA) và hành vi với token thật — `NOT_EXECUTED`; việc cần làm trước khi PUBLIC session dựa vào luồng này.
- **Quyết định:** không tạo endpoint. Chỉ mở lại nếu bằng chứng cho thấy người dùng không thể phục hồi đơn bằng "Vé của tôi" (ví dụ phân trang đẩy `RESERVED` ra ngoài trang đầu).

### GAP-02 — Tổng quan Admin liên sự kiện · `OPTIONAL`
`BA`/`DOC`: B11-D14 ghi "OPTIONAL — chưa làm; BA không có; ADMIN dùng API theo sự kiện". Không làm. UI không vẽ KPI giả. Trạng thái: DEFERRED.

### GAP-03 — `TicketResponse` thiếu tên sự kiện · `VERIFIED` · **bắt buộc** · WP-BE-02
- **Hiện trạng (`CODE`):** `TicketResponse` không có `eventName/venue/banner/startsAt`. `MyTickets.jsx:115-135` gọi `eventService.getEventById` **cho từng eventId** (N+1 phía FE) tới endpoint **công khai**.
- **Lỗi nghiêm trọng hơn N+1:** `EventController.getEvent` (dòng 133–140) trả **404** nếu sự kiện không còn `PUBLISHED` hoặc `endsAt <= now`, trừ khi người gọi quản lý sự kiện. Với **vé của sự kiện đã kết thúc hoặc bị hủy** — đúng lúc người mua cần thông tin (BA SCR-24 "buyer view canceled status") — FE rơi về `"Sự kiện #abc12345"`, `"Địa điểm chưa cập nhật"` và ảnh unsplash hotlink (`MyTickets.jsx` ~dòng 128–133). Đây là hậu quả quyền truy cập, không chỉ hiệu năng. (Hành vi runtime với token thật: `NOT_EXECUTED`; suy từ mã.)
- **BA:** SCR-10 "ticket summary"; SCR-24 buyer xem trạng thái hủy.
- **Phương án đề xuất (additive, tương thích ngược, không migration):** thêm đối tượng lồng `event` (`eventId, name, venue, startsAt, endsAt, status, bannerUrl, cancelledAt`) vào `TicketResponse` cho `GET /api/my/tickets` và `GET /api/ticket/{id}`.
  - **Quyền:** chỉ nạp **sau** khi vé đã được lọc theo chủ sở hữu (hoặc ADMIN ở chi tiết), nên không lộ thêm sự kiện nào ngoài vé của chính họ. **Không** đưa email organizer, `cancelReason` chi tiết, hay trường quản lý.
  - **Tránh N+1:** một truy vấn `WHERE event_id IN (:ids)` cho cả trang (cùng mẫu đã dùng ở `WaitlistRepositoryPort.findDetailsByOwner` — "ONE query, no per-entry lookups"). Chặn kích thước trang tối đa (cần xác nhận `max-page-size`; mặc định Spring là 2000 — **chưa kiểm cấu hình**).
  - `bannerUrl` đi qua `EventResponse.safeBanner` (đã có) để không lộ URL không an toàn.
  - **File dự kiến:** `TicketResponse`, `TicketController`, `TicketQueryApplicationService`, một phương thức đọc theo danh sách id ở event repository port/adapter + test. **Không** nằm trong 105 mục đang bẩn (đã kiểm `git status`).
  - **Contract delta:** thêm trường `event` (nullable). Client hiện có bỏ qua trường lạ — chưa kiểm client mobile (DEFERRED).
- **Giải pháp tạm cho FE (không dữ liệu giả):** nếu thiếu thông tin sự kiện, hiển thị "Thông tin sự kiện không khả dụng" và dùng ảnh/placeholder cục bộ; không bịa tên; không tăng số lời gọi.
- **Trạng thái:** VERIFIED (mức mã) → WP-BE-02 `READY_TO_IMPLEMENT` (chưa bắt đầu).

### GAP-04 — Doanh thu thật/mô phỏng · `DECIDED` (DEC-C02)
TL APPROVED: tách rõ thật/mô phỏng, dùng đúng metric dictionary (`docs/design/batch-11/02-Metric-Dictionary.md`) và trạng thái giao dịch. Việc FE: ORGANIZER session. Phụ thuộc triển khai B11 (GAP-14).

### GAP-05 — Hậu hủy sự kiện (số hold/payment bị ảnh hưởng) · `OPEN — chưa xác minh`
`BA` SCR-24: "Cancel, view obligations, admin lookup/refund, buyer view canceled status; explicit status pending refund". Cần đọc: `…/financial-cases`, `report` (nghĩa vụ hoàn — B11 `05` §Organizer có "nghĩa vụ hoàn"), và `statusDetail` của payment. Có thể đã được B11 đáp ứng. Việc kế: Coordinator đối chiếu `ReportController` + DTO.

### GAP-06 — Giá thấp nhất / còn vé trên danh sách công khai · `VERIFIED` (DTO) · `OPTIONAL`
`CODE`: `EventResponse` không có giá, còn vé, organizer (comment cố ý). `BA` SCR-06 không yêu cầu hiển thị giá ở danh sách. Không bắt buộc; nếu muốn phải tính gộp một truy vấn (tránh N+1). DEFERRED.

### GAP-07 — Vị trí hàng chờ · `BA` không yêu cầu · `OPTIONAL`
`BA` SCR-12 liệt kê `entryId, quantity, offer expiresAt, reservationId`, không có vị trí. FE đã gỡ vị trí bịa (diff chưa commit ở `MyTickets.jsx`). Đóng là không phải gap.

### GAP-08 — Hoàn tiền người mua (DEC-C05) · `VERIFIED` · **không phải BACKEND_GAP**
- **BA đã đọc:** BRule-024 (`04-Business-Rules.md:30`) = "Refund full reservation; 24h inclusive voluntary; unresolved locks rights; no partial", PD-12, `FR-PAY-07` (SRS:49, vai trò **ADMIN**: "ADMIN hiện hành điều tra và thực hiện full refund VNPay"), `AC-PAY-07-01/02` (`06-Acceptance.md:421-422`: ADMIN hoàn tiền được khi VNPay COMPLETED, chưa dùng, trước giờ bắt đầu ≥24h; **USER/ORGANIZER → 403**; MOCK/FREE → 403/409), Decision Table `13` ("Non-admin requests provider refund → 403"), `00-Baseline-Control.md` ("Never claim MOCK/FREE money was actually returned").
- **Kết luận:** "voluntary" là **điều kiện đủ điều kiện** cho hoàn tiền do ADMIN xử lý, **không** phải luồng người mua tự gửi yêu cầu. Backend (`SecurityConfig:126`, refund = `ROLE_ADMIN`) **khớp BA**. Không đăng ký BACKEND_GAP, không thiết kế nút "Yêu cầu hoàn tiền".
- **Lỗi thật (FE):** điều khoản cứng "Vé đã mua không hỗ trợ hoàn tiền hoặc hủy" (Phase 01, phát hiện đáng chú ý #2, `EventDetail`) sai/gây hiểu nhầm — chưa tự đọc lại dòng cụ thể trong phiên này. Nội dung đúng chỉ được nói: hoàn tiền do quản trị viên xử lý theo điều kiện, **chỉ áp dụng** thanh toán VNPay đã hoàn tất; MOCK/FREE không có tiền thật. Giữ trung lập, không cam kết thời hạn.
- **Còn để ngỏ:** việc người mua *nhìn thấy* trạng thái hoàn tiền sau khi sự kiện hủy (SCR-24) — theo dõi trong GAP-05.
- Trạng thái: CLOSED_NOT_BACKEND_GAP (chờ TL xác nhận cách đọc BA tại Checkpoint kế).

### GAP-09 — Thông báo trong ứng dụng · `OUT_OF_SCOPE` (không có trong BA đã đọc). CLOSED.

### GAP-10 — Tab chương trình / điều khoản sự kiện · `OPTIONAL`. `EventResponse` chỉ có `description`. Không bịa; DEFERRED.

### GAP-11 — Mã lỗi coupon · `VERIFIED` · **BACKEND_DEFECT nhỏ, bắt buộc theo BA** · WP-BE-01
- `BA` `26-Validation-Errors.md` quy định mã `COUPON_INVALID` cho HTTP 400.
- `CODE`: `ErrorResponse` có trường `code` additive "clients must branch on it, never on message", nhưng `GlobalExceptionHandler.handleInvalidCoupon` (dòng ~138–141) gọi `ErrorResponse.of(status, message)` ⇒ `code = null`; thông điệp `"Coupon cannot be used: <reason>"`. FE (`EventDetail.jsx:11–27`) ánh xạ theo **chuỗi lý do** (giòn).
- **Phương án:** truyền `code="COUPON_INVALID"` ở handler (một dòng, tương thích ngược). Lý do chi tiết (hết hạn, hết lượt…): thêm `reasonCode` phụ là **mở rộng ngoài BA** nhưng additive — Coordinator đề xuất làm cùng WP và báo cáo; nếu TL không muốn, chỉ làm `COUPON_INVALID`.
- File `GlobalExceptionHandler`, `InvalidCouponException` (8 chỗ khởi tạo) **không** thuộc tập đang bẩn. Chưa test. Trạng thái: WP-BE-01 `READY_TO_IMPLEMENT`.

### GAP-12 — `docs/api/README.md` lệch · `VERIFIED` (`CODE`+`DOC`)
README liệt kê `POST /api/auth/register|login` và `GET /api/events*`; không có controller nào ánh xạ `/api/auth` (đã grep `backend/*/src/main`). Phân loại API_DOCUMENTATION_GAP. Coordinator có quyền sửa; **chưa sửa** (đợi Backend Finalization để sửa một lần). Trạng thái OPEN.

### GAP-13 — DTO offline/designation/analytics/notification · `OPEN — chưa làm`
Chưa đọc trong CP-01. Đã giao ở prompt DESIGN (Việc 1) và là đầu việc kế tiếp của Coordinator trước khi CHECKIN/ORGANIZER mở.

### GAP-14 — Dev lệch baseline · `OPEN` (TL, DEC-C01)
Theo TL: ưu tiên hoàn tất **Development Upgrade V27–V29** theo deployment control; **không** triển khai từ working tree chưa nghiệm thu; Hybrid Local chỉ với DB/Kafka cô lập khi thật sự cần; không dựng thêm full Docker QA stack mặc định. **Mở cho tới khi Dev được nâng cấp và kiểm chứng.**

### GAP-15 — Thiếu Backend Finalization / Frontend Handoff · `OPEN` (TL)
Mở cho tới khi có tài liệu thực tế. `api-contract-register.md` chỉ là hợp đồng tạm.

## 3. Mẫu cho gap do session Frontend báo
`Gap ID · Session phát hiện · Màn hình/luồng · Endpoint · Hiện trạng · Kỳ vọng · BA/AC · Bằng chứng tái hiện · Mức ảnh hưởng · Phương án · File thay đổi · Contract delta · Test evidence · Migration impact · Owner · Trạng thái`

Trạng thái: `OPEN → VERIFIED → CLASSIFIED → WP_READY → IN_FIX → FIX_IMPLEMENTED → FIX_VERIFIED → FE_INTEGRATED → CLOSED`. Không CLOSED khi FE chưa tích hợp thành công.


## 4. CP-02 — cập nhật sau khi TL duyệt CP-01

### Trạng thái các gap đã duyệt
| Gap | Trạng thái | Ghi chú |
|---|---|---|
| GAP-01 | **APPROVED_BY_TL** — không tạo endpoint; resume qua Vé của tôi. Việc FE: `PrivateRoute` cho `/my-tickets`; xử lý reservation hết hạn (404/409) ở Checkout | Kiểm tra ownership ở backend: `GET /api/reservations/{id}` trả 404 cho người không sở hữu (BA + comment `TicketController`) — chưa chạy runtime |
| GAP-03 | **FIX_IMPLEMENTED (chưa VERIFIED live, chưa FE_INTEGRATED)** — WP-BE-02, xem `be-work-packages.md` | Test mục tiêu 66/66 trên **bản sao** cây ở scratchpad; chưa có IT với PostgreSQL thật cho `findByEventIdIn` |
| GAP-08 | **APPROVED_BY_TL** — CLOSED_NOT_BACKEND_GAP. FE sửa điều khoản; không mô tả hoàn tiền VNPay như khả dụng trong MOCK/FREE | Việc của PUBLIC |
| GAP-11 | **FIX_IMPLEMENTED (chưa FE_INTEGRATED)** — WP-BE-01 | |
| GAP-12 | **FIX_IMPLEMENTED** — `docs/api/README.md` viết lại theo controller; `ticketing-platform.md` thêm `event` và `COUPON_INVALID` | Cần đối chiếu lại sau khi Development Upgrade đổi route |
| GAP-05, GAP-13 | OPEN — tiếp tục xác minh, không mặc định là lỗi backend | |

### Gap do SESSION-DESIGN báo (đánh số lại để không trùng — session Design dùng GAP-14..19 theo hệ riêng)
| Mã thống nhất | Mã của Design | Nội dung | Phân loại | Xác minh | Trạng thái |
|---|---|---|---|---|---|
| **GAP-20** | D-GAP-14 | Chỉ định offline authority: BA (`12-Role-Permission.md:22`, AC-CHK-01-06/07) cho Organizer/Admin; B08 proposal 15 ghi "ADMIN or event ORGANIZER"; **mã**: `SecurityConfig` `/api/checkin/offline/designations/**` = `hasRole("ADMIN")` | AUTHORIZATION_DEFECT so với BA (hoặc thu hẹp có chủ đích — chưa tìm thấy quyết định) | `CODE` đã đọc `SecurityConfig` dòng ~122 + `OfflineAuthorityController`: **controller không gọi `ManagementAccess.assertCanManage`** ⇒ chỉ nới role sẽ cho mọi organizer chỉ định thiết bị cho **mọi** sự kiện (rủi ro). Cần kiểm quyền sở hữu sự kiện + thiết bị trong service trước | OPEN → **WP-BE-03** (chưa bắt đầu; `SecurityConfig` và `checkin/` đang bẩn do B11 — cần phối hợp). Tạm thời UI chỉ ADMIN thấy designation |
| GAP-21 | D-GAP-16 | Organizer vào được `/admin/devices` (khung "Quản trị hệ thống") | FE_INTEGRATION_ERROR | Phase 01 + Design | OPEN → DESIGN (IA) / ADMIN session |
| GAP-22 | D-GAP-17 | Payment-create có chặn email chưa xác minh? | — | `CODE`: `PaymentController` tính `verified = !requireVerifiedEmail \|\| emailVerified(...)` và truyền vào command ("enforced by the service for NEW payments only"). Chưa đọc service/chạy runtime | OPEN — xác minh service |
| (gộp GAP-01) | D-GAP-18 | `/my-tickets` ẩn danh không redirect, lỗi JWT tiếng Anh | FE_INTEGRATION_ERROR | trùng GAP-01 | PUBLIC |
| GAP-23 | D-GAP-19 | Organizer không có cách khắc phục email FAILED | NEW_BUSINESS_REQUIREMENT? | chưa tra BA (NTF) | OPEN — cần BA; không mặc định là lỗi |
| GAP-24 | (Design) | `CheckinOutcome` có 10 giá trị, `docs/api` chỉ 8 | API_DOCUMENTATION_GAP | `CODE` enum: ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED, EVENT_CANCELLED, + EVENT_NOT_ACTIVE (đủ 10 theo Phase 01) | OPEN — sửa khi đối chiếu docs (R1) |
