# 08 — Luồng người dùng: Admin Center

Actor: `ADMIN` (JWT ACTIVE; quyền kiểm tra lại ở server mỗi request). Shell: AdminShell (mật độ cao, desktop-optimized). Cấu trúc và ký hiệu như `05`.

Nguyên tắc riêng của Admin: **bằng chứng + lý do trước khi quyết định**, **đọc lại trạng thái sau mỗi thay đổi** (K-07), **không hiển thị điều chưa được nhà cung cấp/ server xác nhận** (N1), **không KPI tổng hợp khi chưa có API** (GAP-02).

---

## A1. Quản trị tài khoản

| Mục | Nội dung |
|---|---|
| Entry | `/admin/users` → `/admin/users/:id` (drawer) |
| Happy | Danh sách phân trang (`page,size`) hiển thị email, họ tên, role, trạng thái (`ACTIVE/LOCKED`), `emailVerified`, `createdAt` (hiển thị `dd/MM/yyyy`, múi giờ `Asia/Ho_Chi_Minh`) → mở drawer → hành động: **Cấp/Thu role ORGANIZER**, **Khóa/Mở khóa** → modal nêu hệ quả → thực hiện → **đọc lại** và so khớp với mong đợi |
| Điều phải nêu | Đổi role có hiệu lực **từ lần cấp token kế tiếp** của người đó (không tức thì) · không thể khóa/hạ quyền **ADMIN cuối cùng** · đặt lại mật khẩu của người dùng mở khóa tài khoản (chỉ ghi chú) |
| Alternative | Xem chi tiết; (tìm kiếm tên/email phía server ⚠ chưa xác minh) |
| Error/Recovery | 403 (không phải ADMIN / bảo vệ ADMIN cuối); 400 role không hợp lệ (`USER/ADMIN/ORGANIZER`); 404; xung đột (người khác vừa đổi) → PATCH lại dựa trên quyền **vừa đọc** (đã làm) |
| Loading/Empty/Offline | Skeleton bảng; trống → "Không có tài khoản" (hiếm); offline → chỉ đọc, hành động khóa |
| API | `GET /api/user/admin/users`, `…/{id}`, `PATCH …/{id}/status`, `PATCH …/{id}/roles` ✅ |
| BR | FR-IDN-10,11,12; PD-08 (last-admin, throttle 15'); PD-15 (không ghi mật khẩu/token) |
| Không có | Tạo user, xóa user, sửa tên/email, đặt lại mật khẩu hộ — không API/ngoài phạm vi |
| AC | **IA-AC-A1-1** không cho gửi thao tác khi nhãn hệ quả chưa hiển thị · **A1-2** kết quả sau PATCH luôn được so khớp với phản hồi · **A1-3** không có hành động đối với ADMIN cuối cùng ngoài giải thích |

## A2. Thanh toán, hồ sơ tài chính, hoàn tiền

| Mục | Nội dung |
|---|---|
| Entry | `/admin/payments` (danh sách) · `?view=cases` (hồ sơ) · `/admin/payments/:paymentId` (drawer) |
| Happy | **Tra cứu**: lọc `status, provider, environment, reconciliationState, refundState, q` hoặc tra theo `paymentRequestId`/`reservationId` → drawer: thông tin payment, **provider-events đã làm sạch**, hồ sơ tài chính liên quan. **Hồ sơ**: lọc `state, type, severity, overdue…` → **Xác nhận (acknowledge)** (mục tiêu ≤24h) → **Xử lý (disposition)** với bằng chứng + lý do (mục tiêu ≤48h — *mục tiêu vận hành nội bộ*, **không** là cam kết settlement) |
| Hoàn tiền | Từ drawer payment đủ điều kiện: modal **lý do bắt buộc 1..500**, tóm tắt (mã payment, reservation, cổng, số tiền) → `POST …/refund` → trạng thái **trung gian** (`CLAIMED/SUBMITTING/UNCONFIRMED`) hiển thị trung thực; `REFUNDED` **chỉ khi nhà cung cấp xác nhận** toàn phần |
| Điều **không** hiển thị | "Đã hoàn tiền" khi mới `REFUND_REQUIRED/REFUND_PENDING/PROCESSING` · tiền MOCK/FREE/GUEST như tiền thật · "thất bại" cho giao dịch chưa rõ · hoàn tiền một phần |
| Điều kiện hoàn tiền (nguồn BA/AC) | Toàn bộ đơn; VNPay `COMPLETED`; **không** MOCK/FREE; tự nguyện: vé chưa dùng, mốc 24h theo BRule-024 (⚠ câu chữ chờ BA); **409** khi không xác lập được việc sử dụng vé offline (D-15) — hiển thị lý do thân thiện + mã |
| Alternative | Xem timeline provider; lọc theo `overdue`; mở hồ sơ từ sự kiện hủy (O4) |
| Error/Recovery | 400 UUID sai; 404 không có; 403; 409 không đủ điều kiện; **hết thời gian chờ nhà cung cấp** → không gửi lệnh hoàn thứ hai (idempotent); thông điệp "Đang chờ xác nhận — không gửi lại" |
| Loading/Empty/Offline | Skeleton; trống → "Không có giao dịch/hồ sơ phù hợp"; offline → chỉ đọc |
| Quyết định phụ thuộc | **CR-SCOPE-002 (MOCK-only)** còn *đề xuất*; TL D-02/D-03 mở. Màn hoàn tiền VNPay **giữ nguyên** (không xóa mã/dữ liệu); lọc `provider/environment` cho phép phân biệt; không coi VNPay là tiêu chí nghiệm thu |
| Dữ liệu lịch sử | Có giao dịch VNPay lịch sử PENDING (ghi nhớ dự án): phải **hiển thị đúng, không sửa**; khối cảnh báo "giao dịch VNPay lịch sử chưa có kết quả cuối" đã có ở UI hiện tại (KEEP) |
| API | `GET /api/admin/payments`, `…/{id}`, `…/by-reservation/{rid}`, `…/{id}/provider-events`, `…/{id}/financial-cases`, `GET …/financial-cases`, `…/{caseId}`, `POST …/{caseId}/acknowledge`, `…/dispositions`, `POST /api/payment/requests/{id}/refund` ✅ |
| BR | FR-PAY-07, 09, 10; PD-12; BRule-009, 024; AC-PAY-07-01..03 |
| AC | **IA-AC-A2-1** lý do bắt buộc và đếm ký tự · **A2-2** trạng thái trung gian của hoàn tiền không bị hiển thị là `REFUNDED` · **A2-3** nhãn môi trường (mô phỏng/sandbox/thật) luôn hiển thị cạnh số tiền · **A2-4** hồ sơ quá hạn được làm nổi bật bằng dữ liệu `overdue` của server (không tính phía client trừ khi nêu rõ nguồn) |

## A3. Authority offline (chỉ định, theo dõi, đóng) — **Admin only**

| Mục | Nội dung |
|---|---|
| Entry | `/admin/offline-authority`; từ `…/devices` của sự kiện (liên kết) |
| Precondition | Thiết bị `ACTIVE` gắn sự kiện; **ADMIN đang online**; chưa có authority ACTIVE khác cho sự kiện |
| Vòng đời (state machine hiển thị) | `Chỉ định (designate)` → `Kích hoạt (activate)` ⇒ snapshot v1 + khóa xác minh cần ghim → *(Làm mới snapshot khi cần)* → `Thu hồi (revoke)` / `Hết hạn (expire)` → `Đóng (close)` **bằng chứng** · song song: `Nhập khôi phục (recovery-import)` & `Rà soát (review)` cho hàng đợi từ thiết bị đã thu hồi |
| Happy | Chọn sự kiện → chọn thiết bị → "Chỉ định" → "Kích hoạt" → hiển thị **khóa xác minh + vân tay SHA-256 + `snapshot{version, deniedCount, denyDigest}`** với hướng dẫn *đưa cho nhân viên qua kênh khác* → theo dõi (trạng thái thiết bị, `lastSeenAt`, `conflicts` từ analytics) → kết thúc ca: `close` với **`evidenceKind`+`evidenceRef`** |
| Alternative | Thay thế authority: chỉ khi authority cũ đã kết thúc an toàn/ cessation được xác lập (PD-04) — UI chặn "Chỉ định" mới khi còn ACTIVE và giải thích; `GET …/bundle-keys` để xem lại khóa ghim |
| Error/Recovery | 403/404; 409 (đã có authority/ trạng thái không cho phép) — hiển thị nguyên nhân; thiết bị không thuộc sự kiện; `pinnedBundleKeys=null` (chưa cấu hình khóa bundle) → "Chưa cấu hình khóa xác minh — không thể dùng offline"; **không** cho kích hoạt "như thể" nếu thiếu khóa |
| Loading/Empty/Offline | Danh sách theo sự kiện; Admin offline → mọi hành động khóa (cần online) |
| Điều không được nói | "Đảm bảo không ai vào hai lần" — BRule-012: **không** bảo đảm duy nhất toàn cục khi chia cắt; kết quả offline luôn tạm thời |
| API | `POST /api/checkin/offline/designations`, `…/{id}/activate`, `GET …/bundle-keys`, `POST …/{id}/{snapshot,revoke,expire,close,recovery-import}`, `GET …/{id}/review` 🔵🟡 (B08; **DTO `Designation` chưa liệt kê đủ — CK-3**) |
| BR | PD-04, PD-05, BRule-012, FR-CHK-06,07,09 |
| Phụ thuộc | **GAP-14** (Organizer vs Admin) — nếu TL mở quyền cho Organizer, phải sửa backend trước; IA sẽ thêm chế độ xem hẹp ở Workspace |
| AC | **IA-AC-A3-1** mọi chuyển trạng thái có modal nêu hệ quả · **A3-2** `close` bắt buộc bằng chứng · **A3-3** khóa/vân tay chỉ hiện ở màn kích hoạt kèm cảnh báo kênh tách biệt · **A3-4** "Chỉ định" bị khóa khi đã có authority ACTIVE (kèm lý do) |

## A4. Điều tra Audit (Centralized Audit)

| Mục | Nội dung |
|---|---|
| Entry | `/admin/audit`; liên kết ngữ cảnh từ sự kiện/payment/user ("Xem nhật ký") → mở với bộ lọc `resourceType/resourceId` |
| Actor | ADMIN. Dịch vụ audit **không** là nguồn quyền cho nghiệp vụ; đọc là *nhất quán cuối cùng* (`asOf` theo nguồn) |
| Chế độ điều tra | **(1) Tìm kiếm sự kiện**: `from/to` (bắt buộc nếu không có bộ lọc đặc hiệu; ≤31 ngày), `domain, action, outcome, actorId, resourceType, resourceId, scopeEventId, correlationId, sourceService`; **(2) Timeline tài nguyên** (`/resources/{type}/{id}/timeline`); **(3) Timeline người thực hiện** (`/actors/{id}/timeline`); **(4) Truy vết tương quan** (`/correlations/{id}` — xuyên dịch vụ); **(5) Chi tiết sự kiện** (before/after, fingerprint, nguồn); **(6) Lỗi nạp** (`ingestion-failures`); **(7) Đối soát** (`reconciliation/status|runs|items`, `items/{id}/reviews` POST/GET) |
| Happy | Chọn mục tiêu (vd. một vé) → timeline → mở sự kiện → xem chi tiết → (tùy chọn) sao chép `correlationId` → trace xuyên dịch vụ |
| Phân trang | **Keyset**: `limit` mặc định 50 (tối đa 200), `cursor` mờ đục (không "trang N/M", không nhảy trang) |
| Thao tác nhạy cảm | **Export** (đồng bộ, giới hạn dòng/timeout; NDJSON/CSV kèm `count` và SHA-256) và **Replay** (`eventIds` ≤1000, chỉ sự kiện có mục đối soát `MISSING_IN_CENTRAL` đang mở; **một lần chạy/ lúc**) — modal xác nhận: "Thao tác này được ghi vào nhật ký audit" |
| Điều không được hiển thị | token, mật khẩu, khóa thiết bị thô, QR đầy đủ (PD-15; API đã loại) — UI **không** cố khôi phục; lỗi không lặp lại giá trị bộ lọc |
| Alternative | Lọc nhanh theo kết quả (`outcome`); chuyển từ lỗi đối soát tới mục liên quan |
| Error/Recovery | 400 bộ lọc/cursor/khoảng sai (thông điệp không phản chiếu giá trị); 403 (kể cả khi vừa mất quyền); 404 id; 409 replay đang chạy; 422 replay vượt giới hạn; **503 → không có dữ liệu một phần: hiển thị trạng thái lỗi, không hiển thị trang kết quả dở dang**; dữ liệu chậm (`asOf` cũ) ≠ lỗi: hiển thị "dữ liệu tính đến …" |
| Loading/Empty/Offline | Skeleton; trống → "Không có sự kiện trong khoảng/bộ lọc này" (kèm gợi ý nới khoảng); offline → chỉ đọc đã tải, không export/replay |
| Chưa có API | **Không** có "resolve/close mục đối soát" (chỉ ghi review); **không** thiết kế nút đóng/xóa/sửa log |
| Phụ thuộc | B12 *closed pending TL review*; cổng AUTH-1..6 cho cutover Dev; **dev server cần `VITE_AUDIT_SERVICE_URL`** và CORS ở audit-service (`docs centralized-audit/32`); trong production/compose gọi cùng origin qua nginx. Giới hạn export/ timeout là *placeholder* chờ đo tải (D-A13) |
| API | `/api/admin/audit/{events,events/{id},resources/{type}/{id}/timeline,actors/{id}/timeline,correlations/{cid},ingestion-failures,reconciliation/{status,runs,items},replay,export}`, `…/items/{itemId}/reviews` 🔵🟡 |
| BR | PD-15; D-A12 (self-audited: xem chi tiết/trace/replay/export tự được ghi audit); BRD BO-06 |
| AC | **IA-AC-A4-1** 503 không hiển thị dữ liệu một phần · **A4-2** mọi phản hồi hiển thị `asOf` · **A4-3** export/replay cần xác nhận nêu "được ghi audit" · **A4-4** không có kiểm soát sửa/xóa log · **A4-5** keyset: nút "Trang sau" dùng `cursor`, không có nhảy trang · **A4-6** bộ lọc `from/to` luôn có khi bắt buộc |

## A5. Thiết bị toàn cục và sự kiện (Admin)

| Mục | Nội dung |
|---|---|
| Thiết bị | `/admin/devices`: danh sách **tất cả** thiết bị (bỏ `eventId`) + lọc theo sự kiện; tạo thiết bị **toàn cục** (không `eventId`, chỉ ADMIN) hoặc theo sự kiện; thu hồi (modal vĩnh viễn); khóa hiện một lần |
| Sự kiện | `/admin/events` → `GET /api/manage/events` (ADMIN thấy tất cả, mọi trạng thái) → mở Workspace của sự kiện (cùng giao diện Organizer, nhãn phạm vi "Quản trị viên") |
| API | `GET/POST /api/checkin/devices`, `PATCH …/revoke` ✅; `GET /api/manage/events` ✅ |
| BR | BRule-010 (global chỉ ADMIN); FR-CHK-01..03 |
| AC | **IA-AC-A5-1** thiết bị toàn cục có nhãn riêng · **A5-2** Admin trong Workspace luôn thấy chip "Đang xem với quyền quản trị" |

## A6. Trang chủ Admin (`/admin`)

Mục đích: **điểm vào**, không phải dashboard KPI. Nội dung được phép: lối tắt tới 5 nhóm (`03` §2.4); *nếu và chỉ nếu* có thể đếm từ API hiện có (vd. `GET …/financial-cases?state=OPEN`, trang đầu), hiển thị "Hồ sơ tài chính đang mở: N" kèm `asOf`; nếu API không cho tổng → không hiển thị số. **Không** biểu đồ doanh thu/ người dùng tổng hợp (⛔ GAP-02).
AC: **IA-AC-A6-1** mọi số liệu truy ra endpoint · **A6-2** không placeholder số.
