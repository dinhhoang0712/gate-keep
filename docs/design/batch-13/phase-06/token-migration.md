# Token và component migration (Phase 06 → frontend)

Đích: `frontend/src/index.css` (khối `@theme`) và `frontend/src/components/ui/*`, `components/layout/*`. Nguồn token mới: `prototypes/tokens.css`. Tham chiếu hình: `prototypes/*.html`. Không đổi route, DTO, hay logic; chỉ giao diện.

## 1. Cách thay token

1. Trong `index.css`, thay **toàn bộ khối `@theme` cũ** bằng nội dung `:root { ... }` của `prototypes/tokens.css` nhưng bọc trong `@theme { ... }`. Giữ nguyên các `@keyframes` và biến `--animate-*` (khối cũ) vì tokens.css không định nghĩa lại chúng.
2. Chuyển `@font-face` sang `index.css` (trước `@theme`) và copy `prototypes/fonts/*.ttf` + `OFL-*.txt` vào `frontend/public/fonts/` (hoặc `src/assets/fonts/`); sửa `url()` tương ứng. Khuyến nghị đổi sang woff2 subset (xem visual-direction §4).
3. Các tên biến **giữ nguyên**, nên mọi class Tailwind hiện có (`bg-brand-600`, `text-ink-700`, `bg-success-50`, `rounded-xl`, `shadow-card`) tự đổi màu mà không cần sửa file.
4. Thêm utility chỉ-mới: `font-display` (từ `--font-display`), `shadow-ticket`, màu `gate-*`, `ease-emphasized`.
5. `@layer base`: giữ `:focus-visible` 3px `brand-500`; đổi `::selection` thành `background: var(--color-brand-200)`; thêm `h1,h2,h3 { font-family: var(--font-display); font-variation-settings: "opsz" 72, "SOFT" 50; letter-spacing: -.012em }` (h4 giữ sans).
6. Chạy lại `tests/design.test.mjs` (đang đo contrast theo token cũ): cập nhật ngưỡng/cặp theo `tools/contrast-results.md` (40 cặp, 0 lỗi).

## 2. Ánh xạ token

| Token hiện tại | Giá trị cũ | Giá trị mới | Ghi chú |
|---|---|---|---|
| `brand-50..950` | chàm #eef0ff…#121549 (500 = #4353ff) | xanh hồ #e8f5f8…#041e25 (500 = #12788e, 600 = #0c6277) | Cùng tên, đổi hue. Nút chính vẫn `brand-600` |
| `accent-*` | vàng #fff8e6…#8f5a00 | vàng nghệ #fff7e3…#8a5906 (400 = #f2b93b) | Cùng tên |
| `ink-*` | xám lạnh | xám ấm (50 = #f8f5ef giấy, 900 = #1b1814) | Cùng tên |
| `success/warning/danger/info-*` | cũ | thành công #2b7a34, cảnh báo #a85d00, lỗi #b42318, thông tin #2559a7 | Cùng tên; `-50/-200/-600/-800` |
| `surface`, `surface-muted`, `surface-sunken` | trắng/#f6f7fb/#eceef5 | trắng/#f8f5ef/#f0ece3 | Nền trang là giấy |
| `overlay` | rgb(11 13 23/.55) | rgb(17 15 12/.6) | |
| `font-sans` | Segoe UI, system | Be Vietnam Pro, Segoe UI… | Tự lưu trữ |
| (mới) `font-display` | | Fraunces, Be Vietnam Pro, Georgia | Chỉ h1-h3, giá, số liệu, thẻ ngày |
| `text-xl` | 1.25rem | 1.375rem (22px) | `2xl` 1.5→1.75rem, `3xl` 1.875→2.25rem, `4xl` 2.375→3rem; line-height đi kèm |
| `radius-md/lg/xl/2xl` | .5/.75/1/1.5 rem | .625/.875/1.25/1.75 rem | `sm` giữ .375 |
| `shadow-card` | | `0 1px 0 …/.04, 0 1px 3px …/.07` ấm | |
| `shadow-raised`, `shadow-overlay` | | đổi sang ám ấm, rộng hơn | |
| (mới) `shadow-ticket` | | cho thẻ vé hero | |
| (mới) `gate-bg/raised/line/text/muted/admit/deny/duplicate/provisional-bg/provisional-text` | | xem tokens.css | Chỉ GateShell |
| breakpoints, `--animate-*`, `ease-standard` | | giữ | |

## 3. Component phải đổi (ngoài token)

| Component / file | Thay đổi | Ref prototype |
|---|---|---|
| `ui/Button.jsx` | `md` min-h 44px giữ; thêm inset sáng 1px + `shadow` xanh cho `primary`; `accent` text `ink-950`; `disabled` = nền `ink-100`, chữ `ink-500`, viền `ink-200` (không chỉ mờ); bo `radius-md` | `.btn-*` trong app.css |
| `ui/Badge.jsx` | `brand` tone dùng `brand-50` + viền `brand-200` (thay `brand-100`); luôn có `icon` cho tone trạng thái; `size` mặc định 12px/600 | `.badge .b-*` |
| `ui/Card.jsx` | `rounded-xl` + viền `ink-200` + `shadow-card`; `interactive`: nâng `-translate-y-0.5` + `shadow-raised`; thêm prop `variant="stub"` (xem Ticket) | `.card` |
| **mới** `ui/TicketStub.jsx` | Cuống vé: lưới `1fr var(--sw)`, `mask` radial-gradient hai khuyết, nét đứt `brand-300`, bên cuống nền `brand-50` hoặc trắng (QR) | `.stub` trong app.css, `tickets.html` |
| **mới** `ui/DateTab.jsx` | Thẻ ngày: `Fraunces` 700, viền trên 4px `accent-400`, nền trắng | `.date-tab` |
| `ui/Table.jsx` | Header `surface-sunken`, chữ xs in hoa `ink-600`; hàng hover `brand-50`; số căn phải `tabular-nums`; dưới `md` hàng thành thẻ có nhãn (`data-label`) | `.t`, `table.cards` |
| `ui/Tabs.jsx` | Gạch chân 3px `brand-600` cho tab chọn, chữ `brand-800`; cuộn ngang trên mobile | `.tabs` |
| `ui/Input.jsx`, `FormField.jsx` | Viền 1.5px `ink-300`; focus: viền `brand-500` + vòng 4px `brand-100`; placeholder `ink-500`; min-h 46px | `.input` |
| `ui/Feedback.jsx` (Alert) | 4 tone với nền `-50`, viền `-200`, chữ `-800`, biểu tượng đúng hình | `.alert-*` |
| `ui/PageHeader.jsx` | h1 dùng `font-display`; breadcrumbs `ink-500` | `.page-head` |
| `ui/Money.jsx`, `DateTime.jsx` | Giá dùng `font-display` + `lining-nums tabular-nums`; giữ DEC-M11 (÷100) | `.tt .price` |
| `ui/Choice.jsx` | Thẻ chọn (phương thức thanh toán): viền 2px `brand-500` + nền `brand-50` khi chọn; thẻ tắt viền đứt `ink-300` | `.pay` |
| `ui/Pagination.jsx` | nút secondary 44px | |
| `components/events/EventImage.jsx` | Khung tỷ lệ 16:9/21:9/1:1 + overlay đáy + placeholder `.banner-ph` khi `bannerUrl` null; `object-fit: cover` | `.banner` |
| `layout/Header.jsx`, `PublicShell.jsx` | Header trắng 92% + blur, logo mới (SVG), nav pill `brand-50` khi `aria-current`; mobile: icon tìm kiếm + nút Đăng ký | `.site-header` |
| `layout/Footer.jsx` | Nền `brand-950`, chữ `brand-200`, link trắng; giữ dòng "Thanh toán thử nghiệm" | `.site-footer` |
| `layout/AppShell.jsx` (khách) | Giữ cấu trúc; header có avatar vàng (`accent-100`/`accent-700`) | `tickets.html` |
| `layout/AdminLayout.jsx` + `admin-layout.css` | Sidebar `brand-950`, mục chọn nền `accent-400` chữ `ink-950`; thanh trên trắng; mobile: dải pill cuộn ngang thay sidebar | `organizer.html`, `audit.html` |
| `layout/GateShell.jsx` | Dùng token `gate-*`; header gate-raised; pill trạng thái có chữ; **bốn thẻ kết quả theo khung riêng** (xem dưới) | `gate.html` |
| `layout/AuthShell.jsx` | Hai cột: form trái, ảnh sự kiện + gradient phải (ẩn dưới lg) | `login.html` |
| `tickets/TicketQr.jsx` | Đặt trong cuống vé, nền trắng, viền `ink-200`; dòng "Tăng độ sáng màn hình khi quét" | `.big .qr` |
| Trang: Home, Events, EventDetail, Checkout, MyTickets, Organizer, Admin Audit, Checkin, Login | Áp bố cục prototype; thanh Giữ vé cố định ở mobile; vòng đếm ngược SVG | từng file `prototypes/*.html` |

### Thẻ kết quả check-in (GateShell)

| Outcome | Class gợi ý | Khung | Token |
|---|---|---|---|
| `ACCEPTED` | `res-admit` | bo 24px, nền đặc | `bg-gate-admit text-white` |
| `PROVISIONAL_ADMIT/DENY` | `res-prov` | viền đứt 4px `accent-700`, sọc chéo `accent-100/200` | `text-gate-provisional-text` |
| `DUPLICATE` | `res-dup` | khung đôi: `outline 3px #fff; outline-offset -10px` | `bg-gate-duplicate` |
| Từ chối khác (`INVALID_SIGNATURE`, `EXPIRED_WINDOW`, `WRONG_EVENT`, `TICKET_VOIDED`…) | `res-deny` | `clip-path` góc vát 22px | `bg-gate-deny` |
| `UNRESOLVED` / lỗi thiết bị | dùng `res-prov` biến thể cảnh báo (tam giác) | | |

## 4. Quy tắc triển khai

- Không dùng `accent-*` làm màu trạng thái; không dùng `brand-*` cho trạng thái.
- Giá/số tiền và ngày trên thẻ: `font-display`; mọi thứ khác `font-sans`.
- Mỗi trang đúng một `h1`; hero trang chủ dùng cỡ `display` 52/59 (mobile 34/40), không thêm token mới.
- Kiểm tra bằng ảnh chụp 1280 + 360 sau mỗi trang; so với `prototypes/shots/*-final-*`.
- Thứ tự gợi ý cho Design System Specialist: (1) token + font + base, (2) Button/Badge/Card/Input/Table/Tabs/Alert, (3) TicketStub + DateTab + EventImage, (4) shells, (5) trang.
