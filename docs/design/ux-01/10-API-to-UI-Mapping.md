# 10 - Ánh xạ API sang giao diện và API còn thiếu

Bảng đầy đủ 46 dòng: [`api-screen-mapping.csv`](api-screen-mapping.csv). Mỗi dòng ghi màn hình, thao tác, endpoint thực, tác nhân, trường yêu cầu và phản hồi dùng, trạng thái nghiệp vụ, mã lỗi, dịch vụ frontend hiện có, FR liên quan và trạng thái.

Phương pháp: endpoint lấy từ `@*Mapping` của `ticketing-platform` và `identity-service` (đã liệt kê), đối chiếu với `frontend/src/services/*` (cách gọi) và BA (`features.json`, `09-Data-Screens`, `12-Role-Permission`). **Không đọc từng DTO**: các trường phản hồi là những gì BA/FE dùng; cần xác nhận cuối cùng khi UX-02 bắt đầu.

## 1. Tóm tắt trạng thái

| Trạng thái | Số dòng | Ý nghĩa |
|---|---|---|
| `IMPLEMENTED_IN_FE` | 36 | Backend có, frontend đã gọi. Redesign chỉ đổi giao diện |
| `BATCH07_PENDING` | 5 | Hợp đồng đang thay đổi trong working tree BATCH-07 (thiết bị, soát vé, lịch sử); **không thiết kế dựa trên DTO chưa ổn định** |
| `MISSING_API` | 3 | Chưa có endpoint; chỉ ghi nhận cho Technical Lead |
| `UI_ONLY` | 2 | Cải tiến giao diện thuần túy, tổng hợp từ endpoint hiện có |

Endpoint backend **chưa** được frontend dùng: `GET /api/checkin/events/{id}/records`, `GET /api/checkin/device/session`, `GET /api/checkin/device/records` (cả ba thuộc BATCH-07, chưa chấp nhận); `GET /.well-known/jwks.json` được `checkinService` dùng gián tiếp để xác minh chữ ký cục bộ (không phải màn hình).

## 2. Cải tiến chỉ ở giao diện (không cần backend)

1. Bố cục 5 portal, điều hướng, workspace switcher, route alias, bảo vệ `/my-tickets`.
2. UI kit, token, từ điển trạng thái, định dạng tiền/ngày thống nhất.
3. Tách `MyTickets` thành danh sách/chi tiết/hàng đợi; trang chi tiết vé (đã có `GET /api/ticket/{id}`).
4. Thay `alert`/`confirm` bằng Toast/ConfirmDialog.
5. Checklist sẵn sàng xuất bản (MAP-44), tổng quan admin ở mức đếm trên một trang danh sách (MAP-40).
6. Trạng thái camera, thẻ kết quả quét lớn, ba lớp kết quả (UI; chờ hợp đồng BATCH-07 cho dữ liệu).
7. Nhãn "mô phỏng" dựa trên `capabilities` và `provider` đã có.

## 3. Phụ thuộc vào Backend (đăng ký cho Technical Lead)

| ID | Năng lực còn thiếu hoặc cần xác nhận | Lý do UX | Bản chất | Ưu tiên đề xuất |
|---|---|---|---|---|
| GAP-01 | **Danh sách đơn đặt chỗ của tôi** (reservation list, kể cả hết hạn/hủy không có vé) | Trang "Đơn hàng" và khôi phục giữ chỗ từ link email; hiện chỉ có vé theo `GET /api/my/tickets` | API mới (đọc) | P3 (hoãn PC-06 đến khi có) |
| GAP-02 | **Tóm tắt admin** (số hồ sơ tài chính chưa xử lý, số thiết bị bị thu hồi, số người dùng bị khóa) | Overview không phải tải mọi trang danh sách | API mới (đọc, tùy chọn) | P4 |
| GAP-03 | **Tên sự kiện/địa điểm/thời gian trong tóm tắt vé** (`GET /api/my/tickets`) | Ảnh batch-06 cho thấy "Sự kiện #id"; cần xác nhận trường có sẵn hay phải gọi thêm sự kiện từng vé (N+1) | Cần xác nhận DTO | P1 (xác nhận ngay đầu UX-02) |
| GAP-04 | **Phân tách doanh thu mô phỏng/thật trong báo cáo** | BA yêu cầu nhãn mô phỏng; cần cờ nguồn trong `report`/`payments.csv` | Cần xác nhận DTO | P2 |
| GAP-05 | **Phản hồi sau hủy sự kiện**: số người giữ vé đã được báo, trạng thái xử lý nghĩa vụ | Organizer cần biết kết quả hủy; hiện chỉ có xử lý nền (NTF-02, EVT-10) | API đọc hoặc trường phản hồi mới | P3 |
| GAP-06 | **Số vé còn lại và trạng thái bán nhất quán** trong `ticket-types` | "Sắp hết vé" và lý do không bán; cần xác nhận `remaining` chính xác và không trễ | Cần xác nhận | P2 |
| GAP-07 | **Hợp đồng BATCH-07**: lịch sử vào cổng phía máy chủ, phiên thiết bị, outcome EVENT_*, `RegisterDeviceRequest` mới | Màn ORG-10, SCN-01, ORG-07, ADM-03 | Thuộc BATCH-07 | Chờ chấp nhận |
| GAP-08 | **Hạn offer waitlist theo giờ máy chủ** (`serverTime` trong phản hồi waitlist, như đã có ở reservation) | Đếm ngược offer theo giờ máy chủ như checkout | Cần xác nhận DTO | P3 |

Không có đề xuất thay đổi hợp đồng nào được thực hiện hay thông báo như đã chấp nhận; đây là **danh sách đăng ký** (UX-01 không sửa API, không thương lượng với backend).

## 4. Quy tắc dùng API trong giao diện mới

1. Mọi số tiền hiển thị lấy từ phản hồi máy chủ; giao diện không nhập giá, không tính lại tổng.
2. Mọi quyết định điều kiện (chuyển nhượng, hủy, bán) ưu tiên trường khả năng/lý do của máy chủ; tự tính chỉ để gợi ý.
3. `404` của tài nguyên không thuộc người gọi hiển thị như "không tìm thấy", không như "không có quyền".
4. Gửi `Idempotency`/UUID đúng như hợp đồng hiện có (scan, đặt chỗ nếu áp dụng); nút gửi khóa khi đang xử lý.
5. Không ghi khóa thiết bị, token hay `qrPayload` vào log/URL/analytics.
6. Lỗi: hiển thị thông điệp an toàn của máy chủ nếu có (BA), nếu không dùng thông điệp chung theo mã trạng thái.
