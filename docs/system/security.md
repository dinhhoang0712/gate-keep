# Thiết kế bảo mật

Ai được làm gì: [roles-permissions.md](roles-permissions.md). Cơ chế nghiệp vụ: [design.md](design.md).

## 1. Định danh

| Đối tượng | Cách xác thực |
|---|---|
| Người dùng | email và mật khẩu → access token JWT + refresh token |
| Thiết bị cổng | header `X-Device-Key`, hiện một lần khi đăng ký, server lưu SHA-256 |
| Service gọi nhau | bí mật dùng chung riêng cho từng mục đích trên `/internal/**` |
| Kafka | SASL/SCRAM, mỗi service một tài khoản |
| Database | role chạy ứng dụng tách khỏi role chạy migration |
| VNPay IPN | chữ ký HMAC-SHA512 |

## 2. Phiên đăng nhập

- Access token RS256 sống **15 phút**, khóa công khai ở `/.well-known/jwks.json`. Claim: `sub` (email), `uid`, `roles`, `email_verified`.
- Refresh token sống **7 ngày**, chỉ lưu hash, **xoay vòng** mỗi lần dùng.
- Đăng xuất thu hồi refresh token; khóa tài khoản hoặc đặt lại mật khẩu thu hồi tất cả.

## 3. Chống dò mật khẩu

- Sai **5 lần liên tiếp** → tài khoản `LOCKED`, mọi phiên bị thu hồi.
- Quản trị viên hoạt động **duy nhất** không bị khóa hẳn mà bị chặn đăng nhập 15 phút, để hệ thống không mất quyền quản trị.
- Đặt lại mật khẩu qua email mở khóa tài khoản.
- Quên mật khẩu trả lời giống nhau dù email có tồn tại hay không.

## 4. Phân quyền

Ba lớp:

1. **Bộ lọc URL** theo role (`SecurityConfig`).
2. **Quyền hiện hành:** thao tác nhạy cảm hỏi lại identity (`/internal/v1/authority/check`, chờ tối đa 250 ms kết nối và 750 ms đọc, tối đa 64 yêu cầu song song). Không trả lời được thì **từ chối**.
3. **Chủ sở hữu** trong use case. Dữ liệu người khác trả `404`, giống hệt không tồn tại.

## 5. Giới hạn tần suất

| Đường dẫn | Giới hạn mỗi 60 giây |
|---|---|
| Đăng nhập, đăng ký, quên mật khẩu | 5 |
| Đặt chỗ | 10 |
| Thanh toán | 20 |
| Gửi lại vé | 5 |
| NGINX cho mọi `/api/` | 10 yêu cầu/giây, burst 30 |

Ngoài ra mỗi tài khoản giữ tối đa 10 vé cùng lúc. Bộ đếm nằm trong bộ nhớ từng instance; `X-Forwarded-For` mặc định không được tin.

## 6. Khóa và bí mật

| Khóa | Dùng để | Nơi giữ | Mất thì |
|---|---|---|---|
| Khóa JWT | ký access token | volume `identity-service-keys` | mọi phiên mất hiệu lực |
| Khóa QR | ký vé | volume `ticketing-platform-keys` | **mọi QR đã phát vô hiệu** |
| Khóa bundle offline | ký gói dữ liệu offline | tự tạo, mặc định chưa có | không soát offline được |
| `NOTIFICATION_TOKEN_KEY` | niêm phong token trong email | `.env` | token đang chờ không đọc được |

Bí mật chỉ nằm trong `.env` (git bỏ qua) và volume.

## 7. Bề mặt mạng

- Mở ra mạng LAN: web `5173`, identity `8087`, ticketing `8091`.
- Chỉ `127.0.0.1`: PostgreSQL `5436`, Kafka `9092`, Kafka UI `8086`, object storage `9000`/`9001`.
- Không công bố: audit-service, cổng quản lý.
- NGINX trả `404` cho `/internal/**`.

## 8. Dữ liệu

- Mật khẩu chỉ lưu hash; refresh token và token email chỉ lưu hash.
- QR không chứa thông tin cá nhân.
- Ảnh tải lên được kiểm định dạng JPG/PNG, giới hạn kích thước và xử lý lại trước khi lưu; bucket riêng tư, phục vụ qua API.
- CSV chống chèn công thức.
- Envelope kiểm toán có danh sách trường cấm; bằng chứng lỗi được làm sạch.

## 9. Chưa đủ cho production

Chưa có TLS giữa các thành phần, chưa có quản lý bí mật tập trung và xoay khóa tự động, Kafka dùng `SASL_PLAINTEXT`, giới hạn tần suất không dùng chung giữa các instance, không có dự phòng.
