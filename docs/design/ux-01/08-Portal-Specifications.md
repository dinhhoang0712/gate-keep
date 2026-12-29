# 08 - Đặc tả năm portal

Màn hình và mã (`MKT-xx`, `PC-xx`, `ORG-xx`, `ADM-xx`, `SCN-xx`) lấy từ [`screen-inventory.csv`](screen-inventory.csv). Trạng thái nghiệp vụ lấy từ [`ui-state-matrix.csv`](ui-state-matrix.csv). Wireframe là bố cục chức năng; bản mock độ trung thực cao (hi-fi) là sản phẩm của UX-02 sau khi duyệt hướng; mục 7 cung cấp **đặc tả kích thước hi-fi** cho các màn quan trọng nhất.

---

## 1. Event Marketplace (MKT)

| Mục | Đặc tả |
|---|---|
| Đối tượng | Khách ẩn danh (P1), người mua (P2) |
| Bố cục | PublicShell: header 64 px (logo, tìm kiếm, "Vé của tôi", menu tài khoản/đăng nhập), nội dung <=1280 px, footer |
| Điều hướng | Header ngang; mobile: header gọn + tab dưới khi đã đăng nhập; breadcrumb ở chi tiết/checkout |
| Module | Khám phá, Mua, Truy cập |
| Màn | MKT-01 Giới thiệu; 02 Catalog; 03 Chi tiết + chọn vé; 04 Checkout; 05 Kết quả; 06 Cổng thanh toán; 07 404/403; SHR-01..05 |
| Tác vụ chính | Tìm sự kiện; chọn vé và thấy giá cuối; giữ chỗ; thanh toán; biết kết quả |
| Responsive | 1 cột mobile; bộ chọn vé dính đáy mobile ("Tiếp tục - 240.000 ₫"); lưới sự kiện 1/2/3/4 cột |
| Hướng thị giác | Ảnh sự kiện lớn, nhấn thương hiệu, khoảng trắng rộng |
| Component dùng chung | Button, Field, Dialog, Alert, Toast, Skeleton, StatusBadge |
| Component riêng | EventCard, TicketTypePicker, QuantityStepper, QuotePanel, ReservationTimer, PaymentStatusPanel |
| Lỗi | 409 hết vé -> gợi ý hàng đợi; 403 chưa xác minh email -> hướng dẫn xác minh + gửi lại; 429 -> thử lại sau; mạng -> Thử lại |
| Phân quyền | Xem công khai; hành động mua chuyển tới `/login` và quay lại đúng trang; email chưa xác minh bị chặn có giải thích |

**Wireframe MKT-03 (desktop >=1024 px)**
```text
+----------------------------------------------------------------------------------+
| Gate-Keep   [ Tìm sự kiện...        ]            Vé của tôi   (T) Trương Văn Hùng v|
+----------------------------------------------------------------------------------+
| Khám phá > Techconnect Summit 2027                                               |
| +-------------------------------------------------+ +--------------------------+ |
| |                 ẢNH BÌA 16:9                    | | Chọn vé                  | |
| +-------------------------------------------------+ | ( ) Vé Sinh viên 120.000₫| |
|  HỘI THẢO  •  Đang mở bán                          |     còn 12 vé            | |
|  Techconnect Summit 2027                           | (•) Vé Thường    250.000₫| |
|  Lịch: Th 7, 11/01/2027 16:09 - 19:00              |     [-] 2 [+]            | |
|  Địa điểm: Trung tâm Hội nghị Sông Hồng, Hà Nội    | Mã giảm giá [______][Áp] | |
|  Giới thiệu ...                                    | ------------------------ | |
|                                                    | Tạm tính     500.000 ₫   | |
|                                                    | Giảm          50.000 ₫   | |
|                                                    | Tổng         450.000 ₫   | |
|                                                    | [   Giữ chỗ và thanh toán ]| |
|                                                    | Giữ chỗ 10 phút. Giá là  | |
|                                                    | báo giá, chốt khi đặt.   | |
|                                                    +--------------------------+ |
+----------------------------------------------------------------------------------+
```

**Wireframe MKT-03 (mobile 390 px)**
```text
+------------------------------+
| Gate-Keep        [Tìm] (T)    |
+------------------------------+
| [        ẢNH BÌA 16:9      ] |
| HỘI THẢO • Đang mở bán       |
| Techconnect Summit 2027      |
| T7, 11/01/2027 · 16:09       |
| Trung tâm Hội nghị Sông Hồng |
| [Giới thiệu] [Vé] [Địa điểm] |
| (• ) Vé Thường 250.000 ₫     |
| ...                          |
+------------------------------+
| 2 vé · 450.000 ₫  [Tiếp tục] |  <- thanh dính đáy, 56 px
+------------------------------+
```

**Wireframe MKT-04 Checkout (desktop và mobile)**
```text
Desktop                                          Mobile
+--------------------------+ +--------------+   +----------------------------+
| Thanh toán đơn đặt chỗ   | | Tóm tắt      |   | Còn lại  09:59  (bền, dính)|
| Giữ chỗ còn  09:59       | | 2 vé         |   | Techconnect Summit 2027    |
| (đếm theo giờ máy chủ)   | | Tạm tính ... |   | 2 vé · 450.000 ₫           |
| Vé: Thường x2            | | Giảm   ...   |   | Phương thức: ( ) VNPay     |
| Người dùng vé: ...       | | Tổng 450.000₫|   |             ( ) Thử nghiệm |
| Phương thức:             | | [Thanh toán] |   | [Thanh toán 450.000 ₫]     |
|  ( ) VNPay  ( ) Thử nghiệm| | Hủy giữ chỗ  |   | Hủy giữ chỗ                |
| [!] Thanh toán thử nghiệm| +--------------+   +----------------------------+
|     không phát sinh tiền |
+--------------------------+
```

---

## 2. Personal Center (PC)

| Mục | Đặc tả |
|---|---|
| Đối tượng | Người mua đã đăng nhập, người giữ vé (P2, P3) |
| Bố cục | AccountShell: header công khai + tiêu đề trang + điều hướng con (Vé / Hàng đợi / Hồ sơ); mobile có tab dưới |
| Điều hướng | `/account/tickets`, `/account/waitlist`, `/account/profile` |
| Module | Vé, Hàng đợi, Tài khoản |
| Màn | PC-01 Danh sách vé; 02 Chi tiết + QR; 03 Chuyển nhượng (dialog); 04 Hàng đợi; 05 Hồ sơ; 06 Đơn hàng (hoãn) |
| Tác vụ chính | Mở QR ở cổng; chuyển nhượng; trả lời offer; hiểu vì sao vé không dùng được |
| Responsive | Danh sách thẻ 1 cột mobile, 2 cột >=1024; chi tiết vé một cột, QR >= 240 px |
| Hướng thị giác | Gần Marketplace nhưng gọn, ưu tiên thông tin vé |
| Dùng chung | Dialog, Toast, StatusBadge, Skeleton, EmptyState |
| Riêng | TicketCard, TicketQr, TransferDialog, WaitlistCard, OfferCountdown |
| Lỗi | 404 vé người khác = như không tồn tại; 409 chuyển nhượng -> hiển thị lý do máy chủ (hết lượt, quá hạn, đã quét); 429 gửi lại |
| Phân quyền | JWT bắt buộc (sửa `UX-F02`); chỉ dữ liệu của mình |

**Wireframe PC-02 (mobile 390 px)**
```text
+------------------------------+
| ‹ Vé của tôi                 |
+------------------------------+
| Techconnect Summit 2027      |
| [Vé hợp lệ]                  |
| T7, 11/01/2027 · 16:09-19:00 |
| Trung tâm Hội nghị Sông Hồng |
|     +------------------+     |
|     |   ▓▓ QR  240px+  |     |
|     +------------------+     |
|  VE-9B1D · Lê Thu Vy         |
|  Tăng độ sáng màn hình       |
| [Chuyển nhượng] [Gửi lại]    |
| ▸ Điều kiện chuyển nhượng    |
+------------------------------+
```

---

## 3. Organizer Studio (ORG)

| Mục | Đặc tả |
|---|---|
| Đối tượng | Nhà tổ chức (P4), admin khi quản lý sự kiện |
| Bố cục | StudioShell: thanh trên (portal hiện tại, tìm sự kiện, avatar) + sidebar 248 px; vùng nội dung có tiêu đề trang, hành động chính ở phải |
| Điều hướng | Sidebar nhóm: Tổng quan - Thiết lập (Loại vé, Mã giảm giá, Khách mời, Thiết bị) - Bán hàng (Vé) - Ngày diễn ra (Live, Lịch sử vào cổng) - Báo cáo |
| Module | Sự kiện, Thiết lập, Bán hàng, Ngày diễn ra, Báo cáo |
| Màn | ORG-01..11 |
| Tác vụ chính | Tạo và xuất bản đúng; theo dõi bán vé; vận hành cổng; báo cáo |
| Responsive | Sidebar thành drawer <1024 px; bảng thành thẻ <768 px; thao tác chính nằm trong thanh dính đáy trên mobile |
| Hướng thị giác | Trung tính, mật độ vừa, nhấn thương hiệu ở hành động chính |
| Dùng chung | DataTable, FilterBar, Dialog/Drawer, Stepper/Checklist, StatTile |
| Riêng | EventForm, ReadinessChecklist, TicketTypeForm, CouponForm, GuestImport, DeviceKeyDialog, LiveStats, SalesChart |
| Lỗi | 404 = sự kiện không tồn tại hoặc của người khác (giao diện không phân biệt); 409 xung đột trạng thái; lỗi lô khách mời theo dòng |
| Phân quyền | ORGANIZER thấy sự kiện của mình; ADMIN thấy mọi sự kiện với chỉ báo "Quản trị viên" |

**Wireframe ORG-03 (desktop)**
```text
+------------------------------------------------------------------------------------+
| Studio · Sự kiện > Techconnect Summit 2027  [Nháp]          [Xem công khai][Xuất bản]|
+------------------+-----------------------------------------------------------------+
| Tổng quan        | Sẵn sàng xuất bản  3/4                                          |
| THIẾT LẬP        |  [v] Thông tin cơ bản  [v] Loại vé  [v] Lịch mở bán             |
|  Loại vé         |  [ ] Thiết bị soát vé (chưa có - Thêm thiết bị)                 |
|  Mã giảm giá     | +-------------+ +-------------+ +-------------+ +-------------+ |
|  Khách mời       | | Vé hợp lệ   | | Đã vào      | | Doanh thu   | | Đang giữ    | |
|  Thiết bị        | | 312         | | 0           | | 25.0 tr ₫   | | 8           | |
| BÁN HÀNG         | |             | |             | | (mô phỏng?) | |             | |
|  Danh sách vé    | +-------------+ +-------------+ +-------------+ +-------------+ |
| NGÀY DIỄN RA     |  Doanh số 30 ngày [biểu đồ + bảng thay thế]                    |
|  Live · Vào cổng |  Top loại vé | Mã giảm giá nổi bật                              |
| BÁO CÁO          |                                                                 |
+------------------+-----------------------------------------------------------------+
```
Danh sách "Sẵn sàng xuất bản" chỉ là gợi ý phía giao diện (`MAP-44`); máy chủ quyết định xuất bản. Thẻ doanh thu hiển thị nhãn "mô phỏng" khi nguồn thanh toán là MOCK.

---

## 4. Admin Console (ADM)

| Mục | Đặc tả |
|---|---|
| Đối tượng | Quản trị hệ thống (P5) |
| Bố cục | AdminShell: sidebar 248 px, tiêu đề trang, vùng lọc, bảng/chi tiết |
| Điều hướng | Tổng quan, Người dùng, Thiết bị, Thanh toán và hồ sơ tài chính |
| Module | Tổng quan, Người dùng, Thiết bị, Tài chính |
| Màn | ADM-01..05 |
| Tác vụ chính | Đổi role/khóa; tra cứu thanh toán; hoàn tiền; xử lý hồ sơ nghĩa vụ; thu hồi thiết bị |
| Responsive | Ưu tiên desktop; tối thiểu usable ở 768 px; bảng cuộn ngang có nhãn cố định cột đầu |
| Hướng thị giác | Rất trung tính, mật độ cao; nhấn đỏ chỉ ở thao tác phá hủy |
| Riêng | UserRoleDialog, PaymentLookup, PaymentDetail, ProviderEventsTable, FinancialCaseTimeline, DispositionDialog, RefundDialog |
| Lỗi | Last ADMIN guard (409) giải thích; 404 mã không tồn tại; lỗi nhà cung cấp hiển thị an toàn |
| Phân quyền | ADMIN; role kiểm trên máy chủ mỗi lần (xác thực quyền hiện tại, không chỉ JWT) |

**Wireframe ADM-05 (desktop)**
```text
+------------------+-----------------------------------------------------------------+
| Quản trị         | Thanh toán > Hồ sơ #8f21...                    [Chưa xử lý]     |
|  Tổng quan       | Giao dịch: txn-... | VNPay | 450.000 ₫ (từ máy chủ) | REFUND_REQ|
|  Người dùng      | +--------------------------+  +-------------------------------+ |
|  Thiết bị        | | Dòng thời gian           |  | Hành động                     | |
|  Thanh toán  <   | | 10:02 IPN nhận           |  | ( ) Ghi nhận hành động        | |
|                  | | 10:05 Payment FAILED     |  | ( ) Yêu cầu đối soát VNPay    | |
|                  | | 10:07 VNPay xác nhận thu |  | ( ) Đóng (giao dịch mô phỏng) | |
|                  | | 10:07 REFUND_REQUIRED    |  | Lý do (1-500) [__________]    | |
|                  | +--------------------------+  | [Xác nhận đã xem] [Thực hiện] | |
+------------------+-----------------------------------------------------------------+
```

---

## 5. Scanner Portal (SCN)

| Mục | Đặc tả |
|---|---|
| Đối tượng | Nhân viên cổng (P6), xác thực bằng khóa thiết bị |
| Bố cục | ScannerShell toàn màn hình, không header marketplace; thanh trạng thái 48 px (sự kiện, kết nối, hàng đợi chờ, menu thiết bị) |
| Điều hướng | Không điều hướng ra ngoài; menu thiết bị: đổi chế độ, camera, lịch sử, thoát (xác nhận) |
| Module | Thiết lập, Quét, Kết quả/Lịch sử |
| Màn | SCN-01, SCN-02 |
| Tác vụ chính | Quét -> thấy kết quả -> quét tiếp |
| Responsive | Dọc điện thoại; ngang máy tính bảng; desktop với máy quét phần cứng |
| Hướng thị giác | Tương phản cao, chữ rất lớn, màu `solid` + chữ trắng + biểu tượng lớn + chữ |
| Riêng | ScannerViewport, ScanResultCard, ScanHistoryList, DeviceSetup, ConnectionStatus |
| Lỗi | Quyền camera bị từ chối; trình duyệt không hỗ trợ; DEVICE_REVOKED chặn; mất mạng -> "CHƯA XÁC NHẬN - KHÔNG CHO VÀO" |
| Phân quyền | Chỉ khóa thiết bị ACTIVE; JWT người dùng không đủ (BA-12); giao diện không đưa khóa vào URL/log |

Thiết kế bám `batch-07/15-Web-Scanner-and-Device-UI.md`: khóa bận trong lúc chờ, thất bại mạng không bao giờ hiện thành công, giữ UUID để thử lại, thông điệp EVENT_CANCELLED/EVENT_NOT_ACTIVE/409, chọn camera, đường offline tắt trừ khi có cờ chỉ định (BATCH-08). Lựa chọn nơi lưu khóa thuộc quyết định BATCH-07 (D-B07), UX chỉ cung cấp giao diện che khóa.

**Wireframe SCN-01 (mobile dọc)**
```text
+------------------------------+
| Techconnect · ● Online · 0 chờ ≡|
+------------------------------+
|  +------------------------+  |
|  |  [ viewfinder camera ] |  |
|  |   +----------------+   |  |
|  |   |  khung quét    |   |  |
|  |   +----------------+   |  |
|  +------------------------+  |
| [Camera][Máy quét][Nhập tay] |
+------------------------------+
|  ┌──────────────────────┐    |
|  │ ✓  CHO VÀO           │    |  nền xanh solid, chữ trắng 40px
|  │ Vé Thường · lượt 1/1 │    |
|  │ Lê Thu Vy            │    |
|  └──────────────────────┘    |
| ▸ Lịch sử gần đây (5)        |
+------------------------------+
```
Các biến thể kết quả: `⚠ VÉ ĐÃ DÙNG` (cam), `✕ TỪ CHỐI · {lý do}` (đỏ), `? CHƯA XÁC NHẬN - KHÔNG CHO VÀO` (cam, kèm "Thử lại"), `⛔ THIẾT BỊ KHÔNG ĐƯỢC PHÉP` (đỏ, chặn quét).

**Wireframe SCN-01 (máy tính bảng ngang)**
```text
+--------------------------------------------------------------+
| Techconnect · ● Online · 0 chờ                         ≡     |
+-------------------------------+------------------------------+
|  [ viewfinder lớn ]           |  ┌────────────────────────┐  |
|                               |  │ ✓ CHO VÀO              │  |
| [Camera][Máy quét][Nhập tay]  |  └────────────────────────┘  |
|                               |  Lịch sử (10)  [Lọc ▾]       |
+-------------------------------+------------------------------+
```

---

## 6. Cách các portal dùng chung

| Lớp | Dùng chung giữa | Không dùng chung |
|---|---|---|
| `ui` (token, Button, Field, Dialog, Table, Badge, Alert, Toast, Icon, Skeleton) | cả 5 portal | - |
| `domain` (StatusBadge map, MoneyText, TicketCard, PaymentTimeline) | MKT, PC, ORG, ADM | SCN dùng chung bảng outcome nhưng giao diện riêng |
| `layout` | mỗi portal một shell | không import chéo giữa shell |
| Dịch vụ API, `AuthContext`, quyền | cả 5 (SCN dùng `deviceAuth` riêng) | Khóa thiết bị không đi qua `AuthContext` |

---

## 7. Đặc tả kích thước hi-fi cho màn quan trọng

**ScanResultCard** (điện thoại dọc 390 px)
- Thẻ rộng toàn chiều (lề 16), cao tối thiểu 220 px, bo 20, nền `semantic.*.solid`, chữ trắng.
- Biểu tượng 64 px; tiêu đề 40/44 đậm; chi tiết 20/28; dòng meta 14/20 (`neutral` trên nền màu dùng trắng 90%).
- Kiểm tương tác: thẻ không có nút nhỏ hơn 56 px; "Thử lại" (chưa xác nhận) rộng toàn thẻ.
- Tương phản (đã tính): trắng/`#067647` 5,69; trắng/`#b42318` 6,57; trắng/`#b54708` 5,43.

**ReservationTimer** (checkout)
- Hộp 100% chiều rộng cột, nền `semantic.info.bg` + viền; số `32/40` số bảng; nhãn "Giữ chỗ còn".
- <5 phút chuyển `warning`; <1 phút `danger`; hết hạn thay bằng S-RES-EXPIRED.

**TicketQr** (chi tiết vé)
- Vùng trắng bao QR 8 px, QR >= 240 px và tối đa 320 px; bên dưới mã vé (mono 14) và người giữ.

**Nút chính trong thanh dính đáy (mobile)**
- Cao 56, rộng toàn chiều trừ lề 16, vùng an toàn `env(safe-area-inset-bottom)`; tóm tắt số vé và tiền ở bên trái.

Bản mock hi-fi có màu thật, ảnh và đo trên thiết bị sẽ được dựng ở UX-02 (prototype), không phải ở nghiên cứu này.
