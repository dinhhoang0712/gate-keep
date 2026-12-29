# Báo cáo UX-01: nghiên cứu UI/UX và kiến trúc frontend (Product Experience 2.0)

Trạng thái: nghiên cứu hoàn tất, **dừng tại cổng UX design review**. Không sửa mã production, không cài dependency, không đụng mobile, không tạo nhánh/worktree, không stage, không commit, không push. Chi tiết và nguồn nằm ở các tài liệu `00`-`13` và 9 artifact máy đọc được cùng thư mục.

Ảnh chụp nguồn: `main` @ `01ad01fff18f9706ccfa13cce5d891aa7fbad530`; working tree có công việc BATCH-07 chưa chấp nhận (backend; cuối phiên quan sát thêm 12 file frontend do BATCH-07 sửa song song, UX-01 không tạo thay đổi nào ở đó). Phát hiện về scanner/thiết bị/route có thể đã lỗi thời, cần đọc lại ở UX-02. Không so sánh với GitHub. Không có ảnh chụp mới (xem mục giới hạn).

## 1. Kiến trúc frontend thực tế
React 19 + Vite 8 + Tailwind 4 + react-router 7 + axios; ~7.800 dòng, 19 page component, 29 thẻ `<Route>`. Không có shell/layout dùng chung (11 trang tự render Header/Footer). Ba hệ style cùng tồn tại (Tailwind inline, CSS theo trang, CSS nén). Không có token. Phụ thuộc chéo: `AdminPayments` nạp CSS của ba trang khác; `components/layout/AdminLayout` import từ `pages/`. Tầng `services/` và `utils/*Presentation` tách tốt, có test. Chi tiết: `02`.

## 2. Kiểm kê màn hình đầy đủ
36 màn logic (32 hiện có, 3 mới, 1 hoãn) theo 6 nhóm: MKT 7, SHARED 5, PC 6, ORG 11, ADM 5, SCN 2. `screen-inventory.csv`.

## 3. Phát hiện UI/UX hiện có
38 phát hiện (8 High, 22 Medium, 6 Low, 2 Info); 32 từ mã nguồn, 5 từ ảnh batch-05/06, 1 chưa kiểm chứng. Nổi bật: một thanh điều hướng cho mọi vai trò và "Soát vé" hiện với khách; `/my-tickets` không được bảo vệ; nút tìm kiếm ở header không hoạt động ngoài một trang; không có token (màu xanh lặp 52 lần); dùng `window.alert/confirm`; auth không có ARIA; chữ 9-11px; khóa thiết bị trong `localStorage`; kết quả offline "ACCEPTED" hiện thành công (F7-07). Cũng có 6 mẫu an toàn tốt cần giữ. `ux-findings.csv`.

## 4. Nghiên cứu đối thủ
Ticketbox, Eventbrite, pretix, Stripe, Linear (và Ticketmaster làm tham chiếu đồng hồ giữ chỗ). Chỉ ghi điều nguồn công khai nói rõ; Ticketbox: không tìm thấy thông tin về thời gian giữ vé và giao QR. Rút ra 7 mẫu áp dụng được. `03`.

## 5. Persona (giả thuyết)
6 persona: khách ẩn danh, người mua, người giữ vé, nhà tổ chức, quản trị, nhân viên soát vé. Chưa kiểm chứng bằng người dùng thật. `04`.

## 6. Hành trình
24 hành trình từ khám phá tới báo cáo vận hành, bám trạng thái chuẩn của BA, không có luồng thương mại ngoài FR. `04`.

## 7. Kiến trúc sản phẩm đề xuất
Một SPA, năm portal có shell riêng (Marketplace, Personal Center, Organizer Studio, Admin Console, Scanner Portal) cùng backend, `AuthContext` và UI kit. Không thêm role JWT; thiết bị soát vé dùng khóa riêng, nằm ngoài workspace switcher. `05`.

## 8. Đặc tả năm portal
Mỗi portal: đối tượng, bố cục, điều hướng, module, màn, tác vụ chính, responsive, hướng thị giác, component chung/riêng, lỗi, phân quyền; kèm wireframe desktop, tablet và mobile cho các màn then chốt. `08`.

## 9. Phân cấp module
Cấp 1-3 của từng portal ở `05` mục 3 (ví dụ Studio: Sự kiện / Thiết lập / Bán hàng / Ngày diễn ra / Báo cáo).

## 10. Sơ đồ site đề xuất
`05` mục 2: sơ đồ cây toàn sản phẩm; `route-mapping.csv`: 34 dòng (17 giữ, 8 di chuyển, 4 alias, 3 mới, 1 đổi, 1 cải thiện). Route hợp đồng không đổi: `/checkout/:reservationId` (email waitlist backend), `/payment-result` và `/payment/result` (return URL VNPay), `/reset-password`, `/verify-email`, `/checkin`.

## 11. Hệ thiết kế
Giữ xanh `#4353ff`, gom 3 tông về token; palette trung tính + 5 nhóm ngữ nghĩa; 24 phép kiểm tương phản đạt (phát hiện và sửa lỗi viền ô nhập 2,56:1 -> `border.input` 4,76:1); thang cỡ chữ tối thiểu 12px; lưới, breakpoint trùng Tailwind, tối thiểu 320 px; chuyển động và `prefers-reduced-motion`; mục tiêu WCAG 2.2 AA. Phông tiếng Việt: **chưa kiểm tra render**, cần phép thử dấu chồng ở UX-02. `06`, `design-tokens.json`.

## 12. Kiểm kê component
34 component (P0: 13, P1: 14, P2: 7) với biến thể, kích thước, trạng thái, trợ năng, phạm vi tái sử dụng và mã bị thay. `component-inventory.csv`, `07`.

## 13. Thiết kế responsive
Năm dải (320-479 / 480-767 / 768-1023 / 1024-1279 / >=1280); bảng thành thẻ, sidebar thành drawer, tab dưới trên mobile, nút chính dính đáy; scanner dọc/ngang/máy quét phần cứng. `06` mục 8, `08`.

## 14. Trợ năng
Ánh xạ từng tiêu chí WCAG 2.2 (1.4.3, 1.4.11, 1.4.10, 2.4.7, 2.4.11, 2.5.8, 3.3.1, 3.3.7, 4.1.3...) sang biện pháp trong hệ thiết kế; hiện trạng: auth không ARIA, bỏ outline, `lang="en"`. `06` mục 7, `UX-AC-A11Y-*`.

## 15. UX theo trạng thái nghiệp vụ
36 trạng thái: giữ chỗ, thanh toán (kể cả chờ, đang xác minh, đã thu chờ phát hành, cần hoàn tiền), vé (kể cả VOID/REFUNDED/TRANSFERRED), hàng đợi, thiết bị, kết quả quét (kể cả "chưa xác nhận" và offline tạm thời trong tương lai), sự kiện, hồ sơ tài chính, trạng thái chung. Mỗi trạng thái có nhãn, tông, hành động chính và điều **cấm hiển thị**. Bất biến: không hiển thị thành công trước xác nhận của máy chủ; MOCK không phải doanh thu thật; không có trạng thái vé "đã dùng". `09`, `ui-state-matrix.csv`.

## 16. Ánh xạ API
46 dòng: 36 đã có ở FE, 5 chờ BATCH-07, 3 chưa có API, 2 chỉ giao diện. `10`, `api-screen-mapping.csv`.

## 17. Năng lực API còn thiếu (đăng ký cho Technical Lead)
GAP-01 danh sách đơn đặt chỗ của tôi; GAP-02 tóm tắt admin; GAP-03 tên sự kiện trong tóm tắt vé (cần xác nhận DTO); GAP-04 phân tách doanh thu mô phỏng/thật trong báo cáo; GAP-05 phản hồi sau hủy sự kiện; GAP-06 `remaining` và trạng thái bán nhất quán; GAP-07 hợp đồng BATCH-07; GAP-08 hạn offer waitlist theo giờ máy chủ. Không có API nào được phát minh là "đã hoạt động". `10` mục 3.

## 18. Đề xuất kiến trúc frontend
Giữ React/Vite/Tailwind; cấu trúc `app / portals / shared / styles`; quy tắc phụ thuộc kiểm bằng ESLint `no-restricted-imports`; `RequireRole` và switcher dùng chung một nguồn quyền; Scanner có `deviceAuth` riêng; trích `Dialog/Field/Icon/Table` khỏi `managementUi` để cắt phụ thuộc chéo. `11`.

## 19. Wireframe
Catalog/chi tiết sự kiện (desktop, mobile), Checkout (desktop, mobile), chi tiết vé QR (mobile), Studio overview (desktop), Admin hồ sơ tài chính (desktop), Scanner (điện thoại dọc, máy tính bảng ngang). Mock hi-fi màu thật là việc của UX-02; đã có đặc tả kích thước hi-fi cho các thành phần an toàn quan trọng. `08`.

## 20. Lộ trình triển khai
UX-02 (prototype và duyệt) -> M0 việc nhỏ -> M1 nền tảng -> M2 shell và route -> M3 Marketplace -> M4 Personal -> M5 Studio -> M6 Admin -> M7 Scanner (sau BATCH-07) -> M8 Auth và dọn dẹp. Mỗi bước là PR nhỏ, hoàn tác độc lập, không đổi API/schema/Docker. `11`, `13`.

## 21. Tiêu chí nghiệm thu QA
31 tiêu chí đo được (trợ năng, responsive, điều hướng, an toàn thanh toán/soát vé/thiết bị/vé, trạng thái, biểu mẫu, ngôn ngữ, hiệu năng, hình ảnh, tích hợp thật, trình duyệt, khả dụng). Mỗi tiêu chí gắn nhãn bằng chứng `MOCKED`/`LIVE`/`STATIC`/`USER-RESEARCH`; không gộp mocked vào live. `12`, `ux-acceptance-criteria.json`.

## 22. Ước lượng phạm vi
Khoảng **79-113 người-ngày** (thô, +/-30%, giả định 1 kỹ sư frontend + 1 người thiết kế/QA bán thời gian, chưa tính chờ BATCH-07, nội dung, mobile, thay đổi backend). Cơ sở: 36 màn, 34 route, 34 component, 36 trạng thái, 38 file test cần bảo trì. `13`.

## 23. Quyết định cần Technical Lead
12 quyết định (D-UX-01..12) chính: mô hình 5 portal; giữ màu `#4353ff`; phông; route chuẩn và alias (xác nhận mẫu email identity); cho phép công cụ QA (axe, Lighthouse, trình duyệt Playwright); ESLint ranh giới module; hoãn PC-06 và ORG-10 tới khi có API; M7 sau BATCH-07; xác nhận GAP-03..06; chính sách nhãn MOCK; nghiên cứu người dùng thật. `13` mục 4.

---

## Giới hạn và điều chưa được chứng minh
1. **Không có ảnh chụp mới**: dev server trả 200 nhưng Playwright chưa có trình duyệt và UX-01 cấm cài đặt. Bằng chứng hình ảnh là ảnh đã commit của batch-05/06; phần lớn trang chưa có bằng chứng viewport.
2. Không đọc từng DTO backend; trường phản hồi cần xác nhận ở UX-02.
3. Nghiên cứu đối thủ từ nguồn công khai; một số chi tiết (Ticketbox giữ vé/giao QR, trạng thái quét của pretix, nguyên tắc thứ hai của Linear) **không xác nhận được**.
4. Phông tiếng Việt chưa kiểm tra render thực.
5. Persona và hành trình là giả thuyết; ước lượng công sức là thô.
6. BATCH-07 đang sửa frontend song song và chưa được chấp nhận; mọi thứ về thiết bị/quét là đặc tả, chưa kiểm chứng với hợp đồng đã chấp nhận, và tôi chưa đọc lại mã BATCH-07 mới.
7. Chưa so sánh với bản GitHub từ xa.

## Tệp đã tạo (tất cả mới, chưa theo dõi)
`docs/design/ux-01/`: 14 tài liệu Markdown (`00`-`13`, `final-report-vi`) và 9 artifact: `screen-inventory.csv`, `component-inventory.csv`, `route-mapping.csv`, `role-screen-matrix.csv`, `api-screen-mapping.csv`, `ui-state-matrix.csv`, `design-tokens.json`, `ux-findings.csv`, `ux-acceptance-criteria.json`.
