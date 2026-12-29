# Ma trận quyền

Theo `SecurityConfig` của ba service và kiểm tra chủ sở hữu trong application layer. `G` khách chưa đăng nhập · `U` USER · `O` ORGANIZER · `A` ADMIN · `D` thiết bị cổng (`X-Device-Key`).

"Của mình" nghĩa là chỉ trên dữ liệu của chính tài khoản; truy cập dữ liệu người khác trả `404` để không dò được id.

| Chức năng | G | U | O | A | D |
|---|:-:|:-:|:-:|:-:|:-:|
| Xem sự kiện đã công bố, loại vé, báo giá, ghi lượt xem | ✓ | ✓ | ✓ | ✓ | |
| Đăng ký, đăng nhập, quên mật khẩu, xác minh email | ✓ | ✓ | ✓ | ✓ | |
| Hồ sơ của mình (`/api/user/me`) | | ✓ | ✓ | ✓ | |
| Đặt chỗ, vào danh sách chờ (cần email đã xác minh) | | ✓ | ✓ | ✓ | |
| Thanh toán, xem, gửi lại, chuyển nhượng vé | | của mình | của mình | của mình | |
| Tạo/sửa sự kiện, loại vé, ảnh bìa, coupon, vé mời | | | của mình | ✓ | |
| Vô hiệu vé, xem vé của sự kiện | | | của mình | ✓ | |
| Báo cáo, CSV, phân tích, nhật ký email của sự kiện | | | của mình | ✓ | |
| Đăng ký/thu hồi thiết bị; số liệu và lịch sử soát vé | | | của mình | ✓ | |
| Thiết bị dùng cho mọi sự kiện | | | | ✓ | |
| Quyền offline (designation): tạo, kích hoạt, thu hồi, đóng | | | | ✓ | |
| Quản trị người dùng và role | | | | ✓ | |
| Quản trị thanh toán, hoàn tiền, hồ sơ tài chính | | | | ✓ | |
| Nhật ký kiểm toán (`/api/admin/audit/**`) | | | | ✓ | |
| Soát vé, đồng bộ offline, lịch sử của thiết bị | | | | | ✓ |

Công khai có chủ đích: `GET /api/event-images/{id}`, `GET /.well-known/jwks.json`, `GET /api/payment/vnpay/ipn` (xác thực bằng chữ ký HMAC).

`/internal/**` chỉ cho service gọi nhau bằng credential riêng; NGINX trả `404`.
