# 02 — Sitemap và bản đồ route

Ký hiệu hợp đồng API: ✅ ổn định · 🟡 batch chưa nghiệm thu · 🔵 có API chưa có FE · ⚠ chờ BA/TL · ⛔ không có API (không dựng). Xem `01` §6.1.
Cột **Hợp đồng route**: 🔒 = route nằm trong email/cấu hình bên ngoài, **không đổi**, chỉ được thêm alias.

Mã route dưới đây là **đề xuất IA** (chưa phải quyết định triển khai). Tôi cố ý *giữ nguyên tiền tố hiện có* (`/manage`, `/admin`, `/checkout`, `/checkin`) để giảm rủi ro đối với 54 test và liên kết ngoài.

## 1. Sitemap tổng thể

```
Gate-Keep
├── A. PUBLIC WEBSITE ........................ shell: PublicShell (mở)
│   ├── /                      Trang chủ (giới thiệu + sự kiện sắp tới thật)
│   ├── /events                Khám phá & tìm kiếm
│   ├── /events/:eventId       Chi tiết sự kiện (mua vé bắt đầu từ đây)
│   ├── /policies/tickets      Chính sách vé & hoàn tiền (⚠ nội dung chờ BA)
│   └── (Hỗ trợ/Giới thiệu — chỉ khi có nội dung thật)
│
├── B. AUTH (ranh giới xác thực) ............. shell: AuthShell (tối giản)
│   ├── /login · /register · /forgot-password
│   ├── /reset-password 🔒 · /verify-email 🔒
│   └── (cổng nội tuyến) "Cần xác minh email"
│
├── C. CUSTOMER SPACE ........................ shell: CustomerShell (cần đăng nhập)
│   ├── /me                    Tổng quan tài khoản (vé sắp tới, lời mời waitlist)
│   ├── /me/tickets            Vé của tôi
│   ├── /me/tickets/:ticketId  Chi tiết vé + QR + chuyển nhượng/gửi lại
│   ├── /me/waitlist           Danh sách chờ
│   ├── /me/profile            Hồ sơ & xác minh email
│   ├── /me/reservations       ⛔ KHÔNG DỰNG (không có API)
│   └── TASK LAYOUT:
│       ├── /checkout/:reservationId 🔒   Thanh toán đơn giữ chỗ
│       ├── /payment-gateway 🔒           Chuyển sang cổng (nếu phương thức có redirect)
│       └── /payment-result 🔒 · /payment/result 🔒   Kết quả & xác nhận
│
├── D. ORGANIZER WORKSPACE ................... shell: WorkspaceShell (ORGANIZER/ADMIN)
│   ├── /manage                          Danh sách sự kiện
│   ├── /manage/events/new               Tạo sự kiện (task layout)
│   └── /manage/events/:eventId          Bảng điều khiển sự kiện — theo GIAI ĐOẠN
│       ├── /overview                    Tổng quan & mức sẵn sàng
│       ├── Chuẩn bị: /settings · /ticket-types
│       ├── Bán hàng: /coupons · /guests · /tickets · /notifications 🟡
│       ├── Ngày diễn ra: /devices · /live 🟡 · /admissions
│       └── Sau sự kiện: /reports
│
├── E. ADMIN CENTER .......................... shell: AdminShell (ADMIN)
│   ├── /admin                           Trang chủ Admin (danh mục tác vụ; KPI ⛔ không dựng)
│   ├── /admin/users · /admin/users/:id
│   ├── /admin/payments (+ ?view=cases)  · /admin/payments/:paymentId
│   ├── /admin/devices                   Thiết bị (toàn cục + theo sự kiện)
│   ├── /admin/offline-authority 🔵🟡    Chỉ định authority offline
│   ├── /admin/audit 🔵🟡                Truy vết (events, timeline, correlation, ingestion, reconciliation)
│   └── /admin/events                    Mọi sự kiện → mở trong Workspace
│
├── F. CHECK-IN APPLICATION (PWA) ............ shell: GateShell (khóa thiết bị)
│   └── /checkin 🔒                      MỘT route; các "chế độ" là state nội bộ
│       (alias /scanner → /checkin)
│
└── G. ERROR / SYSTEM
    ├── * (404 theo shell)   · 403 nội tuyến theo shell   · lỗi 500 (error boundary)
    └── offline fallback: chỉ /checkin (Service Worker)
```

## 2. Bảng route đầy đủ

### 2.1 Public & Auth

| Route đề xuất | Hiện tại | Hành động | Truy cập | Shell | Hợp đồng route | API / trạng thái | Ghi chú |
|---|---|---|---|---|---|---|---|
| `/` | `/` LandingPage | **REDESIGN** | Mở | PublicShell | — | `GET /api/event` (sắp tới) ✅ | Không số liệu bịa; CTA thật tới `/events`; hiển thị 3–6 sự kiện thật hoặc trạng thái trống trung thực |
| `/events` | `/home` Home | Đổi tên + **alias** | Mở | PublicShell | — | `GET /api/event?q&category&page&size` ✅ | `/home` → redirect `/events` (giữ query) |
| `/events/:eventId` | `/event/:id`, `/events/:id` | **Chuẩn hóa** | Mở | PublicShell | ⚠ xác nhận email có chứa `/event/…` không | `GET /api/event/{id}`, `…/ticket-types`, `…/quote` ✅; `POST …/views` 🟡 | `/event/:id` → redirect `/events/:id` |
| `/policies/tickets` | — (nằm cứng trong tab Điều khoản) | **MỚI** | Mở | PublicShell | — | ⚠ nội dung theo BA (`01` §6.2) | Trang riêng thay tab điều khoản cứng |
| `/login` | `/login` | IMPROVE | Chỉ khi **chưa** đăng nhập (đã đăng nhập → `from` hoặc `/me`) | AuthShell | — | `POST /api/user/login` ✅ | Mang `?from=` |
| `/register` | `/register` | IMPROVE | như trên | AuthShell | — | `POST /api/user/register` ✅ | |
| `/forgot-password` | `/forgot-password` | IMPROVE | như trên | AuthShell | — | `POST …/password/forgot` ✅ (luôn 204) | Thông báo trung tính |
| `/reset-password` | `/reset-password` | IMPROVE | Mở (có token trong URL) | AuthShell | 🔒 | `POST …/password/reset` ✅ | Xóa token khỏi URL sau khi đọc (`history.replace`) `⚠ kiểm tra email template` |
| `/verify-email` | `/verify-email` | IMPROVE | Mở (token) | AuthShell | 🔒 | `POST …/email/verify` ✅ | Sau thành công → quay về `from`/`/me` |

### 2.2 Customer Space

| Route | Hiện tại | Hành động | Truy cập | Shell | Hợp đồng | API | Ghi chú |
|---|---|---|---|---|---|---|---|
| `/me` | — | **MỚI** | Đã đăng nhập | CustomerShell | — | `GET /api/user/me`, `GET /api/my/tickets`, `GET /api/my/waitlist` ✅🟡 | Tổng quan *chỉ từ dữ liệu có thật*: vé sắp tới, lời mời waitlist `OFFERED` kèm hạn; cần xác minh email |
| `/me/tickets` | `/my-tickets` (không bảo vệ!) | **REDESIGN + bảo vệ** | Đã đăng nhập | CustomerShell | — | `GET /api/my/tickets` ✅ | `/my-tickets` → redirect. Hiện tại ẩn danh thấy trang + lỗi tiếng Anh `[BROWSER OB-2]` |
| `/me/tickets/:ticketId` | (modal/inline trong MyTickets) | **MỚI (trang)** | Chủ vé | CustomerShell | — | `GET /api/ticket/{id}` ✅; resend/transfer ✅ | Mở QR nhanh; nơi thể hiện `unavailableReasonCode` |
| `/me/waitlist` | tab trong MyTickets | **TÁCH** | Đã đăng nhập | CustomerShell | — | `GET /api/my/waitlist`, `DELETE /api/waitlist/{id}` 🟡 | Không có "vị trí" |
| `/me/profile` | `/profile` | IMPROVE | Đã đăng nhập | CustomerShell | — | `GET /api/user/me`; `POST …/email/verify/resend` ✅ | `/profile` → redirect |
| `/me/reservations` | — | **⛔ KHÔNG DỰNG** | — | — | — | không có API (GAP-01) | Thay thế: liên kết từ email/checkout + nhắc "lưu liên kết" |
| `/checkout/:reservationId` | `/checkout/:id` | IMPROVE | Đã đăng nhập, chủ đơn | **TaskShell** | 🔒 (email waitlist) | `GET /api/reservations/{id}`, `GET /api/payment/capabilities`, `POST /api/payment/requests`, cancel ✅ | Đồng hồ `serverTime`; phương thức theo capabilities (TL-3) |
| `/payment-gateway` | `/payment-gateway` | IMPROVE | Đã đăng nhập | TaskShell | 🔒 `⚠` | state `paymentUrl` | Mất state khi reload → chuyển về checkout kèm `reservationId` nếu có |
| `/payment-result`, `/payment/result` | cả hai | IMPROVE (giữ cả hai) | Mở route, **dữ liệu cần JWT** | TaskShell | 🔒 | `POST …/vnpay/sync/{txnRef}` (nếu có), `GET …/by-reservation/{id}`, `GET /api/reservations/{id}` ✅ | Chưa đăng nhập → login rồi quay lại với toàn bộ query |

### 2.3 Organizer Workspace (`/manage`)

| Route | Hiện tại | Hành động | Truy cập | API | Ghi chú |
|---|---|---|---|---|---|
| `/manage` | `/manage` | REDESIGN | ORGANIZER, ADMIN | `GET /api/manage/events` ✅ | Danh sách + lọc trạng thái; **không** nhúng form tạo |
| `/manage/events/new` | (form trong ManageEvents) | **TÁCH** task layout | ORGANIZER, ADMIN | `POST /api/event`, `POST …/event-images` ✅ | Mặc định `DRAFT` (API mặc định PUBLISHED — UI gửi `status` tường minh) |
| `/manage/events/:id` | `/manage/events/:id?tab=` | REDESIGN | chủ sự kiện / ADMIN (người khác 404) | `GET …/report` (bảo vệ), `GET /api/event/{id}` ✅ | Mặc định → `/overview`. `?tab=x` cũ → redirect route con |
| `…/overview` | tab Tổng quan | IMPROVE | | report, analytics 🟡 | Mức sẵn sàng + vòng đời |
| `…/settings` | modal "Chỉnh sửa" | REDESIGN | | `PATCH /api/event/{id}` ✅ | Khóa trường theo PD-11; hủy sự kiện ở đây |
| `…/ticket-types` | tab Loại vé | IMPROVE | | `GET/POST …/ticket-types` ✅ | Không có sửa/xóa (nói trước khi tạo) |
| `…/coupons` | tab | IMPROVE | | coupons ✅ | |
| `…/guests` | tab | IMPROVE | | `POST …/guests` + `Idempotency-Key` 🟡 | Gửi key |
| `…/tickets` | tab Danh sách vé | IMPROVE | | `GET /api/event/{id}/tickets`; `PATCH …/status` VOID ✅ | Không QR |
| `…/notifications` | — | **MỚI** 🔵🟡 | | `GET …/notifications` (B10) | Chỉ đọc; email người nhận đã **mask** |
| `…/devices` | tab Thiết bị | IMPROVE | | `GET/POST /api/checkin/devices`, revoke ✅ | Khóa hiện một lần; liên kết "Mở ứng dụng soát vé" → `/checkin` |
| `…/live` | tab Trực tiếp | IMPROVE | | `…/stats`, `…/timeline` ✅; `…/analytics` 🟡 | Hiện `asOf`; không ước lượng tồn đọng thiết bị |
| `…/admissions` | `/manage/events/:id/admissions` | KEEP | | `…/records` 🟡 | 🔒 test hiện có |
| `…/reports` | tab Báo cáo | IMPROVE | | `…/report`, `…/analytics`, CSV 🟡 | Tách thật/mô phỏng ⚠ (B11-D01 chờ TL) |

### 2.4 Admin Center (`/admin`)

| Route | Hiện tại | Hành động | API | Ghi chú |
|---|---|---|---|---|
| `/admin` | redirect → users | **MỚI (trang chủ tác vụ)** | — | Chỉ liên kết + (nếu API cho phép) hàng đợi việc; KPI liên sự kiện ⛔ |
| `/admin/users`, `/admin/users/:id` | `/admin/users` | IMPROVE | `GET /api/user/admin/users`, `…/{id}`, `PATCH status|roles` ✅ | Drawer chi tiết (URL hóa) |
| `/admin/payments`, `/admin/payments/:paymentId` | `/admin/payments` | IMPROVE | `GET /api/admin/payments…`, provider-events, financial-cases, refund ✅ | `?view=cases` cho hồ sơ tài chính |
| `/admin/devices` | `/admin/devices` (ADMIN **và ORGANIZER**) | **THU HẸP** | `GET/POST /api/checkin/devices` ✅ | Chỉ ADMIN; Organizer → `/manage/events/:id/devices` |
| `/admin/offline-authority` | — | **MỚI** 🔵🟡 | `/api/checkin/offline/designations/**` (ADMIN) | Theo sự kiện; vòng đời đầy đủ (`04`/`08`) |
| `/admin/audit` | — | **MỚI** 🔵🟡 | `/api/admin/audit/**` | Hợp đồng B12 chưa chốt ⚠ |
| `/admin/events` | — | **MỚI (mỏng)** | `GET /api/manage/events` (ADMIN = tất cả) ✅ | Cổng vào Workspace với tư cách ADMIN |

### 2.5 Check-in & hệ thống

| Route | Hiện tại | Hành động | Truy cập | Ghi chú |
|---|---|---|---|---|
| `/checkin` | `/checkin` | REDESIGN (trình bày) | **Khóa thiết bị** (không JWT) | 🔒 PWA scope; một route |
| `/scanner` | `/scanner` | **ALIAS** → `/checkin` | | Không nằm trong scope Service Worker |
| `*` | 404 trần (không shell) `[BROWSER OB-12]` | **IMPROVE** | | 404 theo shell không gian suy ra từ prefix |
| 403 | `PrivateRoute` hiện chữ | **IMPROVE** | | Nội tuyến trong shell; thông điệp trung tính |

## 3. Bảng alias / redirect

| Từ | Đến | Loại | Lý do |
|---|---|---|---|
| `/home` | `/events` | 301-kiểu (`replace`) | Đổi tên; giữ query |
| `/event/:id` | `/events/:id` | replace | Chuẩn hóa; vẫn phải hoạt động (liên kết cũ) |
| `/my-tickets` | `/me/tickets` | replace | |
| `/profile` | `/me/profile` | replace | |
| `/scanner` | `/checkin` | replace | PWA scope |
| `/admin` (không con) | `/admin` trang chủ | — | Thay redirect → users |
| `/admin/devices` khi vai trò ORGANIZER | `/manage` + thông báo "Quản lý thiết bị theo từng sự kiện" | replace | Thu hẹp F-14 |
| `/manage/events/:id?tab=types` … | route con tương ứng | replace | Tương thích `?tab=` |
| `/payment/result` ↔ `/payment-result` | **giữ cả hai** | — | 🔒 VNPay return |

## 4. Ranh giới xác thực (authentication boundary)

| Vùng | Quy tắc |
|---|---|
| **Mở** | `/`, `/events*`, `/policies/*`, 404; xem sự kiện/báo giá không cần tài khoản |
| **Cần JWT (ACTIVE)** | `/me*`, `/checkout/*`, `/payment-*` (dữ liệu), mọi `/manage*`, `/admin*` |
| **Khóa thiết bị** | `/checkin` — *không có JWT*; không bao giờ gửi JWT tới API check-in của thiết bị. Trang mở được ẩn danh (cần để PWA offline); hành động cần khóa |
| **JWT hết hạn** | axios refresh một lần; nếu thất bại → `/login?reason=expired&from=…`; giữ tiến độ (lựa chọn vé trong URL) |
| **Email chưa xác minh** | ĐƯỢC vào mọi vùng JWT; bị chặn ở thao tác: **giữ chỗ, vào waitlist, tạo payment mới** (PD-08, 403). Không phải route — là **cổng nội tuyến** (`VerifyEmailGate`) ngay tại nút hành động. Vẫn được xem/đọc đơn và vé, hủy hold, rời waitlist, giải quyết thanh toán đang có |
| **Tài khoản bị khóa** | Đăng nhập trả 423 → thông báo riêng; token cũ bị server từ chối (xác thực lại mỗi lần) → mẫu "Phiên không còn hiệu lực" |
| **Admin cuối cùng bị throttle** | 429 + `Retry-After` → hiển thị thời gian chờ |

## 5. Ranh giới phân quyền (authorization boundary)

Quy tắc IA: **mọi route bảo vệ kiểm tra role để *chọn cách hiển thị*; server là bên bảo vệ thật.**

- Role không đủ → trang **403 nội tuyến** trong shell hiện tại ("Bạn không có quyền…"), kèm liên kết về không gian phù hợp.
- Tài nguyên không thuộc quyền → **404** (API trả 404): UI nói "không tìm thấy hoặc bạn không có quyền xem" — *không phân biệt* hai trường hợp.
- Route mở cho nhiều role (vd. `/manage` cho ORGANIZER và ADMIN) hiển thị **cùng trang, phạm vi dữ liệu khác nhau** (ORGANIZER: của mình; ADMIN: tất cả) và có nhãn phạm vi ("Sự kiện của tôi" / "Tất cả sự kiện").
- ADMIN **không** tự có mọi quyền Customer (không đọc đơn người khác); không làm menu "xem như người mua".

Chi tiết ở `04`.

## 6. Hành vi deep-link và chuyển hướng

| Tình huống | Hành vi |
|---|---|
| Chưa đăng nhập mở route cần JWT | → `/login?from=<path+search+hash>`; sau đăng nhập → `from` |
| `from` không hợp lệ (khác origin, `//`, scheme) | **Bỏ qua**, dùng trang mặc định của không gian — chống open-redirect `[GIẢ THUYẾT cần kiểm thử]` |
| Đã đăng nhập mở `/login` | → `from` hoặc không gian mặc định |
| Đăng nhập khi đang chọn vé | Giữ lựa chọn trong URL: `/events/:id?type=<ticketTypeId>&qty=<n>&coupon=<code>` (không chứa PII) |
| Link email waitlist `/checkout/:reservationId` chưa đăng nhập | login → quay lại đúng đơn; đơn hết hạn → trạng thái hết hạn trung thực, không gợi ý còn giữ |
| Quay lại từ VNPay (`/payment-result?vnp_*`) hết phiên | login giữ nguyên toàn bộ query (không chỉnh sửa tham số `vnp_`) |
| Mở `/checkout/:id` của người khác | 404 trung tính + "Về Vé của tôi" |
| Mở `/manage/events/:id` sự kiện người khác | 404 trung tính trong WorkspaceShell |
| Mở `/admin/*` bằng ORGANIZER/USER | 403 nội tuyến |
| Role đổi trong lúc đang dùng | Token cũ có thể còn hiệu lực đến lần refresh; lỗi 403/401 → làm mới phiên → hiển thị lại điều hướng theo role mới |
| Reload `/payment-gateway` | state mất → "Phiên thanh toán không còn" + liên kết về `/checkout/:id` nếu biết |
| `/checkin` offline (đã cache) | Service Worker trả trang; mọi route khác offline → trang lỗi mạng của trình duyệt (chấp nhận) |
| Token trong URL (reset/verify) | Đọc 1 lần rồi `history.replace` để không lưu token trong lịch sử/ảnh chụp |

## 7. Route lỗi

| Mã | Khi nào | Nội dung | Hành động |
|---|---|---|---|
| 404 | Route/tài nguyên không có | Trong shell của không gian; không lộ tồn tại | Về trang chủ không gian; tìm kiếm (Public) |
| 403 | Role không đủ | Nêu không gian nào dùng được | Chuyển không gian / đăng nhập tài khoản khác |
| 401→login | Hết phiên | "Phiên đã hết hạn" + giữ ngữ cảnh | Đăng nhập lại |
| 423 | Đăng nhập tài khoản khóa | "Tài khoản đang bị khóa" | Liên hệ quản trị |
| 429 | Rate-limit / trần giữ vé | Phân biệt **hai loại 429** (IP vs trần 10 vé) | `Retry-After`; hướng dẫn trả/hủy đơn |
| 5xx/503 | Lỗi/bận | "Chưa thực hiện được, dữ liệu của bạn chưa bị thay đổi" *chỉ khi chắc chắn*; với thao tác ghi mơ hồ → "kiểm tra lại trước khi thử lại" | Thử lại (idempotent) |
| Offline | Mất mạng | Banner; không giả vờ đã lưu | Thử lại; Check-in: chế độ offline có điều kiện |
