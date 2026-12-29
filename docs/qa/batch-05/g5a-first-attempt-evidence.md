# G5-A: lần thử đầu tiên với VNPay Sandbox (2026-12-12) - bằng chứng đã khử thông tin nhạy cảm

Kết quả: **BỊ CHẶN phía VNPay. G5-A và G5-B chưa đạt, chưa có bằng chứng thanh toán nào.**

## Cấu hình lúc thử
- Ticketing app đã khởi động lại riêng (không đụng PostgreSQL, Kafka, Identity, Frontend, proxy, tunnel): `vnpay(enabled=true, initiation=true, recovery=true, environment=VNPAY_SANDBOX)`, `mock customerCheckout=false`, gửi lệnh hoàn tiền VNPay tắt (`enabled=false`, `autoSubmitUnfulfilled=false`).
- Khả năng của buyer đã xác thực: `[{VNPAY, VNPAY_SANDBOX, CUSTOMER}]`, `freeOrdersSupported=true`, không có MOCK. Việc từ chối khởi tạo MOCK trực tiếp chỉ có `PaymentProviderRegistryIT` làm bằng chứng (lệnh thử thủ công trả 404 vì reservation giả).
- Kiểm tra trước kích hoạt: Flyway V17 nguyên vẹn, Terminal Code khớp `.env`, không ghi đè endpoint Sandbox, tunnel/proxy sống, hostname IPN không đổi, chữ ký sai bị từ chối (`97`), đường dẫn cấm trả 404.

## Giao dịch
- 1 vé "Vé Sinh viên" (120.000 VND, `price_cents` 12.000.000), 1 payment VNPAY `PENDING`, môi trường `VNPAY_SANDBOX`. Reservation tạo bởi người mua thử, đúng một vé.
- Mở trang thanh toán VNPay: `sandbox.vnpayment.vn/paymentv2/Payment/Error.html`, nội dung "Website này chưa được phê duyệt". Không nhập thẻ/OTP, không có IPN.

## Phát hiện
1. **Lỗi TLS `querydr` (đã sửa phía mình):** JDK 21 cục bộ thiếu root `Sectigo Public Server Authentication Root R46` (chuỗi ZeroSSL của `sandbox.vnpayment.vn`). Đã tạo truststore riêng `output/local-runtime/ticketing-truststore.jks` (chỉ chứng chỉ công khai, git-ignored, fingerprint SHA-256 `7BB647A6...F25A06`), `start-local.ps1` tự nạp. Sau đó 0 lỗi PKIX. Không tắt kiểm tra TLS.
2. **Terminal chưa được duyệt (phía VNPay):** yêu cầu không ký với terminal sai chủ ý trả `Error.html?code=72`; với terminal của dự án trả `code=71`. Suy luận (chưa có xác nhận từ VNPay): terminal tồn tại nhưng chưa ở trạng thái được duyệt. Danh sách giao dịch của terminal trong portal SIT trống.
3. **`querydr` trả `vnp_ResponseCode=99` ("Unexpected error")** chỉ gồm hai trường, không có chữ ký và mã terminal. Ứng dụng báo "response failed signature verification" và không hành động theo phản hồi này (đúng thiết kế).
4. Đăng ký sandbox mới bằng email/website cũ bị báo "Email hoặc website đã được đăng ký" (đăng ký từ 2025).

## Trạng thái sau thử
- Payment VNPAY: `PENDING`, đối soát `SCHEDULED`, 15 lần truy vấn, không bị ép `FAILED` (D-01). Vé của giao dịch thử vẫn `RESERVED`, tồn kho đang được giữ bảo vệ vì thanh toán chưa phân giải. `payment_provider_events` rỗng. Không có lệnh hoàn tiền nào gửi đi.
- Đây là hồ sơ thử của terminal hiện tại; **không tạo payment khác để che nó**. Nếu đổi terminal, giao dịch này vẫn ở trạng thái mơ hồ và cần xử lý có chủ đích.

## Chưa làm / hạn chế
- Không có IPN, không có `querydr` hợp lệ, không có phát hành vé; chưa cập nhật dòng TC nào sang PASS.
- Chưa có xác nhận bằng văn bản từ VNPay về mã 71.

## Cần để tiếp tục
VNPay duyệt hoặc kích hoạt terminal `CPQT9H9Q` (hoặc cấp terminal mới); khi có, kiểm tra lại bằng yêu cầu không ký (không còn mã 71), rồi làm lại giao dịch đầu tiên.
