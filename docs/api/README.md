# API Reference

Hai ứng dụng backend, gọi trực tiếp (không có API Gateway):

| Tài liệu | Ứng dụng | Base URL | Vai trò |
|---|---|---|---|
| [`ticketing-platform.md`](ticketing-platform.md) | `ticketing-platform` | `http://localhost:8091` | sự kiện/vé, đặt chỗ, coupon, danh sách chờ, chuyển nhượng, thanh toán (mock/VNPay), check-in, báo cáo, JWKS của QR |
| [`user-service.md`](user-service.md) | `user-service` | `http://localhost:8087` | đăng ký/đăng nhập, xác minh email, đặt lại mật khẩu, role, phát hành JWT RS256, JWKS, quản trị user |

Góc nhìn toàn hệ thống: [`architecture.md`](../architecture.md) · schema: [`database.md`](../database.md) · luồng nghiệp vụ: [`business-flows.md`](../business-flows.md) · chạy local: [`setup.md`](../setup.md).

Swagger UI trực tiếp: `http://localhost:8091/swagger-ui.html` và `http://localhost:8087/swagger-ui.html`.
