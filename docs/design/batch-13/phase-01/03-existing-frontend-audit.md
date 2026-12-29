# 03 — Kiểm toán frontend hiện tại

Phạm vi: `frontend/src` tại HEAD `00d9bd7` (+ sửa nhẹ `MyTickets.jsx`). **Không xóa hoặc viết lại mã.** Phân loại **KEEP / IMPROVE / REDESIGN / REMOVE / MISSING** là *đề xuất cho các phase sau*, chưa phải quyết định.

**Giới hạn bằng chứng.** Chưa chạy ứng dụng, chưa chụp màn hình, chưa đo tương phản/độ trễ. Mọi nhận định về giao diện là suy ra từ mã (`[CODE-FE]`). Cái gì cần chạy thật được đánh `[CHƯA XÁC MINH]`. Tài liệu `docs/design/ux-01/` (HEAD cũ `01ad01f`) chỉ được dùng để đối chiếu; mục 9 liệt kê chỗ đã lỗi thời.

## 1. Kiến trúc hiện tại (tóm tắt)

| Hạng mục | Hiện trạng | Nguồn |
|---|---|---|
| Stack | React 19, Vite 8, Tailwind 4, react-router 7, axios, `jsqr`, `qrcode` | `package.json` |
| Quy mô | ≈ 8.800 dòng trong `src` (≈ 6.700 dòng `.jsx`/`.css`); **20 page component**, 30 thẻ `<Route>` (25 hoạt động + 5 chỉ ở DEV `/…/preview`) | đếm trực tiếp |
| Shell/Layout | **Không có shell dùng chung.** `App.jsx` chỉ render `<main><AppRoutes/></main>`; từng trang tự gọi `<Header/>` và `<Footer/>`. Chỉ có `AdminLayout` cho 3 trang quản trị | `App.jsx`, các page |
| Style | Ba hệ cùng tồn tại: Tailwind inline (public/customer), CSS theo trang (`event-management.css`, `admin-*.css`, `manage-events.css`, `checkin.css`, `event-fields.css`) và `index.css` chỉ có `@import "tailwindcss"`. **Không có design token**; màu chủ đạo `#4353ff` viết cứng, kèm `#3b49df`, `indigo-600` | grep |
| Tái sử dụng | `components/` chỉ có `common/Loading*`, `events/{BannerUpload,EventImage}`, `layout/{Header,Footer,AdminLayout}`, `tickets/TicketQr`. Bộ `Dialog/Field/Table/Badge/Icon` nằm trong `pages/EventManagementPage/managementUi.jsx` và bị `AdminLayout`, `AdminDevices`, `AdminUsers` nhập chéo từ `pages/` | import |
| State | `AuthContext` (user + token); mỗi trang tự quản state bằng `useState/useEffect`; `useResource` chỉ dùng trong Event Management. Không có thư viện cache/query | `contexts/`, pages |
| Phiên | `access_token`, `refresh_token`, `user` trong `localStorage`; refresh một lần qua `refreshPromise`, có epoch chống ghi đè phiên mới; thông báo đăng xuất qua `sessionStorage('logout_notice')` | `axiosClient.js` |
| Khóa thiết bị | Khóa legacy trong `localStorage` bị **xóa** (`purgeLegacyStoredKey`); `checkinStore.js` dùng IndexedDB `eventhub-checkin`. Nơi giữ khóa thô hiện tại `[CHƯA XÁC MINH]` | `checkinService.js`, `checkinStore.js` |
| Offline | `src/offline/` (authority, queue, syncCore, trustBundle, clockPolicy, tabGuard, pinning…) + `checkinPwa.js`, `checkin.webmanifest` | `src/offline/` |
| Test | 54 file trong `tests/`, **21 file `playwright.*.mjs`** theo từng batch; `test:unit` chạy 12 file node:test | `package.json` |
| Thương hiệu | Tên **EventHub** (Header, Footer) · **EventPass App** (mockup Landing) · gói `ret-fe` · dự án "Reliable Event Ticketing" · `index.html` có `lang="en"` cho nội dung tiếng Việt | `Header.jsx`, `LandingPage.jsx`, `index.html` |

## 2. Kiểm kê route

| # | Route | Trang | Bảo vệ | Không gian | Ghi chú |
|---|---|---|---|---|---|
| 1 | `/` | LandingPage | — | Public | Marketing; xem F-01..F-04 |
| 2 | `/home` | Home | — | Public | Catalog (tìm/lọc/phân trang qua URL) |
| 3 | `/event/:eventId`, `/events/:eventId` | EventDetail | — | Public | Hai route trùng; thẻ sự kiện trỏ `/event/` |
| 4 | `/login`, `/register`, `/forgot-password`, `/reset-password`, `/verify-email` | Login, Register, ForgotPassword, ResetPassword, VerifyEmail | — | Auth | `/reset-password` & `/verify-email` là **hợp đồng** với email identity |
| 5 | `/checkout/:id` | Checkout | `PrivateRoute` | Customer | `:id` = reservationId; **hợp đồng** với email waitlist |
| 6 | `/payment-gateway` | PaymentGateway | `PrivateRoute` | Customer | Trang đệm trước khi chuyển sang VNPay; mất state nếu tải lại (đọc `location.state`) |
| 7 | `/payment-result`, `/payment/result` | PaymentResult | — | Customer | **Hợp đồng** với return URL VNPay; không bảo vệ nhưng gọi API cần JWT |
| 8 | `/my-tickets` | MyTickets | **Không** | Customer | Không `PrivateRoute` — tự xử lý khi chưa đăng nhập (xem F-12) |
| 9 | `/profile` | Profile | `PrivateRoute` | Customer | Xem hồ sơ, xác minh email, đăng xuất. BA không có "sửa hồ sơ" |
| 10 | `/manage` | ManageEvents | ADMIN, ORGANIZER | Organizer | Danh sách sự kiện, tạo/sửa/hủy trong cùng trang |
| 11 | `/manage/events/:eventId` | EventManagement | ADMIN, ORGANIZER | Organizer | 8 tab: Tổng quan, Loại vé, Mã giảm giá, Khách mời, Thiết bị, Danh sách vé, Trực tiếp, Báo cáo (`?tab=`) |
| 12 | `/manage/events/:eventId/admissions` | AdmissionHistory | ADMIN, ORGANIZER | Organizer | Lịch sử soát vé, bảng thô, style inline |
| 13 | `/admin` → `/admin/users`, `/admin/devices`, `/admin/payments` | AdminUsers, AdminDevices, AdminPayments | ADMIN (devices: **ADMIN + ORGANIZER**) | Admin | Organizer vào `/admin/devices` thấy khung "Quản trị hệ thống" |
| 14 | `/checkin`, `/scanner` | Checkin | **Không** (khóa thiết bị) | Check-in | Hai route trỏ cùng trang |
| 15 | `*` | 404 inline | — | — | |
| DEV | `/manage/preview`, `/manage/preview/events/:id`, `/admin/{users,devices,payments}/preview` | Bản xem thử với **dữ liệu minh họa** | `import.meta.env.DEV` | — | Không phải tính năng; xem F-14 |

Tổng: không có route cho: audit, trạng thái email/thông báo, chỉ định authority offline, danh sách đơn đặt chỗ, chi tiết vé riêng (`/tickets/:id`), trang vé công khai cho người nhận.

## 3. Kiểm kê component dùng chung

| Component | Vị trí | Dùng bởi | Đánh giá |
|---|---|---|---|
| Header | `components/layout/Header.jsx` | Hầu hết trang | **REDESIGN** — một thanh điều hướng cho mọi role/không gian; "Soát vé" luôn hiện kể cả khách; "Quản lý sự kiện" cho ADMIN lẫn ORGANIZER; nút tìm kiếm chỉ hoạt động ở `/manage` (các nơi khác `onSearch` không truyền → nút vô hiệu); đăng nhập/đăng ký là liên kết nhỏ |
| Footer | `components/layout/Footer.jsx` | Hầu hết trang | **IMPROVE** — chỉ một dòng bản quyền "© 2026 EventHub… All rights reserved" |
| AdminLayout | `components/layout/AdminLayout.jsx` | 3 trang admin | **REDESIGN** — thiếu mục audit; liên kết "Về chúng tôi" trỏ `/#features` (trang Landing) |
| managementUi (`Dialog`, `Field`, `Table`, `Badge`, `Icon`, `Panel`, `Stat`, `Message`, `ResourceState`, `ActionForm`) | `pages/EventManagementPage/managementUi.jsx` | Event mgmt, Admin | **KEEP ý tưởng, di chuyển** — là bản UI kit "thực tế" đã có; nhập chéo từ `pages/` là mùi kiến trúc |
| EventImage / BannerUpload / TicketQr | `components/` | Catalog, Detail, Tickets | **KEEP** — có xử lý lỗi ảnh, kích thước |
| Loading / LoadingOverlay / LoadingSpinner | `components/common/` | Header, trang | **IMPROVE** — một số trang dùng chuỗi "Đang tải…" trần thay cho component |
| Cổng hộp thoại | `window.confirm` ×3 (`Checkout` hủy giữ chỗ; `MyTickets` rời waitlist, từ chối offer) | | **REDESIGN** — không thể tạo kiểu, không nhất quán với `Dialog` có sẵn |

## 4. Kiểm kê trang — phân loại

Thang: **KEEP** giữ nguyên (chỉ gắn vào shell mới) · **IMPROVE** giữ logic, nâng cấp bố cục/nội dung · **REDESIGN** thiết kế lại trải nghiệm · **REMOVE** bỏ · **MISSING** chưa tồn tại.

| Trang | Điểm mạnh `[CODE-FE]` | Vấn đề chính | Phân loại |
|---|---|---|---|
| **LandingPage** | Có mô tả giá trị | **Số liệu bịa**: "10,000+ người tham dự tin tưởng", "500+ sự kiện", "99.9% check-in chuẩn xác", "< 0.3s" — trong khi BA cấm bịa số liệu; nút chính "Khám phá sự kiện" **không có handler/liên kết**; mockup điện thoại mô phỏng quét QR bằng `setTimeout` với "Summer Wave Fest" và "EventPass App" (tên khác thương hiệu); dữ liệu sự kiện hardcode; không có phần sự kiện thật; không có thông tin cho organizer | **REDESIGN** (và REMOVE số liệu giả) |
| **Home** | URL là nguồn sự thật cho `q/category/page/size`; xử lý loading/lỗi/trống/phân trang; phân trang quá cuối; `aria-pressed` cho lọc | Hero cố định chiếm không gian trước danh sách; thẻ sự kiện **không có giá/còn vé** (API danh sách không trả); emoji 📍🗓 làm biểu tượng; `Caveat` chữ viết tay trang trí "Good Vibes Only" | **IMPROVE** |
| **EventCard** | Thẻ có `article`, link phủ toàn thẻ, `<time>`, nhãn trạng thái bán | Thiếu giá/trạng thái còn vé; ảnh `aria-hidden` + `tabIndex=-1` trùng với link tên (tốt) | **KEEP/IMPROVE** |
| **EventDetail** (648 dòng) | Báo giá từ server (`/quote`) mới cho phép mua; kiểm tra tổng báo giá hợp lệ; khóa double-submit; chuyển waitlist khi `remaining < cần`; thông điệp lỗi coupon/429/403 tiếng Việt; ghi lượt xem | (a) Tab **"Nội dung chương trình"** đọc `event.programDetails` — **trường này không tồn tại ở backend** (`grep` backend không có) ⇒ luôn hiện "Chương trình đang được cập nhật"; (b) tab **"Điều khoản"** hardcode "Vé đã mua không hỗ trợ hoàn tiền hoặc hủy" — **mâu thuẫn BRule-024** (hoàn tiền tự nguyện 24h) `[CHƯA XÁC MINH]`; (c) form đặt vé trộn tên/email người nhận với chọn vé; (d) không nêu rõ trần 10 vé/TTL 10 phút trước khi giữ; (e) `recordView` không gửi `viewId` (B11-D07) | **REDESIGN** (luồng chọn vé) + sửa nội dung |
| **Checkout** | Đồng hồ theo `serverTime` bù lệch; resync khi tab hiện lại và mỗi 60s; tự tải lại khi hết giờ; chọn phương thức theo `/capabilities`; phân biệt PENDING/FAILED/COMPLETED; hủy giữ chỗ chỉ khi `canCancel`; chống double-submit | `window.confirm` để hủy; chuỗi trạng thái vé thô ("RESERVED") hiện ra người dùng; bố cục dài | **IMPROVE** (giữ logic an toàn) |
| **PaymentGateway** | Trang đệm minh bạch trước redirect; cảnh báo thiếu txn | Mất state khi tải lại (`location.state`) → "Không tìm thấy giao dịch"; không có hướng quay lại đơn | **IMPROVE** |
| **PaymentResult** | **Mẫu tốt**: gọi `sync`, poll tối đa 10 lần/1,5s, dùng `statusDetail`, phân biệt "đã thu, chờ phát hành", có gửi lại vé | Không có phương án khi quá 10 lần poll ngoài thông điệp; không gắn vào shell | **KEEP + IMPROVE** |
| **MyTickets** (741 dòng) | Phân trang lấy hết (`size=200`), nhóm vé theo đơn, chuyển nhượng với thông báo lỗi chi tiết, hạn chuyển, hàng chờ waitlist | **N+1**: gọi `GET /api/event/{id}` cho mỗi sự kiện duy nhất để lấy tên/địa điểm/ảnh (vé thiếu `eventName` — GAP-03); **ảnh dự phòng hotlink Unsplash** cho vé thiếu ảnh; trộn hai chủ đề (vé và waitlist) trong một trang 741 dòng; không có trang chi tiết vé; `window.confirm` ×2; route không bảo vệ | **REDESIGN** |
| **Profile** | Hiển thị thông tin, xác minh email có gửi lại, đăng xuất | Rất ít hành động; không có liên kết rõ tới vé/đơn | **IMPROVE** |
| **Login / Register / Forgot / Reset / Verify** | Có form cơ bản, `label` ở Login/Register/Reset | `VerifyEmail` và `PaymentGateway` **không có** thuộc tính ARIA/role nào; Forgot/Reset ít liên kết lỗi (`aria-describedby`) `[CHƯA XÁC MINH]`; Login/Register 330+ dòng tự xử lý | **IMPROVE** |
| **ManageEvents** | Tìm/lọc/phân trang phía server; số liệu bán cho từng thẻ; tạo/sửa/hủy có lý do; tải ảnh | Có **dữ liệu minh họa** `previewEvents` trong cùng tệp (DEV); gọi `ticketTypes` cho từng sự kiện để tính tồn (`stats` N+1) `[CHƯA XÁC MINH]`; form tạo và danh sách chung trang | **IMPROVE/REDESIGN** |
| **EventManagement** (8 tab) | `workspace` yêu cầu `report` bảo vệ trước khi hiển thị; biểu đồ bán; có CSV; khóa form sau khi hủy | 8 tab ngang trên mobile; thiếu: chỉ định authority offline, trạng thái email, check-in analytics; **Khách mời** không gửi `Idempotency-Key` (backend hỗ trợ) → bấm đúp có thể phát hai lần `[CHƯA XÁC MINH]` | **REDESIGN** (cấu trúc) |
| **AdmissionHistory** | Bộ lọc, phân trang, không lộ QR | Style inline, bảng thô, thiếu empty/permission state chi tiết | **IMPROVE** |
| **Checkin** | Hai lớp kết quả: máy chủ (ACCEPTED…) và **tạm thời** (`data-authoritative="false"`), trạng thái `UNRESOLVED/CONFLICT`, nhiều chế độ nhập (camera, HID, nhập tay), `aria-live` | Nhập **JWK + vân tay SHA-256** thủ công cho offline (nặng với nhân viên); khóa thiết bị dạng chuỗi dài; khung vẫn dùng chung Header với điều hướng tài khoản; chưa xác minh mật độ thông tin trên điện thoại | **REDESIGN** (giữ mô hình an toàn) |
| **AdminUsers** | Đọc quyền hiện tại trước khi PATCH, kiểm tra kết quả khớp mong đợi, có dialog xác nhận | Chỉ cấp/thu ORGANIZER; không phân trang/lọc nâng cao `[CHƯA XÁC MINH]` | **KEEP/IMPROVE** |
| **AdminDevices** | Khóa API hiện **một lần**, nút sao chép; xác nhận thu hồi; tiêu đề đổi theo ADMIN/ORGANIZER | Organizer thấy shell "Quản trị hệ thống"; không có chỉ định authority | **IMPROVE** |
| **AdminPayments** | Bộ lọc, hồ sơ tài chính, ack/disposition, nhập lý do bắt buộc, bảng có `caption`, ~20 `label` — trang có trợ năng tốt nhất | Thuật ngữ nội bộ; chưa có tóm tắt/ưu tiên theo hạn SLA `[CHƯA XÁC MINH]` | **KEEP/IMPROVE** |
| **Audit Center** | — | Chưa có | **MISSING** |
| **Notification (trạng thái email)** | — | Chưa có | **MISSING** |
| **Offline authority designation** | — | Chưa có | **MISSING** |
| **Đơn đặt chỗ của tôi** | — | Không có API | **MISSING (chờ API)** |
| **Trang chi tiết vé** | — | Chi tiết vé nằm trong `MyTickets`; không có URL riêng | **MISSING** |

## 5. Phát hiện chi tiết

Mã F-xx dùng để tham chiếu từ `06`. Mức độ: **H** (cao), **M** (trung bình), **L** (thấp).

### 5.1 Dữ liệu giả, nội dung bịa và chức năng thiếu API

| ID | Mức | Phát hiện | Bằng chứng |
|---|---|---|---|
| F-01 | **H** | Landing có số liệu uy tín bịa ("10,000+", "500+", "99.9%", "< 0.3s") | `LandingPage.jsx` mảng `stats` |
| F-02 | M | Landing mô phỏng quét QR với sự kiện giả, tên app khác thương hiệu; người xem có thể tưởng là sản phẩm thật | `LandingPage.jsx` `handleSimulateScan` |
| F-03 | M | Nút chính "Khám phá sự kiện" trên Landing không điều hướng | `LandingPage.jsx` dòng nút (không `onClick`/`Link`) |
| F-04 | M | `EventDetail` tab "Nội dung chương trình" phụ thuộc trường backend không tồn tại ⇒ luôn rỗng | `EventDetail.jsx` + tìm `programDetails` ở backend (0 kết quả) |
| F-05 | **H** | Tab "Điều khoản" khẳng định "không hỗ trợ hoàn tiền hoặc hủy" — có thể trái với chính sách (24h tự nguyện, hủy sự kiện) | `EventDetail.jsx` vs `BRule-024`, `PD-03` |
| F-06 | M | Ảnh dự phòng Unsplash được hotlink khi vé thiếu ảnh sự kiện (phụ thuộc bên ngoài, gây nhầm là ảnh thật của sự kiện) | `MyTickets.jsx` dòng gán `bannerUrl` |
| F-07 | M | Dữ liệu minh họa (`previewEvents`, `previewUsers`, `previewService`) nằm trong bundle nguồn của trang thật; chỉ route DEV mới dùng nhưng trộn mã mô phỏng với mã sản phẩm | `ManageEvents.jsx`, `AdminUsers.jsx`, `previewService.js` |
| F-08 | M | Header: nút tìm kiếm là no-op ở mọi trang trừ `/manage` | `Header.jsx` (`onSearch`) |
| F-09 | L | `AdminLayout` liên kết "Về chúng tôi" trỏ Landing — trang có số liệu giả | `AdminLayout.jsx` |
| F-10 | M | Thẻ sự kiện không có giá/còn vé → buộc người dùng mở từng trang. Không phải bug mà là **giới hạn API** (danh sách không trả giá) | `EventCard.jsx`; `docs/api/ticketing-platform.md` |

### 5.2 Điều hướng và kiến trúc thông tin

| ID | Mức | Phát hiện |
|---|---|---|
| F-11 | **H** | Một thanh điều hướng cho cả năm không gian; vai trò khác nhau thấy các mục gần giống nhau ("Quản lý sự kiện", "Quản trị hệ thống", "Vé của tôi", "Soát vé") |
| F-12 | **H** | `/my-tickets` không bọc `PrivateRoute`; chưa đăng nhập thì trang tự xử lý — không có luồng "đăng nhập rồi quay lại" thống nhất như các trang khác |
| F-13 | M | Mục "Soát vé" luôn hiện cho khách và tài khoản, nhưng người dùng đúng là *thiết bị có khóa* |
| F-14 | M | `/admin/devices` mở cho ORGANIZER nhưng dùng khung "Quản trị hệ thống" với liên kết tới trang người dùng/giao dịch mà Organizer không được vào (suy ra từ route + layout) `[CHƯA XÁC MINH]` |
| F-15 | M | Hai route `/event/:id` và `/events/:id`; hai route `/payment-result` và `/payment/result` — cần chốt chuẩn nhưng **giữ alias** vì là hợp đồng email/VNPay |
| F-16 | M | Không có breadcrumb/điều hướng quay về nhất quán; Checkout có breadcrumb thủ công, Admin có breadcrumb riêng |
| F-17 | L | `/admin` chỉ là redirect; không có trang tổng quan Admin (và API tổng hợp liên sự kiện chưa có) |

### 5.3 Trợ năng và responsive

| ID | Mức | Phát hiện | Bằng chứng |
|---|---|---|---|
| F-18 | **H** | `<html lang="en">` trong khi nội dung tiếng Việt — ảnh hưởng đọc màn hình, ngắt từ, gợi ý dịch | `index.html:2` |
| F-19 | M | Cỡ chữ nhỏ cứng `text-[9px|10px|11px]` xuất hiện ở **49 dòng** | grep |
| F-20 | M | `outline-none` ở 18 chỗ; một số có `focus-visible:ring` (Home), một số không `[CHƯA XÁC MINH]` từng chỗ | grep |
| F-21 | M | Trang auth (Forgot/Verify) và PaymentGateway không có ARIA/`role`; Landing 0 ARIA | đếm `aria-*|role=` |
| F-22 | M | `window.confirm` ×3 — không thể tạo kiểu/dịch và không thể điều khiển focus | grep |
| F-23 | M | Dùng emoji (📍🗓) và ký tự (▣ ⌗ ▤ ×) làm biểu tượng; không có hệ icon thống nhất | `EventCard.jsx`, `Checkin.jsx` |
| F-24 | M | 8 tab ngang trong Event Management; Header mobile là thanh cuộn ngang | `EventManagement.jsx`, `Header.jsx` |
| F-25 | — | Khả năng responsive thực tế, tương phản màu, kích thước vùng chạm: **chưa đo** | `[CHƯA XÁC MINH]` |

### 5.4 Trạng thái nghiệp vụ chưa được xử lý hoặc xử lý chưa đủ

| ID | Mức | Phát hiện |
|---|---|---|
| F-26 | **H** | Không có giao diện **chỉ định authority offline** — nhưng Check-in offline phụ thuộc nó (PD-04) |
| F-27 | M | Không có giao diện trạng thái giao email của sự kiện (`GET …/notifications`) |
| F-28 | M | Không dùng `GET /api/checkin/events/{id}/analytics` (B11) — tab "Trực tiếp" chỉ dùng `stats` + `timeline` |
| F-29 | **H** | Không có giao diện **Audit** (B12) dù API tồn tại |
| F-30 | M | Phát vé mời không đặt `Idempotency-Key` dù API hỗ trợ (cùng key+nội dung ⇒ trả lại vé cũ không tốn quota) |
| F-31 | M | Người mua không tìm lại được đơn đang giữ chưa thanh toán (không có "đơn của tôi") |
| F-32 | M | Kết quả "người dùng vẫn mua được khi hết hạn phiên/quyền đổi" chỉ xử lý rải rác (401 → login ở EventDetail; Checkout hiển thị lỗi tải) — không có mẫu "phiên hết hạn" thống nhất |
| F-33 | L | Hiện chuỗi trạng thái kỹ thuật cho người dùng (ví dụ `RESERVED` trong Checkout) |

### 5.5 Điều đáng giữ (an toàn nghiệp vụ đã làm tốt)

| ID | Mẫu | Ở đâu |
|---|---|---|
| K-01 | Chỉ cho mua khi có báo giá server hợp lệ; tổng = gross − discount | `EventDetail` |
| K-02 | Đồng hồ giữ chỗ theo `serverTime`, resync, tự tải lại khi hết | `Checkout` |
| K-03 | Phương thức thanh toán do server quyết định (`/capabilities`) | `Checkout` |
| K-04 | Không coi redirect là thành công; `sync` + poll + `statusDetail` | `PaymentResult` |
| K-05 | Hai lớp kết quả check-in; `data-authoritative="false"` cho tạm thời | `Checkin` |
| K-06 | Khóa thiết bị hiện một lần; xác nhận thu hồi | `AdminDevices` |
| K-07 | Đọc lại quyền trước khi PATCH, kiểm tra phản hồi khớp | `AdminUsers` |
| K-08 | Lý do bắt buộc + bảng có `caption` + `label` | `AdminPayments` |
| K-09 | URL là nguồn sự thật cho bộ lọc catalog | `Home` |
| K-10 | Thông báo lỗi quote/coupon/429/403 bằng tiếng Việt dễ hiểu | `EventDetail` |

## 6. Dịch vụ API ở frontend — độ phủ

Đối chiếu các lời gọi trong `services/`, `offline/`, `pages/` với bảng route backend (`[CODE-BE]`):

- **Có dùng:** identity (register/login/refresh/logout/me/verify/resend/forgot/reset, admin users + status/roles); catalog (event list/detail/create/patch, ticket types, quote, reserve, reservation, cancel, ticket, my tickets, resend, transfer, void, waitlist, coupons, guests, image upload, views); payment (capabilities, request, by-reservation, vnpay sync, refund, admin list/cases/ack/disposition/provider-events); checkin (devices, scan, device session/records, records, stats, timeline, offline authority/lease/bundle/sync); reporting (report, analytics, CSV).
- **Không thấy FE dùng:** `…/offline/designations/**` (7 endpoint), `GET /api/manage/events/{id}/notifications`, `GET /api/checkin/events/{id}/analytics`, `GET /api/admin/payments/{id}` và `…/by-reservation` (có `adminPaymentService` — cần xác nhận), toàn bộ `/api/admin/audit/**` (audit-service).
- **Backend không có:** danh sách đơn đặt chỗ của tôi; tổng hợp liên sự kiện; thông báo trong ứng dụng; yêu cầu hoàn tiền của người mua; trang vé công khai.

## 7. Phụ thuộc và rủi ro khi thiết kế lại

1. **Route hợp đồng không được đổi** (link nằm trong email hoặc cấu hình VNPay): `/checkout/:reservationId`, `/reset-password`, `/verify-email`, `/payment-result` + `/payment/result`, `/checkin`. Có thể thêm alias, không được bỏ.
2. 54 file test và 21 cấu hình Playwright gắn chặt với DOM/route hiện tại: redesign phải có kế hoạch cập nhật test; không tuyên bố pass nếu chưa chạy (`AGENTS.md`).
3. Offline scanner (`src/offline/`) là logic an toàn tài chính/tham dự: giao diện mới không được thay đổi hành vi, chỉ trình bày.
4. Backend B09–B12 chưa nghiệm thu ⇒ màn phụ thuộc chúng phải có "độ ổn định hợp đồng" ghi rõ (xem `05`).

## 8. Điều chưa kiểm tra (để Phase sau bù)

- Render thực tế mọi trang ở 320/768/1280px; contrast; kích thước vùng chạm; tab order.
- Kiểm thử với trình đọc màn hình.
- Phông chữ tiếng Việt (dấu chồng) trong các cỡ nhỏ.
- Hành vi khi token hết hạn giữa chừng ở từng trang.
- Chưa đọc từng dòng: `Register`, `ForgotPassword`, `ResetPassword`, `VerifyEmail`, `Profile`, `ManagementTabs`, `AdminUsers` (chỉ đọc cấu trúc/grep).

## 9. Đối chiếu với UX-01 (đã lỗi thời hoặc còn đúng)

| Phát hiện UX-01 | Hiện trạng ở HEAD `00d9bd7` |
|---|---|
| "Khóa thiết bị trong `localStorage`" | **Đã đổi**: có `purgeLegacyStoredKey`, `checkinStore` dùng IndexedDB; nơi giữ khóa thô chưa xác minh |
| "Kết quả offline ACCEPTED hiện thành công (F7-07)" | **Đã xử lý ở mức mã**: có lớp `PROVISIONAL_*` riêng, `data-authoritative="false"` |
| "`/scanner` và Admission history là việc đang làm của BATCH-07" | **Đã có** trong `AppRoutes` |
| "`/admin/devices` mở cho ORGANIZER" | Còn đúng |
| "`/my-tickets` không được bảo vệ" | Còn đúng |
| "Nút tìm kiếm header không hoạt động ngoài một trang" | Còn đúng |
| "Một thanh điều hướng cho mọi vai trò; Soát vé hiện với khách" | Còn đúng |
| "Không có token/chữ nhỏ 9–11px/`lang=en`" | Còn đúng |
| "Không có UI Audit / notification / designation" | Audit-service, B09–B11 **mới** sau UX-01 — là phát hiện mới ở đây |
