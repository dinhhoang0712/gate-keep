# 06 - Hệ thiết kế Gate-Keep (đề xuất)

Token máy đọc được: [`design-tokens.json`](design-tokens.json) (24 phép kiểm tương phản, 0 lỗi sau khi sửa viền ô nhập). **Không thêm dependency**: token đặt trong Tailwind 4 `@theme` (CSS), icon là một registry SVG nội bộ.

## 1. Định hướng thương hiệu

- **Cá tính:** đáng tin, rõ ràng, nhanh; sôi động ở khu khám phá, điềm tĩnh ở khu vận hành.
- **Giữ:** tên Gate-Keep, biểu tượng vé xoay nhẹ, màu xanh chủ đạo `#4353ff` (đang dùng 52 lần; đạt 5,36:1 với chữ trắng). *Quyết định D-UX-02 chờ xác nhận.*
- **Hai "giọng" trên cùng một hệ token:**
  - *Marketplace/Personal:* ảnh sự kiện lớn, nhiều khoảng trắng, bo góc lớn, nhấn thương hiệu.
  - *Studio/Admin/Scanner:* trung tính, mật độ cao hơn, ít trang trí, nhấn thương hiệu chỉ ở hành động chính. (Tham chiếu Linear/Stripe ở `03`.)
- **Không dùng:** gradient nền chữ, emoji làm icon, minh họa gây hiểu nhầm trạng thái thật.

## 2. Màu

| Nhóm | Token | Ghi chú |
|---|---|---|
| Brand | `brand.50..900` (500 = `#4353ff`, 600 = hover `#3340e6`, 700 = active) | `#6345ff`, `#8900ff` bị loại |
| Trung tính | `neutral.0..900` (slate) | Chữ chính 900; chữ phụ 600; 500 chỉ trên nền trắng |
| Ngữ nghĩa | `success`, `warning`, `danger`, `info`, `neutral` mỗi loại có `bg`, `border`, `fg`, `solid` | Chip: nền nhạt + viền + chữ `fg`; nút/thẻ quét: `solid` + chữ trắng |
| Vai trò | `text.*`, `surface.*`, `border.*`, `action.*` | Component chỉ dùng token vai trò |

Quy tắc: không truyền đạt trạng thái chỉ bằng màu (luôn kèm chữ và biểu tượng); viền cho control phải dùng `border.input` (`neutral.500`, 4,76:1) vì `border.default` (1,48:1) và `border.strong` (2,56:1) chỉ là đường kẻ trang trí (WCAG 1.4.11). `neutral.500` đạt 4,5:1 trên trắng nhưng chỉ 4,34:1 trên `surface.sunken`, nên không dùng ở đó.

## 3. Chữ và phông tiếng Việt

- **Mặc định hiện tại phải xử lý:** `Inter` được khai báo trong CSS scanner nhưng không nạp; phần còn lại dùng ngăn xếp mặc định Tailwind (UX-F14).
- **Đề xuất:** ngăn xếp hệ thống làm mặc định (không tốn tải, hoạt động ngoại tuyến, hỗ trợ tiếng Việt đầy đủ trên Windows/macOS/Android/iOS) và **đánh giá** hai ứng viên tự lưu trữ có bộ chữ Việt: Inter, Be Vietnam Pro (thiết kế cho tiếng Việt), Plus Jakarta Sans. Việc nhúng font là thay đổi tài sản và có ảnh hưởng PWA/offline của scanner; chờ quyết định D-UX-03. **Chưa kiểm tra render bằng trình duyệt** (không có runtime).
- **Phép thử đánh giá font (UX-02):** trang mẫu dấu chồng ("Ệ Ặ Ỗ Ữ Ẩ Ằ"), tiêu đề 2 dòng, chip 12px, số tiền "1.250.000 ₫" với số bảng (tabular), trên 4 hệ điều hành.
- **Thang cỡ:** 12/14/16/18/20/24/30/36/48 (dòng 16-56); scanner: tiêu đề kết quả 40, chi tiết 20. Tối thiểu 12 px, thân 14-16 px, line-height >= 1,4 cho dấu chồng. Số tiền, đếm ngược, bộ đếm dùng số bảng.

## 4. Khoảng cách, lưới, breakpoint, hình khối

- Đơn vị 4 px: 0,4,8,12,16,20,24,32,40,48,64,80.
- Lưới: 4 cột mobile (<640), 8 cột 640-1023, 12 cột >=1024; nội dung tối đa 1280 px; lề 16/24/32 px; cột đọc 720 px.
- Breakpoint trùng mặc định Tailwind (640/768/1024/1280/1536); **hỗ trợ tối thiểu 320 px** (reflow, WCAG 1.4.10).
- Bo góc 6/10/14/20; bóng 4 mức (0-3); z-index: sticky 20, drawer 40, dialog 50, toast 60.
- Header 56/64 px; sidebar Studio/Admin 248 px (thu gọn 72).

## 5. Biểu tượng

Một component `Icon` với registry ~40 biểu tượng outline 24/20/16 (vé, lịch, địa điểm, đồng hồ, cảnh báo, khóa, thiết bị, quét, v.v.). Thay thế 106 SVG nhúng, emoji (EventCard) và ký tự chữ (✓ × ⌁). Mặc định `aria-hidden`; khi đứng một mình bắt buộc nhãn.

## 6. Chuyển động

Thời lượng 80/140/200/320 ms, easing chuẩn `cubic-bezier(0.2, 0, 0, 1)`. Chuyển động chỉ để báo thay đổi trạng thái (mở dialog, toast, kết quả quét). `prefers-reduced-motion`: bỏ dịch chuyển, giữ mờ dần; tắt đường quét của camera. Không tự phát chuyển động >5 giây không có điều khiển dừng (WCAG 2.2.2).

## 7. Trợ năng (mục tiêu WCAG 2.2 AA)

| Yêu cầu | Biện pháp trong hệ thiết kế |
|---|---|
| 1.4.3, 1.4.11 Tương phản | Token đã kiểm; viền control dùng `border.input` |
| 1.4.4, 1.4.10 Phóng/reflow | Đơn vị rem; không tràn ngang ở 320 px |
| 2.4.7, 2.4.11 Tiêu điểm | `:focus-visible` toàn cục 2 px + offset 2 px màu `brand.600`; `scroll-padding-top` bằng chiều cao header để header dính không che phần tử đang focus |
| 2.5.8 Kích thước mục tiêu | >= 44 px (scanner 56 px); tối thiểu theo WCAG là 24 px |
| 3.3.1, 3.3.3 Lỗi biểu mẫu | `Field` gắn nhãn, gợi ý và lỗi; gợi ý sửa lỗi bằng tiếng Việt |
| 3.3.7 Nhập dư thừa | Tự điền holderName/email từ hồ sơ khi hợp lệ |
| 4.1.3 Thông điệp trạng thái | Toast/Alert dùng live region; kết quả quét `assertive` cho từ chối/chưa xác nhận |
| 3.1.1, 2.4.2 | `lang="vi"`, tiêu đề tài liệu theo route |
| 1.3.1 Cấu trúc | Landmark, một `h1`, bảng ngữ nghĩa |

## 8. Responsive

| Dải | Hành vi |
|---|---|
| 320-479 | Một cột; tab dưới (Personal); bảng thành thẻ; dialog thành bottom sheet |
| 480-767 | Một cột rộng, lưới sự kiện 1-2 cột |
| 768-1023 | Hai cột; sidebar thành drawer |
| 1024-1279 | Sidebar cố định; bảng đầy đủ |
| >=1280 | Nội dung tối đa 1280; bảng dày |

Scanner: dọc trên điện thoại (viewfinder trên cùng, thẻ kết quả dưới), ngang trên máy tính bảng (viewfinder trái, kết quả phải), desktop có máy quét phần cứng (ô nhập luôn focus, kết quả cỡ lớn).

## 9. Từ điển thuật ngữ (khởi đầu)

| Kỹ thuật | Hiển thị |
|---|---|
| RESERVED | Đang giữ chỗ |
| ISSUED | Vé hợp lệ |
| TRANSFERRED | Đã chuyển nhượng |
| VOID | Đã bị vô hiệu hóa |
| REFUNDED | Đã hoàn tiền |
| CANCELLED | Đã hủy |
| PENDING | Đang chờ thanh toán |
| REFUND_REQUIRED | Cần hoàn tiền |
| ACTIVE / REVOKED | Đang hoạt động / Đã thu hồi |
| DUPLICATE | Vé đã dùng |
| Waitlist | Hàng đợi |
| Check-in | Soát vé / Vào cổng |

Danh sách đầy đủ gắn với `ui-state-matrix.csv`; mã kỹ thuật chỉ hiện ở dòng chi tiết nhỏ cho Admin.
