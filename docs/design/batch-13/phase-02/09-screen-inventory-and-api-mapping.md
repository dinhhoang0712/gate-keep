# 09 — Danh mục màn hình, modal và ánh xạ API; bàn giao GAP cho Coordinator

Ký hiệu hợp đồng: ✅ ổn định · 🟡 batch chưa nghiệm thu · 🔵 có API, chưa có FE · ⚠ chờ BA/TL · ⛔ không có API (không dựng).
Cột **Loại**: P = trang · T = task layout · D = drawer · M = modal · G = cổng nội tuyến · S = chế độ trong `/checkin`.
Cột **Hiện tại**: KEEP / IMPROVE / REDESIGN / NEW / SPLIT (từ `docs/design/batch-13/phase-01/03`).

## 1. Màn hình theo không gian

### 1.1 Public & Auth

| ID | Màn hình | Route | Loại | API | Trạng thái | Hiện tại |
|---|---|---|---|---|---|---|
| PUB-01 | Trang chủ công khai | `/` | P | `GET /api/event` | ✅ | REDESIGN (loại số liệu bịa) |
| PUB-02 | Khám phá & tìm kiếm | `/events` | P | `GET /api/event?q&category&page&size` | ✅ | IMPROVE |
| PUB-03 | Chi tiết sự kiện + chọn vé | `/events/:eventId` | P | `GET /api/event/{id}`, `…/ticket-types`, `…/quote`, `POST …/views` | ✅/🟡 | REDESIGN (luồng chọn vé) |
| PUB-04 | Chính sách vé & hoàn tiền | `/policies/tickets` | P | — (nội dung tĩnh do BA duyệt) | ⚠ | NEW |
| AUTH-01 | Đăng nhập | `/login` | P | `POST /api/user/login` | ✅ | IMPROVE |
| AUTH-02 | Đăng ký | `/register` | P | `POST /api/user/register` | ✅ | IMPROVE |
| AUTH-03 | Quên mật khẩu | `/forgot-password` | P | `POST …/password/forgot` | ✅ | IMPROVE |
| AUTH-04 | Đặt lại mật khẩu | `/reset-password` | P | `POST …/password/reset` | ✅ 🔒 | IMPROVE |
| AUTH-05 | Xác minh email | `/verify-email` | P | `POST …/email/verify` | ✅ 🔒 | IMPROVE |
| AUTH-06 | Cổng "cần xác minh email" | (nội tuyến) | G | `POST …/email/verify/resend`, `GET /api/user/me` | ✅ | NEW |
| AUTH-07 | Hết phiên / đăng nhập lại | (nội tuyến + `/login?reason=expired`) | G | `POST /api/user/refresh` | ✅ | NEW |

### 1.2 Customer Space

| ID | Màn hình | Route | Loại | API | Trạng thái | Hiện tại |
|---|---|---|---|---|---|---|
| CUS-01 | Tổng quan tài khoản | `/me` | P | `GET /api/user/me`, `my/tickets`, `my/waitlist` | ✅🟡 | NEW |
| CUS-02 | Vé của tôi | `/me/tickets` | P | `GET /api/my/tickets` | ✅ | REDESIGN |
| CUS-03 | Chi tiết vé + QR | `/me/tickets/:ticketId` | P | `GET /api/ticket/{id}` | ✅ | NEW (tách) |
| CUS-04 | Chuyển nhượng vé | (từ CUS-03) | T | `POST …/transfer` | ✅ | SPLIT |
| CUS-05 | Danh sách chờ | `/me/waitlist` | P | `GET /api/my/waitlist`, `DELETE /api/waitlist/{id}` | 🟡 | SPLIT |
| CUS-06 | Hồ sơ | `/me/profile` | P | `GET /api/user/me` | ✅ | IMPROVE |
| CUS-07 | Checkout | `/checkout/:reservationId` | T | `GET /api/reservations/{id}`, `GET /api/payment/capabilities`, `POST /api/payment/requests`, `POST …/cancel` | ✅ 🔒 | IMPROVE |
| CUS-08 | Chuyển sang cổng thanh toán | `/payment-gateway` | T | state (`paymentUrl`) | ✅ ⚠ 🔒 | IMPROVE |
| CUS-09 | Kết quả thanh toán | `/payment-result`, `/payment/result` | T | `POST …/vnpay/sync/{txnRef}`, `GET …/by-reservation/{id}`, `GET /api/reservations/{id}` | ✅ ⚠ MOCK 🔒 | KEEP+IMPROVE |
| CUS-10 | Đơn đang giữ của tôi | `/me/reservations` | — | **không có API** | ⛔ | **KHÔNG DỰNG** |

### 1.3 Organizer Workspace

| ID | Màn hình | Route | Loại | API | Trạng thái | Hiện tại |
|---|---|---|---|---|---|---|
| ORG-01 | Danh sách sự kiện | `/manage` | P | `GET /api/manage/events` | ✅ | REDESIGN |
| ORG-02 | Tạo sự kiện | `/manage/events/new` | T | `POST /api/event`, `POST …/event-images` | ✅ | SPLIT |
| ORG-03 | Tổng quan & mức sẵn sàng | `…/overview` | P | `GET …/report`, `…/analytics` | ✅🟡 | IMPROVE |
| ORG-04 | Thiết lập sự kiện (+ hủy) | `…/settings` | P | `PATCH /api/event/{id}` | ✅ | REDESIGN |
| ORG-05 | Loại vé | `…/ticket-types` | P | `GET/POST …/ticket-types` | ✅ | IMPROVE |
| ORG-06 | Mã giảm giá | `…/coupons` | P | `GET/POST/PATCH …/coupons` | ✅ | IMPROVE |
| ORG-07 | Khách mời | `…/guests` | P | `POST …/guests` + `Idempotency-Key` | 🟡 | IMPROVE |
| ORG-08 | Danh sách vé sự kiện | `…/tickets` | P | `GET /api/event/{id}/tickets`, `PATCH /api/ticket/{id}/status` | ✅ | IMPROVE |
| ORG-09 | Trạng thái email | `…/notifications` | P | `GET …/notifications` | 🔵🟡 | NEW |
| ORG-10 | Thiết bị check-in | `…/devices` | P | `GET/POST /api/checkin/devices`, `PATCH …/revoke` | ✅ | IMPROVE |
| ORG-11 | Theo dõi trực tiếp | `…/live` | P | `…/stats`, `…/timeline`, `…/analytics` | ✅/🔵🟡 | IMPROVE |
| ORG-12 | Lịch sử soát vé | `…/admissions` | P | `GET …/records` | 🟡 | KEEP |
| ORG-13 | Báo cáo & xuất CSV | `…/reports` | P | `GET …/report`, `…/analytics`, `…/attendees.csv`, `…/payments.csv` | ✅🟡 ⚠ (B11-D01) | IMPROVE |
| ORG-14 | Thông tin "soát vé khi mất mạng" (không trạng thái) | trong ORG-10 | khối | — | ⚠ (GAP-14) | NEW |

### 1.4 Admin Center

| ID | Màn hình | Route | Loại | API | Trạng thái | Hiện tại |
|---|---|---|---|---|---|---|
| ADM-01 | Trang chủ Admin | `/admin` | P | (đếm hồ sơ tài chính nếu API cho phép) | ⚠ | NEW |
| ADM-02 | Người dùng | `/admin/users` | P | `GET /api/user/admin/users` | ✅ | IMPROVE |
| ADM-03 | Chi tiết người dùng | `/admin/users/:id` | D | `GET …/{id}`, `PATCH status|roles` | ✅ | IMPROVE |
| ADM-04 | Thanh toán | `/admin/payments` | P | `GET /api/admin/payments` | ✅ | KEEP/IMPROVE |
| ADM-05 | Chi tiết thanh toán + hoàn tiền | `/admin/payments/:id` | D | `GET …/{id}`, `…/provider-events`, `POST …/refund` | ✅ | KEEP/IMPROVE |
| ADM-06 | Hồ sơ tài chính | `/admin/payments?view=cases` | P/D | `GET/POST …/financial-cases…` | ✅ | KEEP/IMPROVE |
| ADM-07 | Thiết bị toàn cục | `/admin/devices` | P | `GET/POST /api/checkin/devices` | ✅ | THU HẸP |
| ADM-08 | Authority offline | `/admin/offline-authority` | P+D | `…/designations/**` | 🔵🟡 | NEW |
| ADM-09 | Audit: tìm kiếm | `/admin/audit` | P | `GET /api/admin/audit/events` | 🔵🟡 | NEW |
| ADM-10 | Audit: timeline/trace/chi tiết | `/admin/audit/…` | D/P | `…/timeline`, `…/correlations/{id}`, `…/events/{id}` | 🔵🟡 | NEW |
| ADM-11 | Audit: đối soát & lỗi nạp | `/admin/audit/reconciliation` | P | `…/reconciliation/*`, `…/ingestion-failures`, `…/reviews` | 🔵🟡 | NEW |
| ADM-12 | Audit: export / replay | (modal trong ADM-09/11) | M | `GET …/export`, `POST …/replay` | 🔵🟡 | NEW |
| ADM-13 | Tất cả sự kiện | `/admin/events` | P | `GET /api/manage/events` | ✅ | NEW (mỏng) |
| ADM-14 | KPI tổng hợp liên sự kiện | — | — | **không có API** | ⛔ | **KHÔNG DỰNG** |

### 1.5 Check-in Application (một route `/checkin`)

| ID | Chế độ | Loại | API | Trạng thái | Hiện tại |
|---|---|---|---|---|---|
| GATE-01 | Kết nối thiết bị | S | `GET /api/checkin/device/session` | 🟡 | REDESIGN (trình bày) |
| GATE-02 | Quét (camera / HID / nhập tay) + kết quả | S | `POST /api/checkin` | ✅ | REDESIGN (giữ mô hình) |
| GATE-03 | Kết quả tạm thời (offline) | S | cục bộ | 🟡 | KEEP (nâng nhận biết) |
| GATE-04 | Bảng điều khiển offline (chuẩn bị, hàng đợi, đồng bộ, xung đột) | S | `…/offline/{authority,lease,bundle,sync}` | 🟡 | REDESIGN |
| GATE-05 | Lịch sử thiết bị | S | `GET …/device/records` | 🟡 | KEEP/IMPROVE |
| GATE-06 | Thiết bị bị thu hồi / lỗi khóa | S | (outcome `DEVICE_*`) | ✅ | NEW (màn riêng) |

### 1.6 Hệ thống

| ID | Màn hình | Route | Ghi chú |
|---|---|---|---|
| SYS-01 | 404 theo shell | `*` | Hiện 404 trần không shell `[BROWSER OB-12]` |
| SYS-02 | 403 nội tuyến | — | Thông điệp trung tính |
| SYS-03 | Lỗi 5xx / error boundary | — | Có đường về |
| SYS-04 | Offline banner | — | Chỉ nêu điều đã biết |

## 2. Danh mục modal / drawer / cổng

| ID | Tên | Nơi dùng | Nội dung quyết định | Ghi chú |
|---|---|---|---|---|
| MOD-01 | Hủy giữ chỗ | CUS-07 | Hệ quả (trả vé, không hoàn tác; 409 khi đã thanh toán) | Thay `window.confirm` |
| MOD-02 | Rời waitlist | CUS-05 | Mất chỗ | Thay `window.confirm` |
| MOD-03 | Từ chối offer | CUS-05 | 409 khi đang thanh toán | Thay `window.confirm` |
| MOD-04 | Xác nhận chuyển nhượng | CUS-04 | Vé cũ vô hiệu ngay; vé mới; tối đa 2 lần | |
| MOD-05 | Xuất bản sự kiện | ORG-03/04 | Công khai; giờ khóa sau có đơn | |
| MOD-06 | Hủy sự kiện | ORG-04 | Hệ quả PD-03 + lý do 1..500 | |
| MOD-07 | Vô hiệu hóa vé | ORG-08 | VOID ≠ hoàn tiền; lý do 1..500 | |
| MOD-08 | Khóa thiết bị hiện một lần | ORG-10, ADM-07 | Không xem lại | |
| MOD-09 | Thu hồi thiết bị | ORG-10, ADM-07 | Vĩnh viễn; hàng đợi chưa gửi | |
| MOD-10 | Đổi role / khóa tài khoản | ADM-03 | Hiệu lực ở token kế tiếp; ADMIN cuối | |
| MOD-11 | Hoàn tiền | ADM-05 | Toàn phần; lý do 1..500 | |
| MOD-12 | Xử lý hồ sơ tài chính (ack/disposition) | ADM-06 | Bằng chứng + lý do | |
| MOD-13 | Chỉ định / kích hoạt / thu hồi / đóng authority | ADM-08 | Hệ quả từng bước; `close` đòi bằng chứng | |
| MOD-14 | Nhập khôi phục (recovery-import) | ADM-08 | "Để rà soát", không là check-in | |
| MOD-15 | Export / Replay audit | ADM-09/11 | Được ghi audit; giới hạn | |
| MOD-16 | Thoát khi chưa lưu | ORG-02, CUS-04 | Mất dữ liệu | |
| GATE-A | `VerifyEmailGate` | CUS-07/PUB-03 | Ver chặn giữ chỗ/waitlist/payment mới | |
| GATE-B | `SessionExpiredGate` | mọi nơi | Giữ ngữ cảnh | |
| GATE-C | `OfflineBanner` | mọi nơi | | |

Tổng: **Public/Auth 11 · Customer 10 (1 không dựng) · Organizer 14 · Admin 14 (1 không dựng) · Check-in 6 chế độ · Hệ thống 4 · Modal/cổng 19**.

## 3. Ánh xạ API → màn hình (theo nhóm; chi tiết trường ở Phase 01 `05`)

| Nhóm API | Màn dùng |
|---|---|
| Identity (`/api/user/*`) | AUTH-01..07, CUS-06, ADM-02/03 |
| Catalog công khai | PUB-01..03 |
| Reservation/Ticket | PUB-03, CUS-02..05, CUS-07, ORG-08 |
| Payment (buyer) | CUS-07..09 |
| Payment admin | ADM-04..06 |
| Event manage | ORG-01..08, ORG-13 |
| Notification status | ORG-09 |
| Device & check-in | ORG-10..12, ADM-07, GATE-01..06 |
| Offline authority (ADMIN) | ADM-08 |
| Offline sync (device) | GATE-03/04 |
| Reporting/analytics | ORG-03/11/13 |
| Audit | ADM-09..12 |

## 4. Màn/luồng **có điều kiện** (không mô tả như đã triển khai)

| Màn/luồng | Điều kiện | Cách đánh dấu ở Wireframe |
|---|---|---|
| ORG-09 Trạng thái email | B10 nghiệm thu; DTO ổn | Nhãn "Hợp đồng chưa chốt" |
| ORG-11/13 Analytics & doanh thu tách | B11 nghiệm thu; **TL xác nhận B11-D01** | Phần "Tiền thật/Mô phỏng" có nhãn điều kiện |
| ADM-08 Authority | B08 DTO đầy đủ (CK-3); GAP-14 quyết định | Bản ADMIN-only; Organizer chỉ khối thông tin |
| ADM-09..12 Audit | B12 TL review + AUTH-1..6; `VITE_AUDIT_SERVICE_URL` | "Phụ thuộc cutover" |
| CUS-05 Waitlist (`offerExpiresAt`) | B09 nghiệm thu | Trường có thể thiếu |
| CUS-09 MOCK `by-reservation` | Xác minh API với MOCK/FREE | Hành vi thay thế đã mô tả (`05` C3) |
| PUB-04 Chính sách hoàn tiền | BA xác nhận câu chữ (mốc 24h) | "Nội dung chờ BA" |
| ORG-14 | GAP-14 | Khối thông tin chỉ |

## 5. BÀN GIAO GAP-01..13 (+ GAP-14..19 mới) CHO SESSION-FE-COORDINATOR

Coordinator chịu trách nhiệm xác minh backend và điều phối sửa. Thiết kế **không** sửa backend. Nếu gap chưa giải quyết → màn/luồng ở mục 4 được đánh dấu có điều kiện.

Phân loại: **FE** = Frontend defect · **DOC** = Documentation defect · **API** = Backend API gap · **BIZ** = Business requirement chưa rõ · **OPT** = Optional enhancement.

| Gap | Phân loại đề xuất | Mô tả ngắn | Bằng chứng | Hành động đề nghị Coordinator | Ảnh hưởng nếu không giải quyết |
|---|---|---|---|---|---|
| GAP-01 | **API + OPT** | Không có `GET /api/my/reservations` | Danh sách `@*Mapping` (không có route); `docs/api` | Xác nhận không có; quyết định có thêm không (BA không có FR "liệt kê hold") | CUS-10 ⛔; dùng liên kết email/checkout |
| GAP-02 | **OPT** | Không có tổng hợp Admin liên sự kiện | B11-D14 "OPTIONAL, chưa làm" | Ghi nhận; giữ OPTIONAL | ADM-14 ⛔; ADM-01 chỉ lối tắt |
| GAP-03 | **API (+FE)** | `Ticket` không có `eventName/venue/banner` → FE N+1 | `docs/api` mô tả `Ticket`; `MyTickets.jsx:~115-135` | Coordinator báo WP-BE-02 đang thêm `event{…}` nullable vào TicketResponse (chưa triển khai Dev, chưa kiểm chứng → thiết kế vẫn ghi "chưa có"); FE gom/cache cho tới khi kiểm chứng | CUS-02 chậm, có thể thiếu thông tin |
| GAP-04 | **BIZ** | Tách doanh thu thật/mô phỏng chưa được TL xác nhận | B11-D01 | TL xác nhận D-05(b) | ORG-13 nhãn điều kiện |
| GAP-05 | **BIZ + API?** | Không có tóm tắt hậu hủy sự kiện cho Organizer | không thấy endpoint; `[CHƯA XÁC MINH]` | Xác minh có endpoint/ số liệu không; BA quyết Organizer có cần không | O4 không có số liệu |
| GAP-06 | **OPT** | Danh sách công khai không có giá/còn vé | `EventController` response; `[BROWSER]` thẻ không có giá | Quyết định thêm trường tóm tắt hay không | Thẻ chỉ có trạng thái bán |
| GAP-07 | **OPT (khuyến nghị không làm)** | Không có vị trí waitlist | PD-07 first-fitting ⇒ vị trí không xác định | Xác nhận *không* cần; ghi vào BA | Không hiển thị vị trí |
| GAP-08 | **BIZ** | Hoàn tiền người mua: BRule-024 "24h voluntary" vs `refund` ADMIN-only; mốc 24h chưa rõ | BRule-024; FR-PAY-07 actor ADMIN; AC-PAY-07-01 ("trước start ≥24h") | BA làm rõ: ai khởi xướng, mốc tính, hiển thị cho người mua gì | PUB-04 nội dung chờ |
| GAP-09 | **OPT** | Không có thông báo trong ứng dụng | Không controller | Ghi nhận ngoài phạm vi | Không dựng |
| GAP-10 | **FE (+OPT)** | FE đọc `event.programDetails` không có ở backend | `EventDetail.jsx`; grep backend 0 kết quả | FE bỏ/ thay bằng `description`; OPT thêm trường | Tab rỗng (TL-6 cấm) |
| GAP-11 | **API (thấp)** | Lỗi coupon/sale là chuỗi tiếng Anh, FE khớp theo văn bản | `EventDetail.jsx` `COUPON_ERROR_MESSAGES` | Coordinator báo WP-BE-01: 400 coupon sẽ có `code=COUPON_INVALID` (chưa kiểm chứng) | Dễ vỡ khi đổi chuỗi |
| GAP-12 | **DOC** | `docs/api/README.md` liệt kê route không tồn tại (`/api/auth/*`, `/api/events`, `/api/tickets/purchase`, `/api/checkin/validate`…) | Đọc tệp; so với `@*Mapping` | Cập nhật hoặc xóa; chỉ định nguồn hợp đồng | Dev/QA/UX đọc nhầm |
| GAP-13 | **Đóng ở mức đọc** | DTO designation/device session | Phase 02 đã đọc `OfflineAuthorityController`, `OfflineSyncController`, `CheckinHistoryController` | Cung cấp DTO còn thiếu (CK-3): `Designation`, `Lease`, `Result` | ADM-08/GATE-04 hi-fi |
| **GAP-14** | **BIZ (lệch BA↔backend)** | Authority offline: BA cho Organizer, backend **chỉ ADMIN** | `SecurityConfig:122`; javadoc controller; BA 12 | TL/BA quyết: giữ ADMIN-only (cập nhật BA) hay mở cho Organizer (đổi backend) | ORG-14 chỉ thông tin |
| **GAP-15** | **FE** | Trang & nội dung: Landing số liệu bịa; nút không handler; điều khoản cứng; `lang="en"`; ảnh Unsplash; tên "EventPass"; Header tìm kiếm no-op | Phase 01 F-01..F-09, F-18; `[BROWSER OB-1,4]` | Đưa vào backlog FE | Vi phạm TL-1/4/6 |
| **GAP-16** | **FE** | Organizer vào `/admin/devices` với khung Admin | `AppRoutes`, `AdminLayout` | Thu hẹp theo `02` | Nhầm không gian |
| **GAP-17** | **API (cần xác minh)** | Tạo payment: BA yêu cầu email xác minh; tài liệu ghi implementation chưa gate | `ROLE-PERMISSION-MATRIX` | Xác minh hành vi `POST /api/payment/requests` với tài khoản chưa Ver | UI vẫn gate trước |
| **GAP-18** | **FE** | `/my-tickets` ẩn danh: không chuyển login, lỗi JWT tiếng Anh, "chưa có vé" | `[BROWSER OB-2]`, ảnh `my-tickets-anon-*` | Bọc `RequireAuth`, ẩn trạng thái trống | Hiểu nhầm cho người dùng |
| **GAP-19** | **BIZ** | Organizer không có hành động khắc phục email FAILED (resend chỉ chủ vé/ADMIN; không có retry theo delivery) | BA 12; `NotificationStatusController` chỉ đọc | BA quyết: Organizer có cần resend không | O6 chỉ quan sát |

### 5.1 Đánh số lại theo Coordinator (cập nhật sau phản hồi)

Hệ của Coordinator đã dùng GAP-14 và GAP-15, nên gap do Design đề xuất được ghi là **D-GAP-n** (các số GAP-14..19 ở bảng trên và trong 01..08 là D-GAP). Ánh xạ sang sổ gap chung (`coordination/backend-gap-register.md` §4):

| Mã trong tài liệu Phase 02 | Mã chung | Ghi chú |
|---|---|---|
| D-GAP-14 (designation ADMIN-only) | **GAP-20** | Đã xác minh: `SecurityConfig` ~122 chỉ ADMIN; `OfflineAuthorityController` không kiểm quyền sở hữu sự kiện nên chưa thể nới role (WP-BE-03). **Thiết kế: Organizer chưa có designation, ghi "phụ thuộc WP-BE-03"; ADMIN thấy.** |
| D-GAP-15 (lỗi FE tổng hợp) | (mã chung riêng; Coordinator gộp vào các GAP FE) | |
| D-GAP-16 (Organizer vào /admin/devices) | **GAP-21** | FE |
| D-GAP-17 (gate email khi tạo payment) | **GAP-22** | Controller có truyền cờ `verified` cho service (enforce cho payment mới); chưa đọc service/chạy runtime → **thiết kế không khẳng định** |
| D-GAP-18 (/my-tickets ẩn danh) | gộp vào **GAP-01** (FE) | |
| D-GAP-19 (Organizer khắc phục email FAILED) | **GAP-23** | Chưa tra BA → thiết kế **không** tạo nút khắc phục cho Organizer |
| CheckinOutcome 10 vs 8 | **GAP-24** | DOC |

Trạng thái backend đã cập nhật (nguồn: Coordinator; **chưa** có trên Dev):
- **WP-BE-01** `FIX_IMPLEMENTED`: lỗi coupon 400 có `code="COUPON_INVALID"` (GAP-11). Thiết kế: "đã có trong mã, chưa có trên Dev (chờ Development Upgrade)".
- **WP-BE-02** `FIX_IMPLEMENTED`: `GET /api/my/tickets` và `GET /api/ticket/{id}` có thêm `event` nullable `{eventId,name,venue,startsAt,endsAt,status,bannerUrl,cancelledAt}`, kể cả sự kiện đã kết thúc/hủy (GAP-03). Thiết kế: cùng nhãn "đã có trong mã, chưa có trên Dev"; **giữ** trạng thái thay thế "Thông tin sự kiện không khả dụng".
- **GAP-12** `docs/api/README.md` đã viết lại theo controller; cần đối chiếu lại các route trong `09` với bản mới (việc còn lại, chưa thực hiện).

**Bằng chứng đính kèm:** `evidence/observation-results.json` (24 lượt), `evidence/screens/*.png` (24 ảnh: 12 trang × mobile 390×844 / desktop 1366×800, ẩn danh, chỉ đọc). Các mã `[BROWSER OB-n]` xem `01` §7.

**Không** thực hiện sửa backend, DB, migration hoặc Docker trong session thiết kế.
