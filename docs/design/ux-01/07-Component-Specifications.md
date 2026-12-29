# 07 - Đặc tả component và mẫu tương tác

Danh sách đầy đủ 34 component với biến thể, kích thước, trạng thái, yêu cầu trợ năng, phạm vi tái sử dụng và mã hiện tại bị thay: [`component-inventory.csv`](component-inventory.csv). Tài liệu này chốt các **mẫu tương tác** và **ranh giới tái sử dụng**.

## 1. Ranh giới tái sử dụng

```text
components/
  ui/            Chung cho mọi portal. Không biết gì về nghiệp vụ (Button, Field, Dialog, Table, Badge, Alert, Toast, Icon...)
  layout/        Shell: PublicShell, AccountShell, StudioShell, AdminShell, ScannerShell, AuthShell
  domain/        Component hiểu trạng thái nghiệp vụ nhưng chia sẻ giữa portal (StatusBadge map, TicketCard, PaymentTimeline, MoneyText)
features/<portal>/<feature>/   Component chỉ dùng trong một tính năng
```

Quy tắc phụ thuộc (kiểm bằng lint nhập khẩu): `ui` không import `domain`/`features`; `layout` chỉ import `ui`; `features` không import `features` khác; mọi `import` từ `pages/` vào `components/` bị cấm (khắc phục `UX-F05`). Một component chỉ lên `ui` khi >= 2 portal dùng; nếu không, ở lại tính năng.

## 2. Mẫu tương tác chuẩn

### 2.1 Hành động nguy hiểm (ConfirmDialog)
Áp dụng: hủy giữ chỗ, rời hàng đợi, từ chối offer, chuyển nhượng, void/refund vé, thu hồi thiết bị, khóa người dùng, hủy sự kiện, hoàn tiền, disposition tài chính.
- Tiêu đề nêu hành động và đối tượng ("Thu hồi thiết bị 'Cổng A - Máy 01'?").
- Thân nêu hậu quả cụ thể và có hoàn tác được không, không dùng từ chung chung.
- Hai nút: Hủy (mặc định focus) và nút nguy hiểm có động từ cụ thể ("Thu hồi"), không "OK".
- Không hoàn tác được (hủy sự kiện, hoàn tiền): thêm ô gõ tên/mã để xác nhận.
- Đang gửi: nút khóa, hiện trạng thái đang xử lý, Esc bị chặn; lỗi hiện **trong** dialog, giữ nguyên dữ liệu đã nhập.
- Thành công: đóng, trả focus về phần tử gọi, Toast xác nhận; danh sách làm mới từ máy chủ (không cập nhật lạc quan cho thao tác tiền/vé/thiết bị).

### 2.2 Biểu mẫu
- Nhãn luôn hiển thị; gợi ý dưới ô; lỗi dưới ô, kèm biểu tượng và chữ, liên kết `aria-describedby`.
- Xác thực khi rời ô và khi gửi; lỗi đầu tiên nhận focus; tóm tắt lỗi ở đầu biểu mẫu dài.
- Giới hạn trường phản chiếu BA (mật khẩu 8-128 điểm mã Unicode, tên 1-120, lý do 1-500, mã coupon 3-40 chữ hoa...). Máy chủ vẫn quyết định.
- Lỗi máy chủ (400/409) ánh xạ về trường; lỗi chung ở Alert đầu biểu mẫu. Giữ nguyên dữ liệu không bí mật; **không** giữ mật khẩu.
- Chống gửi trùng: nút `aria-busy` + khóa; máy chủ vẫn là bảo đảm cuối (idempotency).

### 2.3 Danh sách và bảng
- `FilterBar` ở trên; bộ lọc phản ánh vào URL (chia sẻ, quay lại); đếm kết quả đọc qua `aria-live="polite"`.
- Bảng ngữ nghĩa trên >=768 px; dưới đó thành danh sách thẻ giữ cặp nhãn:giá trị.
- Phân trang theo máy chủ (page/size, `size 1..100`); giữ vị trí khi quay lại; trạng thái rỗng khác trạng thái "không có kết quả lọc".
- Hành động từng dòng nằm trong menu "..." có nhãn; hành động chính của dòng là liên kết/nút nhìn thấy được.

### 2.4 Phản hồi
| Loại | Dùng khi | Hành vi |
|---|---|---|
| Toast | Kết quả tức thời không quan trọng (đã sao chép, đã gửi lại email) | `role=status`, tự tắt 5-8 s, dừng khi hover/focus |
| Alert nội dòng | Lỗi/cảnh báo gắn với khu vực | Không tự tắt; lỗi dùng `role=alert` |
| Banner bền | Trạng thái hệ thống (thanh toán thử nghiệm, mất kết nối, thiết bị bị thu hồi) | Không đóng được khi còn đúng |
| Skeleton | Tải dữ liệu >300 ms | Giữ kích thước, `aria-busy` |
| Empty | Không có dữ liệu | Giải thích + một hành động tiếp theo |
| Error | Tải lỗi | Thông điệp an toàn + Thử lại; không lộ stack/bí mật |

### 2.5 Mẫu hiển thị thời gian và tiền
- Tiền: `formatMoney(cents)` = VND từ `cents/100`, không cắt đơn vị kế toán lẻ, ký hiệu `₫`, số bảng; số tiền phải thanh toán là **giá trị máy chủ**.
- Thời gian: giờ địa phương, độ chính xác phút; "còn 09:59" cho đếm ngược; thời gian tuyệt đối kèm thời gian tương đối khi gần hạn.
- Doanh thu mô phỏng luôn đi cùng nhãn "Mô phỏng/Thử nghiệm".

### 2.6 Đồng hồ giữ chỗ (`ReservationTimer`)
Hiện bền vững ở Checkout và trang kết quả. Màu: trung tính (>5 phút), cảnh báo (<5), nguy hiểm (<1). `aria-live` chỉ thông báo ở các ngưỡng (5 phút, 1 phút, hết hạn), không đọc mỗi giây. Dùng độ lệch `serverTime`. Hết hạn: chuyển sang S-RES-EXPIRED sau khi xác minh với máy chủ.

### 2.7 Thẻ vé và QR
- Mặc định xem danh sách; **QR chỉ ở trang chi tiết** (một vé/màn) để tránh lộ nhiều QR cùng lúc và để QR đủ lớn (>= 240 px; mục tiêu 60% chiều rộng).
- Mobile: gợi ý tăng độ sáng; không tự đổi độ sáng.
- QR kèm văn bản thay thế: tên sự kiện, người giữ, mã vé rút gọn.
- Không QR cho vé không phải ISSUED có `qrPayload`.

### 2.8 Hộp thoại khóa một lần (`DeviceKeyDialog`)
Hiện khóa ngay sau tạo; khung chỉ đọc có nút Sao chép (thông báo "Đã sao chép" qua live region; có phương án chọn văn bản khi không có Clipboard API); cảnh báo "Không hiển thị lại"; hai nút "Đã lưu" (đóng) và "Hủy"; khi đóng xóa khỏi trạng thái React và DOM; không đưa vào URL, log, analytics, lịch sử hay Toast.

### 2.9 Quét (`ScannerViewport` + `ScanResultCard`)
- Một thẻ kết quả lớn cho lượt quét gần nhất; ba lớp kết quả (xác nhận/từ chối/chưa xác nhận), chữ cỡ 40, biểu tượng lớn, màu `solid` + chữ trắng; kèm lý do và hành động đề xuất theo bảng outcome (BA / `docs/business-flows.md`).
- Khóa bận: trong lúc chờ máy chủ, viewfinder bị mờ, không nhận mã mới; hiện "Đang xác nhận...". Mã trùng trong 3 giây bị bỏ qua (giữ hành vi hiện tại).
- Kết quả `assertive` cho từ chối/chưa xác nhận, `polite` cho cho vào; tùy chọn âm/rung (mặc định tắt).
- Tự quay lại trạng thái sẵn sàng sau N giây hoặc khi người dùng chạm; kết quả chưa xác nhận **không** tự biến mất.
- Trạng thái camera: đang xin quyền, bị từ chối (hướng dẫn mở lại quyền + chuyển sang nhập tay/máy quét), trình duyệt không hỗ trợ, chọn camera.
- Mục chạm 56 px, không có liên kết thoát gần vùng quét.

## 3. Yêu cầu chung cho mọi component

1. Hỗ trợ bàn phím đầy đủ theo mẫu ARIA APG; thứ tự tab = thứ tự thị giác.
2. Mọi trạng thái trong inventory có story/trường hợp thử riêng (hover, focus-visible, disabled, loading, error).
3. Không phụ thuộc kích thước viewport trong logic; dùng container/breakpoint của token.
4. Không văn bản cứng trong component `ui` (nhận qua props) để dễ kiểm tra từ điển.
5. Mọi component trạng thái nghiệp vụ lấy nhãn/tông/icon từ **một** bảng (`ui-state-matrix`), không tự quyết định.
