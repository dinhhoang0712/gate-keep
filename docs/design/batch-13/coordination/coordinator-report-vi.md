# Báo cáo Coordinator — CP-00 (điều phối ban đầu)

Ngày: 2026-12-17 · Trạng thái mục tiêu: **FE_COORDINATION_READY** (đạt về mặt tài liệu điều phối; xem §10 các điều kiện còn mở)
Người nhận: Project Owner → Technical Lead.

## 1. Executive Summary

1. Đã lập đủ bộ sổ điều phối trong `docs/design/batch-13/coordination/` (10 tệp). **Chưa sửa mã nguồn, chưa chạy test, chưa commit, chưa chạm Dev.**
2. **Phát hiện chính (VERIFIED): Dev đang ở baseline B08, không phải B09–B10–B11.** Ticketing = image `b08`, Flyway tối đa V26; working tree có V27–V29 chưa commit và nhiều endpoint/trường B09–B11 chưa tồn tại trên Dev (ví dụ `GET /api/checkin/events/{id}/analytics` trả 404). Frontend không thể tích hợp live các màn B09–B11 cho tới khi quyết định DEC-C01.
3. Không có tài liệu "Backend Finalization" / "Frontend Handoff" trong repo (GAP-15). `api-contract-register.md` đóng vai trò hợp đồng tạm thời.
4. Phase 01 UX (do phiên trước) đã có đủ nền tảng (audit FE, hành trình, ma trận backend, nguyên tắc). Tôi **tái sử dụng** thay vì lặp lại; chỉ thêm lớp xác minh. Phần lớn nhận định trong Phase 01 vẫn là `PHASE01` (suy từ mã, chưa kiểm lại).
5. Đề xuất mở **SESSION-DESIGN trước** (Wave 1); PUBLIC và CHECKIN song song sau đó; ORGANIZER, ADMIN sau cùng. Audit Center bị chặn bởi quyết định TL.

## 2. Tiến độ từng session

| Session | Trạng thái | Ghi chú |
|---|---|---|
| COORDINATOR | ACTIVE | CP-00 hoàn tất |
| DESIGN | READY (chưa mở) | prompt ở §11 |
| PUBLIC, CHECKIN, ORGANIZER, ADMIN | PLANNED | điều kiện mở: `session-work-register.md` |
| BE-SUPPORT | NOT_OPENED | 3 work package ứng viên (WP-BE-01..03), chưa bắt đầu |

Không có session nào khác đang chạy theo hiểu biết của tôi; tôi không có kênh liên session đã xác nhận → mọi handoff qua tệp + Owner.

## 3. Công việc Frontend đã hoàn thành

Không có trong BATCH-13. Kiểm kê hiện trạng FE (đọc `AppRoutes.jsx`, đếm dòng): 18 thư mục trang + `LandingPage.jsx`, 25 route hoạt động và 5 route DEV-preview theo Phase 01; `ReportsPage` rỗng. Chỉ `MyTickets.jsx` có thay đổi chưa commit.

## 4–5. Backend Gap

Đăng ký 15 gap (`backend-gap-register.md`): 13 kế thừa Phase 01 + **GAP-14** (baseline Dev lệch) + **GAP-15** (thiếu handoff). Đã tự xác minh: GAP-01 (không có route), GAP-03 (DTO thiếu), GAP-08 (refund ADMIN-only), GAP-14, GAP-15. Còn lại `PHASE01`/chưa xác minh. **Đã xử lý: 0.**

## 6. API contract thay đổi
Không có. 

## 7. Migration và configuration impact
Không tạo migration. Số migration kế tiếp của ticketing hiện sẽ là **V30** (cây có V27–V29 chưa áp dụng) — session nào cần migration phải xin Coordinator để tránh trùng số. Không đổi cấu hình.

## 8. Kết quả test và integration
**NOT_EXECUTED** toàn bộ. Chỉ có các kiểm chứng chỉ đọc nêu trong `integration-quality-report.md`.

## 9. Rủi ro và dependency
Xem `dependency-register.md`. Nổi bật: DEP-01 (baseline lệch), DEP-02 (cây backend bẩn 105 mục), DEP-03 (thư viện UI nằm trong trang `EventManagement`), DEP-10 (Dev dùng chung, có container QA của phiên khác).

## 10. Quyết định cần Technical Lead
DEC-C01 (cách triển khai/tích hợp B09–B11) · DEC-C02 (doanh thu thật/mô phỏng) · DEC-C03 (Audit Center) · DEC-C04 (VNPay/CR-SCOPE-002) · DEC-C05 (hoàn tiền người mua) · DEC-C06 (duyệt cổng Phase 01 để DESIGN bắt đầu) · DEC-C07 (đơn đang giữ). Chi tiết và khuyến nghị: `decision-register.md`.

**Điều kiện còn mở cho "FE_COORDINATION_READY":** DESIGN có thể mở ngay khi DEC-C06 được chấp thuận; các wave sau phụ thuộc DEC-C01/C03.

## 11. [ĐÃ THAY THẾ bởi §CP-01 ở cuối tệp] Prompt SESSION-DESIGN cũ

> Bạn là SESSION-DESIGN của BATCH-13, repo `D:\Dev\project\reliable-event-ticketing`. Bạn chịu trách nhiệm thiết kế (IA, user flow, design system) và dựng **nền tảng** frontend dùng chung; **không** viết lại các trang nghiệp vụ.
>
> **Đọc trước:** `AGENTS.md`; `docs/design/batch-13/phase-01/*` (đặc biệt 03, 05, 07, 08); toàn bộ `docs/design/batch-13/coordination/*` (đặc biệt `frontend-ownership-matrix.md`, `backend-capability-matrix.md`, `api-contract-register.md`, `decision-register.md`).
>
> **Việc 1 — Đóng nghiên cứu còn thiếu (chỉ đọc):** đọc DTO Java của `EventResponse`, offline/designation, analytics, notification, `docs/api/*`; đối chiếu và báo mọi sai lệch cho Coordinator (đừng tự sửa backend). Cập nhật các `Gap` bạn tìm thấy theo mẫu trong `backend-gap-register.md`.
> **Việc 2 — IA và user flow:** sơ đồ điều hướng cho 5 không gian (Public, Customer, Organizer, Check-in thiết bị, Admin); bảng route đích; ma trận route×role dựa trên `docs/ROLE-PERMISSION-MATRIX-v2.1.1.md`; ghi rõ route bị thiếu bảo vệ (ví dụ `/my-tickets`).
> **Việc 3 — Design system:** token (màu, chữ, khoảng cách, bán kính, bóng, z-index) bằng CSS variables trên Tailwind 4 hiện có; đo tương phản WCAG 2.2 AA bằng công cụ, ghi số đo thật; cỡ chữ tối thiểu; focus ring; `prefers-reduced-motion`; `lang` đúng trong `index.html`.
> **Việc 4 — Thư viện UI:** trích thư viện UI đang nằm trong `src/pages/EventManagementPage/` ra `src/components/ui/` (giữ hành vi, giữ test); thêm các mẫu loading / empty / error / permission-denied / offline. Mỗi component có đủ trạng thái và test.
> **Việc 5 — Shell:** shell riêng cho từng không gian (thay `Header/Footer/AdminLayout` theo từng bước nhỏ, không phá route hiện có). Bạn là chủ duy nhất của `AppRoutes.jsx` và `PrivateRoute.jsx`.
>
> **Phạm vi file được sửa:** `src/index.css`, `src/components/layout/*`, `src/components/common/*`, `src/components/ui/*` (mới), `src/routes/*`, `index.html`, ánh xạ lỗi/phiên trong `src/services/axiosClient.js`, tài liệu `docs/design/batch-13/phase-02/`. **Không được:** thêm dependency/framework; sửa backend, migration, Docker Compose, hợp đồng API; viết lại trang nghiệp vụ (thuộc session khác); sao chép giao diện sản phẩm khác; ghi đè thay đổi chưa commit của `MyTickets.jsx`.
>
> **Bất biến phải giữ:** báo giá do server quyết định; đồng hồ theo `serverTime`; redirect thanh toán ≠ thành công; kết quả check-in offline luôn PROVISIONAL; khóa thiết bị hiện một lần; `priceCents` = 1/100 VND; không dữ liệu giả để lấp gap; không số liệu bịa.
>
> **Môi trường:** Hybrid. Chạy Vite local. Dev đang ở baseline B08 (xem `backend-capability-matrix.md` §1) — không dựa vào endpoint B09–B11 trên Dev. Không chạy lệnh xóa volume, không reset DB, không test phá hủy trên Dev, không gửi email thật, không bật VNPay thật.
>
> **Kiểm tra bắt buộc cuối phase:** từ `frontend`: `npm ci`, `npm run lint`, `npm run test:unit`, `npm run build`; Playwright điều hướng/role mục tiêu. Báo cáo kết quả thật, ghi rõ cái nào NOT_EXECUTED.
>
> **Bàn giao cho Coordinator:** token + bảng route đích + API của từng UI component + danh sách thay đổi `package.json`/script (nếu có, kèm lý do) + danh sách gap mới. Không tự commit/push/tag/deploy. Không tự tuyên bố nghiệm thu.


---

# CP-01 — Sau xác nhận của Technical Lead

Ngày: 2026-12-17 · Trạng thái: FE_COORDINATION_READY (TL xác nhận). Không sửa mã, không chạy test, không commit/triển khai.

## 1. Quyết định TL đã ghi
Xem `decision-register.md` §A0. Tóm tắt: DEC-C06 APPROVED (mở DESIGN, nhưng **chưa sửa hàng loạt shell/component trước khi IA + Wireframe được duyệt**); DEC-C01 chờ Development Upgrade V27–V29 theo deployment control; DEC-C02, C03 APPROVED; DEC-C04 giữ MOCK/FREE; C05, C07 yêu cầu xác minh (đã làm, bên dưới).

## 2. Lộ trình Wave 1 (DESIGN)
| Bước | Nội dung | Đầu ra (`docs/design/batch-13/phase-02/`) | Cổng |
|---|---|---|---|
| 02A | Screen Inventory, Sitemap, Route Hierarchy, Navigation, API Mapping, thương hiệu EventHub | tài liệu | TL review |
| 02B | Wireframe 5 không gian (kể cả trạng thái loading/empty/error/denied/offline) | wireframe | TL review |
| 02C | Design System (token, component spec, đo tương phản thật) → triển khai `components/ui`, shell, `AppRoutes` | tài liệu + mã | quality gate FE |
Chưa mở PUBLIC/CHECKIN/ORGANIZER/ADMIN. Coordinator **không thể tự mở** session — Owner khởi tạo bằng prompt §5.

## 3. Gap đã xác minh (chi tiết `backend-gap-register.md`)
| Gap | Kết luận | Căn cứ chính |
|---|---|---|
| GAP-01 | **Không phải gap backend.** Luồng resume có: Vé của tôi hiển thị `RESERVED` + link `/checkout/{reservationId}`. Lỗi thật là `/my-tickets` thiếu `PrivateRoute` | BA SCR-08/10; `MyTickets.jsx:50,403,714`; `TicketResponse`. Chưa kiểm token thật |
| GAP-03 | **Bắt buộc, VERIFIED.** Ngoài N+1, endpoint sự kiện công khai trả 404 cho sự kiện đã kết thúc/hủy ⇒ vé hiển thị tên bịa + ảnh unsplash đúng lúc người mua cần thông tin | `EventController:133-140`; `MyTickets.jsx:115-135`; BA SCR-10/24 |
| GAP-08 | **Không phải BACKEND_GAP.** BA: hoàn tiền = ADMIN; "voluntary" chỉ là điều kiện đủ (VNPay, chưa dùng, ≥24h); USER/ORGANIZER → 403. Backend khớp BA | BRule-024, FR-PAY-07, AC-PAY-07-02, Decision Table; `SecurityConfig:126`. Lỗi thật: điều khoản "không hoàn tiền" ở FE |
| GAP-11 | **Bắt buộc, lỗi nhỏ.** BA quy định `COUPON_INVALID`; `ErrorResponse.code` đã có nhưng handler để `null` | `26-Validation-Errors.md:29`; `GlobalExceptionHandler` ~138 |
| GAP-12 | VERIFIED: README API còn `/api/auth/*`, `/api/events*` không tồn tại | grep controller |
| GAP-02, 06, 07, 10 | Tùy chọn / BA không yêu cầu | B11-D14; SCR-06/12; `EventResponse` |
| GAP-04 | Đã quyết (DEC-C02) | — |
| GAP-05, 13 | Chưa xác minh | BA SCR-24 cần đối chiếu `report`/financial-cases; DTO offline chưa đọc |
| GAP-14, 15 | OPEN theo chỉ đạo TL | — |

**Giới hạn:** chưa có token/tài khoản để gọi API bảo vệ → mọi kết luận hành vi runtime có token đều `NOT_EXECUTED`; kết luận ở mức mã + BA. Chưa gap nào RESOLVED.

## 4. Work package backend (`be-work-packages.md`)
- **WP-BE-01** (`COUPON_INVALID`) và **WP-BE-02** (tóm tắt sự kiện trong vé: một truy vấn `IN`, sau lọc chủ sở hữu, không lộ trường quản lý) — `READY_TO_IMPLEMENT`, **chưa bắt đầu**, không migration, file không giao với tập đang bẩn (đã kiểm).
- Migration: V30 dự kiến, **chưa cấp** (`migration-register.md`).

## 5. Prompt khởi tạo SESSION-DESIGN (thay thế §11)
> Bạn là SESSION-DESIGN của BATCH-13, repo `D:\Dev\project\reliable-event-ticketing`. TL đã duyệt bắt đầu Phase 02. **Giai đoạn này chỉ tạo tài liệu** trong `docs/design/batch-13/phase-02/`; **không sửa React/CSS/route/shell** cho tới khi TL duyệt IA + Wireframe.
>
> **Đọc trước:** `AGENTS.md`; `docs/design/batch-13/phase-01/*`; toàn bộ `docs/design/batch-13/coordination/*` (đặc biệt `decision-register.md` §A0/§B, `backend-gap-register.md`, `frontend-ownership-matrix.md`, `api-contract-register.md`); BA `09-Data-Screens.md`, `12-Role-Permission.md`, `docs/ROLE-PERMISSION-MATRIX-v2.1.1.md`.
>
> **02A — IA & User Flow:** Screen Inventory (mỗi màn: mã SCR của BA, vai trò, route, trạng thái dữ liệu, API, độ ổn định S/U/X); Sitemap; Route Hierarchy (5 không gian; ghi rõ route thiếu bảo vệ như `/my-tickets`); Navigation theo vai trò; **API Mapping** màn↔endpoint↔trường DTO (đọc DTO Java, không suy từ tài liệu; mục nào chưa đọc ghi `CHƯA XÁC MINH`); user flow cho mua vé/resume/thanh toán/vé/check-in/organizer/admin.
> **Thương hiệu:** thống nhất **EventHub**. Hiện còn `EventPass` ở Login/Register/Forgot/Reset/Verify/Landing, `ret-fe` ở `<title>`. **Không** đổi định danh lưu trữ `eventhub-checkin`, `eventhub-device-key`.
> **Ràng buộc nội dung (TL):** Audit Center thuộc Admin Center, chỉ ADMIN, dùng đúng API/quyền B12 thực có, không cấp cho Organizer. Doanh thu phải tách thật/mô phỏng theo metric dictionary B11. Checkout chỉ hiện phương thức theo `GET /api/payment/capabilities`; giữ MOCK/FREE; không hardcode VNPay. **Không** thiết kế nút "yêu cầu hoàn tiền" của người mua (BA: hoàn tiền do ADMIN). Không thiết kế danh sách "đơn đang giữ" mới — resume qua Vé của tôi. Không vị trí hàng chờ, không thông báo trong ứng dụng, không KPI tổng quan Admin.
> **Tên sự kiện trong vé (GAP-03):** thiết kế giả định trường `event` sẽ đến từ WP-BE-02 nhưng ghi rõ "chưa có"; trạng thái thay thế là "Thông tin sự kiện không khả dụng", không tên/ảnh bịa.
> **Sau khi 02A được duyệt:** 02B Wireframe (5 không gian × trạng thái loading/empty/error/denied/offline), rồi 02C Design System. Mỗi bước dừng chờ duyệt.
>
> **Không được:** thêm dependency/framework; sửa backend/migration/Docker/hợp đồng API; ghi đè thay đổi chưa commit của `MyTickets.jsx`; số liệu hoặc nội dung bịa; sao chép giao diện sản phẩm khác; commit/push/tag/deploy; tự tuyên bố nghiệm thu. Phát hiện gap mới → ghi theo mẫu trong `backend-gap-register.md` và gửi Coordinator.
> Báo cáo: IMPLEMENTED / VERIFIED / BLOCKED / DEFERRED / NOT_EXECUTED, không bịa đo đạc.

## 6. Blocker thật sự cần Technical Lead
1. **Cho phép bắt đầu WP-BE-01/02** khi cây backend còn 105 mục chưa commit (hay chờ commit/Dev Upgrade)? Khuyến nghị: cho phép, vì file không giao nhau.
2. **Xác nhận cách đọc BA** cho GAP-08 (hoàn tiền = ADMIN-only; không có luồng buyer) và GAP-01 (resume qua Vé của tôi).
3. **Lịch Development Upgrade V27–V29** — quyết định thời điểm tích hợp live B09–B11 (GAP-14).
4. **Cấp tài khoản/phiên kiểm thử (không phải dữ liệu thật)** hoặc chỉ định cách lấy token để Coordinator xác minh runtime GAP-01/03/05.
Không blocker nào chặn DESIGN Phase 02A.


---

# CP-02 — Mở rộng vai trò

Vai trò mở rộng thành SESSION-FULLSTACK-COORDINATOR (Backend, Frontend, Infrastructure, Integration). Điều lệ, quyền sở hữu backend/infra và kế hoạch rà soát backend readiness (R1–R6) nằm ở [README.md](README.md), nguồn điều phối thống nhất. Ranh giới phê duyệt TL, quyền sở hữu file và deployment control **không đổi**. Chưa thực hiện bước R nào; chưa thay đổi mã.

---

# CP-02 — Kết quả WP backend, điều phối liên session

Ngày: 2026-12-17. Không commit/push/deploy; không reset dữ liệu.

1. **WP-BE-01, WP-BE-02: FIX_IMPLEMENTED.** Test mục tiêu 66/66 trên bản sao cây (scratchpad). Chưa VERIFIED trên môi trường chạy, chưa có IT PostgreSQL, chưa có trên Dev, FE chưa tích hợp. Chi tiết `be-work-packages.md`, delta ở `api-contract-register.md` §3.
2. **Development Upgrade V27–V29:** chưa có chủ xác định. Session Local-first xác nhận không phụ trách; B09 báo READY_FOR_INTEGRATED_BACKEND_VERIFICATION, chưa commit/deploy, còn cổng tích hợp (F-B09-08 trên cây gộp, 1 lần full regression, Kafka redelivery, crash/restart, audit-service với allowlist mới). **Cần TL chỉ định chủ upgrade/deployment control.** Tiến độ nâng cấp: NOT_STARTED theo thông tin có được.
3. **SESSION-DESIGN (session `BATCH-13 UX`):** Phase 02 tài liệu 10/10 xong, chờ INFORMATION_ARCHITECTURE_REVIEW; chỉ tạo `phase-02/` + 24 ảnh quan sát ẩn danh; không sửa mã. Gap của Design được đánh số lại thành GAP-20..24 (`backend-gap-register.md` §4).
4. **Gap mới đáng chú ý:** GAP-20 — BA cho Organizer chỉ định offline authority, mã chỉ ADMIN; `OfflineAuthorityController` không kiểm quyền sở hữu sự kiện nên không thể chỉ nới role → WP-BE-03 (chưa bắt đầu; chạm `SecurityConfig`/`checkin` đang bẩn do B11; có tác động quyền).
5. **Gap còn mở:** GAP-05, 13, 14, 15, 20–24. **Đã FIX_IMPLEMENTED:** 03, 11, 12.

**Cần TL:** (a) chỉ định chủ Development Upgrade V27–V29; (b) duyệt IA (Phase 02) để mở 02B; (c) phương án tài khoản test từ dataset (chưa tìm thấy cách cấp); (d) cho phép WP-BE-03 và cách phối hợp file với B11; (e) có đặt `max-page-size` cho `/api/my/tickets` không (đổi hợp đồng phân trang).
