# 01 — Kiến trúc thông tin (Information Architecture)

Phase 02 · BATCH-13 · Trạng thái: **INFORMATION_ARCHITECTURE_REVIEW — chờ duyệt**. Tài liệu thiết kế; không thay đổi mã, backend, DB, Docker.

Nhãn bằng chứng dùng lại từ Phase 01: `[BA] [CODE-FE] [CODE-BE] [DOC] [GIẢ THUYẾT] [CHƯA XÁC MINH]`, thêm **`[BROWSER]`** = quan sát trên trình duyệt thật trong Phase 02 (ẩn danh, chỉ đọc; xem mục 7 và `evidence/`).

## 1. Quyết định của Technical Lead đã áp dụng

| # | Quyết định TL (duyệt Phase 01) | Cách áp dụng trong IA |
|---|---|---|
| TL-1 | Thương hiệu **Gate-Keep** cho toàn bộ giao diện; không đổi tên repo/backend | Mọi shell, tiêu đề, PWA, email-landing dùng "Gate-Keep". `EventPass` (Register, Forgot, Landing mockup) bị loại khỏi IA `[BROWSER: /register, /forgot-password hiện vẫn ghi EventPass]` |
| TL-2 | Mobile-first = **Responsive Web/PWA**; native DEFERRED | Customer và Check-in thiết kế khởi đầu 360–390px; chỉ Check-in là PWA (đã có manifest + Service Worker) |
| TL-3 | Checkout chỉ hiện phương thức do backend + runtime hỗ trợ; MOCK/FREE là baseline; **không** hiện VNPay như đang hoạt động khi chưa bật | Danh sách phương thức luôn lấy từ `GET /api/payment/capabilities`; không có phương thức mặc định cứng; rỗng ⇒ trạng thái "chưa thể thanh toán" |
| TL-4 | Chính sách hoàn tiền đối chiếu **BRule-024**; bỏ điều khoản cứng; **không** tạo buyer self-refund | Mục "Chính sách vé & hoàn tiền" là khối nội dung có điều kiện (xem §6.2); không có nút hoàn tiền cho người mua |
| TL-5 | Thiết kế UI cho Audit, Offline Authority, Notification Status, Check-in Analytics | Có màn hình tương ứng trong sitemap (đánh dấu điều kiện hợp đồng) |
| TL-6 | Không số liệu giả, không vị trí waitlist giả, không `programDetails` rỗng, không chỉ số quảng cáo vô căn cứ | Ràng buộc N2 (Phase 01) là điều kiện chấp nhận của mọi màn |
| TL-7 | Duyệt axe-core, Playwright, kiểm tra trợ năng thủ công; chỉ cài dependency khi tới triển khai/kiểm thử | Phase 02 **không cài** gì; dùng Playwright hiện có chỉ để quan sát |

## 2. Hiệu chỉnh so với Phase 01 (phát hiện khi đọc hợp đồng còn thiếu)

| ID | Phase 01 ghi | Phát hiện Phase 02 | Hệ quả |
|---|---|---|---|
| C-1 | `05` C11/E: Organizer chỉ định authority offline (theo BA) | **`/api/checkin/offline/designations/**` là `hasRole("ADMIN")`** `[CODE-BE SecurityConfig:122; OfflineAuthorityController javadoc "ROLE_ADMIN only… platform-level decision in this release"]`. BA 12 ghi "Own event; designation online" cho ORGANIZER. | **Mâu thuẫn BA ↔ backend (GAP-14).** Organizer **không** thể chỉ định; chỉ Admin. Thiết kế: màn Offline Authority nằm ở **Admin Center**; phía Organizer chỉ hiển thị *tình trạng* nếu có API đọc (chưa có) và hướng dẫn "nhờ quản trị viên" |
| C-2 | P-33: thiết lập offline phải nhập JWK + vân tay thủ công | Có endpoint cấp khóa: `GET …/designations/bundle-keys` (ADMIN) → `PinnedKey`; `activate` trả `pinnedBundleKeys`; nhận xét của mã: "operator verifies each fingerprint **out of band**". Đây là *kênh cấp khóa có chủ đích* | Việc ghim khóa là bước **bảo mật có chủ đích**; IA giữ bước, chỉ cải thiện trình bày (không bỏ xác minh ngoài kênh) |
| C-3 | GAP-13: DTO designation/device session chưa đọc | Đã đọc: `DesignateRequest{eventId, deviceId}`; `CloseRequest{evidenceKind, evidenceRef≤200}`; `SnapshotResponse{snapshotId, version, deniedCount, denyDigest}`; `RecoveryRequest{items[1..500]}` (queue từ thiết bị **REVOKED**, chỉ để rà soát, **không phải admission**); `GET …/{id}/review`; `OfflineSyncController`: `authority`, `lease`, `bundle`, `sync` (header `X-Device-Key`); `CheckinHistoryController`: `device/session`, `device/records`, `events/{id}/records` (bộ lọc `outcome, deviceId, from, to, page, size`) | GAP-13 **đóng ở mức đọc**; DTO trường chi tiết của `Designation`/`Lease`/`Result` vẫn chưa liệt kê |
| C-4 | J9/C16: Organizer "gửi lại" khi email FAILED | `GET …/notifications` chỉ **đọc**; mục có `deliveryId, type, recipient (ĐÃ MASK n***@g***.com), status, attempts, nextAttemptAt, lastErrorCode, ticketId, createdAt, sentAt`. **Không có** API resend/retry theo delivery | UI chỉ **quan sát**; hành động khắc phục = dùng "Gửi lại vé" (`POST /api/ticket/{id}/resend`) — chỉ chủ vé/ADMIN, **Organizer không có quyền** (BA 12: "resend explicitly ADMIN/owner") ⇒ Organizer không thể tự khắc phục; ghi rõ trong flow |
| C-5 | PWA | `manifest.scope="/checkin"`; Service Worker chỉ xử lý điều hướng `url.pathname === '/checkin'`; precache `/checkin` | **Check-in là một route duy nhất `/checkin`**; không dùng sub-path (`/checkin/history`…) vì mất khả năng tải lại khi offline. Điều hướng nội bộ bằng state/hash/panel. `/scanner` chỉ là alias chuyển hướng |
| C-6 | `q` tìm kiếm | Backend tìm `lower(name)` **hoặc** `lower(venue)` (LIKE) `[CODE-BE EventRepositoryAdapter:156-157]` | Placeholder "tên hoặc địa điểm" là đúng; **không** tìm theo mô tả/danh mục chữ tự do |

## 3. Mô hình đối tượng (object model)

IA tổ chức quanh các đối tượng nghiệp vụ có thật; mỗi màn hình thao tác trên một đối tượng và trạng thái của nó.

| Đối tượng | Định danh | Trạng thái (do server) | Chủ sở hữu / phạm vi | Không gian chính |
|---|---|---|---|---|
| Event (sự kiện) | `eventId` | `DRAFT → PUBLISHED → CANCELLED` (+ "đã kết thúc" suy ra từ `endsAt`; "đang bán" suy ra từ lịch bán) | Organizer chủ; ADMIN mọi sự kiện | Public (xem), Organizer (quản lý) |
| TicketType | `ticketTypeId` | `remaining`; cửa sổ `validFrom/validUntil`; `maxEntries`; `bundleSize` | Thuộc Event | Public, Organizer |
| Reservation (đơn giữ chỗ) | `reservationId` | `expiresAt` (exclusive), `serverTime`, `canCancel`, `paymentStatus` | Chủ đơn duy nhất | Customer |
| PaymentRequest | `paymentRequestId`, `txnRef` | `status` + **`statusDetail`** (AWAITING_PAYMENT, UNDER_REVIEW, PAID, FAILED, REFUND_PENDING, REFUND_PROCESSING, REFUNDED); provider MOCK/VNPAY/FREE | Chủ đơn; ADMIN tra cứu | Customer, Admin |
| Ticket | `ticketId` | `RESERVED, ISSUED, CANCELLED, VOID, REFUNDED, TRANSFERRED` + cờ `canDisplayQr/canTransfer/canResend/canVoid`, `unavailableReasonCode`; `source` PURCHASE/GUEST/TRANSFER | Chủ vé; Organizer xem theo sự kiện (không QR) | Customer, Organizer |
| WaitlistEntry | `entryId` | `WAITING, OFFERED, CONVERTED, EXPIRED, CANCELLED` + `offerExpiresAt` | Chủ entry | Customer |
| Coupon | `couponId`, `code` | `active`, `redeemedCount` | Thuộc Event | Organizer |
| CheckinDevice | `deviceId` | `ACTIVE/REVOKED`; `eventId` hoặc toàn cục; `lastSeenAt` | Organizer (theo sự kiện), ADMIN (toàn cục) | Organizer, Admin, Check-in |
| OfflineDesignation | `designationId` | vòng đời: designate → activate → (snapshot) → revoke/expire → close(evidence); recovery-import | **ADMIN** | Admin |
| CheckinRecord | `id` | `outcome` (10 giá trị) | Thuộc Event/Device; **không** lộ QR | Organizer, Check-in |
| NotificationDelivery | `deliveryId` | `PENDING, SENT, FAILED, UNKNOWN, SKIPPED` | Thuộc Event | Organizer |
| FinancialCase | `caseId` | state/severity/overdue; acknowledge; disposition | ADMIN | Admin |
| AuditEvent | `eventId` | outcome/domain/action; có timeline/correlation | ADMIN | Admin |
| User account | `id` | `ACTIVE/LOCKED`; `roles[]`; `emailVerified` | Chính chủ (profile); ADMIN (quản trị) | Customer, Admin |

## 4. Nguyên tắc IA

1. **Một không gian = một mục đích, một shell** (N5). Không dùng chung một layout cho mọi role/actor.
2. **Danh tính quyết định cổng vào**: JWT cho 4 không gian; **khóa thiết bị** cho Check-in. Không có role STAFF.
3. **URL là trạng thái công khai**: bộ lọc, trang, tab, lựa chọn vé biểu diễn trong URL để chia sẻ/refresh/quay lại.
4. **Route hợp đồng không đổi** (§ `02`): `/checkout/:reservationId`, `/payment-result`, `/payment/result`, `/payment-gateway`, `/reset-password`, `/verify-email`, `/checkin`.
5. **Server là nguồn của quyền và trạng thái**; IA chỉ quyết định *chỗ đặt* và *cách hướng dẫn* khi bị chặn (N3).
6. **Tính năng thiếu API không có route "như thể đã có"**: màn hình/luồng phụ thuộc gap được đánh dấu `⛔ chờ API` hoặc `⚠ có điều kiện` (§6.1) và không xuất hiện trong điều hướng cho tới khi điều kiện thỏa.
7. **Tối đa 2 cấp điều hướng chính + điều hướng theo ngữ cảnh** (giai đoạn sự kiện, tab trạng thái).
8. **Nhãn bằng ngôn ngữ người dùng**, mã kỹ thuật chỉ ở chi tiết (N10).

## 5. Phân loại màn hình

| Loại | Dùng khi | Ví dụ |
|---|---|---|
| **Trang (page)** | Đối tượng có URL, chia sẻ/quay lại | Chi tiết sự kiện, Vé của tôi, Bảng điều khiển sự kiện |
| **Task layout (tập trung)** | Luồng nhiều bước, không phân tâm, có hạn giờ | Checkout, Payment result, Tạo sự kiện, Chuyển nhượng |
| **Drawer** | Xem chi tiết một dòng của bảng mà không mất ngữ cảnh | Chi tiết thanh toán, hồ sơ tài chính, sự kiện audit |
| **Modal (hộp thoại)** | Xác nhận có hệ quả hoặc form ngắn; có bẫy focus; **thay `window.confirm`** | Hủy giữ chỗ, Thu hồi thiết bị, Hủy sự kiện |
| **Banner/Inline gate** | Điều kiện chặn có thể sửa tại chỗ | Cần xác minh email; Hết phiên; Offline |
| **Trang lỗi** | Điều hướng sai/không quyền | 404, 403 trong shell của không gian |

## 6. Điều kiện (conditional) và những gì **không** được dựng

### 6.1 Ký hiệu trạng thái hợp đồng dùng trong `02`, `09`

| Ký hiệu | Nghĩa | Quy tắc IA |
|---|---|---|
| ✅ | Có API, FE đã gọi hoặc hợp đồng ổn định (S) | Dựng bình thường |
| 🟡 | Có API nhưng thuộc batch **chưa nghiệm thu** (U: B09–B12) | Dựng, nhưng gắn "hợp đồng chưa chốt" ở đặc tả; xác minh với Coordinator trước khi hi-fi |
| 🔵 | Có API, **chưa có FE** | Màn hình mới theo TL-5 |
| ⚠ | Phụ thuộc quyết định/xác minh BA hoặc TL | Dựng khung; nội dung/hành vi ghi điều kiện |
| ⛔ | **Không có API** | **Không dựng.** Chỉ ghi vào sổ gap; UI thay bằng cách thay thế đã có |

### 6.2 Nội dung chính sách hoàn tiền (TL-4)

Điều khoản cứng hiện tại ("Vé đã mua không hỗ trợ hoàn tiền hoặc hủy") bị loại. Khối "Chính sách vé & hoàn tiền" trên trang sự kiện chỉ chứa **các mệnh đề truy ra được tới BA/API**, mỗi mệnh đề có nguồn:

| Mệnh đề được phép hiển thị (nếu BA xác nhận câu chữ) | Nguồn |
|---|---|
| Hoàn tiền chỉ theo **toàn bộ đơn**, không hoàn một phần | BRule-024, BA 17 (Won't: partial refund) |
| Việc hoàn tiền do **quản trị viên** thực hiện sau khi xem xét; không có nút tự hoàn tiền | FR-PAY-07 actor ADMIN; `POST …/refund` ADMIN-only |
| Hoàn tiền thực tế chỉ có với thanh toán qua cổng thật đã hoàn tất; **thanh toán thử nghiệm (MOCK/FREE) không có tiền để hoàn** | AC-PAY-07-02; PD-12 |
| Điều kiện "tự nguyện trong 24 giờ" | BRule-024 "24h inclusive voluntary" — **mốc tính 24 giờ so với thời điểm nào (mua? bắt đầu sự kiện?) AC-PAY-07-01 nói "trước start ≥ 24h"; cần BA xác nhận** ⚠ |
| Sự kiện bị hủy: người mua nhận thông báo; hoàn tiền do quản trị xử lý, không hứa tự động | PD-03, FR-NTF-02 |

Nếu BA chưa xác nhận câu chữ: hiển thị "Chính sách hoàn tiền đang được cập nhật — liên hệ ban tổ chức", **không** khẳng định "có" hay "không". Không tạo luồng `buyer self-refund`.

### 6.3 Những thứ IA **cấm** dựng

| Cấm | Lý do |
|---|---|
| Số liệu nền tảng ("N người tin dùng", "99.9%") | TL-6 |
| "Bạn là thứ N trong hàng chờ" | TL-6; hơn nữa PD-07 dùng *first-fitting* nên "vị trí" không có nghĩa xác định |
| Tab "Chương trình" đọc `programDetails` | TL-6; API không có trường |
| Chuông/trung tâm thông báo trong app | Không API (GAP-09) |
| Nút "Hoàn tiền" cho người mua | TL-4 |
| Tổng quan Admin có KPI liên sự kiện | Không API (GAP-02) |
| Danh sách "đơn đang giữ" của tôi | Không API (GAP-01) ⛔ |
| Tài khoản/role STAFF, đăng nhập nhân viên | Không tồn tại |

## 7. Quan sát trình duyệt (Phase 02) — bằng chứng thực tế

**Môi trường:** Vite `http://localhost:5173` + backend ticketing `:8091` + identity `:8087` đang chạy (Local/Development). Quan sát **ẩn danh, chỉ đọc**, harness *hủy mọi request không phải GET* tới backend (không phát sinh ghi, thanh toán, email). Không đăng nhập; không dùng tài khoản. Trình duyệt: Chromium 1243 sẵn có (không tải/cài gì). Dữ liệu sự kiện trong DB là dữ liệu QA còn lại (tên dạng `LIVE-B08-…`), **không phải dữ liệu demo đẹp** — ảnh chụp chỉ dùng làm bằng chứng cấu trúc.

**Phạm vi chưa quan sát được:** mọi màn hình cần đăng nhập (Customer sau login, Organizer, Admin, Check-in sau khi nhập khóa) — vì không có tài khoản được cấp cho phiên này và không tạo dữ liệu. **Browser validation cho các màn đó đang chờ** (cần tài khoản test/khóa thiết bị do Coordinator cung cấp).

Ảnh: `evidence/screens/*.png` (12 trang × 2 viewport: 390×844, 1366×800). Số liệu: `evidence/observation-results.json`.

| Mã | Quan sát | Trang | Bằng chứng |
|---|---|---|---|
| OB-1 | `<html lang="en">` ở **24/24** lượt | tất cả | JSON `lang` |
| OB-2 | `/my-tickets` khi **chưa đăng nhập** *không chuyển hướng*; hiện tiêu đề "Vé của tôi & Hàng đợi", banner lỗi **"A valid JWT bearer token is required"** (chuỗi tiếng Anh từ backend) cùng "Thử lại" và nội dung **"Bạn chưa có vé nào"** + "Danh sách vé (0 vé)" — *trạng thái trống gây hiểu nhầm* cho người chưa đăng nhập; 3 lỗi console 401 | `my-tickets-anon-*` | PNG + JSON |
| OB-3 | `/manage`, `/admin/users` ẩn danh → chuyển `/login` đúng | `manage-anon`, `admin-anon` | JSON `path` |
| OB-4 | **Hai thương hiệu**: Header ghi "Gate-Keep"; `/login`, `/register`, `/forgot-password` ghi **"EventPass"** | login/register/forgot | PNG, h1 |
| OB-5 | `/login` có `h1` = "Những sự kiện tuyệt vời đang chờ bạn!" (tiêu đề tiếp thị), **không có h1 "Đăng nhập"**; trên 390px, biểu mẫu đăng nhập bị đẩy xuống dưới ảnh/nội dung quảng bá, phải cuộn mới thấy trường nhập | `login-mobile` | PNG |
| OB-6 | Trang sự kiện trên 390px: tiêu đề + meta chiếm ~1 màn hình **trước** khi thấy banner; chưa thấy khối chọn vé ở màn đầu; 4 tab điều hướng nội dung (Tổng quan / Nội dung chương trình / Địa điểm / Điều khoản) bị xuống dòng chữ | `event-detail-mobile` | PNG |
| OB-7 | Danh mục `OTHER` hiển thị nhãn "Khác"; sự kiện không banner hiển thị khung gradient (không phải ảnh hotlink) | event-detail | PNG |
| OB-8 | Không có tràn ngang (overflow-x) ở 390px trên 12 trang ẩn danh | tất cả | JSON `overflowX` |
| OB-9 | Header: điều hướng "Trang chủ", "Soát vé" xuất hiện cho khách ẩn danh trên mọi trang có Header | landing, home, event, checkin, my-tickets | JSON `nav` |
| OB-10 | Văn bản <12px: Landing 10 phần tử (mobile)/14 (desktop); Login 3; Check-in 3–4. Mục tiêu <24×24px: 1–15 mỗi trang (Home mobile 15) | nhiều | JSON |
| OB-11 | `/checkin` ẩn danh hiển thị màn "Soát vé tại cổng" cùng Header tài khoản ("Trang chủ", "Soát vé", Đăng nhập/Đăng ký) — shell tài khoản dùng cho ứng dụng thiết bị | `checkin-*` | PNG |
| OB-12 | `/khong-ton-tai` hiển thị trang 404 trần *không có Header/Footer* | `not-found-*` | PNG |
| OB-13 | `/payment-result` không tham số → "Chưa có giao dịch để tra cứu" (đúng ý thiết kế) | `payment-result-empty-*` | JSON |

> Phép đo "văn bản nhỏ", "mục tiêu nhỏ" là kiểm tra tự động thô (không phải axe); không dùng làm kết luận tuân thủ WCAG. axe-core và duyệt thủ công đã được TL cho phép nhưng **sẽ chỉ chạy ở giai đoạn triển khai/kiểm thử**.

## 8. Tài liệu Phase 02

| File | Nội dung |
|---|---|
| `01` | (tài liệu này) |
| `02-sitemap-and-route-map.md` | Sitemap, hệ phân cấp route, ranh giới xác thực/phân quyền, deep-link, lỗi |
| `03-layout-and-navigation-strategy.md` | Phân cấp layout, điều hướng, mobile, breadcrumb, tìm kiếm, đa vai trò |
| `04-role-and-access-matrix.md` | Ma trận role/actor/thiết bị × không gian/route/hành động |
| `05..08` | Luồng người dùng (Customer, Organizer, Check-in, Admin) |
| `09-screen-inventory-and-api-mapping.md` | Màn hình/modal, ánh xạ API, bàn giao GAP cho Coordinator |
| `10-phase-02-report-vi.md` | Báo cáo tiếng Việt, câu hỏi cho cổng IA review |
