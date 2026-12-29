# BA-07 — MVP backlog and release priorities

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Must = critical MVP or mandatory controls, Should = full-release scope after core stable. Không dùng Should để bỏ chức năng khỏi release. Won’t: xem phạm vi. Prioritization theo value/risk và dependency; không giả lập lịch sử sprint.

| Story | FR | Actor | Need | Outcome | Priority | Acceptance |
| --- | --- | --- | --- | --- | --- | --- |
| US-IDN-01 | FR-IDN-01 | Khách | Đăng ký tài khoản USER | BO-07 | Must | AC-IDN-01-01, AC-IDN-01-02, AC-IDN-01-03, AC-IDN-01-04, AC-IDN-01-05, AC-IDN-01-06, AC-IDN-01-07 |
| US-IDN-02 | FR-IDN-02 | User | Đăng nhập | BO-07 | Must | AC-IDN-02-01, AC-IDN-02-02, AC-IDN-02-03, AC-IDN-02-04, AC-IDN-02-05, AC-IDN-02-06, AC-IDN-02-07, AC-IDN-02-08, AC-IDN-02-09, AC-IDN-02-10 |
| US-IDN-03 | FR-IDN-03 | User | Làm mới phiên | BO-07 | Must | AC-IDN-03-01, AC-IDN-03-02, AC-IDN-03-03 |
| US-IDN-04 | FR-IDN-04 | User | Đăng xuất | BO-07 | Must | AC-IDN-04-01, AC-IDN-04-02, AC-IDN-04-03, AC-IDN-04-04, AC-IDN-04-05 |
| US-IDN-05 | FR-IDN-05 | User | Xác minh email | BO-07 | Must | AC-IDN-05-01, AC-IDN-05-02, AC-IDN-05-03 |
| US-IDN-06 | FR-IDN-06 | User | Gửi lại email xác minh | BO-07 | Must | AC-IDN-06-01, AC-IDN-06-02, AC-IDN-06-03 |
| US-IDN-07 | FR-IDN-07 | Khách | Yêu cầu đặt lại mật khẩu | BO-07 | Must | AC-IDN-07-01, AC-IDN-07-02, AC-IDN-07-03 |
| US-IDN-08 | FR-IDN-08 | Khách | Đặt lại mật khẩu | BO-07 | Must | AC-IDN-08-01, AC-IDN-08-02, AC-IDN-08-03, AC-IDN-08-04, AC-IDN-08-05, AC-IDN-08-06, AC-IDN-08-07 |
| US-IDN-09 | FR-IDN-09 | User | Xem hồ sơ của mình | BO-07 | Must | AC-IDN-09-01, AC-IDN-09-02, AC-IDN-09-03 |
| US-IDN-10 | FR-IDN-10 | ADMIN | Tra cứu người dùng | BO-07 | Should | AC-IDN-10-01, AC-IDN-10-02, AC-IDN-10-03, AC-IDN-10-04 |
| US-IDN-11 | FR-IDN-11 | ADMIN | Thay đổi role | BO-07 | Must | AC-IDN-11-01, AC-IDN-11-02, AC-IDN-11-03, AC-IDN-11-04, AC-IDN-11-05, AC-IDN-11-06 |
| US-IDN-12 | FR-IDN-12 | ADMIN | Khóa hoặc mở khóa tài khoản | BO-07 | Must | AC-IDN-12-01, AC-IDN-12-02, AC-IDN-12-03, AC-IDN-12-04, AC-IDN-12-05 |
| US-PAY-09 | FR-PAY-09 | ADMIN | Tra cứu payment | BO-06 | Must | AC-PAY-09-01, AC-PAY-09-02, AC-PAY-09-03, AC-PAY-09-04 |
| US-EVT-01 | FR-EVT-01 | Organizer/Admin | Tạo sự kiện | BO-05 | Must | AC-EVT-01-01, AC-EVT-01-02, AC-EVT-01-03, AC-EVT-01-04 |
| US-EVT-02 | FR-EVT-02 | Organizer/Admin | Xuất bản sự kiện nháp | BO-05 | Must | AC-EVT-02-01, AC-EVT-02-02, AC-EVT-02-03 |
| US-EVT-03 | FR-EVT-03 | Organizer/Admin | Hủy sự kiện nháp hoặc đã công bố | BO-05 | Must | AC-EVT-03-01, AC-EVT-03-02, AC-EVT-03-03, AC-EVT-03-04 |
| US-EVT-04 | FR-EVT-04 | Khách | Tìm và xem sự kiện công khai | BO-05 | Must | AC-EVT-04-01, AC-EVT-04-02, AC-EVT-04-03 |
| US-EVT-05 | FR-EVT-05 | Organizer/Admin | Xem danh sách sự kiện quản lý | BO-07 | Must | AC-EVT-05-01, AC-EVT-05-02, AC-EVT-05-03 |
| US-EVT-06 | FR-EVT-06 | Organizer/Admin | Chỉnh sửa sự kiện | BO-05 | Must | AC-EVT-06-01, AC-EVT-06-02, AC-EVT-06-03, AC-EVT-06-04 |
| US-EVT-07 | FR-EVT-07 | Organizer/Admin | Lịch mở bán | BO-01 | Must | AC-EVT-07-01, AC-EVT-07-02, AC-EVT-07-03, AC-EVT-07-04, AC-EVT-07-05, AC-EVT-07-06 |
| US-EVT-08 | FR-EVT-08 | Organizer/Admin, Guest | Danh mục và lọc sự kiện | BO-05 | Should | AC-EVT-08-01, AC-EVT-08-02, AC-EVT-08-03 |
| US-EVT-09 | FR-EVT-09 | Organizer/Admin | Ảnh bìa sự kiện | BO-05 | Should | AC-EVT-09-01, AC-EVT-09-02, AC-EVT-09-03, AC-EVT-09-04, AC-EVT-09-05, AC-EVT-09-06 |
| US-EVT-10 | FR-EVT-10 | Hệ thống/Admin | Xử lý nghĩa vụ sau hủy sự kiện | BO-02 | Must | AC-EVT-10-01, AC-EVT-10-02, AC-EVT-10-03 |
| US-TYP-01 | FR-TYP-01 | Organizer/Admin | Tạo loại vé | BO-01 | Must | AC-TYP-01-01, AC-TYP-01-02, AC-TYP-01-03 |
| US-TYP-02 | FR-TYP-02 | Khách | Xem loại vé và báo giá | BO-01 | Must | AC-TYP-02-01, AC-TYP-02-02, AC-TYP-02-03, AC-TYP-02-04 |
| US-RES-01 | FR-RES-01 | Buyer | Đặt chỗ vé | BO-01 | Must | AC-RES-01-01, AC-RES-01-02, AC-RES-01-03, AC-RES-01-04, AC-RES-01-05, AC-RES-01-06, AC-RES-01-07, AC-RES-01-08, AC-RES-01-09, AC-RES-01-10, AC-RES-01-11, AC-RES-01-12 |
| US-RES-02 | FR-RES-02 | Buyer | Bảo vệ quota khi đặt đồng thời | BO-01 | Must | AC-RES-02-01, AC-RES-02-02, AC-RES-02-03 |
| US-RES-03 | FR-RES-03 | Hệ thống | Hủy giữ chỗ hết hạn | BO-01 | Must | AC-RES-03-01, AC-RES-03-02, AC-RES-03-03, AC-RES-03-04 |
| US-RES-04 | FR-RES-04 | Buyer | Giới hạn giữ chỗ | BO-01 | Must | AC-RES-04-01, AC-RES-04-02, AC-RES-04-03 |
| US-RES-05 | FR-RES-05 | Buyer | Người mua hủy giữ chỗ | BO-01 | Must | AC-RES-05-01, AC-RES-05-02, AC-RES-05-03, AC-RES-05-04, AC-RES-05-05 |
| US-PAY-01 | FR-PAY-01 | Buyer | Tạo payment request | BO-02 | Must | AC-PAY-01-01, AC-PAY-01-02, AC-PAY-01-03, AC-PAY-01-04, AC-PAY-01-05, AC-PAY-01-06 |
| US-PAY-02 | FR-PAY-02 | Buyer | Lặp yêu cầu thanh toán | BO-02 | Must | AC-PAY-02-01, AC-PAY-02-02, AC-PAY-02-03, AC-PAY-02-04 |
| US-PAY-03 | FR-PAY-03 | Buyer | Xem trạng thái payment | BO-02 | Must | AC-PAY-03-01, AC-PAY-03-02, AC-PAY-03-03, AC-PAY-03-04 |
| US-PAY-04 | FR-PAY-04 | VNPay | Xác nhận IPN | BO-02 | Must | AC-PAY-04-01, AC-PAY-04-02, AC-PAY-04-03, AC-PAY-04-04 |
| US-PAY-05 | FR-PAY-05 | Buyer | Đồng bộ kết quả từ VNPay | BO-02 | Must | AC-PAY-05-01, AC-PAY-05-02, AC-PAY-05-03 |
| US-PAY-06 | FR-PAY-06 | Hệ thống | Đối soát payment pending | BO-02 | Must | AC-PAY-06-01, AC-PAY-06-02, AC-PAY-06-03, AC-PAY-06-04, AC-PAY-06-05, AC-PAY-06-06, AC-PAY-06-07 |
| US-PAY-08 | FR-PAY-08 | Hệ thống | Xử lý đơn miễn phí | BO-02 | Must | AC-PAY-08-01, AC-PAY-08-02, AC-PAY-08-03 |
| US-PAY-10 | FR-PAY-10 | Hệ thống/Admin | Thu tiền đến muộn và nghĩa vụ hoàn tiền | BO-02 | Must | AC-PAY-10-01, AC-PAY-10-02, AC-PAY-10-03, AC-PAY-10-04, AC-PAY-10-05, AC-PAY-10-06, AC-PAY-10-07, AC-PAY-10-08 |
| US-PAY-07 | FR-PAY-07 | ADMIN | Hoàn tiền VNPay | BO-02 | Must | AC-PAY-07-01, AC-PAY-07-02, AC-PAY-07-03, AC-PAY-07-04, AC-PAY-07-05 |
| US-TKT-01 | FR-TKT-01 | Hệ thống | Phát hành vé mua | BO-02 | Must | AC-TKT-01-01, AC-TKT-01-02, AC-TKT-01-03 |
| US-TKT-02 | FR-TKT-02 | Hệ thống | Hủy vé khi thanh toán thất bại | BO-01 | Must | AC-TKT-02-01, AC-TKT-02-02, AC-TKT-02-03 |
| US-TKT-03 | FR-TKT-03 | Buyer | Xem vé của mình | BO-02 | Must | AC-TKT-03-01, AC-TKT-03-02, AC-TKT-03-03 |
| US-TKT-04 | FR-TKT-04 | Buyer | Gửi lại vé | BO-02 | Should | AC-TKT-04-01, AC-TKT-04-02, AC-TKT-04-03, AC-TKT-04-04, AC-TKT-04-05 |
| US-TKT-05 | FR-TKT-05 | Buyer | Chuyển nhượng vé | BO-03 | Should | AC-TKT-05-01, AC-TKT-05-02, AC-TKT-05-03 |
| US-TKT-06 | FR-TKT-06 | Organizer/Admin | Vô hiệu hóa vé | BO-03 | Must | AC-TKT-06-01, AC-TKT-06-02, AC-TKT-06-03, AC-TKT-06-04 |
| US-TKT-07 | FR-TKT-07 | Organizer/Admin | Xem vé sự kiện | BO-05 | Should | AC-TKT-07-01, AC-TKT-07-02, AC-TKT-07-03 |
| US-TKT-08 | FR-TKT-08 | Hệ thống | Phục hồi phát hành vé bị gián đoạn | BO-02 | Must | AC-TKT-08-01, AC-TKT-08-02, AC-TKT-08-03 |
| US-CHK-01 | FR-CHK-01 | Organizer/Admin | Đăng ký thiết bị | BO-03 | Must | AC-CHK-01-01, AC-CHK-01-02, AC-CHK-01-03, AC-CHK-01-04, AC-CHK-01-05, AC-CHK-01-06, AC-CHK-01-07 |
| US-CHK-02 | FR-CHK-02 | Organizer/Admin | Xem thiết bị | BO-07 | Must | AC-CHK-02-01, AC-CHK-02-02, AC-CHK-02-03, AC-CHK-02-04 |
| US-CHK-03 | FR-CHK-03 | Organizer/Admin | Thu hồi thiết bị | BO-03 | Must | AC-CHK-03-01, AC-CHK-03-02, AC-CHK-03-03 |
| US-CHK-04 | FR-CHK-04 | Staff | Xác thực vé online | BO-03 | Must | AC-CHK-04-01, AC-CHK-04-02, AC-CHK-04-03, AC-CHK-04-04, AC-CHK-04-05, AC-CHK-04-06, AC-CHK-04-07, AC-CHK-04-08, AC-CHK-04-09 |
| US-CHK-05 | FR-CHK-05 | Staff | Chống vượt lượt vào | BO-03 | Must | AC-CHK-05-01, AC-CHK-05-02, AC-CHK-05-03 |
| US-CHK-08 | FR-CHK-08 | Hệ thống | Lưu audit check-in | BO-06 | Must | AC-CHK-08-01, AC-CHK-08-02, AC-CHK-08-03 |
| US-CHK-09 | FR-CHK-09 | Staff | Replay check-in có ràng buộc thiết bị | BO-03 | Must | AC-CHK-09-01, AC-CHK-09-02, AC-CHK-09-03 |
| US-CHK-06 | FR-CHK-06 | Staff | Xác thực offline tạm thời | BO-04 | Must | AC-CHK-06-01, AC-CHK-06-02, AC-CHK-06-03, AC-CHK-06-04, AC-CHK-06-05, AC-CHK-06-06, AC-CHK-06-07 |
| US-CHK-07 | FR-CHK-07 | Staff | Đồng bộ hàng đợi | BO-04 | Must | AC-CHK-07-01, AC-CHK-07-02, AC-CHK-07-03, AC-CHK-07-04, AC-CHK-07-05 |
| US-CPN-01 | FR-CPN-01 | Organizer/Admin | Tạo và xem coupon | BO-08 | Should | AC-CPN-01-01, AC-CPN-01-02, AC-CPN-01-03, AC-CPN-01-04, AC-CPN-01-05 |
| US-CPN-02 | FR-CPN-02 | Organizer/Admin | Bật/tắt coupon | BO-08 | Should | AC-CPN-02-01, AC-CPN-02-02, AC-CPN-02-03 |
| US-CPN-03 | FR-CPN-03 | Buyer | Áp dụng coupon và bundle | BO-08 | Should | AC-CPN-03-01, AC-CPN-03-02, AC-CPN-03-03, AC-CPN-03-04, AC-CPN-03-05, AC-CPN-03-06 |
| US-WLT-01 | FR-WLT-01 | Buyer | Tham gia waitlist | BO-08 | Should | AC-WLT-01-01, AC-WLT-01-02, AC-WLT-01-03, AC-WLT-01-04, AC-WLT-01-05 |
| US-WLT-02 | FR-WLT-02 | Buyer | Xem và rời waitlist | BO-08 | Should | AC-WLT-02-01, AC-WLT-02-02, AC-WLT-02-03, AC-WLT-02-04, AC-WLT-02-05, AC-WLT-02-06 |
| US-WLT-03 | FR-WLT-03 | Hệ thống | Cấp offer khi có quota | BO-08 | Should | AC-WLT-03-01, AC-WLT-03-02, AC-WLT-03-03 |
| US-GST-01 | FR-GST-01 | Organizer/Admin | Phát hành vé khách mời | BO-05 | Should | AC-GST-01-01, AC-GST-01-02, AC-GST-01-03, AC-GST-01-04, AC-GST-01-05, AC-GST-01-06 |
| US-NTF-01 | FR-NTF-01 | Hệ thống | Gửi email vé và thông báo | BO-02 | Must | AC-NTF-01-01, AC-NTF-01-02, AC-NTF-01-03 |
| US-NTF-02 | FR-NTF-02 | Hệ thống/Organizer | Thông báo hủy sự kiện | BO-02 | Must | AC-NTF-02-01, AC-NTF-02-02, AC-NTF-02-03 |
| US-RPT-01 | FR-RPT-01 | Organizer/Admin | Xem báo cáo sự kiện | BO-05 | Must | AC-RPT-01-01, AC-RPT-01-02, AC-RPT-01-03, AC-RPT-01-04 |
| US-RPT-02 | FR-RPT-02 | Organizer/Admin | Xuất CSV | BO-06 | Should | AC-RPT-02-01, AC-RPT-02-02, AC-RPT-02-03 |
| US-RPT-03 | FR-RPT-03 | Organizer/Admin | Theo dõi check-in | BO-05 | Should | AC-RPT-03-01, AC-RPT-03-02, AC-RPT-03-03, AC-RPT-03-04 |
| US-RPT-04 | FR-RPT-04 | Guest/Buyer | Ghi nhận lượt xem | BO-05 | Should | AC-RPT-04-01, AC-RPT-04-02, AC-RPT-04-03, AC-RPT-04-04 |
| US-RPT-05 | FR-RPT-05 | Organizer/Admin | Phân tích theo khoảng ngày | BO-05 | Should | AC-RPT-05-01, AC-RPT-05-02, AC-RPT-05-03, AC-RPT-05-04 |
| US-CHK-10 | FR-CHK-10 | Organizer/Admin, Staff | Xem lịch sử lượt quét | BO-06 | Should | AC-CHK-10-01, AC-CHK-10-02, AC-CHK-10-03 |
| US-NTF-03 | FR-NTF-03 | Organizer/Admin | Theo dõi trạng thái gửi thông báo | BO-02 | Should | AC-NTF-03-01, AC-NTF-03-02, AC-NTF-03-03 |
| US-AUD-01 | FR-AUD-01 | ADMIN | Tra cứu nhật ký kiểm toán tập trung | BO-06 | Must | AC-AUD-01-01, AC-AUD-01-02, AC-AUD-01-03, AC-AUD-01-04 |
| US-AUD-02 | FR-AUD-02 | ADMIN | Xem chi tiết và dòng thời gian kiểm toán | BO-06 | Must | AC-AUD-02-01, AC-AUD-02-02, AC-AUD-02-03 |
| US-AUD-03 | FR-AUD-03 | ADMIN | Xuất nhật ký kiểm toán | BO-06 | Should | AC-AUD-03-01, AC-AUD-03-02, AC-AUD-03-03, AC-AUD-03-04 |
| US-AUD-04 | FR-AUD-04 | ADMIN | Theo dõi đối soát và ghi nhận xem xét sai lệch | BO-06 | Must | AC-AUD-04-01, AC-AUD-04-02, AC-AUD-04-03 |
| US-AUD-05 | FR-AUD-05 | ADMIN | Phát lại bản ghi kiểm toán bị thiếu | BO-06 | Should | AC-AUD-05-01, AC-AUD-05-02, AC-AUD-05-03 |

## Delivery order
1. Identity, role/ownership, event/type/pricing.
2. Reserve, cap, cancel/expiry, payment, issue/recovery.
3. QR/device, check-in/replay/offline, refund/transfer/cancel event.
4. Coupon, waitlist, guest, reports/analytics, notification.
5. Native verification, failure/load/restore, audit closure.

DoR: FR/AC/policy clear, fixture & dependencies identified. DoD: cross-layer behavior, tests, PR, docs, no unresolved critical defect, evidence at commit. No false status.
