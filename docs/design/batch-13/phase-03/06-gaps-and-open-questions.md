# 06 — Gap, câu hỏi mở và yêu cầu backend (WP-W1)

Không sửa sổ điều phối. Mã gap dùng lại từ `coordination/backend-gap-register.md` / `phase-02/09` §5; mã **W-GAP-nn** và **Q-Wnn** là **đề xuất mới của Wireframe** để Coordinator xem xét, chưa được cấp mã chính thức.

## 1. Gap hiện có được Wireframe tham chiếu

| Gap | Ảnh hưởng đến wireframe | Cách xử lý trong thiết kế |
|---|---|---|
| GAP-01 | CUS-10 | Không dựng; không có khối "Đơn đang giữ" ở CUS-01 |
| GAP-02 | ADM-14 | Không dựng KPI; ADM-01 chỉ lối tắt |
| GAP-03 / WP-BE-02 | CUS-02/03 (`event`) | Vẽ theo `event` nullable, có trạng thái thay thế "Thông tin sự kiện không khả dụng"; ghi "chưa có trên Dev" |
| GAP-04 / B11-D01 | ORG-03/13 doanh thu thật/mô phỏng | Nhãn điều kiện; MOCK-only mặc định "Thanh toán thử nghiệm" |
| GAP-05 | ORG-03 sau hủy | Không dựng tóm tắt hậu hủy |
| GAP-06 | PUB-01/02 thẻ | Không giá/còn vé trên thẻ |
| GAP-07 | CUS-05 | Không hiển thị vị trí hàng chờ |
| GAP-08 | PUB-04 | "Nội dung chờ BA" |
| GAP-10 | PUB-03 | Không tab "Chương trình" |
| GAP-11 / WP-BE-01 | PUB-03 mã giảm giá | Phân nhánh theo `code=COUPON_INVALID`; chưa trên Dev |
| GAP-13 | ADM-08, GATE-04 | Không bịa tên trường `Designation/Lease/Result` |
| GAP-20 (D-GAP-14) | ORG-14, ADM-08 | Organizer chỉ khối thông tin; designation ADMIN-only |
| GAP-21 | ADM-07 | Organizer không vào `/admin/devices` |
| GAP-22 | CUS-07 | UI gate email; không khẳng định hành vi server |
| GAP-23 | ORG-09 | Không nút khắc phục email cho Organizer |
| GAP-24 | GATE-02, ORG-12 | 8 outcome chắc chắn + 2 theo mã (chờ rà DOC) |

## 2. Gap mới đề xuất (W-GAP)

| ID đề xuất | Loại | Mô tả | Bằng chứng | Hành động đề nghị | Màn bị ảnh hưởng |
|---|---|---|---|---|---|
| W-GAP-03 | API (OPT) | Response `Event` không có tên/đơn vị tổ chức (`organizerId`/email bị loại có chủ ý) → không hiển thị "Ban tổ chức" ở trang công khai và cột "Người tổ chức" ở Admin | `docs/api/ticketing-platform.md` (Response không có `organizerId`) | BA quyết có cần `organizerDisplayName` công khai không (PII/chính sách) | PUB-03, ADM-13 |
| W-GAP-04 | API/BIZ | Không có API sửa/xóa loại vé (chỉ `GET/POST`) | register + docs/api (chỉ tạo/liệt kê) | BA/Coordinator xác nhận có cần sửa giá/hạn mức/hạn hiệu lực không | ORG-05 |
| W-GAP-05 | API (cần xác minh) | Coupon: không thấy trường "đã dùng bao nhiêu lượt" trong mô tả | docs/api (Coupon body/list) | Xác minh DTO `Coupon` có `redemptionCount`? Nếu không → OPT | ORG-06 |
| W-GAP-06 | API (OPT) | `GET /api/event/{id}/tickets` chỉ phân trang, không lọc `status/source/q` | docs/api | OPT thêm lọc server; hiện lọc "trong trang hiện tại" | ORG-08 |
| W-GAP-07 | DOC | docs/api chưa liệt kê đủ trường response admin payments, financial-cases, audit (reconciliation items), designations | docs/api, đọc mã `AuditQueryRepository` | Bổ sung DTO vào docs/api (trước hi-fi) | ADM-04/06/08/11 |
| W-GAP-08 | DOC/API | DTO `GET /api/checkin/device/session` (`history.sessionFor`) chưa tài liệu hóa: không rõ có `label`, `eventId`, tên sự kiện | `CheckinHistoryController` (trả `history.sessionFor`) | Coordinator đọc `sessionFor` và ghi DTO; nếu thiếu tên sự kiện → OPT | GATE-01 |
| W-GAP-09 | API (cần xác minh) | `/api/user/admin/users`: tìm kiếm/lọc server-side (`q`, `role`, `status`) chưa xác minh | docs/api chỉ có `page&size` | Xác minh; nếu không có → lọc "trong trang hiện tại" | ADM-02 |
| W-GAP-10 | BIZ | Nội dung liên hệ/hỗ trợ ở Footer và hướng dẫn khi mất liên kết giữ chỗ chưa có nguồn | không có tài liệu nội dung | Owner/BA cung cấp (không bịa email/số điện thoại) | PUB footer, CUS-10 |

## 3. Câu hỏi mở (cần Owner/TL/BA)

| ID | Câu hỏi | Vì sao cần | Mặc định trong wireframe |
|---|---|---|---|
| Q-W1 | `GET /api/payment/capabilities` có thể trả `VNPAY`; bản phát hành MOCK-only có **ẩn** VNPAY ở UI hay phụ thuộc cấu hình? | CUS-07/08 | Chỉ hiển thị phương thức do API trả; CUS-08 giữ chỗ nhưng không thiết kế sâu |
| Q-W2 | Đơn vị `priceCents`: register ghi "1/100 VND" nhưng ví dụ API (`100000`, `2500000`) gợi ý đơn vị 1 ₫. Hiển thị chia 100 hay nguyên? | Mọi giá | Wireframe dùng số mẫu minh họa; **chưa chốt hiển thị** — cần xác nhận từ BA/Coordinator trước hi-fi |
| Q-W3 | Nội dung Footer (liên hệ, chính sách) | PUB shell | Chỉ liên kết "Chính sách vé và hoàn tiền" |
| Q-W4 | Thời hạn giữ chỗ (phút) có công bố trước khi giữ vé không | PUB-03 | Không nêu số phút; chỉ đếm ngược sau khi giữ |
| Q-W5 | Form `holderName/holderEmail` đặt ở đâu (PUB-03 hay CUS-07)? | luồng mua | Modal ngắn điền sẵn từ `/api/user/me` |
| Q-W6 | Có cho phép QR vé xem được khi mất mạng (cache cục bộ)? Rủi ro bảo mật/UX | CUS-03 | Chỉ giữ QR đã tải trong phiên; không persist |
| Q-W7 | Tên loại vé trên danh sách vé: chấp nhận gom `ticket-types` hay thêm vào `event`/`Ticket`? | CUS-02 | Không hiển thị tên loại vé |
| Q-W8 | Chuyển nhượng cho email chưa có tài khoản: hành vi server? | CUS-04 | Hiển thị theo `message` server, không hứa gì |
| Q-W9 | Câu chữ giải thích "không có vị trí hàng chờ" (PD-07) | CUS-05 | Chưa hiển thị câu giải thích |
| Q-W10 | Tóm tắt checkout (tên sự kiện/loại vé) lấy từ đâu khi sự kiện đã kết thúc (404) | CUS-07 | "Thông tin sự kiện không khả dụng" |
| Q-W11 | `forceOutcome` demo: UI có cần nút "Thử thất bại" (chỉ môi trường demo)? | CUS-07 | Không có |
| Q-W12 | Danh sách `/manage` có cần tóm tắt doanh thu/số vé mỗi sự kiện (cần API tóm tắt)? | ORG-01 | Không hiển thị |
| Q-W13 | Ảnh bìa: có yêu cầu văn bản thay thế (`alt`)? Trường mới = đổi contract | ORG-02 | `alt` rỗng + chữ "Ảnh bìa" |
| Q-W14 | Chính sách PII: Organizer thấy email đầy đủ của người giữ vé/CSV? | ORG-08/13 | Mặc định che, "Hiện" có xác nhận (**cần TL xác nhận; không đổi API**) |
| Q-W15 | Server có chặn ADMIN tự khóa/hạ quyền chính mình? | ADM-03 | UI cảnh báo thêm |
| Q-W16 | Hoàn tiền cho thanh toán MOCK/FREE: hành vi mong đợi | ADM-05 | Nút vô hiệu hóa kèm lý do |

## 4. Màn hình cần backend/tài liệu hỗ trợ trước hi-fi hoặc triển khai

| Màn | Điều kiện | Loại |
|---|---|---|
| CUS-02/03 | WP-BE-02 trên Dev (trường `event`) | đã FIX_IMPLEMENTED, chờ deploy |
| PUB-03 (mã giảm giá) | WP-BE-01 trên Dev (`COUPON_INVALID`) | đã FIX_IMPLEMENTED, chờ deploy |
| CUS-05 | B09 nghiệm thu (`eventName`, `offerExpiresAt`) | có thể thiếu trường |
| ORG-09 | B10 + migration V27 trên Dev (API hiện chưa có) | chờ triển khai |
| ORG-03/11/13 | B11 (`analytics` 404 trên Dev b08) + TL B11-D01 | chờ triển khai + quyết định |
| ORG-14 / ADM-08 | WP-BE-03 (GAP-20) nếu muốn Organizer có designation; DTO designation/lease (GAP-13) | PLANNED/DOC |
| ADM-09..12 | B12 TL review + AUTH-1..6 + URL audit; DOC DTO (W-GAP-07) | phụ thuộc cutover |
| GATE-01/04/05 | DTO session/authority/lease/bundle (W-GAP-08, GAP-13) | DOC |
| ADM-04/06/11 | DOC DTO admin (W-GAP-07) | DOC |
| PUB-04 | BA câu chữ hoàn tiền (GAP-08) | BIZ |
| CUS-10, ADM-14 | Không có API — **không dựng** | — |

## 5. Checklist chấp nhận Wireframe (để reviewer kiểm)

| # | Tiêu chí | Trạng thái |
|---|---|---|
| 1 | Mỗi màn có mục đích, layout desktop + 360px, trạng thái (loading/empty/error/offline/permission), dữ liệu→API, a11y | Đã có (màn đơn giản tham chiếu S-xx; ghi rõ ở từng tệp) |
| 2 | Không có số liệu/lời chứng thực/đối tác bịa; tên "Gate-Keep"; `lang="vi"` | Đã có |
| 3 | Chỉ MOCK/FREE; nhãn "Thanh toán thử nghiệm" | Đã có (CUS-07/09, ADM-04/05, ORG-13) |
| 4 | Audit chỉ ở Admin; không liên kết từ không gian khác | Đã có (ADM-09..12; ghi chú ở `04`) |
| 5 | Offline luôn tạm thời, khung phân biệt không chỉ màu | Đã có (`05` §0, GATE-03) |
| 6 | Mọi trường tham chiếu DTO thật hoặc đánh dấu gap | Đã có; điểm còn chưa chắc ghi `{W-GAP-xx}` |
| 7 | Trạng thái không chỉ bằng màu | Đã có (bảng nhãn `00` §5) |
| 8 | Chưa kiểm thử trên trình duyệt/thiết bị; wireframe **chưa** được usability test | **NOT_EXECUTED** |

## 6. Ghi chú phương pháp và giới hạn

- Wireframe dựa trên tài liệu Phase 01/02, docs/api và đọc mã DTO (`NotificationStatusController.Item`, `ListCheckinRecordsUseCase.Row`, `AuditQueryRepository`, `OfflineSyncService.Item/ItemResult`). Không chạy ứng dụng, không quan sát trình duyệt trong WP này.
- Số mẫu (ví dụ "500.000 ₫", "Cổng A") chỉ minh họa bố cục, không là dữ liệu thật; không dùng làm nội dung hiển thị mặc định.
- Quan sát người dùng/phỏng vấn **chưa có**; mọi quyết định bố cục là giả thuyết thiết kế cần kiểm chứng ở bước review/prototype.
