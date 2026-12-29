# 03 — Chiến lược layout và điều hướng

Không dùng một layout cho mọi role và actor. Tài liệu này mô tả **cấu trúc** (vùng, thành phần, hành vi), **không** phải wireframe/hình ảnh — việc đó thuộc giai đoạn Wireframe.

## 1. Phân cấp layout

```
AppRoot (AuthProvider, Router, ErrorBoundary, ToastRegion, OfflineBanner)
├── PublicShell ......... Header công khai + Footer đầy đủ          (/, /events*, /policies/*)
├── AuthShell ........... Logo Gate-Keep + thẻ biểu mẫu, không điều hướng chính  (/login …)
├── CustomerShell ....... Header tài khoản + (mobile) thanh tab dưới          (/me*)
│   └── TaskShell ....... Header rút gọn, không tab, có tiêu đề bước + nút thoát  (/checkout, /payment-*, tạo sự kiện, chuyển nhượng)
├── WorkspaceShell ...... Thanh trên + sidebar sự kiện theo GIAI ĐOẠN  (/manage*)
├── AdminShell .......... Thanh trên + sidebar Admin (mật độ cao)       (/admin*)
├── GateShell ........... Toàn màn hình, thanh trạng thái, thanh hành động dưới  (/checkin)
└── ErrorLayout ......... Khung tối giản có đường về không gian hiện tại      (404/403/5xx)
```

| Shell | Dành cho | Mật độ | Thiết bị tối ưu | Thành phần cố định | Nội dung **không** có |
|---|---|---|---|---|---|
| PublicShell | Khách/người đã đăng nhập duyệt | Thoáng | Mobile → desktop | Logo, tìm kiếm, "Khám phá", Đăng nhập/Đăng ký hoặc menu tài khoản; Footer (chính sách, liên hệ khi có) | "Soát vé", "Quản trị" |
| AuthShell | Đăng nhập/đăng ký/khôi phục | Rất thoáng | Mobile | Logo (về `/`), liên kết chéo giữa login/register | Điều hướng chính; **tiêu đề h1 là hành động** ("Đăng nhập"), không tiêu đề quảng bá |
| CustomerShell | Người mua | Vừa | **Mobile-first** | Header (logo, tìm kiếm → catalog, menu tài khoản); mobile: tab dưới *Khám phá · Vé của tôi · Tài khoản* | Công cụ quản lý |
| TaskShell | Một nhiệm vụ có bước/hạn | Thấp (tập trung) | Mobile-first | Tiêu đề nhiệm vụ, bước hiện tại, **nút thoát có xác nhận nếu mất dữ liệu**, trạng thái đồng hồ (checkout) | Điều hướng không gian, tìm kiếm, tab dưới |
| WorkspaceShell | Organizer/Admin quản lý sự kiện | Vừa–cao | **Desktop** (tablet dùng được) | Chọn sự kiện, sidebar giai đoạn, breadcrumb, chỉ báo trạng thái sự kiện, chuyển không gian | Mua vé |
| AdminShell | ADMIN | Cao | **Desktop** | Sidebar mục Admin, breadcrumb, chuyển không gian | Mua vé |
| GateShell | Thiết bị cổng | Rất thấp (chữ lớn) | **Điện thoại dọc / tablet ngang / HID** | Thanh trạng thái (kết nối · offline · hàng đợi · tên thiết bị/sự kiện), vùng kết quả lớn, thanh hành động dưới | Điều hướng tài khoản, footer, tìm kiếm |
| ErrorLayout | Lỗi | — | — | Logo + đường về | — |

## 2. Cấu trúc điều hướng theo không gian

### 2.1 PublicShell
- **Chính:** Khám phá · (Chính sách) · [Đăng nhập] [Đăng ký] — hoặc menu tài khoản nếu đã đăng nhập.
- **Tìm kiếm:** ô trên header → `/events?q=`.
- **Đã đăng nhập:** thêm "Vé của tôi"; **công tắc không gian** (xem §4) nếu có nhiều không gian.
- Không còn mục "Soát vé" trong điều hướng công khai (OB-9, F-13); thiết bị cổng vào bằng URL `/checkin` / biểu tượng PWA; có thể có liên kết nhỏ ở Footer "Dành cho nhân viên cổng" *(⚠ quyết định nhóm)*.

### 2.2 CustomerShell
| Mục | Route | Ghi chú |
|---|---|---|
| Tổng quan | `/me` | Vé sắp tới, lời mời waitlist còn hạn, nhắc xác minh email |
| Vé của tôi | `/me/tickets` | Mặc định tab "Sắp tới", "Đã qua/không còn hiệu lực" |
| Danh sách chờ | `/me/waitlist` | Số entry hoạt động (không vị trí) |
| Hồ sơ | `/me/profile` | |
| Đăng xuất | hành động | Xóa phiên, về `/` |

### 2.3 WorkspaceShell — sidebar theo **giai đoạn sự kiện**
Thay 8 tab ngang bằng nhóm (đồng thời là nơi hiện/ẩn theo trạng thái sự kiện):

| Nhóm | Mục | Hiển thị khi |
|---|---|---|
| (đầu) | Tổng quan | luôn |
| **Chuẩn bị** | Thiết lập · Loại vé | luôn; `CANCELLED` → chỉ đọc |
| **Bán hàng** | Mã giảm giá · Khách mời · Danh sách vé · Trạng thái email 🟡 | `PUBLISHED`/`CANCELLED` (không phải `DRAFT` cho Danh sách vé/Email) |
| **Ngày diễn ra** | Thiết bị · Trực tiếp 🟡 · Lịch sử soát vé | luôn hiện *Thiết bị*; *Trực tiếp*, *Lịch sử* hiện khi `PUBLISHED`/`CANCELLED` |
| **Sau sự kiện** | Báo cáo | khi có dữ liệu bán (không ẩn vì không có dữ liệu — hiện trạng thái trống trung thực) |

- Mục **không khả dụng** hiện ở dạng vô hiệu hóa kèm lý do ("Sau khi xuất bản"), không biến mất không giải thích (N3).
- Đầu sidebar: tên sự kiện, nhãn trạng thái (`DRAFT/PUBLISHED/CANCELLED` + "đã kết thúc"), nút đổi sự kiện.
- Header trên: breadcrumb `Sự kiện › {tên} › {mục}`; công tắc không gian; menu tài khoản.
- Trong `/manage` (danh sách): lọc trạng thái dưới dạng **tab trạng thái** (Tất cả / Nháp / Đang bán / Đã hủy), tìm kiếm tên/địa điểm, nút "Tạo sự kiện" (→ TaskShell).

### 2.4 AdminShell — sidebar
| Nhóm | Mục | Route |
|---|---|---|
| Tài khoản | Người dùng | `/admin/users` |
| Tài chính | Thanh toán · Hồ sơ tài chính | `/admin/payments`, `?view=cases` |
| Vận hành cổng | Thiết bị · Authority offline 🔵🟡 | `/admin/devices`, `/admin/offline-authority` |
| Giám sát | Nhật ký audit 🔵🟡 | `/admin/audit` |
| Sự kiện | Tất cả sự kiện | `/admin/events` → mở Workspace |
- Trang chủ `/admin`: danh mục tác vụ; "hàng đợi việc" **chỉ** khi API cho đếm (hồ sơ mở, quá hạn SLA) — hiện không có endpoint đếm riêng, dùng bộ lọc `GET …/financial-cases` `[CHƯA XÁC MINH]`. Không có KPI liên sự kiện (⛔).
- Bỏ liên kết "Về chúng tôi" (trỏ Landing) trong sidebar admin (F-09).

### 2.5 GateShell — điều hướng trong **một route**
Các "chế độ" (state nội bộ, không đổi URL):

| Chế độ | Nội dung | Ghi chú |
|---|---|---|
| **Kết nối** | Nhập/dán khóa thiết bị; kiểm tra `GET /api/checkin/device/session` | Khóa không hiển thị lại; có nút "Đổi thiết bị" |
| **Quét** (mặc định) | Camera / máy quét (HID) / nhập tay; vùng kết quả lớn | Hai lớp kết quả: *Máy chủ xác nhận* và *Tạm thời trên thiết bị* |
| **Lịch sử thiết bị** | `GET …/device/records` | Không QR/PII |
| **Offline** | Trạng thái chuẩn bị (authority/lease/bundle/khóa ghim), hàng đợi, đồng bộ, xung đột | Hiển thị dạng bảng điều khiển nhỏ; chi tiết ở `07` |

- Thanh trạng thái luôn thấy: *Trực tuyến/Ngoại tuyến* · *Thiết bị & sự kiện* · *Hàng đợi chờ/đang gửi/đã xác nhận/bị chặn* · *Authority offline: sẵn sàng/chưa/đã chấm dứt*.
- Thanh hành động dưới (mobile): **Quét · Lịch sử · Ngoại tuyến**; ngang (tablet): kết quả bên trái, lịch sử bên phải.
- Không có breadcrumb, không có Footer.

## 3. Điều hướng di động (mobile navigation)

| Không gian | Mẫu trên mobile | Lý do |
|---|---|---|
| Public | Header rút gọn + ô tìm kiếm bung ra + menu "bánh mì" (drawer) | Ít mục |
| Customer | **Thanh tab dưới** 3 mục (Khám phá · Vé của tôi · Tài khoản); ẩn khi vào TaskShell | Vé là việc thường xuyên, thao tác một tay |
| Task (checkout…) | Không tab; "‹ Quay lại/Thoát" + đồng hồ cố định phía trên; nút chính **dính đáy** | Tránh rời luồng khi giữ chỗ có hạn |
| Organizer/Admin | **Drawer** từ trái cho sidebar; bảng → thẻ hoặc cuộn ngang có chủ đích; thao tác nặng (tạo sự kiện) có thể làm trên mobile nhưng *không là mục tiêu tối ưu*; theo dõi (Trực tiếp, Báo cáo) tối ưu đọc | `desktop-optimized` (TL-2/yêu cầu) |
| Check-in | Thanh hành động dưới + chữ lớn; chế độ ngang | Thao tác một tay, môi trường ồn |

Quy tắc chung: không thanh điều hướng cuộn ngang; vùng chạm ≥ 44px cho hành động chính; không phụ thuộc hover; giữ vị trí cuộn khi quay lại.

## 4. Điều hướng đa vai trò (multi-role)

Role là **tập hợp** (`ADMIN+USER`, `ORGANIZER+USER` hợp lệ).

| Quy tắc | Nội dung |
|---|---|
| **Công tắc không gian** | Nằm trong menu tài khoản; chỉ liệt kê không gian người đó được dùng: *Mua vé* (mọi tài khoản đăng nhập) · *Tổ chức sự kiện* (`ORGANIZER` hoặc `ADMIN`) · *Quản trị* (`ADMIN`). Không có "Check-in" (thiết bị) |
| **Không gian mặc định sau đăng nhập** | `from` nếu hợp lệ; nếu không: lần dùng gần nhất (lưu cục bộ như *ưu tiên giao diện*, **không phải quyền**); nếu chưa có: ADMIN→`/admin`, ORGANIZER→`/manage`, còn lại→`/me` hoặc `/events` |
| **Ngữ cảnh** | Mỗi shell hiển thị rõ không gian hiện tại (nhãn + màu nhấn thương hiệu *cùng một bảng màu*, khác bố cục) |
| **Một người, hai việc** | ORGANIZER muốn mua vé sự kiện của mình: dùng PublicShell/CustomerShell như người mua; **không** có đường tắt bỏ qua xác minh email hay trần 10 vé |
| **Role thay đổi** | Có hiệu lực ở token kế tiếp; UI cập nhật công tắc sau refresh; khi bị hạ quyền giữa chừng → 403 nội tuyến + về `/me` |
| **Thiết bị ≠ tài khoản** | Một tài khoản ORGANIZER cấp khóa; nhân viên dùng khóa ở `/checkin`; hai danh tính không trộn |

## 5. Breadcrumb

| Không gian | Có? | Mẫu |
|---|---|---|
| Public | Chỉ trang chi tiết: `Khám phá › {Tên sự kiện}` | Giữ bộ lọc khi quay lại (`/events` giữ query) |
| Customer | Không (dùng "‹ Quay lại") trừ trang chi tiết vé: `Vé của tôi › {Sự kiện}` | |
| Task | Không; thay bằng tiêu đề bước | |
| Workspace | **Có**: `Sự kiện › {tên} › {nhóm} › {mục}` | Cuối là trang hiện tại, `aria-current="page"` |
| Admin | **Có**: `Quản trị › {mục} › {đối tượng}` | |
| Gate | Không | |

## 6. Phạm vi tìm kiếm (search scope)

Không có tìm kiếm toàn cục xuyên không gian (không có API). Mỗi nơi tìm **trong phạm vi của nó**, nhãn nói rõ phạm vi:

| Nơi | Phạm vi | API | Ghi chú |
|---|---|---|---|
| Header công khai | Sự kiện đang công khai theo **tên hoặc địa điểm** | `GET /api/event?q` (LIKE `name` hoặc `venue`) ✅ | Không tìm mô tả/danh mục chữ tự do; `q` ≤100 ký tự; Kết quả = trang `/events?q=` |
| `/events` | Như trên + lọc `category` (`MUSIC/SPORTS/SEMINAR/ARTS/COMMUNITY/OTHER`) | ✅ | |
| `/me/tickets` | **Cục bộ** trên danh sách đã tải (vì phân trang gom hết) | — | Chỉ nếu danh sách nhỏ; ghi rõ "trong vé của bạn" |
| `/manage` | Sự kiện của mình (ADMIN: tất cả): `q` + `status` + `category` | `GET /api/manage/events` ✅ | |
| `/manage/events/:id/admissions` | Lọc `outcome, deviceId, from, to` | ✅🟡 | Không tìm theo QR/tên |
| `/manage/events/:id/notifications` | Lọc `status`, `type` | 🔵🟡 | Email đã mask — không tìm theo email |
| `/admin/users` | Phân trang theo server; tìm tên/email **phía server chưa xác minh** `[CHƯA XÁC MINH]` | | Nếu chỉ phía client: ghi "trong trang hiện tại" |
| `/admin/payments` | `status, provider, environment, reconciliationState, refundState, q` + tra theo `paymentRequestId`/`reservationId` | ✅ | |
| `/admin/audit` | Bộ lọc theo `from/to, domain, action, outcome, actorId, resourceType/Id, scopeEventId, correlationId, sourceService`; keyset | 🔵🟡 | Bắt buộc `from/to` nếu không có bộ lọc đặc hiệu (≤31 ngày) |

## 7. Mẫu modal / drawer (thay `window.confirm`)

| Mẫu | Quy tắc |
|---|---|
| Modal xác nhận có hệ quả | Tiêu đề = hành động; thân = **hệ quả cụ thể** (xem bảng dưới); nút chính tên động từ ("Hủy giữ chỗ"), nút phụ "Giữ lại"; bẫy focus; ESC đóng (nếu không đang gửi); trả focus về phần tử gọi |
| Modal nhập lý do | `reason` có bộ đếm (1..500); bắt buộc; không đóng khi đang gửi |
| Drawer chi tiết | Mở từ dòng bảng, URL hóa (`/admin/payments/:id`), đóng giữ nguyên bộ lọc |
| Banner cổng | Xác minh email, hết phiên, offline — đặt gần hành động bị chặn |

| Hành động | Hệ quả phải nêu trong modal |
|---|---|
| Hủy giữ chỗ | Vé trả lại cho người khác; không thể hoàn tác; **không khả dụng khi đã có thanh toán đang xử lý** (409) |
| Rời waitlist / từ chối offer | Mất chỗ trong hàng; offer đang thanh toán sẽ bị **chặn** (409), mục vẫn `OFFERED` |
| Chuyển nhượng vé | Vé của bạn **ngừng hiệu lực ngay**; người nhận có vé **mới**; tối đa 2 lần; không thu hồi được |
| Xuất bản sự kiện | Hiển thị công khai; lịch bán, giờ diễn **bị khóa** sau khi có đơn |
| Hủy sự kiện | Không mở lại; dừng bán/offer/khách mời; hold chưa thanh toán bị hủy; thanh toán đang xử lý được đối soát; khoản đã thu cần quản trị viên xử lý hoàn tiền — **không hứa tự động**; lý do 1..500 bắt buộc |
| Vô hiệu hóa vé (VOID) | QR hết hiệu lực; **không** tự hoàn tiền |
| Thu hồi thiết bị | Vĩnh viễn; khóa vô hiệu; hàng đợi offline chưa gửi cần khôi phục thủ công |
| Đổi role / Khóa tài khoản | Có hiệu lực từ token kế tiếp; không thể khóa/hạ ADMIN cuối cùng |
| Hoàn tiền (ADMIN) | Toàn bộ đơn; lý do bắt buộc; chỉ cổng thật đã hoàn tất; trạng thái REFUNDED chỉ khi nhà cung cấp xác nhận |
| Chỉ định authority offline | Chỉ một thiết bị/sự kiện; thiết bị khác chỉ online; kết quả offline luôn tạm thời |
| Đóng designation (close) | Bắt buộc bằng chứng (`evidenceKind`, `evidenceRef` ≤200) |
| Replay/Export audit | Thao tác được ghi audit; giới hạn dòng |

## 8. Trạng thái dùng chung (mọi shell)

| Thành phần | Mô tả |
|---|---|
| `ResourceState` | Skeleton · Trống (nguyên nhân + hành động) · Lỗi + Thử lại · Không quyền · Hết phiên · Offline |
| `ToastRegion` | `role=status`; không dùng cho lỗi cần hành động |
| `OfflineBanner` | Chỉ nêu điều đã biết ("mất kết nối"), không khẳng định dữ liệu đã/ chưa lưu nếu chưa biết |
| `SessionExpiredGate` | Giữ tiến độ → đăng nhập → quay lại |
| `VerifyEmailGate` | Nêu lý do bị chặn; gửi lại email (`POST …/email/verify/resend`, rate-limited) |
| `EnvironmentBadge` | "Thanh toán thử nghiệm" khi `environment=MOCK_SIMULATED`/`provider=MOCK|FREE` |
| `StatusLabel` | Một bảng *trạng thái backend → nhãn/tông/hành động/cấm hiển thị* duy nhất cho mọi shell |
