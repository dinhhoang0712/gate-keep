# Session Work Register (BATCH-13)

Cập nhật: 2026-12-17 · CP-01. **Không có session nào đã được mở.** Trạng thái dưới đây là kế hoạch, không phải tiến độ. Không giả định truy cập được session khác; mọi trao đổi đi qua tệp này và Project Owner.

Trạng thái: `PLANNED` · `READY` (đủ điều kiện mở) · `BLOCKED` · `ACTIVE` · `DONE_PENDING_REVIEW`.

## Thứ tự triển khai

| Wave | Session | Trạng thái | Điều kiện mở |
|---|---|---|---|
| 0 | COORDINATOR | ACTIVE | — |
| 1 | **DESIGN** | **APPROVED_TO_START** (DEC-C06). Coordinator **không tự mở** được session khác; Owner khởi tạo bằng prompt ở `coordinator-report-vi.md` §CP-01 | Gate nội bộ: **IA + Wireframe duyệt → mới được sửa hàng loạt shell/component** |
| 2 | PUBLIC | PLANNED | DESIGN bàn giao token + shell + thư viện UI (DEP-03) |
| 2 | CHECKIN | PLANNED | như trên + đọc DTO offline (GAP-13) |
| 3 | ORGANIZER | PLANNED | DESIGN trích thư viện UI; B09/B10/B11 triển khai cho phần mới (DEC-C01) |
| 4 | ADMIN | PLANNED | Phần Users/Payments/Devices: sau DESIGN. **Audit Center: BLOCKED bởi DEC-C03** |
| — | BE-SUPPORT | NOT_OPENED | Khi có work package (§WP) và gap đã VERIFIED_REPRODUCED |

Có thể chạy PUBLIC và CHECKIN song song vì không chung file (xem `frontend-ownership-matrix.md`). Không mở ORGANIZER cùng lúc với DESIGN vì `EventManagementPage` đang chứa thư viện UI mà DESIGN phải trích ra.

## Chi tiết từng session

### DESIGN (Wave 1)
- **Mục tiêu:** Phase 02 → IA/user flow, design tokens, shell cho 5 không gian, thư viện UI dùng chung, mẫu loading/empty/error/permission-denied, quy ước responsive/a11y, bảng route đích.
- **Màn hình:** không dựng trang nghiệp vụ; chỉ shell + gallery component (có thể ở route DEV-only).
- **API phụ thuộc:** không bắt buộc; đọc DTO để đặt tên trường trong đặc tả.
- **File được sửa:** `src/index.css`, `src/components/layout/*`, `src/components/common/*`, thư mục mới `src/components/ui/*`, `src/routes/*`, `index.html`, `src/services/axiosClient.js` + ánh xạ lỗi (qua duyệt Coordinator). Tài liệu: `docs/design/batch-13/phase-02/`.
- **Không được:** thêm dependency/framework; viết lại trang nghiệp vụ; sửa backend.
- **AC:** token + tương phản đạt WCAG 2.2 AA (đo, không ước đoán); mỗi component có trạng thái đủ; shell có test điều hướng theo role; `npm run lint`, `test:unit`, `build` xanh.
- **Test:** unit cho helper; Playwright điều hướng/role (cấu hình hiện có).

### PUBLIC (Wave 2)
- **Phạm vi:** Landing (bỏ số liệu bịa), Home, EventDetail, Auth (5 trang), Checkout, Payment, MyTickets, Profile.
- **API chính:** `GET /api/event`, `…/{id}`, `…/ticket-types`, `…/quote`, `POST …/reservations`, `GET /api/reservations/{id}`, `payment/*`, `my/tickets`, `ticket/{id}/{resend,transfer}`, `my/waitlist`, `user/*`.
- **Gap liên quan:** GAP-01, 03, 06, 07, 08, 10, 11.
- **File:** `src/pages/{Landing,Home,EventDetail,Checkout,Payment,MyTickets,Profile,Login,Register,ForgotPassword}*`, `src/services/{event,ticket,payment,user,auth}Service.js`.
- **Nội dung cấm:** điều khoản hoàn tiền cứng; số liệu nền tảng; dữ liệu giả lấp gap.
- **AC:** luồng mua → thanh toán → vé giữ nguyên bất biến K-01..K-10; `/my-tickets` bảo vệ; responsive 360–1440; kiểm thử mục tiêu.

### CHECKIN (Wave 2)
- **Phạm vi:** `/checkin`, `/scanner`, offline, PWA.
- **API:** `POST /api/checkin`, `/batch`, `/offline/{authority,lease,bundle,sync}`, `GET /api/checkin/device/{session,records}`, JWKS.
- **File:** `src/pages/CheckinPage/*`, `src/offline/*`, `checkinPwa.js`, `src/services/{checkin*,admissionHistory}Service.js`.
- **Bất biến:** offline luôn PROVISIONAL; khóa thiết bị không vào `localStorage`; `ticketId` do server quyết.
- **AC:** test offline hiện có (`offline.test.mjs`, `checkinScanner.test.mjs`, `checkinPwa.test.mjs`, `offlineSession.test.mjs`) vẫn xanh; trạng thái mạng/đồng bộ rõ ràng; thao tác một tay trên điện thoại.

### ORGANIZER (Wave 3)
- **Phạm vi:** `/manage`, `/manage/events/:id` (cấu trúc lại 8 tab), admissions; **mới:** chỉ định authority offline, trạng thái email, dashboard báo cáo/analytics.
- **API:** `manage/events*`, `event` PATCH, `ticket-types`, `coupons`, `guests` (Idempotency-Key), `checkin/devices`, `checkin/offline/designations/*`, `…/report`, `…/analytics`, `…/notifications`, `checkin/events/*`.
- **Gap:** GAP-04 (doanh thu), GAP-05, GAP-13; B10/B11 chưa triển khai (GAP-14).
- **File:** `src/pages/{ManageEvents,EventManagement,AdmissionHistory}*`, `src/services/manageEventService.js`.
- **AC:** không hiển thị số liệu chưa có API; dashboard dùng đúng trường `asOf`/`real|simulated|unknown`.

### ADMIN (Wave 4)
- **Phạm vi:** Users, Payments, Devices (toàn cục), **Audit Center (mới)**.
- **API:** `user/admin/users*`, `admin/payments*`, `financial-cases*`, `checkin/devices`, `admin/audit/*` (qua audit-service).
- **Gap:** DEC-C03 chặn Audit; `VITE_AUDIT_SERVICE_URL` cho dev; 503 = không trả dữ liệu một phần.
- **File:** `src/pages/Admin*`, `src/services/admin*Service.js`, trang Audit mới.
- **AC:** quyền kiểm tra lại mỗi request; không lộ token/QR/khóa; Audit chỉ đọc.

### BE-SUPPORT (chưa mở) — work package ứng viên
| WP | Nội dung | Gap | Điều kiện | Loại thay đổi |
|---|---|---|---|---|
| WP-BE-01 | Mã lỗi ổn định `code` cho coupon/sale (thêm trường) | GAP-11 | Tra BA 26-Validation-Errors; tương thích ngược | Bổ sung, không migration |
| WP-BE-02 | Thêm tóm tắt sự kiện vào `TicketResponse` (`eventName, venue, bannerUrl`) | GAP-03 | Tra BA; tương thích ngược; **cây backend đang bẩn** | Bổ sung DTO, không migration |
| WP-BE-03 | `GET /api/my/reservations` | GAP-01 | **Chỉ khi BA yêu cầu**; nếu không là NEW_BUSINESS_REQUIREMENT → TL | Endpoint mới |
Không WP nào được bắt đầu cho tới khi (a) gap đạt VERIFIED_REPRODUCED, (b) cây backend được commit hoặc Coordinator phân định file không giao nhau với 105 thay đổi hiện có.

## Đăng ký thay đổi chéo phạm vi
(Trống — chưa có yêu cầu.)

## Cổng của Wave 1 (CP-01, theo TL)
1. **Phase 02A** — Screen Inventory, Sitemap, Route Hierarchy, Navigation, API Mapping, Gate-Keep brand. *Chỉ tài liệu* trong `docs/design/batch-13/phase-02/`. → Review.
2. **Phase 02B** — Wireframe (low/mid-fi) cho 5 không gian. → Review.
3. **Phase 02C** — Design System (token, component spec) → **sau đó** mới triển khai `components/ui`, shell, `AppRoutes`.
Không mở PUBLIC/CHECKIN/ORGANIZER/ADMIN cho tới khi cổng 02C và quyền sở hữu file/shared component/API contract được chốt.
