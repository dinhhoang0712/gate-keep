# 05 — Luồng người dùng: Public & Customer

Cấu trúc mỗi luồng: **Entry · Actor/quyền · Precondition · Happy · Alternative · Error/Recovery · Loading/Empty/Offline · API · Business rules · Acceptance Criteria (AC)**.

- **BR** = quy tắc BA (`BRule-*`, `PD-*`). **FR** = yêu cầu BA; AC chi tiết của FR nằm trong `docs/ba/06-Acceptance.md` / `machine-readable-ac.json` (tôi chỉ dẫn ID đã xác minh).
- **IA-AC** = tiêu chí chấp nhận *cấp thiết kế* do tài liệu này đề xuất (kiểm tra được ở Wireframe/triển khai); **không** phải AC của BA và **chưa chạy**.
- Ký hiệu hợp đồng: ✅ 🟡 🔵 ⚠ ⛔ (`01` §6.1).
- Giữ các luồng tốt hiện có (TL): **báo giá do server tính**, **`serverTime`**, **xác nhận thanh toán bằng server**, **tách tạm thời/chính thức** (ở `07`).

---

## C1. Khám phá sự kiện và tìm kiếm

| Mục | Nội dung |
|---|---|
| Entry | `/`, `/events`, ô tìm kiếm header, liên kết chia sẻ `/events?q=&category=&page=` |
| Actor | Khách, mọi tài khoản |
| Precondition | Không |
| Happy | Mở `/events` → thấy sự kiện sắp tới (đã `PUBLISHED`, chưa kết thúc) → gõ tên/địa điểm hoặc chọn danh mục → kết quả cập nhật, URL phản ánh → mở `/events/:id` |
| Alternative | Phân trang (12/trang; tối đa 48); xóa bộ lọc; chia sẻ URL; quay lại giữ bộ lọc & vị trí; từ Landing `/` bấm CTA thật → `/events` |
| Error/Recovery | Lỗi tải → "Không tải được danh sách" + **Thử lại** (giữ bộ lọc); trang vượt tổng số → tự về trang cuối thật; `q`>100 ký tự → cắt; `page/size` sai → 400 → về mặc định |
| Loading/Empty/Offline | Skeleton thẻ; **Trống**: "Không có sự kiện phù hợp" + nút xóa bộ lọc (phân biệt *chưa có sự kiện nào* với *bộ lọc quá hẹp* khi `totalElements=0` và không có bộ lọc); Offline: banner, giữ dữ liệu đã tải, không xóa danh sách |
| API | `GET /api/event?q&category&page&size` ✅ (kết quả: `eventId,name,venue,bannerUrl,startsAt,endsAt,category,salesStartAt,salesEndAt,status`) |
| BR | PD-14 (danh mục, `page` từ 0, `size` mặc định 20 tối đa 100, sắp `startsAt` rồi ID); tìm trên **toàn tập** trước phân trang |
| Giới hạn | Danh sách **không có giá/còn vé** (GAP-06) ⇒ thẻ chỉ hiển thị: ảnh/khung mặc định, danh mục, tên, địa điểm, thời gian, **trạng thái bán** suy ra từ lịch (sắp mở / đang bán / đã đóng). Không "từ X đ", không "còn N vé" |
| AC | FR-EVT-04, FR-EVT-08 · **IA-AC-C1-1** URL tái hiện đúng bộ lọc sau refresh · **C1-2** mọi thẻ truy ra endpoint thật, không literal số liệu · **C1-3** Trống phân biệt 2 nguyên nhân · **C1-4** thao tác bàn phím đủ (lọc, thẻ, phân trang) |

## C2. Xác thực và xác minh email

### C2a. Đăng ký → xác minh → quay lại
| Mục | Nội dung |
|---|---|
| Entry | "Đăng ký"; hoặc bị chặn khi giữ chỗ (gate); liên kết trong email `/verify-email?token=` 🔒 |
| Actor | Khách |
| Precondition | Email chưa đăng ký; password 8..128 code point; họ tên 1..120 |
| Happy | `/register` → tài khoản `ACTIVE` (chưa xác minh) → đăng nhập được → banner "Hãy xác minh email để đặt vé" → email → `/verify-email?token` → thành công → về `from`/`/me` |
| Alternative | Đăng nhập chưa xác minh vẫn xem được vé/đơn; **gửi lại email** (`resend`, rate-limit); quên mật khẩu (C2b) |
| Error/Recovery | 409 email trùng ("đã đăng ký — đăng nhập?"); 400 token hết hạn/không hợp lệ → "Liên kết không còn hiệu lực" + gửi lại (cần đăng nhập); 429 → `Retry-After` |
| Loading/Empty/Offline | Nút khóa khi gửi; offline → không giả định đã đăng ký |
| API | `POST /api/user/register`, `login`, `GET /api/user/me`, `POST …/email/verify`, `…/email/verify/resend` ✅ |
| BR | PD-08 (Ver chặn giữ chỗ/waitlist/payment mới, **không** chặn xem/hủy/giải quyết thanh toán hiện có); PD-18 (độ dài trường); token trong URL xử lý 1 lần |
| Lưu ý | `email_verified` nằm trong JWT: sau xác minh phải **refresh token** để cổng mở (đã có cơ chế refresh) `[CHƯA XÁC MINH hành vi FE]` |
| AC | FR-IDN-01, 02, 05, 06, 09 · AC-IDN-01-* (BA) · **IA-AC-C2-1** h1 của trang là hành động ("Đăng nhập/Đăng ký"), thương hiệu **Gate-Keep** · **C2-2** biểu mẫu có `label`, lỗi gắn `aria-describedby` · **C2-3** form không bị đẩy dưới nội dung quảng bá trên 390px `[BROWSER OB-5]` |

### C2b. Quên / đặt lại mật khẩu
Entry `/forgot-password` → nhập email → luôn thông báo trung tính ("Nếu email tồn tại…", API luôn 204) → email → `/reset-password?token` 🔒 → mật khẩu mới → đăng nhập. Lỗi: token sai/hết hạn (400); 429. Đặt lại thu hồi mọi refresh token và có thể **mở khóa** tài khoản (đã chứng minh quyền kiểm soát email). API ✅ `POST …/password/forgot|reset`. AC: FR-IDN-07, 08.

### C2c. Đăng nhập, khóa, hết phiên
`POST /api/user/login` → 401 sai thông tin; **423** khóa (sau 5 lần sai) → "Tài khoản bị khóa — dùng Quên mật khẩu hoặc liên hệ quản trị"; ADMIN cuối cùng → **429 + `Retry-After`** (15 phút) hiển thị đếm ngược. Hết phiên: refresh thất bại → `/login?reason=expired&from=…`. Đăng xuất: thu hồi refresh token, xóa phiên, kể cả khi server lỗi (đã có `finally`). AC: FR-IDN-02/03/04; PD-08.

---

## C3. Checkout và Coupon

Gồm: chọn vé → báo giá (+ coupon) → giữ chỗ → thanh toán → kết quả. Là luồng quan trọng nhất; **giữ nguyên các cơ chế an toàn K-01..K-04**.

| Mục | Nội dung |
|---|---|
| Entry | `/events/:id` (chọn vé); email waitlist → `/checkout/:reservationId` 🔒 |
| Actor | Tài khoản `ACTIVE`, **Ver** cho giữ chỗ/payment mới; chủ đơn cho checkout |
| Precondition | Sự kiện `PUBLISHED`, chưa kết thúc, trong cửa sổ bán; loại vé còn `remaining ≥ quantity×bundleSize` |
| Happy | (1) Chọn loại vé + số lượng (+ mã) → (2) **báo giá server** (`gross/discount/total`) → (3) *(Thông tin người nhận: điền sẵn từ hồ sơ)* → (4) bấm "Giữ chỗ" → `reservationId` → (5) `/checkout/:id`: đồng hồ theo `serverTime`/`expiresAt` → (6) chọn **phương thức theo `capabilities`** → (7) `POST /api/payment/requests` → (8a) MOCK/FREE: kết quả ngay → `/payment-result` → vé `ISSUED`; (8b) phương thức có redirect (khi backend/runtime bật): `/payment-gateway` → cổng → `/payment-result?…` → `sync` + poll |
| Alternative | Mã giảm giá thay đổi → báo giá lại; đơn 0 đồng (`FREE`) hoàn tất không qua cổng; hủy giữ chỗ chủ động (modal) khi `canCancel`; chưa đăng nhập → login rồi quay lại **đúng lựa chọn** (URL `?type&qty&coupon`) |
| Error/Recovery | **Báo giá**: 400 coupon (mã sai / không hoạt động / không áp dụng loại vé / chưa tới hạn / hết hạn / hết lượt) — thông điệp tiếng Việt theo mã/lý do; 404 sự kiện không mở bán. **Giữ chỗ**: 403 (chưa Ver → gate), 409 (hết vé/chưa mở bán/ưu tiên waitlist), **429 hai loại** (trần 10 vé vật lý vs rate-limit IP), 503. **Thanh toán**: không có phương thức khả dụng → trạng thái "Hiện chưa thể thanh toán" (không phải lỗi mạng); MOCK 403; 409 đơn hết hạn/đã xử lý; mạng chập khi tạo payment → **thử lại an toàn** (idempotent theo `reservationId`) |
| "Chưa rõ" (không phải lỗi) | `AWAITING_PAYMENT`, `UNDER_REVIEW` ("đang xác minh"), "đã thu — đang phát hành vé" → giao diện **không bao giờ** hiện `FAILED` cho các trạng thái này (PD-17) |
| Hết hạn | `expiresAt` **exclusive**; hết giờ & chưa có payment → "Đã hết thời gian giữ chỗ" (hold được giải phóng); hết giờ nhưng **payment PENDING/COMPLETED** → **không** tuyên bố hết hạn/thất bại; hiển thị trạng thái payment (PD-02) |
| Loading/Empty/Offline | Skeleton đơn; offline: giữ đơn đã biết, đồng hồ chạy theo offset đã tính, cảnh báo "không thể xác nhận lúc này" |
| API | `GET /api/event/{id}`, `…/ticket-types`, `GET …/quote` ✅ · `POST …/reservations` ✅ · `GET /api/reservations/{id}` ✅ · `GET /api/payment/capabilities` ✅ · `POST /api/payment/requests` ✅ · `POST /api/reservations/{id}/cancel` ✅ · `POST /api/payment/vnpay/sync/{txnRef}` ✅ *(chỉ khi cổng có redirect được bật)* · `GET …/by-reservation/{id}` ✅/⚠ MOCK |
| BR | PD-01 (trần 10 vé vật lý toàn tài khoản), PD-02 (TTL 10', server time, hủy chủ động), PD-13 (payment idempotent), PD-16 (tiền nguyên, chia dư ổn định), PD-17 (không coi callback là thành công), BRule-005 (1/100 VND) |
| Quyết định TL | **TL-3**: danh sách phương thức **chỉ** từ `capabilities`; VNPay không hiện nếu không có trong danh sách; `EnvironmentBadge` "Thanh toán thử nghiệm" cho MOCK; `forceOutcome` **không** xuất hiện trong UI sản phẩm |
| Nội dung trước khi giữ | Một khối ngắn: "Bạn sẽ có **10 phút** để thanh toán · Tối đa **10 vé** đang giữ" (lấy số từ phản hồi nếu có; nếu không, từ hằng số BA ghi chú nguồn) · khi có bundle: "{quantity} gói = {quantity×bundleSize} vé" |
| AC | FR-RES-01..05, FR-PAY-01,02,03,08, FR-TYP-02, FR-CPN-03, FR-TKT-01 · **IA-AC-C3-1** nút "Giữ chỗ" chỉ bật khi có báo giá hợp lệ của *đúng lựa chọn hiện tại* · **C3-2** đồng hồ dùng `serverTime`; đổi giờ máy không đổi kết quả · **C3-3** không có chuỗi "thành công" khi `statusDetail≠PAID` · **C3-4** `capabilities` rỗng ⇒ không nút thanh toán, thông điệp đúng · **C3-5** hộp thoại hủy dùng modal, nêu hệ quả · **C3-6** hai loại 429 có thông điệp khác nhau |

## C4. Bundle Ticket

| Mục | Nội dung |
|---|---|
| Entry | Loại vé có `bundleSize>1` tại `/events/:id` |
| Happy | Chọn **số gói** (`quantity`); giao diện hiển thị "N gói × M vé = **K vé**" và giá trên *mỗi gói*; báo giá server; giữ chỗ sinh `K` vé (cùng `reservationId`) |
| Alternative | Coupon áp dụng cho `gross = quantity×unitPrice`; vé được tạo thành `K` mục, mỗi vé có `priceCents` phân bổ ổn định (tổng = total) |
| Error | `K>10` → chặn trước (**IA**) và 400/429 khi server từ chối; `bundleSize>remaining` → waitlist/hết vé |
| Giới hạn | `quantity` ≤10 **và** `quantity×bundleSize` ≤10 (trần vé vật lý) ⇒ bộ chọn số lượng phải tính trần theo `bundleSize` |
| API | `GET …/ticket-types` (`bundleSize`), `GET …/quote` (`ticketCount`), reservations ✅ (B09 hợp đồng 🟡 với waitlist) |
| BR | PD-01 (`ticketCount=quantity×bundleSize`), PD-16, FR-CPN-03 |
| AC | **IA-AC-C4-1** luôn hiển thị cả số gói và số vé vật lý · **C4-2** không cho chọn vượt trần 10 vé vật lý · **C4-3** mỗi vé trong đơn hiển thị nguồn gói |

## C5. Waitlist

| Mục | Nội dung |
|---|---|
| Entry | Loại vé hết/không đủ `quantity×bundleSize` ⇒ nút "Vào danh sách chờ" (thay "Giữ chỗ"); `/me/waitlist`; email offer |
| Actor | Tài khoản `ACTIVE` + **Ver** để vào; rời/từ chối không cần Ver |
| Happy | Vào hàng chờ (`quantity`, người nhận) → entry `WAITING` → khi có quota: server cấp **offer = reservation thật** (TTL 10') → email → `/checkout/:reservationId` → thanh toán → `CONVERTED` |
| Alternative | Rời hàng (`DELETE`) từ `/me/waitlist`; từ chối offer; hết hạn offer → `EXPIRED`; vé còn lại (không hết) → UI hướng tới giữ chỗ thay vì waitlist (409 "vé đang còn") |
| Error/Recovery | 403 chưa Ver (gate); 400 `K>10`; 409 đã có entry cùng loại/đã đủ 5 entry sống/vé còn; **từ chối offer đang thanh toán → 409, entry vẫn `OFFERED`** (hiển thị rõ: "Đơn đang được thanh toán nên chưa thể từ chối"); tài khoản chạm trần giữ vé → **không bị loại**, offer thử lại chu kỳ sau (nêu "Chúng tôi sẽ thử lại khi bạn trả/hủy các đơn giữ") |
| Hạn offer | Hiển thị `offerExpiresAt` **theo giờ server** (nếu trường này được B09 xác nhận 🟡); nếu thiếu → chỉ "Hãy thanh toán sớm — hạn hiển thị trong trang thanh toán" |
| **Cấm** | Vị trí hàng chờ (⛔ không có, và PD-07 *first-fitting* làm "vị trí" không xác định); "đảm bảo có vé" |
| Loading/Empty/Offline | Danh sách ≤50 entry; trống → giải thích waitlist hoạt động ra sao (3 câu, không số liệu) |
| API | `POST /api/ticket-types/{id}/waitlist`, `GET /api/my/waitlist`, `DELETE /api/waitlist/{entryId}` 🟡 (B09) |
| BR | PD-07, PD-01, FR-WLT-01..03; AC-WLT-01-03 (`quantity×bundleSize>10` → 400) |
| AC | **IA-AC-C5-1** không có chuỗi "vị trí/thứ N" · **C5-2** entry `OFFERED` luôn dẫn tới checkout đúng và hiển thị hạn · **C5-3** từ chối offer mô tả đúng nguyên nhân 409 · **C5-4** cổng Ver chỉ ở hành động *vào*, không chặn xem/rời |

## C6. Guest Ticket (phía người nhận)

| Mục | Nội dung |
|---|---|
| Entry | Email `TICKET_ISSUED` do Organizer phát vé mời (`source=GUEST`) |
| Actor | Người nhận (có thể **chưa có tài khoản**; không cần xác minh email để được phát vé — BA 17) |
| Happy | Mở email → thấy vé (QR trong email) → đưa tại cổng. Nếu có tài khoản cùng email → vé xuất hiện ở `/me/tickets` |
| Giới hạn | **Không có trang vé công khai/không cần đăng nhập** và không có API cho nó ⛔. IA không tạo `/tickets/public/:token`. Điều người nhận làm được: dùng QR trong email; nếu muốn quản lý → đăng ký/đăng nhập cùng email *(⚠ cơ chế gán vé theo email cho tài khoản mới: BA nói "đăng ký/xác minh để dùng tài khoản" (PD-06) — cần xác minh mức độ khả dụng)* |
| Error | Email chưa tới → liên hệ ban tổ chức (Organizer/Admin gửi lại — Organizer **không** có quyền resend, GAP-19) |
| API | Không có thao tác riêng cho người nhận; `GET /api/my/tickets` (nếu đã đăng nhập) ✅ |
| AC | **IA-AC-C6-1** vé nguồn GUEST ghi rõ "Vé mời" trong chi tiết · **C6-2** màn đăng ký/đăng nhập từ email không đòi mã vé |

## C7. Vé của tôi

| Mục | Nội dung |
|---|---|
| Entry | `/me/tickets`; sau thanh toán; tab dưới (mobile) |
| Actor | Chủ vé (ACTIVE; Ver **không** cần để xem) |
| Happy | Danh sách vé nhóm theo sự kiện/đơn, tab "Sắp tới" / "Không còn hiệu lực"; chạm vé → `/me/tickets/:id` → **QR lớn, độ sáng/ sáng màn hình gợi ý** (nếu `canDisplayQr`) |
| Alternative | Vé nhiều lượt vào (`maxEntries`) hiển thị "Tối đa N lượt" (không hiển thị "đã dùng" — hệ thống không có trạng thái `USED`; chỉ khi `unavailableReasonCode=ALREADY_USED`); vé `RESERVED` (đang giữ) → liên kết tới checkout |
| Error/Recovery | 401 → **chuyển login giữ ngữ cảnh** (không hiển thị "chưa có vé" cho người chưa đăng nhập — sửa OB-2); lỗi tải → Thử lại; vé không hiển thị QR → hiển thị **lý do** từ `unavailableReasonCode` (`NOT_ISSUED, TRANSFERRED, CANCELLED, VOIDED, REFUNDED, EVENT_CANCELLED, REFUND_IN_PROGRESS, ALREADY_USED, USAGE_UNCERTAIN, TRANSFER_CLOS…`) bằng ngôn ngữ người dùng |
| Loading/Empty/Offline | Skeleton; trống → CTA tới `/events`; **offline**: hiển thị dữ liệu đã tải; QR offline là **quyết định chính sách ⚠ (Q-12 của Phase 01 chưa trả lời)** — IA *không* hứa tính năng này |
| API | `GET /api/my/tickets?page&size` (FE gom `size=200`) ✅ · `GET /api/ticket/{id}` ✅ |
| Giới hạn | Vé thiếu `eventName/venue/banner` (GAP-03) ⇒ cần gọi chi tiết sự kiện; IA yêu cầu: không dùng ảnh ngoài làm dự phòng; thiếu thông tin → hiển thị "Thông tin sự kiện chưa tải được" với liên kết `/events/:id` |
| BR | FR-TKT-03; K: cờ server quyết định; PD-06 |
| AC | **IA-AC-C7-1** truy cập khi chưa đăng nhập luôn chuyển login, không hiện trạng thái trống · **C7-2** không QR cho vé không `canDisplayQr` · **C7-3** không có nhãn "đã dùng" ngoài khi server báo · **C7-4** không có URL ảnh ngoài trong nguồn |

## C8. Gửi lại vé và chuyển nhượng

### C8a. Gửi lại (resend)
Entry: chi tiết vé → "Gửi lại email vé" (khi `canResend`). Actor: chủ vé (ADMIN có thể, nhưng ở Admin). Happy: `POST /api/ticket/{id}/resend` → **202** → thông báo "Đã yêu cầu gửi — email có thể đến sau ít phút" (không khẳng định đã gửi). Error: 409 (vé không `ISSUED`/sự kiện hủy/hoàn tiền đang xử lý, kèm `code`) → giải thích; 429 (≤5 lần) → "Đã đạt giới hạn gửi lại"; 404. Offline: không thực hiện. BR: FR-TKT-04, PD-17. AC: **IA-AC-C8a-1** thông điệp là "đã yêu cầu", không "đã gửi" · **C8a-2** nút ẩn/vô hiệu theo `canResend` với lý do.

### C8b. Chuyển nhượng
| Mục | Nội dung |
|---|---|
| Entry | Chi tiết vé → "Chuyển nhượng" (`canTransfer`) |
| Precondition | Vé `ISSUED`, chưa có lượt ACCEPTED, `now < startsAt−60'`, sự kiện chưa hủy, `transferCount<2`, người nhận ≠ chủ |
| Happy | TaskShell: nhập email + tên người nhận → **modal xác nhận hệ quả** (`03` §7) → `POST …/transfer` → `{oldTicketId,newTicketId,toEmail}` → vé cũ `TRANSFERRED` (QR chết) → "Đã chuyển cho {email}". *API không trả QR mới*: người nhận nhận qua email |
| Error | 409 với lý do (quá hạn T−60', đã dùng, đã chuyển tối đa, sự kiện hủy, hoàn tiền đang xử lý) → dùng `unavailableReasonCode`/`code`; 400 email sai; **sau lỗi luôn đọc lại vé** (đồng thời với check-in/void) |
| Loading/Offline | Khóa nút khi gửi; offline → chưa chuyển (không giả định) |
| API | `POST /api/ticket/{id}/transfer` ✅ (`toEmail`, `holderName?`) |
| BR | PD-06, FR-TKT-05 |
| AC | **IA-AC-C8b-1** trước khi chuyển hiển thị hạn chuyển (T−60') nếu có `transferDeadline` · **C8b-2** sau chuyển vé cũ không còn QR · **C8b-3** không có nút hoàn tác |
