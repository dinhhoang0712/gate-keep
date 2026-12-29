# Frontend Ownership Matrix (BATCH-13)

Cập nhật: 2026-12-17 · Nguồn: `frontend/src` đọc trực tiếp (route từ `AppRoutes.jsx`, số dòng từ `wc -l`) + Phase 01 `03-existing-frontend-audit.md` (phân loại KEEP/REDESIGN — `PHASE01`, chưa kiểm lại).

**Quy tắc sở hữu.** Mỗi file có đúng một session chủ. Session khác muốn sửa file không thuộc mình phải gửi *change request* qua Coordinator (ghi vào `session-work-register.md`). Không session nào tạo file trong thư mục của session khác. Không đổi stack (React 19, Vite 8, react-router 7, Tailwind 4, axios) nếu không có bằng chứng.

## 1. Sessions

| Session | Phạm vi | Khởi chạy |
|---|---|---|
| **DESIGN** | IA, design tokens, shell/layout, thư viện UI dùng chung, mẫu trạng thái, bảng route | Wave 1 — **đầu tiên** |
| **PUBLIC** | Website công khai + Customer (đăng nhập, danh mục, chi tiết, mua, thanh toán, vé của tôi, hồ sơ) | Wave 2 |
| **CHECKIN** | Ứng dụng thiết bị check-in web/PWA + offline | Wave 2 (song song PUBLIC) |
| **ORGANIZER** | Không gian tổ chức sự kiện | Wave 3 |
| **ADMIN** | Quản trị người dùng/thanh toán/thiết bị toàn cục + Audit Center | Wave 4 |
| **BE-SUPPORT** | Work package backend khi Coordinator giao | Theo yêu cầu (chưa mở) |

## 2. Route → session

| Route | Trang hiện tại | Quyền (hiện tại) | Phân loại Phase 01 | Chủ |
|---|---|---|---|---|
| `/` | `LandingPage.jsx` (375 dòng) | công khai | REDESIGN (số liệu bịa) | PUBLIC |
| `/home` | `HomePage` (283) | công khai | KEEP/IMPROVE | PUBLIC |
| `/events/:id`, `/event/:id` | `EventDetailPage` (648) | công khai | REDESIGN (chọn vé, điều khoản) | PUBLIC |
| `/login`, `/register`, `/forgot-password`, `/reset-password`, `/verify-email` | `LoginPage`, `RegisterPage`, `ForgotPasswordPage` (3 trang con) | công khai | IMPROVE | PUBLIC |
| `/profile` | `ProfilePage` (406) | đăng nhập | KEEP/IMPROVE | PUBLIC |
| `/checkout/:id` | `CheckoutPage` (254) | đăng nhập | KEEP/IMPROVE | PUBLIC |
| `/payment-gateway`, `/payment-result`, `/payment/result` | `PaymentPage` (231) | gateway: đăng nhập; kết quả: công khai | KEEP/IMPROVE | PUBLIC |
| `/my-tickets` | `MyTicketsPage` (741) | **không được bảo vệ** ở route (Phase 01) | REDESIGN | PUBLIC |
| `/checkin`, `/scanner` | `CheckinPage` (372) + `src/offline/*` | thiết bị (`X-Device-Key`) | REDESIGN (trình bày, thiết lập offline) | CHECKIN |
| `/manage` | `ManageEventsPage` (227) | ADMIN, ORGANIZER | KEEP/IMPROVE | ORGANIZER |
| `/manage/events/:id` | `EventManagementPage` (467 + thư viện UI nội bộ) | ADMIN, ORGANIZER | REDESIGN (8 tab) | ORGANIZER |
| `/manage/events/:id/admissions` | `AdmissionHistoryPage` (44) | ADMIN, ORGANIZER | KEEP/IMPROVE | ORGANIZER |
| `/admin` → `/admin/users` | `AdminUsersPage` (170) | ADMIN | KEEP/IMPROVE | ADMIN |
| `/admin/payments` | `AdminPaymentsPage` (254) | ADMIN | KEEP/IMPROVE | ADMIN |
| `/admin/devices` | `AdminDevicesPage` (185) | ADMIN, ORGANIZER | KEEP/IMPROVE; **dùng chung** | ADMIN chủ, ORGANIZER là bên dùng (đổi thành thành phần chia sẻ do DESIGN quyết) |
| DEV: `/manage/preview`, `/manage/preview/events/:id`, `/admin/*/preview` | bản xem thử | `import.meta.env.DEV` | — | chủ của trang tương ứng |
| *(chưa có)* Audit Center | — | ADMIN | MISSING | ADMIN (chặn bởi DEC-C03) |
| *(chưa có)* Chỉ định authority offline | — | ORGANIZER/ADMIN | MISSING | ORGANIZER (chặn bởi GAP-13) |
| *(chưa có)* Trạng thái email sự kiện | — | ORGANIZER/ADMIN | MISSING | ORGANIZER (chặn bởi B10 chưa triển khai) |
| `*` | 404 nội tuyến | — | — | DESIGN |

Ghi chú: `ReportsPage/` là thư mục **rỗng** (0 dòng) — để DESIGN/ORGANIZER quyết định gỡ hoặc dùng cho báo cáo.

## 3. File dùng chung

| File / thư mục | Chủ | Quy tắc |
|---|---|---|
| `src/routes/AppRoutes.jsx`, `PrivateRoute.jsx` | DESIGN | Session khác chỉ gửi yêu cầu thêm/đổi route; Coordinator tích hợp để tránh xung đột sửa cùng file |
| `src/components/layout/*`, `src/components/common/*` | DESIGN | Chỉ DESIGN sửa; shell mới thay `Header/Footer/AdminLayout` theo từng không gian |
| Thư viện UI nội bộ trong `pages/EventManagementPage/` (bị nhập chéo) | DESIGN trích ra; ORGANIZER sau đó dùng | **Phải trích trước** khi các session khác tiêu thụ — là blocker DEP-03 |
| `src/index.css`, `src/assets`, `index.html` (`lang`) | DESIGN | Token + base style |
| `src/services/axiosClient.js`, `src/contexts/*` (auth), `src/utils/permissions.js`, `identityErrors.js` | DESIGN (kiến trúc) với Coordinator duyệt | Một chỗ ánh xạ lỗi/phiên; trang không tự dựng client riêng |
| `src/services/<domain>Service.js` | session sở hữu miền tương ứng (event/ticket/payment → PUBLIC; manageEvent/admission → ORGANIZER; adminUser/Payment/Device → ADMIN; checkin* → CHECKIN) | Đổi hợp đồng phải qua `api-contract-register.md` |
| `src/offline/*`, `frontend/checkinPwa.js`, `public/` (Service Worker) | CHECKIN | Bất biến an toàn: kết quả offline luôn PROVISIONAL, khóa thiết bị không vào `localStorage` |
| `frontend/tests/*`, `playwright.*.config.mjs`, `package.json` | session tạo test; `package.json`/script chung: DESIGN + Coordinator | Không thêm dependency khi chưa duyệt (AGENTS.md) |

## 4. Bất biến phải giữ (từ Phase 01 K-01..K-10, `PHASE01`)

Báo giá do server quyết định; đồng hồ giữ chỗ theo `serverTime`; redirect thanh toán ≠ thành công; hai lớp kết quả check-in (server vs tạm thời); khóa thiết bị chỉ hiện một lần; `priceCents` = 1/100 VND; không dùng dữ liệu giả để lấp gap.

## 5. Xung đột sở hữu đang biết

1. `frontend/src/pages/MyTicketsPage/MyTickets.jsx` có sửa chưa commit (3 dòng thêm, 2 xóa). Chủ ban đầu chưa rõ → PUBLIC phải đọc `git diff` trước khi viết lại và **không ghi đè**.
2. `/admin/devices` phục vụ hai vai trò → không giao đồng thời cho hai session.
3. Backend working tree có 105 mục thay đổi chưa commit từ B09–B12 — **cấm** mọi session FE sửa backend; chỉ qua Coordinator/BE-SUPPORT.
