# 05 - Kiến trúc thông tin

Dữ liệu máy đọc được: [`screen-inventory.csv`](screen-inventory.csv) (36 màn), [`route-mapping.csv`](route-mapping.csv) (34 dòng), [`role-screen-matrix.csv`](role-screen-matrix.csv) (30 dòng).

## 1. Mô hình: một ứng dụng React, năm portal

Một SPA, một bundle gốc, năm **shell** (layout) riêng. Dùng chung dịch vụ backend, `AuthContext`, UI kit và quy tắc nghiệp vụ. **Không tạo ứng dụng riêng; không thêm role JWT.**

| Portal | Mã | Đối tượng | Shell | Xác thực |
|---|---|---|---|---|
| Event Marketplace | MKT | Khách, người mua | PublicShell (header ngang + footer) | Công khai; hành động mua cần JWT + email đã xác minh |
| Personal Center | PC | Người mua đã đăng nhập, người giữ vé | AccountShell (header công khai + điều hướng con) | JWT |
| Organizer Studio | ORG | ORGANIZER, ADMIN | StudioShell (sidebar nhóm + thanh trên) | JWT role ORGANIZER hoặc ADMIN |
| Admin Console | ADM | ADMIN | AdminShell (sidebar) | JWT role ADMIN |
| Scanner Portal | SCN | Nhân viên cổng | ScannerShell (toàn màn hình, không header marketplace) | **`X-Device-Key`, tách biệt hẳn tài khoản người** |

Trang xác thực (đăng nhập, đăng ký...) dùng `AuthShell` đơn giản gắn với Marketplace (mã SHARED).

## 2. Sơ đồ site tổng

```text
Gate-Keep
|- Marketplace (public)
|  |- /                       Giới thiệu
|  |- /events                 Danh mục + tìm kiếm + lọc        (alias cũ: /home)
|  |- /events/:eventId        Chi tiết, chọn vé, báo giá, waitlist (alias cũ: /event/:id)
|  |- /checkout/:reservationId  Giữ chỗ và thanh toán            [HỢP ĐỒNG email]
|  |- /payment-gateway        Trung gian (state-driven)
|  |- /payment/result         Kết quả (server-verified)          [HỢP ĐỒNG VNPay]; /payment-result giữ
|  '- /login /register /forgot-password /reset-password /verify-email
|- Personal Center (JWT)
|  |- /account/tickets        Danh sách vé                      (alias: /my-tickets)
|  |- /account/tickets/:ticketId  Chi tiết + QR + chuyển nhượng
|  |- /account/waitlist       Hàng đợi
|  |- /account/profile        Hồ sơ và phiên                    (alias: /profile)
|  '- /account/orders         [HOÃN: cần API]
|- Organizer Studio (ORGANIZER|ADMIN)
|  |- /manage                 Danh sách sự kiện
|  '- /manage/events/:eventId/
|     |- overview             Tổng quan + checklist sẵn sàng
|     |- Thiết lập:  ticket-types, coupons, guests, devices
|     |- Bán hàng:   tickets
|     |- Ngày diễn ra: live, admissions [BATCH-07, route do BATCH-07 đặt]
|     '- Báo cáo:    reports
|- Admin Console (ADMIN)
|  |- /admin/overview         [mới, tổng hợp từ list hiện có]
|  |- /admin/users
|  |- /admin/devices
|  '- /admin/payments        + /admin/payments/cases/:caseId
'- Scanner Portal (device key)
   '- /checkin                Thiết lập thiết bị -> quét -> kết quả -> lịch sử
```

## 3. Cấu trúc module trong từng portal

| Portal | Module (cấp 1) | Màn (cấp 2) | Màn con / hộp thoại (cấp 3) |
|---|---|---|---|
| Marketplace | Khám phá | Catalog, Chi tiết sự kiện | Bộ lọc, Báo giá, Mã giảm giá |
| | Mua | Checkout, Payment result | Hủy giữ chỗ (dialog), Gửi lại email vé |
| | Truy cập | Login, Register, Forgot, Reset, Verify | - |
| Personal | Vé | Danh sách, Chi tiết + QR | Chuyển nhượng (dialog), Gửi lại |
| | Hàng đợi | Danh sách | Rời/Từ chối (dialog) |
| | Tài khoản | Hồ sơ | Làm mới xác minh email |
| Studio | Sự kiện | Danh sách | Biểu mẫu sự kiện (drawer), Hủy sự kiện (dialog gõ tên) |
| | Thiết lập | Loại vé, Coupon, Khách mời, Thiết bị | Khóa một lần (dialog), Thu hồi (dialog) |
| | Bán hàng | Danh sách vé | Void/Refund trạng thái (dialog) |
| | Ngày diễn ra | Live, Lịch sử vào cổng | - |
| | Báo cáo | Báo cáo, Analytics, CSV | - |
| Admin | Tổng quan | Overview | - |
| | Người dùng | Danh sách, chi tiết | Đổi role, Khóa/Mở khóa (dialog) |
| | Thiết bị | Danh sách toàn cục | Tạo, Thu hồi |
| | Tài chính | Tra cứu payment, Hồ sơ nghĩa vụ | Hoàn tiền (dialog), Disposition (dialog) |
| Scanner | Thiết lập | Khóa thiết bị, sự kiện | Chọn camera |
| | Quét | Viewfinder, Máy quét phần cứng, Nhập tay | - |
| | Kết quả/Lịch sử | Thẻ kết quả, danh sách | - |

## 4. Mô hình điều hướng

- **Marketplace/Personal:** thanh trên (Khám phá, Vé của tôi nếu đăng nhập, menu tài khoản). Dưới 768 px: thanh trên gọn + tab dưới 3 mục (Khám phá, Vé, Tài khoản) cho người đã đăng nhập.
- **Studio:** sidebar 248 px với 4 nhóm theo sự kiện; ngoài trang sự kiện chỉ có "Sự kiện". Dưới 1024 px sidebar thành drawer; thanh trên giữ tên sự kiện + trạng thái.
- **Admin:** sidebar 4 mục; dưới 1024 px thành drawer.
- **Scanner:** không có điều hướng ra ngoài. Thanh trạng thái: sự kiện, kết nối, hàng đợi chờ, menu thiết bị. Thoát cần xác nhận.
- **Skip link** "Bỏ qua tới nội dung" ở mọi shell; một `h1` mỗi trang; tiêu đề tài liệu theo route.

### Chuyển đổi không gian làm việc (workspace switcher)

Menu trong avatar, mục **"Không gian làm việc"**; chỉ liệt kê các portal người dùng được phép:

| Vai trò JWT | Portal hiển thị |
|---|---|
| (chưa đăng nhập) | Khám phá; liên kết phụ "Dành cho nhân viên cổng" ở chân trang |
| USER | Khám phá, Vé của tôi |
| ORGANIZER | + Organizer Studio |
| ADMIN | + Organizer Studio (mọi sự kiện), + Admin Console |
| Thiết bị | **Không** nằm trong switcher; vào qua `/checkin` bằng khóa; trong Studio > Thiết bị có nút "Mở màn soát vé" |

Quy tắc: (1) không hiển thị portal không được phép; truy cập trực tiếp ra trang Forbidden; (2) lựa chọn gần nhất lưu cục bộ là **tùy chọn giao diện**, không phải quyền; (3) vai trò có thể cũ (JWT chưa làm mới) nên khi 403 giao diện làm mới phiên rồi thử lại một lần; (4) người dùng nhiều vai trò thấy một chỉ báo portal hiện tại trên thanh trên.

## 5. Breadcrumb

| Portal | Mẫu |
|---|---|
| Marketplace | `Khám phá > {Tên sự kiện}` / `Khám phá > {Tên sự kiện} > Thanh toán` |
| Personal | `Vé của tôi > {Tên sự kiện} - {mã vé rút gọn}` |
| Studio | `Sự kiện > {Tên sự kiện} > {Mục}` |
| Admin | `Quản trị > Thanh toán > {Mã giao dịch}` |
| Scanner | Không dùng |

Trên mobile rút gọn thành "‹ Mục cha". Mục cuối `aria-current="page"`.

## 6. Di chuyển route và tương thích liên kết

Chi tiết trong [`route-mapping.csv`](route-mapping.csv). Nguyên tắc:

1. **Không đổi** các URL có hợp đồng ngoài: `/checkout/:reservationId` (email waitlist do backend gửi), `/payment-result` và `/payment/result` (return URL VNPay cấu hình bằng biến môi trường), `/reset-password`, `/verify-email` (email identity; cần xác nhận mẫu thư ở UX-02), `/checkin` (PWA manifest, service worker scope).
2. Alias cũ -> URL chuẩn bằng điều hướng phía client, giữ nguyên query và state; giữ alias vĩnh viễn.
3. Tiền tố `/manage` và `/admin` giữ nguyên; "Studio" là tên thương hiệu của shell chứ không phải URL mới. Tab `?tab=` đổi sang đoạn đường dẫn, vẫn nhận `?tab=` và chuyển hướng.
4. Route preview DEV tách thành mô-đun chỉ nạp trong DEV.
5. Bảo vệ `/my-tickets` bằng `PrivateRoute` ngay từ bước đầu tiên (lỗi `UX-F02`).
6. `state.from` khi đăng nhập chỉ chấp nhận đường dẫn nội bộ bắt đầu bằng `/` (chống chuyển hướng mở).

## 7. Ma trận vai trò - màn hình

Đầy đủ ở [`role-screen-matrix.csv`](role-screen-matrix.csv). Tóm tắt:

| Nhóm màn | Guest | USER | ORGANIZER | ADMIN | Device |
|---|---|---|---|---|---|
| Marketplace (xem) | Có | Có | Có | Có | - |
| Đặt chỗ / waitlist / thanh toán | Chuyển tới đăng nhập | Email đã xác minh | Email đã xác minh | Email đã xác minh | - |
| Personal Center | - | Của mình | Của mình | Của mình (admin xem chi tiết vé theo BA-12) | - |
| Studio | - | - | Sự kiện của mình | Mọi sự kiện | - |
| Admin Console | - | - | - | Có | - |
| Scanner | - | Không đủ chỉ với JWT | Không đủ chỉ với JWT | Không đủ chỉ với JWT | Thiết bị ACTIVE |

Ẩn giao diện chỉ là tiện lợi; mọi quyền do máy chủ kiểm. Tài nguyên không thuộc người gọi trả 404 giống "không tồn tại" và giao diện không được tiết lộ khác biệt.
