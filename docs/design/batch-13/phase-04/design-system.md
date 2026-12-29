# Gate-Keep Design System (WP-DS1)

Trạng thái: bản dựng đầu tiên, chưa qua duyệt Owner. Nguồn sự thật: `frontend/src/index.css` (`@theme`), `frontend/src/components/ui/**`, `frontend/src/components/layout/**`. Không thêm thư viện, không tải font/CDN (DEC-K01).

## 1. Token

| Nhóm | Token | Ghi chú |
|---|---|---|
| Brand (indigo vé) | `brand-50..950` | `brand-500` = `#4353ff` giữ nhận diện cũ; nút/liên kết dùng `brand-600/700` để đạt AA |
| Accent (vàng sân khấu) | `accent-50..700` | Nền nhấn/nút `accent`; không dùng làm chữ trên nền trắng |
| Trung tính | `ink-0..950`, `surface`, `surface-muted`, `surface-sunken` | Chữ chính `ink-900`, phụ `ink-600`, placeholder/mờ `ink-500` |
| Ngữ nghĩa | `success/warning/danger/info` ở bậc 50 (nền), 200 (viền), 600 (nền đặc/biểu tượng), 800 (chữ) | |
| Chữ | `--font-sans`: Segoe UI, system-ui, Roboto, Noto Sans, Arial (đều hỗ trợ tiếng Việt); `--font-mono` | Line-height rộng (1.5-1.6) cho dấu chồng; thang `text-xs..4xl` |
| Hình khối | `radius-sm..2xl`; `shadow-card/raised/overlay` | |
| Breakpoint | sm 40rem, md 48rem, lg 64rem, xl 80rem | Bảng chuyển thành thẻ dưới md |
| Chuyển động | `animate-fade-in/slide-in-*/pop/shimmer` | `prefers-reduced-motion` rút về ~0ms (toàn cục) |

Focus: `:focus-visible` viền 3px `brand-500` toàn cục (tỉ lệ 5.36:1 so với nền trắng).

## 2. Tương phản đo được (WCAG 2.x)

Đo bằng `frontend/tests/design.test.mjs` (đọc trực tiếp `index.css`, chạy trong `npm run test:unit`; mọi cặp dưới đây phải đạt, nếu không test fail).

| Chữ / biểu tượng | Nền | Tỉ lệ | Ngưỡng | Kết quả |
|---|---|---|---|---|
| ink-900 | trắng | 17.81 | 4.5 | Đạt |
| ink-500 (placeholder, chữ phụ) | trắng | 5.63 | 4.5 | Đạt |
| ink-500 | ink-100 | 4.86 | 4.5 | Đạt |
| trắng | brand-600 (nút chính, 7.12) | 7.12 | 4.5 | Đạt |
| brand-600 (liên kết) | trắng | 7.12 | 4.5 | Đạt |
| brand-800 | brand-100 | 9.06 | 4.5 | Đạt |
| ink-900 | accent-400 | 11.04 | 4.5 | Đạt |
| trắng | danger-600 / warning-600 / success-600 | 5.74 / 5.02 / 5.01 | 4.5 | Đạt |
| success-800 / warning-800 / danger-800 / info-800 | bậc 50 cùng nhóm (chip, alert) | 7.91 / 7.93 / 8.44 / 8.72 | 4.5 | Đạt |
| ink-400 (viền ô nhập) | trắng | 3.07 | 3 (UI) | Đạt (chỉ cho viền, không dùng làm chữ) |
| brand-500 (focus ring) | trắng | 5.36 | 3 (UI) | Đạt |

Không dùng: `ink-400` và `accent-400/500` làm chữ trên nền sáng (không đạt 4.5).

## 3. Thành phần (`components/ui`)

Button (primary/secondary/ghost/danger/accent; sm/md/lg/xl; `loading` giữ focus bằng `aria-disabled`), IconButton (bắt buộc `label`), Input/Textarea/Select (FormField: nhãn, trợ giúp, lỗi có biểu tượng + `role="alert"`, `aria-describedby`, `aria-invalid`), Checkbox/Radio/ChoiceGroup (fieldset), Badge/StatusChip (biểu tượng + chữ; bảng ánh xạ ở `format.js`, kết quả offline luôn "Tạm thời"), Card, Tabs (mũi tên/Home/End), Table (`th scope`, `aria-sort`, thẻ dưới 768px), Modal/Drawer (portal, bẫy focus, Esc, trả focus, khóa cuộn), Tooltip, Toast (`role="status"`, >= 6s), Skeleton, EmptyState, ErrorState, Alert, Pagination (`‹từ›–‹đến› / ‹tổng›`), PageHeader (breadcrumb, `as` đổi cấp heading), Money (DEC-M11: chia 100, `1.250.000 ₫` dùng NBSP, 0 chỉ thành "Miễn phí" khi truyền `free`), DateTime (`18:00, 01/12/2030`, Asia/Ho_Chi_Minh, `<time>`), bộ biểu tượng SVG tự có.

## 4. Shell (`components/layout`)

PublicShell, AuthShell, AppShell (`customer` | `organizer` | `admin`; menu lọc theo vai trò trong `navigation.js`, drawer dưới lg, tab dưới ở customer), GateShell (thanh trạng thái, nút `xl` >= 56px). Thương hiệu hiển thị là Gate-Keep; khóa IndexedDB `gate-keep-checkin`/`eventhub-device-key` không đổi. Menu không có "Soát vé" hay audit (OB-9, DEC-C03).

Nối vào `src/routes/AppRoutes.jsx` bằng layout route với `legacy`: các trang hiện tại vẫn tự vẽ Header/Footer nên shell chỉ thêm skip link + `<main id="main-content">`. Khi một trang được chuyển sang thành phần mới, bỏ `legacy` ở nhóm route đó.

## 5. Thư viện và kiểm thử

- DEV: `/__design` (mọi thành phần/trạng thái), `/__design/shells/{public|auth|customer|organizer|admin|gate}`. Không có trong bản build.
- `npm run test:unit` gồm `tests/design.test.mjs` (tương phản, Money, DateTime, trạng thái, điều hướng theo vai trò).
- `npm run test:design:browser` (`playwright.design.config.mjs`, cần Vite ở 5174): desktop 1280 + mobile 360, không tràn ngang, không lỗi console, bẫy focus modal/drawer, ảnh vào `frontend/test-results/design/`.

## 6. Route fragments và cách chuyển một trang sang shell mới

`src/routes/AppRoutes.jsx` chỉ ghép; mỗi wave sở hữu một tệp trong `src/routes/waves/` (`pub, auth, buy, tickets, orgA, orgB, admin, checkin`), xuất `groups = [{ shell, routes, legacyRoutes }]`:

1. `legacyRoutes`: trang cũ còn tự vẽ Header/Footer, chạy trong shell `legacy` (chỉ skip link + `<main>`).
2. Chuyển trang: bỏ Header/Footer/AdminLayout khỏi trang, dùng `PageHeader` + `components/ui`, rồi chuyển phần tử `<Route>` (giữ `PrivateRoute`/`Suspense`/lazy) từ `legacyRoutes` sang `routes`. Shell đầy đủ sẽ cấp header, điều hướng theo vai trò, `<main id="main-content">`.
3. Đường dẫn phải duy nhất giữa mọi tệp wave; `key` của `<Route>` chỉ cần duy nhất trong tệp (AppRoutes thêm tiền tố wave).
4. Cần đổi `components/ui` hoặc `components/layout` (chỉ đọc với các wave): gửi yêu cầu qua MASTER.

## Cập nhật Phase 06: bộ token "Giấy & Mực" (DEC-M15)

Bộ token trong `frontend/src/index.css` đã thay bằng palette Giấy & Mực (`docs/design/batch-13/phase-06/prototypes/tokens.css`); tên biến giữ nguyên nên class cũ tự đổi màu. Các bảng màu cũ (chàm/xám lạnh) ở trên chỉ còn giá trị lịch sử.

- Màu: brand "xanh hồ" (600 = #0c6277), accent "vàng nghệ" (400 = #f2b93b, không dùng làm màu trạng thái), ink xám ấm (50 = #f8f5ef là nền trang), semantic success/warning/danger/info, bề mặt gate tối (`gate-*`).
- Chữ: Be Vietnam Pro 400/500/600/700 (giao diện) và Fraunces biến thiên (h1-h3, giá/số liệu qua `Money display`, `.num-display`), tự lưu trữ dạng woff2 subset Latin + Vietnamese trong `public/fonts` (giấy phép OFL kèm theo), `font-display: swap`, preload bản Regular. Cỡ chữ `xl..4xl` và bo góc lớn hơn; thêm `shadow-ticket`.
- Chuyển động: `--dur-*`, `--ease-enter/exit/emphasis`, `--travel-*`, `--motion-scale` (về 0 khi giảm chuyển động hoặc `html[data-reduce-motion=true]`).
- Thành phần: Button (nút tắt = nền ink-100, không chỉ mờ), Input (viền 1.5px, vòng focus 4px), Badge brand-50, Card tương tác nâng nhẹ, Choice dạng thẻ chọn, Tabs gạch chân 3px, Table tiêu đề sunken và hover brand-50, Alert/Toast/Overlay bo mới. `Money` thêm prop `display` (mặc định chữ sans).
- Khung trang: PublicShell (header kính mờ, tìm kiếm, chân trang tối), AuthShell hai cột, AppShell khách (thanh trên + tab dưới mobile), tổ chức/quản trị (sidebar mực tối, mục chọn vàng nghệ, ngăn kéo mobile), GateShell tối với `gate-*` và pill trạng thái có chữ. Prop `legacy` giữ nguyên.
- Kiểm thử: `tests/design.test.mjs` đo 55 cặp tương phản (gồm gate và pill), kiểm tra font tự lưu trữ và token chuyển động; `tests/design.spec.mjs` chụp gallery `/__design` ở 1280 và 360.
