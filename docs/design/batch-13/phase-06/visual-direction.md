# Gate-Keep: định hướng hình ảnh (Phase 06)

Tác giả: Visual Design Director. Phạm vi: tài liệu và prototype tĩnh; chưa sửa `frontend/src`. Prototype mở trực tiếp: `prototypes/index.html`. Ảnh chụp: `prototypes/shots/*-final-{1280,360}.png`.

## 1. Đánh giá giao diện hiện tại (trung thực)

Đã xem `frontend/test-results/design/shell-public-desktop-1280.png`, `shell-gate-mobile-360.png`. Vấn đề:

- Nhận diện chung chung: chàm (#4353ff) trên nền xám lạnh, đúng kiểu "SaaS mặc định"; không có yếu tố nào nói "vé sự kiện".
- Không có ảnh. Hệ thống có 30 banner thật nhưng UI chỉ là bảng và thẻ xám; cảm giác dữ liệu, không phải sự kiện.
- Phân cấp phẳng: tiêu đề, nút và thẻ cùng một độ đậm, khoảng trắng đều nên mắt không có điểm dừng.
- Check-in (tối) dùng vàng + chàm nhưng bốn kết quả chưa khác nhau về hình dạng; khối "TẠM THỜI" trông giống một thẻ thường.
- Font hệ thống (Segoe UI) làm dấu tiếng Việt xếp chồng sát, tiêu đề đậm nặng.

## 2. Ý tưởng: "Giấy và Mực" (cuống vé)

Gate-Keep là một tấm vé giấy: khung giấy ấm, mực xanh hồ đậm, và **cuống vé** có đường xé đứt và hai khuyết tròn. Cảm giác: ấm, đáng tin, có chất thủ công như tấm vé thật, nhưng thao tác hiện đại và rõ ràng. Ba yếu tố nhận diện riêng của chúng ta, không sao chép thương hiệu nào:

1. **Cuống vé (stub)**: thẻ vé có phần chính + phần cuống ngăn bằng nét đứt, hai khuyết tròn tạo bằng `mask` (không ảnh). Dùng cho "Vé của tôi", thẻ hero, kết quả check-in. Đây là hình ký hiệu duy nhất; không lạm dụng ở thẻ thông thường.
2. **Thẻ ngày (date tab)**: mảnh lịch xé có viền vàng nghệ phía trên, chữ số Fraunces lớn. Mọi sự kiện đều có ngày, đây là neo nhìn đầu tiên.
3. **Đường đứt (perforation)**: `border-top: 1px dashed` ngăn vùng thông tin và vùng hành động trong thẻ, dòng tổng tiền, chân bảng.

Logo: tấm vé có hai khuyết, dấu tích trắng bên trái và một hàng chấm vàng làm đường xé (`prototypes/assets/logo-mark.svg`, vẽ riêng). Tên viết `Gate-Keep`, "Hub" màu brand (vàng nghệ trên nền tối).

Bầu không khí ảnh thật (sân khấu cam vàng, tranh sơn mài đỏ) hợp với nền giấy ấm và xanh hồ: xanh hồ là màu đối của cam, nên ảnh luôn nổi bật mà UI không tranh chấp.

## 3. Hệ màu

File: `prototypes/tokens.css` (cùng tên biến với `@theme` hiện tại).

| Vai trò | Token | Giá trị chính | Dùng cho |
|---|---|---|---|
| Brand "xanh hồ" | `brand-50..950` | 600 `#0c6277`, 700 `#0a4f60`, 950 `#041e25` | Nút chính, liên kết, focus, nền hero/footer/sidebar tối |
| Accent "vàng nghệ" | `accent-50..700` | 400 `#f2b93b`, 700 `#8a5906` | Thẻ ngày, mục sidebar đang chọn, vạch thẻ số liệu, nút phụ trên nền tối. **Không bao giờ là màu trạng thái** |
| Giấy / mực | `ink-0..950` | nền `#f8f5ef`, chữ `#1b1814`, chữ phụ `#554e41`, chữ mờ `#6a6253` | Nền trang, chữ, viền |
| Thành công | `success-*` | 600 `#2b7a34`, 800 `#1c5223` | Hợp lệ, đang bán, CHO VÀO |
| Cảnh báo | `warning-*` | 600 `#a85d00` | Sắp hết, tạm thời |
| Lỗi | `danger-*` | 600 `#b42318` | Từ chối, lỗi |
| Thông tin | `info-*` | 600 `#2559a7` | Ghi chú, "Thử nghiệm" |
| Check-in tối | `gate-*` | nền `#0d1518`, nâng `#16222a` | Màn hình cổng; kết quả có token riêng |

Quy tắc: nền trang luôn là giấy (`surface-muted`), thẻ trắng nằm trên đó với viền 1px; xanh hồ chỉ dùng cho thứ bấm được hoặc nền thương hiệu; trạng thái không bao giờ chỉ là màu (luôn có biểu tượng + chữ).

### Độ tương phản WCAG (tính bằng `tools/contrast.py`, chạy lại được)

Thấp nhất cho chữ: 4.96:1 (biểu tượng cảnh báo trên trắng, ngưỡng 3:1 cho thành phần UI); chữ phụ ink-500 trên trắng 5.54:1. 0 lỗi trên 40 cặp được kiểm.

| Pair | Foreground | Background | Ratio | Needed | Result |
|---|---|---|---|---|---|
| Body text on page paper | `ink-900` #1b1814 | `surface-muted` #f8f5ef | 16.25:1 | 4.5:1 | PASS |
| Body text on card | `ink-900` #1b1814 | `surface` #ffffff | 17.69:1 | 4.5:1 | PASS |
| Secondary text on card | `ink-700` #3e382e | `surface` #ffffff | 11.60:1 | 4.5:1 | PASS |
| Secondary text on paper | `ink-600` #554e41 | `surface-muted` #f8f5ef | 7.56:1 | 4.5:1 | PASS |
| Muted text / captions on card (lowest allowed text grey) | `ink-500` #6a6253 | `surface` #ffffff | 6.03:1 | 4.5:1 | PASS |
| Muted text on paper | `ink-500` #6a6253 | `surface-muted` #f8f5ef | 5.54:1 | 4.5:1 | PASS |
| Muted text on sunken/table header | `ink-500` #6a6253 | `surface-sunken` #f0ece3 | 5.11:1 | 4.5:1 | PASS |
| Placeholder / disabled icon (non-essential; 3:1 UI component) | `ink-400` #8f8674 | `surface` #ffffff | 3.60:1 | 3.0:1 | PASS |
| Link / ghost button text on white | `brand-600` #0c6277 | `surface` #ffffff | 6.93:1 | 4.5:1 | PASS |
| Link on paper | `brand-700` #0a4f60 | `surface-muted` #f8f5ef | 8.39:1 | 4.5:1 | PASS |
| Primary button label | `white` #ffffff | `brand-600` #0c6277 | 6.93:1 | 4.5:1 | PASS |
| Primary button hover/pressed | `white` #ffffff | `brand-700` #0a4f60 | 9.13:1 | 4.5:1 | PASS |
| Brand badge text on tint | `brand-800` #093e4b | `brand-50` #e8f5f8 | 10.46:1 | 4.5:1 | PASS |
| Focus ring / input border / icon on white (3:1 UI) | `brand-500` #12788e | `surface` #ffffff | 5.12:1 | 3.0:1 | PASS |
| Footer / dark hero secondary text | `brand-200` #99d3de | `brand-900` #072f39 | 8.63:1 | 4.5:1 | PASS |
| Dark hero heading | `white` #ffffff | `brand-900` #072f39 | 14.24:1 | 4.5:1 | PASS |
| Gold button label | `ink-950` #110f0c | `accent-400` #f2b93b | 10.73:1 | 4.5:1 | PASS |
| Accent text on cream | `accent-700` #8a5906 | `accent-50` #fff7e3 | 5.60:1 | 4.5:1 | PASS |
| Stub highlight text | `ink-900` #1b1814 | `accent-100` #fdebb8 | 14.95:1 | 4.5:1 | PASS |
| Gold on gate dark | `accent-400` #f2b93b | `gate-bg` #0d1518 | 10.35:1 | 4.5:1 | PASS |
| Success badge text | `success-800` #1c5223 | `success-50` #edf7ee | 8.39:1 | 4.5:1 | PASS |
| Success icon on white (UI 3:1) | `success-600` #2b7a34 | `surface` #ffffff | 5.34:1 | 3.0:1 | PASS |
| Solid success button/label | `white` #ffffff | `success-600` #2b7a34 | 5.34:1 | 4.5:1 | PASS |
| Warning badge text | `warning-800` #6d3b00 | `warning-50` #fff4dc | 8.45:1 | 4.5:1 | PASS |
| Warning icon on white (UI 3:1) | `warning-600` #a85d00 | `surface` #ffffff | 4.96:1 | 3.0:1 | PASS |
| Danger badge text | `danger-800` #7a1710 | `danger-50` #fdeeec | 9.51:1 | 4.5:1 | PASS |
| Destructive button label | `white` #ffffff | `danger-600` #b42318 | 6.57:1 | 4.5:1 | PASS |
| Error text on white | `danger-600` #b42318 | `surface` #ffffff | 6.57:1 | 4.5:1 | PASS |
| Info badge text | `info-800` #183b73 | `info-50` #ecf2fb | 9.76:1 | 4.5:1 | PASS |
| Info link on white | `info-600` #2559a7 | `surface` #ffffff | 6.85:1 | 4.5:1 | PASS |
| Gate body text | `gate-text` #f3f1ec | `gate-bg` #0d1518 | 16.35:1 | 4.5:1 | PASS |
| Gate secondary text | `gate-muted` #a9b8c0 | `gate-bg` #0d1518 | 9.06:1 | 4.5:1 | PASS |
| Gate secondary on raised panel | `gate-muted` #a9b8c0 | `gate-raised` #16222a | 7.95:1 | 4.5:1 | PASS |
| Gate divider (decorative only, not asserted) | `gate-line` #2a3b46 | `gate-bg` #0d1518 | 1.59:1 | 1.0:1 | PASS |
| GATE ADMIT label on solid green | `white` #ffffff | `gate-admit` #1f7a3a | 5.38:1 | 4.5:1 | PASS |
| GATE DENY label on solid red | `white` #ffffff | `gate-deny` #b42318 | 6.57:1 | 4.5:1 | PASS |
| GATE DUPLICATE label on plum | `white` #ffffff | `gate-duplicate` #6b2a8c | 8.99:1 | 4.5:1 | PASS |
| GATE PROVISIONAL label on cream | `gate-provisional-text` #5c3a00 | `gate-provisional-bg` #fdebb8 | 8.62:1 | 4.5:1 | PASS |
| Admit accent vs gate bg (3:1 non-text) | `gate-admit` #1f7a3a | `gate-bg` #0d1518 | 3.43:1 | 3.0:1 | PASS |
| Deny border vs gate bg (informational) | `gate-deny` #b42318 | `gate-bg` #0d1518 | 2.81:1 | 1.0:1 | PASS |

Failures: 0


## 4. Chữ (tự lưu trữ, không CDN, không npm)

- **Chữ giao diện**: Be Vietnam Pro 400/500/600/700, thiết kế riêng cho tiếng Việt (dấu thấp, đều). Tệp TTF nằm ở `prototypes/fonts/`, nạp bằng `@font-face` trong `tokens.css`. Giấy phép **SIL Open Font License 1.1** (`OFL-BeVietnamPro.txt`), tải từ kho `google/fonts`.
- **Chữ tiêu đề / con số lớn**: Fraunces (biến thiên, SOFT/opsz), OFL 1.1 (`OFL-Fraunces.txt`). Có đủ dấu tiếng Việt (đã kiểm bằng ảnh chụp: "Giữ chỗ cho những đêm đáng nhớ"). Chỉ dùng cho h1-h3, giá, số liệu, thẻ ngày.
- Dự phòng: `Segoe UI`, `system-ui`, `Roboto`, `Noto Sans`. Mono: `ui-monospace, Cascadia Mono, Consolas` cho mã vé, correlation.
- Lưu ý triển khai: TTF tổng ~0,9 MB; khi đưa vào app nên chuyển sang `woff2` và subset Latin + Vietnamese (công cụ `pyftsubset`; chưa có trong môi trường này) để còn ~150 KB, `font-display: swap`.

| Cấp | Cỡ / dòng | Phông | Dùng |
|---|---|---|---|
| display (hero) | 52/59 px (mobile 34/40) | Fraunces 600 | Chỉ hero trang chủ |
| 4xl | 48/57 | Fraunces | Dự phòng |
| 3xl | 36/45 | Fraunces 650 | h1 trang |
| 2xl | 28/37 | Fraunces 650 | h2 mục |
| xl | 22/31 | Fraunces 650 | h3, tên sự kiện trong thẻ lớn |
| lg | 18/28 | Be Vietnam Pro 600 | Tiêu đề thẻ, lead |
| base | 16/26 | Be Vietnam Pro 400 | Thân bài |
| sm | 14/22 | Be Vietnam Pro 500 | Nhãn, bảng, meta |
| xs | 12/18 | Be Vietnam Pro 600 | Badge, eyebrow (in hoa, giãn chữ .09em) |

Dòng cao >= 1.6 cho thân bài để dấu tiếng Việt không dính.

## 5. Khoảng cách, bo góc, độ nổi

- Khoảng cách: bước 4 px; khoảng trong thẻ 24 px (16 trên mobile); giữa các thẻ 24 px; khoảng giữa mục lớn 56 px; vùng chạm tối thiểu 44 px.
- Bo góc: nút/ô nhập `md` 10 px; thẻ `xl` 20 px; khối ảnh lớn `2xl` 28 px; badge pill. Cuống vé: bán kính khuyết 13 px.
- Độ nổi: thẻ nghỉ = viền 1px `ink-200` + `shadow-card` (rất nhẹ). Hover thẻ sự kiện: nâng 3 px + `shadow-raised`. Thẻ vé: `drop-shadow` (không dùng box-shadow vì mask). Overlay: `shadow-overlay`. Bóng đều ám ấm (rgb 27 24 20), không đen thuần.
- Chuyển động: 160-200 ms `ease-standard`; chỉ nâng thẻ, đổi nền nút, xoay nhẹ thẻ hero (1.8 độ, về 0 khi hover). Tôn trọng `prefers-reduced-motion` (đã tắt toàn bộ trong prototype).

## 6. Biểu tượng

Bộ đường nét riêng (`tools/lib.py` → sprite SVG nội tuyến): lưới 24 px, nét 1.75, đầu và nối tròn, `currentColor`. Không phông biểu tượng, không CDN. Cỡ 16/20/24. Luôn đi kèm chữ ở nơi truyền đạt trạng thái; biểu tượng đơn lẻ phải có `aria-label`. Biểu tượng cảnh báo là tam giác, lỗi là bát giác ("stop"), trùng lặp là hai hình chồng, thành công là dấu tích: hình khác nhau cho trạng thái khác nhau.

## 7. Xử lý ảnh banner

- Tỷ lệ: thẻ **16:9**; chi tiết sự kiện **16:9** (cột trái) hoặc **21:9** khi có chỗ rộng; thu nhỏ trong tóm tắt đơn **1:1** (cắt giữa, `object-fit: cover`); ảnh upload gợi ý 1600x900.
- Lớp phủ: gradient đen-xanh `rgb(4 30 37 / .45)` chỉ ở 45% đáy để thẻ ngày/huy hiệu nổi; **không đặt tiêu đề dài lên ảnh**, tiêu đề nằm trên nền giấy (tránh lỗi tương phản theo từng ảnh).
- Huy hiệu danh mục trên ảnh: nền trắng đặc, chữ ink-800 (đạt AA mọi ảnh).
- Không có ảnh (`bannerUrl = null`, thực tế phổ biến với dữ liệu thử): nền `brand-800 → brand-950` với lưới chấm và biểu tượng danh mục ở giữa (`.banner-ph`); không dùng ảnh stock giả.
- `alt=""` trong thẻ (tiêu đề đã ở cạnh); `alt` mô tả ở trang chi tiết.

## 8. Giọng văn vi mô (tiếng Việt)

- Thân thiện, ngắn, chủ động, xưng "bạn". Động từ trước: "Giữ vé", "Thanh toán thử nghiệm", "Mở mã QR".
- Nói thật về trạng thái: "Chỉ còn 1 vé", "Hết vé", "Chưa được máy chủ xác nhận". Không phóng đại, không số liệu bịa, không "hot", "siêu".
- Lỗi: nói chuyện gì xảy ra + làm gì tiếp ("Không kiểm tra được khóa. Thử lại."). Không đổ lỗi, không mã kỹ thuật trên màn hình khách.
- Thanh toán luôn gắn nhãn **"Thanh toán thử nghiệm"** và dòng "chưa phát sinh giao dịch thật".
- Check-in: tiêu đề in hoa, 2-3 từ ("CHO VÀO", "KHÔNG CHO VÀO", "VÉ ĐÃ DÙNG", "TẠM THỜI: CHO VÀO"), câu hướng dẫn ngắn cho nhân viên.

## 9. Nền tối cho cổng check-in

Nền `gate-bg #0d1518` (xanh-đen lạnh để các màu kết quả ấm nổi). Chữ tối thiểu 16 px, nút 56 px, vàng nghệ cho hành động chính. Bốn kết quả khác nhau bằng **hình dạng + biểu tượng + chữ + màu** (xem `prototypes/gate.html#all`):

| Kết quả | Khung | Biểu tượng | Chữ | Màu |
|---|---|---|---|---|
| CHO VÀO | khối bo tròn đặc | dấu tích trong hình tròn | CHO VÀO | xanh lá 5.38:1 |
| TẠM THỜI | **viền đứt dày + sọc chéo** | đồng hồ viền đứt | TẠM THỜI: CHO VÀO, "Chưa được máy chủ xác nhận" | kem/nâu 8.62:1 |
| KHÔNG CHO VÀO | **góc cắt vát (bát giác)** | stop bát giác | KHÔNG CHO VÀO | đỏ 6.57:1 |
| VÉ ĐÃ DÙNG | **khung đôi (viền trắng lồng)** | hai hình chồng | VÉ ĐÃ DÙNG, giờ vào trước đó | tím 8.99:1 |

`aria-live="assertive"` cho kết quả chính thức, `polite` cho tạm thời. Pill trạng thái mạng ("Đã kết nối", "Ngoại tuyến", "Hàng đợi: n") luôn có chữ.

## 10. Nên và không nên

Nên:
- Một hành động chính màu xanh hồ mỗi khung; vàng nghệ chỉ làm điểm nhấn.
- Ảnh thật làm trung tâm thẻ sự kiện; để ngày, địa điểm, trạng thái bán đọc được trong 2 giây.
- Cuống vé cho thứ "là vé"; đường đứt cho ngăn cách mềm.
- Mọi trạng thái có biểu tượng + chữ.

Không nên:
- Không gradient tím/chàm, không thẻ kính mờ, không bóng đổ đậm, không icon trang trí không nghĩa.
- Không số liệu tự bịa, đánh giá, logo đối tác, "nổi bật" khi API không có cờ này.
- Không đặt chữ dài lên ảnh; không dùng vàng nghệ làm chữ trên nền trắng (chỉ `accent-700` trên kem).
- Không hiển thị giá trên thẻ danh sách khi API chưa trả giá (GAP-06); thẻ hiện "Còn N ngày" hoặc trạng thái bán.
- Không dùng cuống vé cho mọi thẻ; chỉ vé và hero.

## 11. Quá trình lặp (tự phê bình)

| Màn | Vòng | Phát hiện | Sửa |
|---|---|---|---|
| Trang chủ | r1→r4 | Hero tràn phải ở 360 (lưới thiếu `min-width:0`); ảnh lười tải không hiện ở full-page; "Đang mở bán" lặp ở mọi thẻ gây nhiễu; nút "Xem tất cả" lặp; số ngày trên cuống hero trắng trên nền sáng | `min-width:0`, bỏ lazy, thay badge bằng "Còn N ngày" (chỉ hiện badge khi không phải đang bán), bỏ nút dưới, đặt màu chữ cuống |
| Chi tiết | r1→r3 | Ảnh 21:9 đẩy bảng chọn vé xuống dưới màn hình đầu; mobile thiếu CTA luôn thấy; thẻ thông tin cao | Đặt ảnh trong cột trái 16:9, panel chọn vé dính bên phải; thanh Giữ vé cố định ở mobile; 1 cột trên mobile |
| Thanh toán | r1→r3 | Ô nhập lệch hàng (gợi ý làm cao hơn); huy hiệu "Thử nghiệm" bị ngắt dòng; thẻ phương thức bị ép hẹp ở 360 | `align-items:start`, `nowrap`, cho phép wrap + thứ tự huy hiệu |
| Vé của tôi | r1→r3 | Cuống nhỏ vỡ bố cục (selector sai `.sm-card .banner`); QR nằm cuối trên mobile; thẻ "Chờ thanh toán" mà có QR | Sửa selector, QR lên đầu mobile, vé hủy không có QR |
| Tổ chức | r1→r4 | Chữ biểu đồ nhỏ do viewBox rộng; tràn ngang 186 px ở 360 (lưới `1fr` không có `minmax(0,…)`); dòng dữ liệu hỏng mã hóa (xem câu hỏi mở) | viewBox 520, `minmax(0,1fr)`, bọc biểu đồ cuộn ngang, lọc dòng lỗi |
| Audit | r1→r4 | Bảng bị ép trong cột 60% mất cột Kết quả; badge ngắt dòng; tràn 476 px ở mobile | Bảng full-width, chi tiết bên dưới, `nowrap`, dạng thẻ có nhãn ở mobile |
| Cổng | r1→r2 | Nút nổi giữa màn hình khi kết quả ngắn | `margin-top:auto` đẩy nút xuống đáy |

## 12. Câu hỏi mở

1. Phông tiêu đề Fraunces có hợp với Owner không? Phương án an toàn: bỏ Fraunces, dùng Be Vietnam Pro 700 cho mọi tiêu đề (mất cá tính nhưng nhẹ hơn ~360 KB).
2. Dữ liệu Dev có tên loại vé hỏng mã hóa ("Suáº¥t giá»›i háº¡n SD3-191", `ticketTypeId` thuộc sự kiện Hà Nội Live): lỗi double-encoding khi seed; cần BE/QA xử lý, UI không nên vá.
3. Giá trên thẻ danh sách cần API (GAP-06): Owner có muốn thêm `minPriceCents` không?
4. Thời gian giữ chỗ hiển thị (09:42 trong prototype) là mẫu; cần giá trị TTL thật từ API/cấu hình.
