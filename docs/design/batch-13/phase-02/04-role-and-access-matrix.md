# 04 — Ma trận role, actor và quyền truy cập

Nguồn: BA 12-Role-Permission, `docs/ROLE-PERMISSION-MATRIX-v2.1.1.md`, `SecurityConfig` ticketing (đọc dòng 104–141), `OfflineAuthorityController`, `CheckinHistoryController`, `docs/api/*`. **Không** có role STAFF: nhân viên cổng là *thiết bị* với `X-Device-Key`.

Ký hiệu: ✔ được · ✖ không · ◐ có điều kiện (ghi chú) · — không áp dụng. **G** khách, **U** `USER`, **O** `ORGANIZER`, **A** `ADMIN`, **D** thiết bị (khóa). "Ver" = cần email đã xác minh.

## 1. Danh tính → không gian

| Không gian | G | U | O | A | D |
|---|:-:|:-:|:-:|:-:|:-:|
| Public Website | ✔ | ✔ | ✔ | ✔ | ✔ (chỉ nội dung công khai) |
| Customer Space (`/me`, `/checkout`) | ✖ | ✔ | ✔ | ✔ | ✖ |
| Organizer Workspace (`/manage`) | ✖ | ✖ | ✔ (sự kiện của mình) | ✔ (tất cả) | ✖ |
| Admin Center (`/admin`) | ✖ | ✖ | ✖ | ✔ | ✖ |
| Check-in Application (`/checkin`) | trang mở; hành động cần khóa | — | — | — | ✔ (khóa ACTIVE, đúng phạm vi) |

Ghi chú: mọi tài khoản đã đăng nhập có Customer Space (kể cả O, A). ADMIN trong Workspace thao tác trên **mọi** sự kiện nhưng **không** đọc được đơn/vé của người mua khác ngoài API tra cứu dành cho Admin.

## 2. Route × danh tính (hành vi giao diện)

| Route | G | U | O | A | D |
|---|---|---|---|---|---|
| `/`, `/events*`, `/policies/*` | ✔ | ✔ | ✔ | ✔ | ✔ |
| `/login`, `/register`, `/forgot-password` | ✔ | → `from`/`/me` | → | → | ✔ |
| `/reset-password`, `/verify-email` | ✔ (token) | ✔ | ✔ | ✔ | — |
| `/me*` | → login | ✔ | ✔ | ✔ | — |
| `/checkout/:id`, `/payment-*` | → login | ✔ chủ đơn; người khác 404 | ✔ | ✔ chủ đơn; còn lại 404 | — |
| `/manage` | → login | **403 nội tuyến** | ✔ (của mình) | ✔ (tất cả) | — |
| `/manage/events/:id/**` | → login | 403 | ✔ chủ; **người khác 404** | ✔ | — |
| `/admin/**` | → login | 403 | 403 | ✔ | — |
| `/admin/devices` (hiện tại cho cả O) | → login | 403 | **→ `/manage` kèm giải thích** | ✔ | — |
| `/checkin` | trang mở | trang mở | trang mở | trang mở | ✔ thao tác |

## 3. Hành động × danh tính (đối chiếu BA ↔ backend)

| Hành động | G | U | O | A | D | Backend đã xác minh | Ghi chú giao diện |
|---|:-:|:-:|:-:|:-:|:-:|---|---|
| Xem sự kiện/loại vé/báo giá | ✔ | ✔ | ✔ | ✔ | — | `GET` công khai | Nháp/đã hủy/kết thúc: chỉ người quản lý (khác → 404) |
| Giữ chỗ / vào waitlist | ✖ | ◐ Ver | ◐ Ver | ◐ Ver | ✖ | `authenticated` + 403 nếu chưa xác minh | `VerifyEmailGate` ở nút hành động |
| Tạo thanh toán mới | ✖ | ◐ Ver | ◐ Ver | ◐ Ver | ✖ | `authenticated`; **BA nói Ver nhưng implementation chưa gate** (`ROLE-PERMISSION-MATRIX`) `[CHƯA XÁC MINH]` | UI vẫn chặn trước bằng gate để khớp BA |
| Hủy hold / rời waitlist | ✖ | ◐ chủ, ACTIVE | ◐ | ◐ "chỉ nơi được cấp" | ✖ | owner check; 404 nếu không phải chủ | Không cần Ver |
| Đọc/giải quyết thanh toán của mình | ✖ | ◐ chủ | ◐ | ◐ chủ | ✖ | `GET by-reservation` chủ | `by-reservation` chỉ khi bật VNPay `[CHƯA XÁC MINH MOCK]` |
| Vé của tôi / chi tiết / gửi lại / chuyển nhượng | ✖ | ◐ chủ | ◐ chủ | ◐ chủ (**chuyển nhượng: chỉ vé của chính mình**; xem/gửi lại: ADMIN xem mọi vé) | ✖ | `GET /api/ticket/*` authenticated; chủ hoặc ADMIN | Người khác nhận 404 |
| Tạo/sửa/hủy sự kiện; loại vé; coupon; khách mời | ✖ | ✖ | ◐ của mình | ✔ | ✖ | `/api/manage/**`, `POST /api/event`, `PATCH /api/event/*` = ADMIN/ORGANIZER; chủ do `EventAccessApplicationService` | Sự kiện người khác → 404 |
| Vô hiệu hóa vé (VOID) | ✖ | ✖ | ◐ của mình | ✔ | ✖ | `PATCH /api/ticket/*/status` ADMIN/ORGANIZER | Không có QR trong danh sách |
| Tạo/xem/thu hồi thiết bị | ✖ | ✖ | ◐ **bắt buộc `eventId` của mình** | ✔ (toàn cục) | ✖ | `/api/checkin/devices` ADMIN/ORGANIZER; thiết bị toàn cục chỉ ADMIN | |
| **Chỉ định authority offline (designate/activate/snapshot/revoke/expire/close/recovery/review/bundle-keys)** | ✖ | ✖ | **✖ (backend)** / BA: ◐ của mình | ✔ | ✖ | **`/api/checkin/offline/designations/**` = `hasRole("ADMIN")`** | **GAP-14:** Organizer không làm được; UI đặt ở Admin Center |
| Gửi lượt quét / batch | ✖ | ✖ | ✖ | ✖ | ✔ (ACTIVE, đúng phạm vi) | `X-Device-Key`; luôn 200 có outcome | JWT không đủ (BA) |
| Offline `authority/lease/bundle/sync` | ✖ | ✖ | ✖ | ✖ | ✔ | `X-Device-Key` | |
| `device/session`, `device/records` | ✖ | ✖ | ✖ | ✖ | ✔ | `X-Device-Key` | Không lộ QR/khóa |
| Xem `stats`, `timeline`, `records`, `analytics` check-in | ✖ | ✖ | ◐ của mình | ✔ | ✖ | `/api/checkin/events/*/…` ADMIN/ORGANIZER | Khác → 403/404 |
| Báo cáo/CSV/analytics sự kiện | ✖ | ✖ | ◐ của mình | ✔ | ✖ | `/api/manage/**` | |
| Trạng thái email sự kiện | ✖ | ✖ | ◐ của mình | ✔ | ✖ | `/api/manage/**` (+ `assertCanManage`) | Email đã mask |
| Quản trị người dùng (list/role/khóa) | ✖ | ✖ | ✖ | ✔ (bảo vệ ADMIN cuối) | ✖ | identity `AdminUserController` | |
| Tra cứu thanh toán, hồ sơ tài chính, hoàn tiền | ✖ | ✖ | ✖ | ✔ | ✖ | `/api/admin/payments/**`, `…/refund` = ADMIN | Không có hành động hoàn tiền cho U/O (TL-4) |
| Audit (xem/ export/ replay/ review) | ✖ | ✖ | ✖ | ✔ | ✖ | `/api/admin/audit/**` ADMIN; **kiểm tra lại authority mỗi request, fail-closed** `[DOC B12 doc 17]` | |

## 4. Quy tắc phản hồi khi bị chặn

| Mã server | Ý nghĩa | UI |
|---|---|---|
| 401 | Thiếu/hết hạn/sai JWT | `SessionExpiredGate` (giữ ngữ cảnh) |
| 403 | Role/ownership/xác minh/khóa | Trang 403 nội tuyến **hoặc** gate tại hành động (chưa xác minh email) — nêu *điều kiện để được phép* khi biết |
| 404 | Không tồn tại **hoặc không thuộc quyền** | Một thông điệp trung tính; không gợi ý tồn tại |
| 409 | Xung đột nghiệp vụ | Giải thích theo `code`/`unavailableReasonCode`; làm mới dữ liệu |
| 423 | Đăng nhập: tài khoản khóa | Thông báo riêng |
| 429 | IP rate-limit hoặc trần giữ vé | Hai thông điệp khác nhau; `Retry-After` |
| Device `DEVICE_NOT_FOUND/REVOKED` (HTTP 200) | Khóa sai/thu hồi | **Trạng thái thiết bị**, không phải "vé sai" |

Quy tắc vàng: **nút ẩn/vô hiệu để hướng dẫn, không để bảo vệ.** Với vé, dùng cờ server (`canDisplayQr/canTransfer/canResend/canVoid`, `unavailableReasonCode`), không tự suy luận từ `status`.

## 5. Ma trận thiết bị (device credential)

| Phạm vi khóa | Được | Không được |
|---|---|---|
| Theo sự kiện (`eventId`) | Quét vé của sự kiện đó; `WRONG_EVENT` cho vé khác | Vé sự kiện khác; tạo thiết bị; đọc báo cáo |
| Toàn cục (chỉ ADMIN cấp) | Quét mọi sự kiện | Như trên |
| Bị thu hồi | Chỉ nhận `DEVICE_REVOKED` | Đọc lại bản ghi của thiết bị hợp lệ (replay bị tách) |
| Là authority offline (designated) | Quyết định **tạm thời** offline cho sự kiện đó | Là uniqueness vật lý toàn cục; thay đổi kết quả server |

## 6. Điểm lệch BA ↔ backend ↔ FE ảnh hưởng quyền (chuyển Coordinator)

| ID | Điểm lệch | Bằng chứng | Phân loại đề xuất |
|---|---|---|---|
| GAP-14 | BA 12: ORGANIZER "Own event; designation online" cho authority offline; backend chỉ **ADMIN** | `SecurityConfig:122`, javadoc `OfflineAuthorityController` | Business requirement chưa rõ (backend cố ý "platform-level") |
| GAP-16 | FE cho ORGANIZER vào `/admin/devices` dùng khung Admin | `AppRoutes` roles `['ADMIN','ORGANIZER']`, `AdminLayout` | Frontend defect |
| GAP-17 | Tạo payment: BA yêu cầu Ver; ma trận tài liệu ghi implementation "chưa gate" | `ROLE-PERMISSION-MATRIX` dòng "Tạo payment mới" | Backend: cần xác minh (Coordinator) |
| GAP-18 | `/my-tickets` ẩn danh hiện lỗi JWT tiếng Anh + "chưa có vé nào" | `[BROWSER OB-2]` | Frontend defect |
| GAP-19 | Organizer không có quyền resend vé của người mua; trạng thái email FAILED không có hành động khắc phục cho Organizer | BA 12 (resend: chủ/ADMIN); `NotificationStatusController` chỉ đọc | Business requirement chưa rõ |
