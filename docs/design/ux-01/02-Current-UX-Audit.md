# 02 - Kiểm toán UX hiện tại và kiến trúc frontend thực tế

Chi tiết từng phát hiện (vị trí, hành vi quan sát, tác động, đề xuất, loại bằng chứng): [`ux-findings.csv`](ux-findings.csv) - 38 mục (8 High, 22 Medium, 6 Low, 2 Info; 32 STATIC, 5 VISUAL-PRIOR, 1 UNVERIFIED).

## 1. Kiến trúc frontend thực tế (STATIC)

- Stack: React 19, Vite 8, Tailwind 4 (`@tailwindcss/vite`), react-router-dom 7, axios, `jsqr`, `qrcode`. Không có thư viện UI/component, state manager hay i18n.
- Khoảng 7.800 dòng JS/JSX/CSS trong `frontend/src`. 19 trang (page component), 29 thẻ `<Route>` (kể cả alias và route preview DEV). `App.jsx` chỉ bọc `<AppRoutes/>`; **không có layout dùng chung** - mỗi trang tự render `<Header/>` và `<Footer/>` (11 trang).
- Xác thực: `AuthContext` + `localStorage` (`access_token`, `refresh_token`, `user`); `axiosClient` làm mới token có chống đua (epoch). Phân quyền UI: `hasRole`, `PrivateRoute roles=[...]`. Chỉ là hỗ trợ trải nghiệm; server vẫn là nguồn quyết định.
- Mã chia lazy cho Checkin và 3 trang admin; còn lại import tĩnh.
- Tầng service tách tốt (`services/*.js`, `utils/*Presentation.js`), có 38 file trong `frontend/tests` (8 file test đơn vị chạy bằng `node --test`, còn lại là spec Playwright mocked và live theo batch).
- Ba hệ thống style: Tailwind inline (người mua, auth, landing); CSS theo trang `em-*`, `ad-*`, `ci-*` (manage, admin, checkin); không có token (`index.css` chỉ `@import "tailwindcss"`).
- Phụ thuộc ngược: `components/layout/AdminLayout.jsx` import CSS và `Icon` từ `pages/EventManagementPage/*` (`UX-F05`).

## 2. Kiểm kê chức năng (đã có / một phần / dự kiến / hoãn)

Nguồn: BA features (70 FR) đối chiếu mã nguồn frontend và controller backend. "FE" = có màn hình hoặc gọi dịch vụ trong frontend.

| Nhóm | Trạng thái trong cây cục bộ | Ghi chú |
|---|---|---|
| Danh tính (đăng ký, đăng nhập, làm mới, đăng xuất, xác minh, quên/đặt lại mật khẩu, hồ sơ) | Có (BE + FE) | Auth UI không có ARIA (`UX-F11`) |
| Admin người dùng (danh sách, role, khóa) | Có | |
| Sự kiện (tạo, sửa, xuất bản, hủy, lịch mở bán, danh mục, ảnh bìa) | Có | Hủy: thông báo nền có; không có phản hồi UI số người đã báo (`MAP-46`) |
| Loại vé, báo giá, coupon, bundle, khách mời | Có | |
| Giữ chỗ, hủy giữ chỗ, thanh toán (MOCK/FREE/VNPay), đồng bộ, hoàn tiền admin, hồ sơ nghĩa vụ tài chính | Có | Hồ sơ nghĩa vụ chỉ nằm trong tab Payments |
| Vé của tôi, gửi lại, chuyển nhượng, void | Có | Hiển thị tên sự kiện còn kém (`UX-F21`) |
| Waitlist (vào, xem, rời, offer) | Có | Ẩn trong một tab của "Vé của tôi" |
| Thiết bị soát vé | Một phần | UI thiết bị chỉ ADMIN; BATCH-07 đang đổi hợp đồng |
| Soát vé online | Có, nhưng BATCH-07 sửa nhiều | F7-07/F7-08 |
| Soát vé offline (xác minh cục bộ + hàng đợi) | Có trong mã hiện tại; **BATCH-07 đề xuất tắt trừ khi có cờ thiết bị chỉ định (BATCH-08)** | UI phải dự phòng trạng thái tạm thời |
| Lịch sử vào cổng phía máy chủ | Dự kiến (BATCH-07, chưa chấp nhận) | `MAP-31`, `MAP-39` |
| Dashboard/Timeline, báo cáo, CSV, analytics, lượt xem | Có | |
| Danh sách đơn hàng của tôi | Không có API | `MAP-41` |
| Tổng quan admin | Không có (có thể dựng từ list hiện có) | `MAP-40`, `MAP-43` |
| Ghế ngồi, phí dịch vụ, yêu thích, đăng nhập xã hội | Loại khỏi phạm vi | |

## 3. Tóm tắt phát hiện theo hạng mục yêu cầu

| Hạng mục | Kết luận chính | Phát hiện |
|---|---|---|
| Thứ bậc hình ảnh, bố cục | Thẻ + bo tròn nhất quán ở trang người mua, nhưng trang manage/admin/checkin có ngôn ngữ riêng | F04, F05 |
| Chữ | Nhiều chữ 9-11px; font Inter được khai báo nhưng không nạp | F13, F14 |
| Màu | Không có token; 3 tông tím/xanh gần giống | F03 |
| Khoảng cách / thành phần | Mỗi trang tự dựng nút, ô nhập, badge, dialog; icon nhân bản 106 lần | F04, F15, F31 |
| Điều hướng | Một thanh cho mọi vai trò; Soát vé hiện với khách; nút tìm kiếm không hoạt động | F01, F06, F20 |
| Responsive | Header hai tầng trên mobile; ít bằng chứng viewport | F20, F25, F37 |
| Trợ năng | Auth không ARIA; bỏ outline; chữ nhỏ; `lang="en"` | F11, F12, F13, F33 |
| Biểu mẫu | Mỗi form tự xử lý lỗi và hiện mật khẩu | F31 |
| IA | 8 tab trộn cấu hình/vận hành/phân tích; admin không có trang tổng quan | F16, F17 |
| Loading/Empty/Error | Fallback trần trụi; 404/403 inline | F09, F10 |
| Trạng thái giao dịch | Logic an toàn tốt (không đọc trạng thái lạ thành thành công); nhãn enum tiếng Anh | F22, F23, F36 |
| Xác nhận | Dùng `window.confirm/alert` | F08 |
| Thuật ngữ tiếng Việt | Nhìn chung tự nhiên; lẫn enum Anh, footer "All rights reserved" | F22, F38 |
| Mobile | Nhiều khối có thể tràn/cắt; chưa kiểm chứng | F20, F25, F37 |

## 4. Mẫu tốt cần giữ (bất biến)

1. Đồng hồ giữ chỗ dùng `serverTime` hiệu chỉnh độ lệch, không tin đồng hồ máy khách (Checkout).
2. `buyerDetail`: trạng thái không biết thì **không** thành "thành công" (paymentPresentation).
3. QR vé sinh cục bộ bằng `qrcode`, chỉ cho vé server đã phát hành (TicketQr).
4. Scanner: khóa bận, chống lặp 3 giây, UUID mỗi lượt quét giữ khi thử lại, lưu trước khi gửi mạng (checkinService).
5. Thông báo thanh toán thử nghiệm hiển thị rõ khi MOCK.
6. EventCard: liên kết phủ + `focus-within` ring.

## 5. Khoảng trống bằng chứng

Không có ảnh chụp mới (chưa cài trình duyệt Playwright; cấm cài ở UX-01). Việc quét viewport 320-1536 px cho 36 màn hình chuyển sang UX-02 (`12-QA-and-Acceptance.md`, mục viewport sweep). Ảnh `VISUAL-PRIOR` có thể phản ánh trạng thái dữ liệu fixture (vd. `UX-F23`), nên được ghi nhận là "cần xác minh nguyên nhân".
