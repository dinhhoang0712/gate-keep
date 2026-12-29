# 01 - Tầm nhìn sản phẩm

## 1. Định vị

Gate-Keep là hệ thống bán vé và soát vé sự kiện **đáng tin cậy**: người mua biết chắc mình đã có vé hay chưa, nhà tổ chức biết chắc tiền và lượt vào khớp nhau, nhân viên cổng không bao giờ cho vào nhầm. "Reliable" là điểm khác biệt; UI phải làm cho sự đáng tin cậy **nhìn thấy được**: trạng thái rõ, không hứa điều máy chủ chưa xác nhận, thao tác nguy hiểm có xác nhận.

## 2. Nguyên tắc thiết kế

1. **Máy chủ là nguồn sự thật.** Giao diện không bao giờ hiện thành công cho thanh toán hoặc lượt vào chưa được máy chủ xác nhận (BA-09, F7-07). Trạng thái không xác định luôn "fail closed".
2. **Một việc chính mỗi màn.** Mỗi màn có đúng một hành động chủ đạo; hành động nguy hiểm tách riêng và có xác nhận.
3. **Trạng thái trước, trang trí sau.** Vé, thanh toán, hàng đợi, thiết bị, lượt quét đều có từ điển trạng thái dùng chung (`ui-state-matrix.csv`): nhãn tiếng Việt + màu + biểu tượng + hành động.
4. **Mỗi vai trò một không gian.** Không trộn công cụ nhân viên, tổ chức và quản trị vào thanh điều hướng của người mua.
5. **Trung thực về thử nghiệm.** Thanh toán MOCK luôn gắn nhãn, không tính như doanh thu thực.
6. **Dùng được ngoài đời.** Điện thoại, ánh sáng mạnh ở cổng, mạng chập chờn, bàn phím và trình đọc màn hình.
7. **Không phát minh chức năng.** Không có nút cho thứ backend không hỗ trợ (BA-09: "No dummy button for out-of-scope action"). API thiếu được ghi vào `10-API-to-UI-Mapping.md`.

## 3. Mục tiêu đo được (đề xuất, cần xác nhận cơ sở đo ở UX-02)

| Mục tiêu | Chỉ số | Mục tiêu đề xuất |
|---|---|---|
| Mua vé thông suốt | Thời gian từ trang sự kiện tới thấy QR (MOCK, người dùng mới) | <= 3 phút, >= 90% thành công trong thử nghiệm có người dùng |
| Không mơ hồ sau thanh toán | Số tình huống `PENDING`/`UNDER_REVIEW` mà người thử không biết bước tiếp theo | 0/5 người |
| Tổ chức tự thiết lập | Tạo và xuất bản sự kiện không cần hướng dẫn | >= 80% |
| Soát vé an toàn | Quyết định cho vào/từ chối đúng trên 20 lượt giả lập | 100% |
| Trợ năng | Vi phạm axe nghiêm trọng/critical | 0 |
| Nhất quán | Số hệ thống style song song | 1 (hiện tại 3) |

## 4. Không phải mục tiêu của đợt này

- Đổi API, DTO, event, schema, role JWT hoặc luật nghiệp vụ.
- Ghế ngồi, phí dịch vụ, yêu thích, đăng nhập mạng xã hội (BA-09 / mobile `UI-REFERENCE` đã loại).
- Chế độ tối, đa ngôn ngữ ngoài tiếng Việt, ứng dụng native.
- Xử lý offline thật (thuộc BATCH-08; UI chỉ dự phòng trạng thái tạm thời).

## 4b. Quan hệ với BATCH-07

UX-01 không chỉnh bất kỳ file nào BATCH-07 đang viết. Thiết kế màn soát vé và thiết bị ở `08` và `09` là **đặc tả giao diện** bám đề xuất `batch-07/15-Web-Scanner-and-Device-UI.md`; việc triển khai chờ BATCH-07 được chấp nhận để tránh xung đột hợp đồng (`RegisterDeviceRequest`, enum outcome, endpoint lịch sử).
