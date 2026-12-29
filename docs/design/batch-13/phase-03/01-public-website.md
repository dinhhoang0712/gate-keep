# 01 — Public Website & Auth (PublicShell, AuthShell)

Shell: PublicShell (header công khai + footer) và AuthShell. Mobile-first cho khám phá và chọn vé. Quy ước/trạng thái S-xx: `00-README-conventions.md`.

## PUB-01 — Trang chủ `/` ✅ (REDESIGN, bỏ số liệu bịa)

**Mục đích:** giúp khách tìm sự kiện nhanh; không quảng bá bằng số liệu. Một hành động chính: tìm/khám phá.

Desktop
```
┌──────────────────────────────────────────────────────────────────────────┐
│ Gate-Keep   Khám phá   Chính sách        [🔍 Tìm sự kiện hoặc địa điểm___] │
│                                      ( Đăng nhập ) [ Đăng ký ]           │
├──────────────────────────────────────────────────────────────────────────┤
│  Tìm sự kiện và giữ vé của bạn                      (h1)                 │
│  [ Tìm theo tên hoặc địa điểm________________ ] [ Tìm kiếm ]             │
│  Danh mục:  (Âm nhạc)(Thể thao)(Hội thảo)(Nghệ thuật)(Cộng đồng)(Khác)    │
├──────────────────────────────────────────────────────────────────────────┤
│  Sự kiện sắp diễn ra                              ( Xem tất cả → )        │
│  ┌────────────┐ ┌────────────┐ ┌────────────┐ ┌────────────┐             │
│  │▓ ‹banner›  │ │▓           │ │▓           │ │▓           │             │
│  │‹name›      │ │            │ │            │ │            │             │
│  │‹startsAt›  │ │            │ │            │ │            │             │
│  │‹venue›     │ │            │ │            │ │            │             │
│  │‹category›  │ │            │ │            │ │            │             │
│  └────────────┘ └────────────┘ └────────────┘ └────────────┘             │
├──────────────────────────────────────────────────────────────────────────┤
│ Footer: Chính sách vé & hoàn tiền · Liên hệ {Q-W3: chưa có nội dung}     │
└──────────────────────────────────────────────────────────────────────────┘
```
Mobile 360px
```
┌─────────────────────────┐
│ ☰  Gate-Keep     🔍  👤  │
├─────────────────────────┤
│ Tìm sự kiện và giữ vé   │
│ [Tìm tên/địa điểm___][→]│
│ (Âm nhạc)(Thể thao)(…)→ │  ← hàng chip cuộn ngang có chủ đích, có nút "Tất cả danh mục"
│ Sự kiện sắp diễn ra     │
│ ┌─────────────────────┐ │
│ │▓ ‹banner› 16:9      │ │
│ │‹name›               │ │
│ │‹startsAt› · ‹venue› │ │
│ └─────────────────────┘ │
│ … (1 cột)               │
│ ( Xem tất cả sự kiện )  │
└─────────────────────────┘
```
Quyết định: **không** có khối thống kê, đánh giá, "khách hàng tin dùng", logo đối tác, "sự kiện nổi bật" (không có cờ nổi bật trong API → dùng "sắp diễn ra" theo thứ tự server `startsAt ASC`). Thẻ **không có giá/còn vé** {GAP-06}: hiển thị trạng thái bán nếu suy được từ `salesStartAt/salesEndAt`, còn lại để vào chi tiết.

| Trạng thái | Hiển thị |
|---|---|
| S-LOAD | 8 thẻ skeleton (`aria-busy`) |
| Trống (chưa có sự kiện công khai) | "Hiện chưa có sự kiện nào đang mở. Quay lại sau nhé." — không hành động giả |
| S-ERR/S-5XX | Khối lỗi thay lưới, header/footer vẫn hiện |
| S-OFF | Banner + giữ danh sách đã tải |
| S-403/401 | Không áp dụng (công khai) |

| Dữ liệu | API / trường |
|---|---|
| Danh sách thẻ | `GET /api/event?page=0&size=8` → `content[]`: `eventId, name, venue, bannerUrl, startsAt, endsAt, category, salesStartAt, salesEndAt` (luôn gửi `page`; phản hồi `{content,page,size,totalElements,totalPages…}`) |
| Chip danh mục | hằng số `MUSIC, SPORTS, SEMINAR, ARTS, COMMUNITY, OTHER` → `/events?category=` (nhãn VI do FE; không có API danh mục) |
| Giá, còn vé | **{GAP-06}** không có — không hiển thị |
| Nhãn trạng thái bán | suy từ `salesStartAt/salesEndAt` + `now` (không thêm trường) |

A11y: một `h1`; ô tìm có `<label>` (ẩn thị giác nếu cần) + `role="search"`; thẻ là một liên kết duy nhất (tên sự kiện là link, ảnh `alt=""` vì trang trí khi tên đã ở bên cạnh); thứ tự đọc: tên → thời gian → địa điểm; chip danh mục là `<a>` có trạng thái `aria-current`.

## PUB-02 — Khám phá & tìm kiếm `/events` ✅

**Mục đích:** lọc/tìm trong sự kiện đang công khai (`q` theo tên/địa điểm, `category`).

Desktop
```
Gate-Keep ▸ Khám phá
┌ Bộ lọc ────────┐ ┌ Kết quả: ‹totalElements› sự kiện cho "‹q›" ────────────┐
│ Tìm: [‹q›____] │ │ [thẻ][thẻ][thẻ]                                        │
│ Danh mục       │ │ [thẻ][thẻ][thẻ]                                        │
│ (o) Tất cả     │ │                                                        │
│ (o) Âm nhạc …  │ │  « Trước   Trang ‹page+1› / ‹totalPages›   Sau »       │
│ ( Xóa bộ lọc ) │ └────────────────────────────────────────────────────────┘
└────────────────┘
```
Mobile: nút `( Bộ lọc (‹n›) )` mở drawer; kết quả 1 cột; phân trang bằng nút "Tải thêm" (giữ vị trí cuộn khi quay lại; query giữ trong URL `?q&category&page`).

| Trạng thái | Hiển thị |
|---|---|
| S-LOAD | skeleton lưới; điều khiển lọc vẫn dùng được |
| Trống do tìm | "Không có sự kiện khớp “‹q›”. Thử từ khóa khác hoặc ( Xóa bộ lọc )." |
| Trống toàn bộ | như PUB-01 |
| `q` > 100 ký tự (400) | lỗi tại ô tìm: "Từ khóa tối đa 100 ký tự." |
| S-ERR / S-OFF | như PUB-01 |

Dữ liệu: `GET /api/event?q&category&page&size` ✅. Phạm vi tìm ghi trên nhãn ô: "Tìm theo tên hoặc địa điểm" (không tìm mô tả). A11y: kết quả cập nhật thông báo `aria-live="polite"` "‹n› kết quả"; chip lọc đang bật có chữ "đang chọn", không chỉ màu.

## PUB-03 — Chi tiết sự kiện + chọn vé `/events/:eventId` ✅/🟡 (REDESIGN luồng chọn vé)

**Mục đích:** hiểu sự kiện, chọn loại vé và số lượng, thấy tổng tiền trước khi giữ chỗ. Một hành động chính: [ Giữ vé ].

Desktop
```
Khám phá › ‹name›
┌───────────────────────────────────────────┐ ┌ Chọn vé ────────────────────┐
│ ▓▓▓ ‹bannerUrl› ▓▓▓                        │ │ ‹ticketType.name›           │
│ ‹name›                       [‹StatusLabel›]│ │ ‹priceCents› ₫  · còn ‹remaining›│
│ ‹startsAt›–‹endsAt› · ‹venue› · ‹category› │ │ Số lượng [−] ‹n› [+]  (1–10) │
│ Giới thiệu: ‹description›                  │ │ ── (lặp mỗi loại vé) ──     │
│ (không tab "Chương trình" — GAP-10)        │ │ Mã giảm giá [_____] (Áp dụng)│
│                                            │ │ Tạm tính ‹grossCents›       │
│                                            │ │ Giảm   −‹discountCents›     │
│                                            │ │ Tổng   ‹totalCents›         │
│                                            │ │ [ Giữ vé ]  (sticky)        │
│                                            │ │ Giữ chỗ trong ‹…› phút*     │
└───────────────────────────────────────────┘ └─────────────────────────────┘
```
\* thời hạn giữ chỗ chỉ biết sau khi giữ (`reservationExpiresAt`); **không** nêu số phút trước đó {Q-W4}.

Mobile 360px: ảnh → tên/thời gian/địa điểm → mô tả (thu gọn "Xem thêm") → danh sách loại vé dạng thẻ → **thanh dính đáy** `Tổng ‹totalCents› ₫  [ Giữ vé ]`.
```
┌─────────────────────────┐
│ ‹ Khám phá              │
│ ▓ banner                │
│ ‹name› [✓ Đang mở bán]  │
│ ‹startsAt› · ‹venue›    │
│ ▸ Giới thiệu            │
│ ┌ ‹ticketType.name› ────┐│
│ │ ‹price› ₫ · còn ‹n›   ││
│ │ [−] 1 [+]             ││
│ └───────────────────────┘│
│ Mã giảm giá [___](Áp dụng)│
├─────────────────────────┤
│ Tổng 500.000 ₫ [Giữ vé] │ ← sticky
└─────────────────────────┘
```

Trạng thái của vùng chọn vé và các điều kiện:

| Trạng thái | Hiển thị / hành vi |
|---|---|
| S-LOAD | skeleton cho banner + khối vé |
| Loại vé `remaining = 0` | thẻ "Hết vé" (✕ chữ) + ( Vào danh sách chờ ) → cần đăng nhập + email xác minh (S-VER); `409` nếu đã còn vé/đã ở hàng chờ/quá 5 hàng đợi → hiện `message` |
| Ngoài lịch bán (409) | "Chưa mở bán — mở lúc ‹salesStartAt›" / "Đã ngừng bán"; nút vô hiệu hóa kèm lý do |
| Chưa đăng nhập | [ Giữ vé ] → chuyển `/login?from=…` giữ lựa chọn số lượng (không mất) |
| S-VER | cổng xác minh trước khi `POST reservations` (403 từ server cũng vào cổng) |
| Mã giảm giá sai | lỗi tại ô mã, phân nhánh theo `code = COUPON_INVALID` (đã có trong mã, **chưa trên Dev** — WP-BE-01); hiển thị `message` server; tổng tiền giữ như chưa áp mã |
| 429 giữ quá nhiều vé | "Bạn đang giữ quá nhiều vé chưa thanh toán. Hoàn tất hoặc hủy bớt rồi thử lại." (S-429 variant, không đếm ngược nếu không có `Retry-After`) |
| Sự kiện không tồn tại/đã kết thúc/hủy/nháp | S-404 (backend trả 404 chung) kèm ( Khám phá sự kiện khác ) |
| S-OFF | không cho giữ vé; "Cần kết nối mạng để giữ vé." |
| Sự kiện đã hủy (người quản lý xem) | không áp dụng ở Public |

| Dữ liệu | API / trường |
|---|---|
| Sự kiện | `GET /api/event/{id}`: `eventId,name,venue,description,bannerUrl,startsAt,endsAt,status,category,salesStartAt,salesEndAt` (`createdAt,cancelledAt,cancelReason` không hiển thị công khai) |
| Loại vé | `GET /api/event/{id}/ticket-types`: `ticketTypeId,name,priceCents,quota,remaining,validFrom,validUntil,maxEntries,bundleSize` |
| Báo giá | `GET /api/ticket-types/{id}/quote?quantity&coupon` → `unitPriceCents,ticketCount,grossCents,discountCents,totalCents,couponCode` (chỉ đọc, debounce) |
| Giữ vé | `POST /api/ticket-types/{id}/reservations` `{quantity 1..10, holderName, holderEmail, couponCode?}` → `reservationId,totalCents,discountCents,tickets[].reservationExpiresAt` → chuyển CUS-07 |
| Ghi lượt xem | `POST /api/event/{id}/views` — **không** gửi `viewId` đến khi B11 triển khai |
| `bundleSize` / `maxEntries` | hiển thị "Gói ‹bundleSize› vé" / "Vào tối đa ‹maxEntries› lần" **chỉ khi > 1** |
| Ban tổ chức / đơn vị | **{W-GAP-03}** response không có tên organizer → không hiển thị |
| Chương trình/lịch trình | **{GAP-10}** `programDetails` không tồn tại → không có tab |
| Số vé còn lại hiển thị | `remaining` (đã trừ vé đang giữ) |

A11y: bộ chọn số lượng là `input type=number` + nút −/+ có `aria-label`; thông báo cập nhật tổng tiền `aria-live="polite"`; trạng thái còn/hết vé bằng chữ ("Còn 5 vé"/"Hết vé"), không chỉ màu; nút dính đáy không che nội dung cuối (padding); `holderName/holderEmail` hiện ở bước sau (trong CUS-07 hoặc modal) với nhãn rõ và `autocomplete`.

> **Quyết định cần xác nhận (Q-W5):** form `holderName/holderEmail` đặt ngay trên PUB-03 (nhanh) hay ở bước đầu CUS-07 (checkout, đã đăng nhập)? Wireframe đề xuất **điền sẵn từ `GET /api/user/me`** (`fullName`, `email`) và cho sửa trước khi bấm [ Giữ vé ] trong một modal tóm tắt ngắn.

## PUB-04 — Chính sách vé & hoàn tiền `/policies/tickets` ⚠ (NEW)

Mục đích: nêu quy tắc chuyển nhượng, hủy, hoàn tiền. **Nội dung chờ BA** (GAP-08: mốc 24h, ai khởi xướng hoàn tiền).
```
Chính sách vé và hoàn tiền
 ▸ Chuyển nhượng vé  (tối đa 2 lần; vé cũ vô hiệu ngay; vé mới)   ← đã có trong mã
 ▸ Giữ chỗ và hết hạn  {thời hạn: lấy từ reservationExpiresAt khi đã giữ — không ghi số cố định}
 ▸ Hoàn tiền  [Nội dung chờ BA]  ← hiển thị nhãn này khi chưa duyệt, không bịa mốc 24h
 ▸ Thanh toán thử nghiệm: hệ thống hiện chạy thanh toán mô phỏng (MOCK/FREE), không thu tiền thật.
```
Trạng thái: tĩnh (không S-LOAD/ERR); chưa duyệt → khối "Nội dung chờ BA" thay vì câu hỏi–đáp. A11y: dùng `details/summary` hoặc heading phân cấp; không ẩn nội dung bắt buộc sau tab.

## AUTH-01 Đăng nhập `/login` ✅ · AUTH-02 Đăng ký `/register` ✅ · AUTH-03 Quên mật khẩu ✅ · AUTH-04 Đặt lại mật khẩu ✅ 🔒 · AUTH-05 Xác minh email ✅ 🔒

AuthShell: logo Gate-Keep (về `/`), thẻ biểu mẫu, liên kết chéo. `h1` là hành động.

```
Desktop / Mobile (cùng một cột, thẻ rộng tối đa 420px)
        Gate-Keep
 ┌──────────────────────────────┐
 │ Đăng nhập                    │
 │ Email      [______________]  │
 │ Mật khẩu   [______________] 👁│  ← nút "Hiện mật khẩu" có nhãn chữ
 │ (!) ‹lỗi tại đây›            │  ← role="alert"
 │ [ Đăng nhập ]                │
 │ Quên mật khẩu?  ·  Tạo tài khoản│
 └──────────────────────────────┘
```
| Màn | Trường gửi | Lỗi cần xử lý (hiện tại chỗ) |
|---|---|---|
| AUTH-01 | `email, password` → `POST /api/user/login` → `accessToken, refreshToken, expiresIn, refreshExpiresIn` | 401 "Email hoặc mật khẩu không đúng." · **423** "Tài khoản đã bị khóa. Đặt lại mật khẩu hoặc liên hệ quản trị." · 429 `Retry-After` (S-429) · S-OFF |
| AUTH-02 | `email, password(≥8), fullName` → `POST /api/user/register` (`UserResponse`) | 409 "Email đã được đăng ký." · 400 theo trường · 429. Sau thành công: "Chúng tôi đã gửi email xác minh tới ‹email›." + ( Đến trang chủ ) |
| AUTH-03 | `email` → `POST …/password/forgot` | **luôn 204** → luôn hiện "Nếu email tồn tại, chúng tôi đã gửi hướng dẫn." (không lộ tài khoản) · 429 |
| AUTH-04 | `token` (từ URL), `newPassword(≥8)` → `POST …/password/reset` | 400 "Liên kết không hợp lệ hoặc đã hết hạn." + ( Yêu cầu liên kết mới ). Thành công mở khóa tài khoản nếu đang `LOCKED` (chỉ nêu khi biết) |
| AUTH-05 | `token` từ URL → `POST …/email/verify` (tự gọi một lần khi mở) | thành công "Email đã được xác minh." ( Tiếp tục ); 400 "Liên kết không hợp lệ hoặc đã hết hạn." + ( Gửi lại ) nếu đã đăng nhập |

Trạng thái chung: S-LOAD = nút "Đang xử lý…" vô hiệu hóa (không khóa trang); S-OFF = banner + vô hiệu nút; S-5XX = lỗi trên form. **Token trong URL**: xóa khỏi thanh địa chỉ sau khi đọc (`history.replace`) — không ghi log. A11y: `label` thật cho từng trường, `autocomplete` (`username`, `current-password`, `new-password`, `name`), lỗi gắn `aria-describedby` và tập trung vào ô lỗi đầu; quy tắc mật khẩu hiện trước khi nhập ("Ít nhất 8 ký tự"); không phân biệt lỗi email/mật khẩu quá mức (không lộ tài khoản).

## AUTH-06 — Cổng "cần xác minh email" (nội tuyến, `VerifyEmailGate`) ✅ (NEW)

Hiện khi `GET /api/user/me.emailVerified = false` (hoặc `403` khi giữ chỗ/waitlist/payment).
```
┌ (i) Cần xác minh email ─────────────────────────────────────────┐
│ Bạn cần xác minh ‹email› trước khi giữ vé hoặc vào danh sách chờ.│
│ ( Gửi lại email xác minh )   Đã xác minh? ( Tôi đã xác minh )   │
└─────────────────────────────────────────────────────────────────┘
```
Dữ liệu: `GET /api/user/me` → `emailVerified, email`; `POST /api/user/email/verify/resend` (204; S-429 đếm ngược). "Tôi đã xác minh" gọi lại `GET /api/user/me` (và refresh token vì `email_verified` nằm trong claims → `POST /api/user/refresh`). Mobile: banner đầy chiều rộng phía trên hành động bị chặn. A11y: `role="status"`; sau gửi lại thông báo "Đã gửi lại email" (live region).

## AUTH-07 — Hết phiên (`SessionExpiredGate`) ✅ (NEW)

Khi `401` và `POST /api/user/refresh` thất bại: modal không đóng được bằng nền, giữ ngữ cảnh.
```
┌ Phiên đã hết hạn ──────────────────────┐
│ Đăng nhập lại để tiếp tục. Dữ liệu bạn │
│ đang nhập được giữ lại trong trang này.│
│ [ Đăng nhập lại ]   ( Về trang chủ )   │
└────────────────────────────────────────┘
```
Chỉ cam kết "giữ dữ liệu" cho form thực sự được lưu cục bộ (quyết định triển khai; nếu không, bỏ câu đó). Không lưu mật khẩu/token trong state hiển thị. A11y: focus vào tiêu đề, bẫy focus.

## SYS-01 — 404 theo shell `*` · SYS-02/03/04

```
Gate-Keep (header theo shell hiện tại)
 Không tìm thấy trang này
 Địa chỉ có thể sai hoặc nội dung đã được gỡ.
 [ Về trang chủ ]   ( Khám phá sự kiện )
```
SYS-02 (403 nội tuyến): xem S-403. SYS-03 (error boundary): "Đã xảy ra lỗi ngoài ý muốn." + ( Tải lại trang ) + ( Về trang chủ ) + mã tham chiếu nếu có. SYS-04: `OfflineBanner` S-OFF. A11y: `h1` mô tả lỗi; focus chuyển vào `h1` khi điều hướng tới trang lỗi.
