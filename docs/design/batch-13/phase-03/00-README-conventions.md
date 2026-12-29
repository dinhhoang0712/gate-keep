# Phase 03 — Wireframe Gate-Keep (WP-W1) — Quy ước chung

Trạng thái: **APPROVED nội bộ (MASTER, mức tài liệu, 2026-12-17) — chưa duyệt bằng trình duyệt/Owner** · Phạm vi: **chỉ tài liệu** (không sửa `frontend/`, `backend/`, sổ điều phối). Dựa trên Phase 02 (`../phase-02/01..10`), `coordination/api-contract-register.md`, `docs/api/ticketing-platform.md`, `docs/api/identily-service.md` và đối chiếu DTO trong mã (`NotificationStatusController.Item`, `ListCheckinRecordsUseCase.Row`, `AuditQueryRepository`).

## 1. Mục lục

| Tệp | Nội dung | Màn hình |
|---|---|---|
| `01-public-website.md` | Public & Auth | PUB-01..04, AUTH-01..07, SYS-01 |
| `02-customer-space.md` | Customer + Task (checkout) | CUS-01..09 |
| `03-organizer-workspace.md` | Organizer | ORG-01..14 |
| `04-admin-center.md` | Admin | ADM-01..13 |
| `05-checkin-app.md` | Check-in (mobile-first, một route `/checkin`) | GATE-01..06 |
| `06-gaps-and-open-questions.md` | Gap dùng lại/đề xuất mới, câu hỏi mở, màn cần backend, checklist a11y/nội dung | — |

Mã màn hình giữ nguyên `phase-02/09`. Không dựng: CUS-10, ADM-14 (không có API).

## 2. Mức độ trung thực (fidelity) và cách đọc ASCII

Low/mid-fidelity: **bố cục + nội dung + trạng thái**, không phải thiết kế thị giác (màu, ảnh, kiểu chữ thuộc UI Kit giai đoạn sau). Chữ trong khung `[ ... ]` là **bản sao tiếng Việt đề xuất** (có thể chỉnh ở bước content review); `‹…›` là **giá trị lấy từ API** (tên trường thật ghi ở bảng Dữ liệu).

```
[ Nút ]   nút chính        ( Nút )  nút phụ        [x] checkbox   (o) radio
[ Ô nhập____ ]  ô nhập     [v Chọn ]  select        ░░░░  skeleton    ▓  vùng ảnh (placeholder)
‹field›   dữ liệu API      {GAP-xx}  chưa có API/DTO — không dựng số liệu giả
(!) cảnh báo   (i) thông tin   (✓) thành công   (✕) lỗi    — luôn kèm chữ, không chỉ màu/biểu tượng
```

Hai cỡ: **Desktop** (~1280px) và **Mobile 360px** (một cột, không cuộn ngang trang; vùng chạm ≥ 44px). Tablet = desktop thu gọn, không vẽ riêng trừ GateShell.

## 3. Ràng buộc nội dung và sản phẩm (áp dụng mọi tệp)

1. Tên thương hiệu **Gate-Keep** (bỏ "EventPass"); `lang="vi"`.
2. **Không** số liệu/đánh giá/lời chứng thực/khách hàng/logo đối tác bịa; không ảnh stock gắn tên sự kiện thật. Ảnh sự kiện chỉ là `bannerUrl`; thiếu → khung placeholder trung tính có chữ "Chưa có ảnh bìa".
3. Thanh toán chỉ **MOCK/FREE**. Nhãn "Thanh toán thử nghiệm" khi `environment = MOCK_SIMULATED` hoặc `provider ∈ {MOCK, FREE}`. VNPay **không** xuất hiện ở UI (phương thức lấy từ `GET /api/payment/capabilities`; nếu API trả `VNPAY` thì quyết định riêng — xem Câu hỏi Q-W1).
4. **Audit chỉ ADMIN.** Không có liên kết, mục menu hay số liệu audit ở Public/Customer/Organizer/Check-in.
5. **Kết quả offline luôn TẠM THỜI** (`PROVISIONAL_ADMIT`/`PROVISIONAL_DENY`); không bao giờ dùng chữ/biểu tượng của `ACCEPTED`/"Đã vào" cho quyết định cục bộ.
6. Số tiền: `priceCents`/`*Cents` là **1/100 đồng** (DEC-M11, PD-16): hiển thị = giá trị ÷ 100, luôn định dạng `1.250.000 ₫` bằng một hàm dùng chung; 0 đồng hiển thị "Miễn phí" nếu là vé miễn phí.
7. Không suy luận trường: trường không có trong DTO → ghi **{GAP-xx}** và hiển thị trạng thái "không khả dụng" trung thực, không giá trị mặc định.
8. Giữ key IndexedDB `gate-keep-checkin`, `eventhub-device-key` (không đổi ở Wireframe).

## 4. Trạng thái dùng chung (tham chiếu ở từng màn bằng mã S-xx)

| Mã | Trạng thái | Mẫu bố cục | Nội dung chuẩn (VI) | Hành động |
|---|---|---|---|---|
| S-LOAD | Đang tải | Skeleton đúng hình dạng nội dung; `aria-busy="true"`; > 10s hiện "Đang tải lâu hơn dự kiến" | (không chữ nếu < 1s) | — |
| S-EMPTY | Trống | Biểu tượng nhỏ + câu nguyên nhân + 1 hành động | nêu **vì sao trống** (chưa có / bộ lọc quá hẹp) | Xóa bộ lọc / tạo mới |
| S-ERR | Lỗi tải | Khối inline thay vùng nội dung (không toast) | "Không tải được ‹đối tượng›. Kiểm tra kết nối rồi thử lại." | ( Thử lại ) — giữ bộ lọc |
| S-401 | Hết phiên | `SessionExpiredGate` (GATE-B): giữ ngữ cảnh | "Phiên đăng nhập đã hết hạn. Đăng nhập lại để tiếp tục." | [ Đăng nhập ] → quay về `from` |
| S-403 | Không quyền | Thông điệp trung tính (SYS-02), không lộ tồn tại của đối tượng | "Bạn không có quyền xem nội dung này." | ( Về trang chính của không gian ) |
| S-404 | Không thấy | Trong shell, đường về | "Không tìm thấy nội dung. Có thể đã bị xóa hoặc bạn không có quyền xem." (backend dùng 404 cho cả hai) | ( Về danh sách ) |
| S-429 | Giới hạn tần suất | Banner gần hành động; đếm ngược từ `Retry-After` | "Thao tác quá nhanh. Thử lại sau ‹n› giây." | nút vô hiệu hóa đến hết đếm |
| S-5XX | Lỗi máy chủ | Như S-ERR + mã tham chiếu `X-Correlation-Id` (hiển thị rút gọn, chép được) | "Hệ thống đang gặp sự cố." | ( Thử lại ) |
| S-OFF | Ngoại tuyến (web) | `OfflineBanner` (GATE-C) trên cùng | "Mất kết nối mạng." (chỉ nêu điều đã biết) | Hành động ghi bị vô hiệu hóa kèm lý do; dữ liệu đã tải giữ nguyên, gắn "cập nhật lúc ‹asOf/giờ tải›" |
| S-VER | Chưa xác minh email | `VerifyEmailGate` (GATE-A) cạnh hành động bị chặn | "Cần xác minh email trước khi ‹giữ chỗ/vào danh sách chờ/thanh toán›." | ( Gửi lại email xác minh ) → `POST /api/user/email/verify/resend`, S-429 áp dụng |

Quy tắc: hành động ghi bị 401/403/409/429 hiển thị lỗi **tại chỗ** (gần nút), giữ dữ liệu người dùng đã nhập. Lỗi 409 dùng `message`/`code` của server khi có, không tự đoán nguyên nhân.

## 5. Thành phần dùng chung (tham chiếu)

| Thành phần | Quy tắc a11y/nội dung |
|---|---|
| `StatusLabel` | Nhãn = **biểu tượng + chữ tiếng Việt** (+ màu phụ trợ). Một bảng ánh xạ trạng thái backend → nhãn cho mọi shell (bảng dưới). Không hiện mã thô (`ISSUED`) cho người dùng cuối; Organizer/Admin có thể xem mã trong chi tiết. |
| `PageHeader` | `h1` duy nhất mô tả hành động/đối tượng; breadcrumb có `aria-current="page"` ở mục cuối. |
| `DataTable` (Org/Admin) | `<th scope>`, sắp xếp có `aria-sort`, phân trang hiện "‹từ›–‹đến› / ‹total›"; mobile: chuyển thành thẻ, cùng thứ tự trường. |
| Modal / Drawer | Bẫy focus, `Esc` đóng (trừ khi đang gửi), trả focus về nút gọi; tiêu đề = hành động; nêu **hệ quả** (`phase-02/03` §7). |
| `Toast` | `role="status"`, tự đóng ≥ 6s; lỗi cần hành động **không** dùng toast. |
| Thời gian | Giờ hiển thị Asia/Ho_Chi_Minh, dạng `18:00, 01/12/2030`; dữ liệu API là UTC ISO-8601; hiển thị nhãn múi giờ ở trang tạo/sửa sự kiện. |

Bảng nhãn trạng thái (rút gọn, đủ cho wireframe):

| Đối tượng | Giá trị backend | Nhãn VI (biểu tượng + chữ) |
|---|---|---|
| Event | `DRAFT` / `PUBLISHED` / `CANCELLED` / (+ `endsAt` < now) | ✎ Nháp / ● Đang mở bán\* / ⊘ Đã hủy / ◷ Đã kết thúc |
| Ticket | `RESERVED` `ISSUED` `VOID` `REFUNDED` `TRANSFERRED` `CANCELLED` | ◷ Đang giữ chỗ / ✓ Hợp lệ / ⊘ Đã vô hiệu / ↩ Đã hoàn tiền / ⇄ Đã chuyển nhượng / ⊘ Đã hủy |
| Payment (`statusDetail`) | `AWAITING_PAYMENT` `UNDER_REVIEW` `PAID` `FAILED` `REFUND_PENDING` `REFUND_PROCESSING` `REFUNDED` | ◷ Chờ thanh toán / (!) Đang đối soát / ✓ Đã thanh toán / ✕ Thất bại / ◷ Chờ hoàn tiền / ◷ Đang hoàn tiền / ↩ Đã hoàn tiền |
| Waitlist | `WAITING` `OFFERED` `CONVERTED` `EXPIRED` `CANCELLED` | ◷ Đang chờ / ★ Có lời mời / ✓ Đã đặt chỗ / ⊘ Hết hạn / ⊘ Đã hủy |
| Email (`status`) | `PENDING` `SENT` `FAILED` `UNKNOWN` `SKIPPED` | ◷ Đang chờ / ✓ Đã gửi / ✕ Gửi lỗi / ? Chưa rõ / – Bỏ qua |
| Thiết bị | `ACTIVE` / `REVOKED` | ✓ Đang hoạt động / ⊘ Đã thu hồi |
| Tài khoản | `ACTIVE` / `LOCKED` | ✓ Hoạt động / ⊘ Đã khóa |

\* "Đang mở bán" chỉ khi `PUBLISHED` và trong `salesStartAt..salesEndAt` (nếu có); ngoài khoảng → "Chưa mở bán"/"Đã ngừng bán" (suy từ trường API, không thêm trường).

## 6. Mẫu mỗi màn hình

Mỗi màn: **Mã · Route · Mục đích · Layout desktop · Layout 360px · Trạng thái · Dữ liệu→API · Ghi chú a11y**. Màn đơn giản dùng bảng trạng thái rút gọn tham chiếu mục 4; chỉ liệt kê điểm khác biệt.

Nhãn trạng thái hợp đồng (từ `phase-02/09`): ✅ ổn định · 🟡 batch chưa nghiệm thu · 🔵 có API chưa có FE · ⚠ chờ BA/TL · ⛔ không có API.
