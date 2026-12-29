# 02 — Customer Space (CustomerShell + TaskShell)

CustomerShell: header tài khoản + **thanh tab dưới (mobile)** *Khám phá · Vé của tôi · Tài khoản*. TaskShell (checkout, thanh toán, chuyển nhượng): không tab, tiêu đề bước, nút thoát có xác nhận khi mất dữ liệu, đồng hồ giữ chỗ cố định, nút chính dính đáy. Mobile-first. Quy ước: `00-README-conventions.md`. Mọi route `/me*` yêu cầu đăng nhập (bọc `RequireAuth` — sửa GAP-18: không hiện "chưa có vé" khi ẩn danh; chuyển `/login?from=`).

## CUS-01 — Tổng quan tài khoản `/me` ✅🟡 (NEW)

**Mục đích:** việc cần làm ngay: vé sắp tới, lời mời waitlist còn hạn, nhắc xác minh email.
```
Desktop                                        Mobile 360px
┌ Xin chào, ‹fullName›────────────────────┐   ┌───────────────────────┐
│ [AUTH-06 gate nếu emailVerified=false]  │   │ Xin chào, ‹fullName›  │
│ ┌ Lời mời đang chờ (‹n›) ──────────────┐│   │ [Gate xác minh email] │
│ │ ‹eventName› · còn đến ‹offerExpiresAt›││   │ ★ Lời mời (‹n›)      │
│ │ [ Thanh toán ngay ]                   ││   │  ‹eventName› hết hạn…│
│ └───────────────────────────────────────┘│   │  [ Thanh toán ngay ] │
│ Vé sắp tới                  (Xem tất cả)│   │ Vé sắp tới           │
│ [thẻ vé][thẻ vé][thẻ vé]                │   │ [thẻ vé] (tối đa 3)  │
│ Danh sách chờ: ‹n› mục đang hoạt động   │   │ Danh sách chờ: ‹n›   │
└─────────────────────────────────────────┘   │ ┌─Khám phá│Vé│Tài khoản┐│
                                               └───────────────────────┘
```
| Trạng thái | Hiển thị |
|---|---|
| S-LOAD | skeleton từng khối độc lập (lỗi một khối không chặn khối khác) |
| Trống (chưa có vé & waitlist) | "Bạn chưa có vé nào." + [ Khám phá sự kiện ] |
| Khối lỗi | S-ERR cục bộ cho khối đó |
| S-401 | S-401 gate |
| Waitlist `offerExpiresAt` thiếu 🟡 | hiện "Lời mời còn hiệu lực" không kèm hạn; không tự tính hạn |

| Dữ liệu | API / trường |
|---|---|
| Tên, email, xác minh | `GET /api/user/me` → `id,email,fullName,roles[],status,emailVerified` |
| Vé sắp tới | `GET /api/my/tickets?page=0&size=…` → `Ticket` (xem CUS-02); "sắp tới" = `event.startsAt` ≥ now **và** `status=ISSUED`, tính phía FE trên trang đã tải |
| Lời mời/hàng chờ | `GET /api/my/waitlist` (≤50) → `entryId, ticketTypeId, quantity, status, reservationId, failureReason, offeredAt, createdAt, eventName?, offerExpiresAt?` |
| Đơn đang giữ | **{GAP-01}** không có `GET /api/my/reservations` → **không** có khối "Đơn đang giữ"; chỉ lối vào qua email/`reservationId` của lời mời waitlist |

A11y: mỗi khối là `section` có `h2`; lời mời hết hạn là chữ ("Hết hạn lúc …"), không chỉ màu; tab dưới có `aria-current`, nhãn chữ dưới biểu tượng.

## CUS-02 — Vé của tôi `/me/tickets` ✅ (REDESIGN)

**Mục đích:** tìm vé và mở QR nhanh khi vào cổng.
```
Desktop                                          Mobile 360px
Vé của tôi   (Sắp tới) (Đã qua / không còn hiệu lực)  ┌─────────────────────┐
┌ ‹event.name› ───────────────────────────────┐        │ Vé của tôi          │
│ ▓‹event.bannerUrl›  ‹event.startsAt› ‹venue›│        │(Sắp tới)(Đã qua)    │
│ ‹ticket type›  ✓ Hợp lệ   Lượt vào: ‹maxEntries›│     │┌───────────────────┐│
│ ( Xem vé & QR )                              │        ││▓ ‹event.name›     ││
└──────────────────────────────────────────────┘        ││‹startsAt›·‹venue› ││
… (lưới 2–3 cột)                                        ││✓ Hợp lệ [ Xem QR ]││
« Trước  Trang 1/‹n»  Sau »                             │└───────────────────┘│
                                                         └─────────────────────┘
```
Thẻ vé: ảnh (placeholder nếu thiếu), `event.name`, thời gian, `event.venue`, nhãn trạng thái (`StatusLabel`), nếu `!canDisplayQr` thêm lý do từ `unavailableReasonCode` bằng chữ (ví dụ `EVENT_CANCELLED` → "Sự kiện đã hủy"). Nút [ Xem vé & QR ] **chỉ** khi `canDisplayQr`; ngược lại ( Xem chi tiết ).

| Trạng thái | Hiển thị |
|---|---|
| S-LOAD | 3–6 thẻ skeleton |
| Trống tab Sắp tới | "Bạn chưa có vé sắp tới." + [ Khám phá sự kiện ] |
| Trống tab Đã qua | "Chưa có vé đã qua hoặc không còn hiệu lực." |
| `event = null` (WP-BE-02 chưa trên Dev / sự kiện không tra được) | thẻ vẫn hiện `ticketId` rút gọn + "Thông tin sự kiện không khả dụng" — **không** N+1 bịa tên; không ẩn vé |
| S-ERR / S-OFF | S-ERR; S-OFF: dữ liệu đã tải giữ, gắn "Cập nhật lúc ‹giờ›"; QR đã mở trước đó chỉ xem được nếu đã nằm trong trạng thái trang (không cache bí mật ngoài ý muốn — {Q-W6}) |
| S-401 | S-401 (không "chưa có vé") |

| Dữ liệu | API / trường |
|---|---|
| Danh sách | `GET /api/my/tickets?page&size` → `Page<Ticket>`: `ticketId, ticketTypeId, eventId, holderName, holderEmail, status, statusReason, validFrom, validUntil, maxEntries, source (PURCHASE|GUEST|TRANSFER), transferCount, priceCents, canDisplayQr, canTransfer, canResend, canVoid, unavailableReasonCode, remainingTransfers, transferDeadline` |
| Thông tin sự kiện | `event{eventId,name,venue,startsAt,endsAt,status,bannerUrl,cancelledAt}` nullable — **WP-BE-02 FIX_IMPLEMENTED, chưa có trên Dev (GAP-03)**; trước khi có: trạng thái thay thế như trên |
| Tên loại vé | **không** có trong `Ticket` → không hiển thị tên loại vé (chỉ khi gom từ `ticket-types` — {Q-W7}) |

A11y: danh sách là `ul`; thẻ là một vùng liên kết với tên truy cập "‹event.name›, ‹trạng thái›, ‹ngày›"; tab lọc dùng `role=tablist`; phân trang có nhãn.

## CUS-03 — Chi tiết vé + QR `/me/tickets/:ticketId` ✅ (NEW, tách)

**Mục đích:** xuất trình QR tại cổng; thao tác chuyển nhượng/gửi lại email.
```
Mobile 360px (là thiết kế chính)           Desktop
┌─────────────────────────┐               ┌ ‹event.name› ─────────────┬ QR ──────────┐
│ ‹ Vé của tôi            │               │ ‹startsAt›–‹endsAt›       │  ┌────────┐ │
│ ‹event.name›            │               │ ‹venue›                   │  │ ▓▓ QR ▓▓│ │
│ ‹startsAt› · ‹venue›    │               │ Người giữ vé: ‹holderName›│  └────────┘ │
│ ┌─────────────────────┐ │               │ ✓ Hợp lệ · Lượt vào ‹maxEntries›      │
│ │      ▓▓ QR ▓▓       │ │               │ ( Chuyển nhượng ) ( Gửi lại email )   │
│ └─────────────────────┘ │               └───────────────────────────────────────┘
│ ✓ Hợp lệ · Vào tối đa N │
│ Mã vé: ‹ticketId rút gọn›│  ← có nút "Sao chép mã"
│ [ Chuyển nhượng ]       │
│ ( Gửi lại email vé )    │
└─────────────────────────┘
```
QR hiển thị tương phản cao trên nền trắng, **không** phụ thuộc độ sáng/ màu; ghi chú "Tăng độ sáng màn hình khi quét" (không đổi độ sáng tự động).

| Trạng thái | Hiển thị |
|---|---|
| `canDisplayQr = true` | QR từ `qrPayload` |
| `canDisplayQr = false` | thay QR bằng khối chữ theo `unavailableReasonCode`: `NOT_ISSUED` "Vé chưa được phát hành" · `TRANSFERRED` "Vé đã chuyển nhượng cho người khác" · `CANCELLED` "Vé đã bị hủy" · `VOIDED` "Vé đã bị vô hiệu hóa" · `REFUNDED` "Vé đã được hoàn tiền" · `EVENT_CANCELLED` "Sự kiện đã bị hủy" · `REFUND_IN_PROGRESS` "Đang hoàn tiền" · `ALREADY_USED` "Vé đã được sử dụng" · `USAGE_UNCERTAIN` "Không xác định được việc sử dụng vé — liên hệ ban tổ chức" (không tự suy diễn) · `TRANSFER_CLOSED/TRANSFER_LIMIT/TRANSFERS_DISABLED` chỉ giải thích vì sao không chuyển được |
| S-LOAD | khung QR skeleton |
| S-404 | "Không tìm thấy vé." (cũng là vé của người khác) |
| S-OFF | QR đã tải vẫn hiển thị; nút chuyển nhượng/gửi lại vô hiệu hóa, lý do "Cần kết nối mạng" |
| Gửi lại email | `202` → "Đã gửi email vé tới ‹holderEmail›." (không khẳng định đã đến); `409` `code` → hiển thị lý do; S-429 |

| Dữ liệu | API / trường |
|---|---|
| Vé | `GET /api/ticket/{id}` → như `Ticket` ở CUS-02 + `qrPayload` (chỉ khi `canDisplayQr`), `issuedAt`, `reservationId` |
| Gửi lại | `POST /api/ticket/{id}/resend` (202) khi `canResend` |
| Cờ hành động | dùng **cờ server** `canTransfer/canResend/...`, không tự suy luận từ `status` |

A11y: QR có `role="img"` + `aria-label="Mã QR của vé ‹mã rút gọn›"`; trạng thái bằng chữ lớn phía trên QR; nút "Sao chép mã" có thông báo live "Đã sao chép".

## CUS-04 — Chuyển nhượng vé (TaskShell, từ CUS-03) ✅ (SPLIT)

```
Chuyển nhượng vé  ‹ Thoát (xác nhận nếu đã nhập)
 Vé: ‹event.name› · ‹ticketId rút gọn›
 Email người nhận [_____________]  Tên người nhận (tuỳ chọn) [_____]
 (i) Còn ‹remainingTransfers› lần chuyển. Hạn chuyển: ‹transferDeadline›.
 [ Tiếp tục ]  →  MOD-04
 ┌ Xác nhận chuyển nhượng ───────────────────────────────┐
 │ Vé của bạn ngừng hiệu lực ngay. ‹toEmail› nhận vé MỚI. │
 │ Không thể thu hồi. Tối đa 2 lần chuyển cho mỗi vé.     │
 │ [ Chuyển nhượng ]   ( Giữ lại vé )                     │
 └────────────────────────────────────────────────────────┘
```
API: `POST /api/ticket/{id}/transfer` `{toEmail, holderName?}` → `{oldTicketId,newTicketId,toEmail}`; **không** trả QR người nhận (không hiển thị). Thành công: "Đã chuyển vé tới ‹toEmail›. Vé của bạn không còn hiệu lực." + ( Về vé của tôi ). Lỗi 409 `code`: `SELF_TRANSFER` "Không thể chuyển cho chính bạn." · `TRANSFER_LIMIT` "Vé đã đạt số lần chuyển tối đa." · `TRANSFER_CLOSED` "Đã quá hạn chuyển nhượng." · `TRANSFERS_DISABLED`; người nhận không có tài khoản → theo `message` server (**{Q-W8}** chưa rõ hành vi — không hứa gửi lời mời). Trạng thái: S-LOAD khi gửi (nút "Đang chuyển…", khóa form để tránh gửi đôi), S-OFF vô hiệu hóa, S-429, MOD-16 khi thoát với dữ liệu đã nhập. A11y: lỗi theo trường gắn `aria-describedby`; modal xác nhận có focus mặc định ở nút **an toàn** ( Giữ lại vé ).

## CUS-05 — Danh sách chờ `/me/waitlist` 🟡 (SPLIT)

```
Desktop (bảng)                                      Mobile (thẻ)
Sự kiện | Số vé | Trạng thái | Hạn lời mời | Hành động   ┌──────────────────────┐
‹eventName›| ‹quantity›| ◷ Đang chờ | – | ( Rời hàng chờ ) │ ‹eventName›          │
‹eventName›| ‹quantity›| ★ Có lời mời | ‹offerExpiresAt› | │ ★ Có lời mời · ‹n›   │
                              [ Thanh toán ] ( Từ chối )   │ Còn đến ‹offerExpiresAt›│
                                                           │ [ Thanh toán ] (Từ chối)│
                                                           └──────────────────────┘
```
Không hiển thị vị trí hàng chờ ({GAP-07}: first-fitting ⇒ không xác định; ghi chú nhỏ "Hệ thống xét theo số vé phù hợp, không theo thứ tự cố định" **chờ BA xác nhận câu chữ** {Q-W9}).

| Trạng thái | Hiển thị |
|---|---|
| S-LOAD / S-ERR / S-401 | chuẩn |
| Trống | "Bạn chưa ở trong danh sách chờ nào. Khi sự kiện hết vé, bạn có thể vào danh sách chờ." |
| `OFFERED` + `reservationId` | [ Thanh toán ] → CUS-07 `/checkout/{reservationId}`; hiển thị đếm ngược theo `offerExpiresAt` **nếu có**, không có → "Lời mời còn hiệu lực — hãy thanh toán sớm" |
| `failureReason` ≠ null | hiển thị lý do (đã cung cấp bởi server) tại dòng |
| `EXPIRED/CANCELLED/CONVERTED` | gom nhóm "Đã kết thúc" (thu gọn) |
| MOD-02 Rời hàng chờ | "Bạn sẽ mất chỗ trong hàng chờ này." [ Rời hàng chờ ] ( Ở lại ) |
| MOD-03 Từ chối lời mời | "Lời mời sẽ được chuyển cho người khác." `409` khi đang thanh toán → "Đơn đang được thanh toán nên chưa thể từ chối; mục vẫn còn lời mời." |
| S-VER | vào hàng chờ cần xác minh email (từ PUB-03) |

API: `GET /api/my/waitlist`, `DELETE /api/waitlist/{entryId}`. Trường `eventName`, `offerExpiresAt` 🟡 (B09; có thể thiếu → xử lý trên). A11y: trạng thái bằng biểu tượng+chữ; thay `window.confirm` bằng modal; đếm ngược có chữ tĩnh song song (không chỉ số nhảy), `aria-live="off"` để không gây ồn (chỉ thông báo mốc "còn 5 phút").

## CUS-06 — Hồ sơ `/me/profile` ✅ (IMPROVE)

```
Hồ sơ
 Họ tên    ‹fullName›   (chỉ đọc — chưa có API sửa)
 Email     ‹email›  [✓ Đã xác minh | (!) Chưa xác minh ( Gửi lại email xác minh )]
 Vai trò   ‹roles[]›   (nhãn: Người mua / Tổ chức sự kiện / Quản trị)
 ( Đăng xuất )
```
Không có API đổi tên/mật khẩu khi đăng nhập → **không** vẽ nút sửa (mật khẩu: liên kết "Đặt lại mật khẩu" qua AUTH-03). Trạng thái: S-LOAD/ERR/401. `status=LOCKED` không xảy ra ở đây (bị 423 khi đăng nhập). A11y: danh sách mô tả `dl`.

## CUS-07 — Checkout `/checkout/:reservationId` (TaskShell) ✅ 🔒

**Mục đích:** hoàn tất thanh toán trước khi hết hạn giữ chỗ. Một hành động chính.
```
Mobile 360px                                        Desktop (2 cột)
┌─────────────────────────┐                        ┌ Thanh toán ‹ Thoát ─────────────────┐
│ ‹ Thoát   Thanh toán    │                        │ ┌ Tóm tắt ──────────┐ ┌ Thanh toán ┐│
│ ⏱ Còn 09:41 (‹expiresAt›)│ ← cố định, theo serverTime│ │‹event.name›…      │ │Phương thức │ │
│ ‹event/ticket summary›  │                        │ │‹quantity› vé       │ │(o) Thanh toán│ │
│  Số vé ‹quantity›       │                        │ │Giảm  −‹discount›  │ │ thử nghiệm   │ │
│  Tổng ‹totalCents› ₫    │                        │ │Tổng ‹totalCents›  │ │[ Thanh toán ]│ │
│ ┌ Thanh toán thử nghiệm ┐│                        │ └───────────────────┘ │( Hủy giữ chỗ)│ │
│ │ (i) Không thu tiền thật││                        │                       └─────────────┘│
│ ┌──────────────────────┐│                        └──────────────────────────────────────┘
│ [ Thanh toán ‹total› ₫ ] │ ← dính đáy
│ ( Hủy giữ chỗ )         │
└─────────────────────────┘
```
Tổng = 0 → provider `FREE`: nút [ Nhận vé miễn phí ], không hiện phương thức.

| Trạng thái (`reservation.status` / `canPay` / `canCancel`) | Hiển thị |
|---|---|
| S-LOAD | skeleton tóm tắt; đồng hồ chưa chạy |
| `HELD` | đồng hồ đếm ngược theo `serverTime`→`expiresAt` (không theo đồng hồ máy); [ Thanh toán ] bật khi `canPay` |
| Hết hạn (client chạm 0 hoặc `EXPIRED_UNRELEASED`) | "Đã hết thời gian giữ chỗ. Vé được trả lại để người khác đặt." [ Chọn lại vé ] — vô hiệu hóa thanh toán |
| `PAYMENT_PENDING` | "Thanh toán đang được xử lý…" khóa nút; poll `GET /api/reservations/{id}` |
| `AWAITING_ISSUANCE` | "Đã nhận thanh toán, đang phát hành vé…" → CUS-09 |
| `FULFILLED` | chuyển CUS-09 / "Xem vé" |
| `CANCELLED` | "Giữ chỗ đã được hủy." |
| `REFUND_REQUIRED_UNRELEASED` | "Thanh toán cần được xử lý hoàn tiền. Liên hệ ban tổ chức." (không hứa tự động) |
| S-VER | cổng xác minh email chặn thanh toán mới (UI gate; GAP-22 chưa xác minh hành vi server) |
| 404 | S-404 (đơn của người khác hoặc không tồn tại) |
| 409 khi tạo payment | hiển thị `message` ("đã xử lý/hết hạn"); làm mới trạng thái |
| MOD-01 Hủy giữ chỗ | "Vé trả lại cho người khác, không thể hoàn tác." `409` nếu có thanh toán PENDING/COMPLETED → "Không thể hủy khi đã có thanh toán." |
| Không có phương thức khả dụng | `capabilities.methods = []` → "Hiện chưa có phương thức thanh toán khả dụng." (không dựng nút giả) |
| S-OFF | vô hiệu hóa thanh toán; đồng hồ vẫn chạy theo mốc đã biết, ghi "Có thể không cập nhật khi mất mạng" |
| S-429 | `POST payment` giới hạn 20/phút/IP |

| Dữ liệu | API / trường |
|---|---|
| Đơn | `GET /api/reservations/{id}` → `reservationId, eventId, ticketTypeId, status, physicalTicketCount, quantity (có thể null), totalCents, expiresAt, serverTime, paymentStatus, canCancel, canPay` |
| Tên sự kiện/loại vé trong tóm tắt | **không có trong reservation** → lấy từ `GET /api/event/{eventId}` (404 nếu đã kết thúc/hủy → hiển thị "Thông tin sự kiện không khả dụng", không dựng tên) — {Q-W10} |
| Giá gốc/giảm | không lưu ⇒ chỉ `totalCents`; giảm giá chỉ biết ngay sau khi giữ (`discountCents` từ response POST, giữ ở state) |
| Phương thức | `GET /api/payment/capabilities` → `methods[{code, environment, purpose}]`; chỉ hiển thị `MOCK` (nhãn "Thanh toán thử nghiệm") theo `environment=MOCK_SIMULATED` |
| Thanh toán | `POST /api/payment/requests` `{reservationId, method?}` (**không** gửi số tiền; không `forceOutcome` trừ chế độ demo — Q-W11) → `status, provider, amountCents, statusDetail, failureReason` |
| Hủy | `POST /api/reservations/{id}/cancel` (204) |

A11y: đồng hồ có nhãn chữ "Còn lại mm:ss" + thông báo `aria-live` ở mốc 5 phút/1 phút/hết; nút thanh toán hiển thị **số tiền trong tên truy cập**; trạng thái thanh toán không chỉ bằng màu; sau khi bấm nút chuyển sang "Đang xử lý" vô hiệu hóa (tránh gửi đôi — server cũng idempotent theo `reservationId`).

## CUS-08 — Chuyển sang cổng thanh toán `/payment-gateway` (TaskShell) ✅ ⚠ 🔒

Chỉ dùng khi provider trả `paymentUrl` (VNPay). Với bản **MOCK/FREE** màn này **không xuất hiện** (kết quả có ngay trong response). Wireframe giữ chỗ:
```
Đang chuyển tới cổng thanh toán…  (i) Không đóng trang.   ( Quay lại ) 
```
Ghi chú: ngoài phạm vi phát hành MOCK-only (xem memory/MOCK-only decision); không thiết kế sâu. Nếu `paymentUrl` null → không vào màn này.

## CUS-09 — Kết quả thanh toán `/payment-result`, `/payment/result` (TaskShell) ✅ ⚠ MOCK 🔒

```
Mobile 360px
┌─────────────────────────┐
│ ✓ Thanh toán thành công │  ← theo statusDetail, h1 + biểu tượng + chữ
│ (Thanh toán thử nghiệm) │  ← EnvironmentBadge khi MOCK/FREE
│ Đơn ‹reservationId rút gọn›│
│ Tổng ‹amountCents› ₫    │
│ Vé đang được phát hành…  │  ← poll tới khi ticket ISSUED
│ [ Xem vé của tôi ]      │
│ ( Về trang chủ )        │
└─────────────────────────┘
```
| `statusDetail` / tình huống | Tiêu đề + hành động |
|---|---|
| `PAID` + vé đã `ISSUED` | "Thanh toán thành công" → [ Xem vé của tôi ] |
| `PAID` nhưng vé chưa phát hành (bất đồng bộ, thường < 1–2 s) | "Đã nhận thanh toán. Đang phát hành vé…" poll `GET /api/reservations/{id}` / `GET /api/ticket/{id}`; quá 30s → "Vé chưa hiển thị. Hãy xem ‘Vé của tôi’ sau ít phút hoặc kiểm tra email." (không báo lỗi) |
| `FAILED` | "Thanh toán không thành công" + `failureReason` nếu có + ( Thử lại ) nếu `canPay` còn, nếu không [ Chọn lại vé ] |
| `AWAITING_PAYMENT` | "Đang chờ thanh toán" |
| `UNDER_REVIEW` | "Đang đối soát thanh toán — chúng tôi sẽ cập nhật. Đừng thanh toán lại." (hết hạn/callback thiếu **không** coi là thất bại) |
| `REFUND_*`/`REFUNDED` | nhãn trạng thái + giải thích; không hứa thời gian |
| MOCK `by-reservation` | `GET /api/payment/requests/by-reservation/{id}` **404 khi VNPay tắt** → dùng `GET /api/reservations/{id}` (`paymentStatus`) làm nguồn; ghi "xác minh trước khi hi-fi" (`05` C3) |
| S-LOAD / S-ERR / S-OFF | đang kiểm tra kết quả; lỗi → ( Kiểm tra lại ), không khẳng định thành công/thất bại |
| S-404 | "Không tìm thấy đơn thanh toán." |

A11y: kết quả là `role="status"` (live), tiêu đề `h1` nhận focus khi tải xong; không chỉ biểu tượng ✓/✕ — luôn có chữ; không tự động chuyển trang trong < 5s khi có thông tin cần đọc.

## CUS-10 — Đơn đang giữ của tôi ⛔ KHÔNG DỰNG {GAP-01}

Không có API liệt kê. Lối vào hợp lệ duy nhất: liên kết trong email waitlist/`reservationId` ngay sau khi giữ vé. Wireframe không có màn này; nếu người dùng mất liên kết, hướng dẫn: "Đơn giữ chỗ hết hạn sẽ tự trả vé." (chỉ khi BA xác nhận câu chữ).
