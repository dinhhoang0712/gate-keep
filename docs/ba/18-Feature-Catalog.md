# BA-18 — Master feature catalog

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

**77 FR**: 58 giữ ID, 6 scope gaps đã đưa vào release, 6 bổ sung do BA quyết định (v2.0), 7 bổ sung từ tính năng đã xây (v2.2, CR-BA-001). Tất cả thuộc full release; Must là MVP critical, Should là thứ tự triển khai, không tự loại bỏ.

## IDN — Identity & Account

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-IDN-01 | FR-IDN-01 | Đăng ký tài khoản USER | Khách | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-02 | FR-IDN-02 | Đăng nhập | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-03 | FR-IDN-03 | Làm mới phiên | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-04 | FR-IDN-04 | Đăng xuất | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-05 | FR-IDN-05 | Xác minh email | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-06 | FR-IDN-06 | Gửi lại email xác minh | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-07 | FR-IDN-07 | Yêu cầu đặt lại mật khẩu | Khách | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-08 | FR-IDN-08 | Đặt lại mật khẩu | Khách | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-09 | FR-IDN-09 | Xem hồ sơ của mình | User | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## ADM — Administration

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-IDN-10 | FR-IDN-10 | Tra cứu người dùng | ADMIN | Should | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-11 | FR-IDN-11 | Thay đổi role | ADMIN | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-IDN-12 | FR-IDN-12 | Khóa hoặc mở khóa tài khoản | ADMIN | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-09 | FR-PAY-09 | Tra cứu payment | ADMIN | Must | BO-06 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## EVT — Event Management

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-EVT-01 | FR-EVT-01 | Tạo sự kiện | Organizer/Admin | Must | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-EVT-02 | FR-EVT-02 | Xuất bản sự kiện nháp | Organizer/Admin | Must | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-EVT-03 | FR-EVT-03 | Hủy sự kiện nháp hoặc đã công bố | Organizer/Admin | Must | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-EVT-04 | FR-EVT-04 | Tìm và xem sự kiện công khai | Khách | Must | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-EVT-05 | FR-EVT-05 | Xem danh sách sự kiện quản lý | Organizer/Admin | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-EVT-06 | FR-EVT-06 | Chỉnh sửa sự kiện | Organizer/Admin | Must | BO-05 | DOCUMENTED_SCOPE_GAP |
| FEAT-EVT-07 | FR-EVT-07 | Lịch mở bán | Organizer/Admin | Must | BO-01 | DOCUMENTED_SCOPE_GAP |
| FEAT-EVT-08 | FR-EVT-08 | Danh mục và lọc sự kiện | Organizer/Admin, Guest | Should | BO-05 | DOCUMENTED_SCOPE_GAP |
| FEAT-EVT-09 | FR-EVT-09 | Ảnh bìa sự kiện | Organizer/Admin | Should | BO-05 | DOCUMENTED_SCOPE_GAP |
| FEAT-EVT-10 | FR-EVT-10 | Xử lý nghĩa vụ sau hủy sự kiện | Hệ thống/Admin | Must | BO-02 | NEW_BA_DECISION |

## TYP — Ticket Type & Inventory

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-TYP-01 | FR-TYP-01 | Tạo loại vé | Organizer/Admin | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TYP-02 | FR-TYP-02 | Xem loại vé và báo giá | Khách | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## RES — Reservation

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-RES-01 | FR-RES-01 | Đặt chỗ vé | Buyer | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RES-02 | FR-RES-02 | Bảo vệ quota khi đặt đồng thời | Buyer | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RES-03 | FR-RES-03 | Hủy giữ chỗ hết hạn | Hệ thống | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RES-04 | FR-RES-04 | Giới hạn giữ chỗ | Buyer | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RES-05 | FR-RES-05 | Người mua hủy giữ chỗ | Buyer | Must | BO-01 | NEW_BA_DECISION |

## PAY — Payment

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-PAY-01 | FR-PAY-01 | Tạo payment request | Buyer | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-02 | FR-PAY-02 | Lặp yêu cầu thanh toán | Buyer | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-03 | FR-PAY-03 | Xem trạng thái payment | Buyer | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-04 | FR-PAY-04 | Xác nhận IPN | VNPay | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-05 | FR-PAY-05 | Đồng bộ kết quả từ VNPay | Buyer | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-06 | FR-PAY-06 | Đối soát payment pending | Hệ thống | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-08 | FR-PAY-08 | Xử lý đơn miễn phí | Hệ thống | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-PAY-10 | FR-PAY-10 | Thu tiền đến muộn và nghĩa vụ hoàn tiền | Hệ thống/Admin | Must | BO-02 | NEW_BA_DECISION |

## RFD — Refund

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-PAY-07 | FR-PAY-07 | Hoàn tiền VNPay | ADMIN | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## TKT — Ticket Lifecycle

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-TKT-01 | FR-TKT-01 | Phát hành vé mua | Hệ thống | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-02 | FR-TKT-02 | Hủy vé khi thanh toán thất bại | Hệ thống | Must | BO-01 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-03 | FR-TKT-03 | Xem vé của mình | Buyer | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-04 | FR-TKT-04 | Gửi lại vé | Buyer | Should | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-05 | FR-TKT-05 | Chuyển nhượng vé | Buyer | Should | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-06 | FR-TKT-06 | Vô hiệu hóa vé | Organizer/Admin | Must | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-07 | FR-TKT-07 | Xem vé sự kiện | Organizer/Admin | Should | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-TKT-08 | FR-TKT-08 | Phục hồi phát hành vé bị gián đoạn | Hệ thống | Must | BO-02 | NEW_BA_DECISION |

## DEV — Device Management

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-CHK-01 | FR-CHK-01 | Đăng ký thiết bị | Organizer/Admin | Must | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-02 | FR-CHK-02 | Xem thiết bị | Organizer/Admin | Must | BO-07 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-03 | FR-CHK-03 | Thu hồi thiết bị | Organizer/Admin | Must | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## CHK — Online Check-in

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-CHK-04 | FR-CHK-04 | Xác thực vé online | Staff | Must | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-05 | FR-CHK-05 | Chống vượt lượt vào | Staff | Must | BO-03 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-08 | FR-CHK-08 | Lưu audit check-in | Hệ thống | Must | BO-06 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-09 | FR-CHK-09 | Replay check-in có ràng buộc thiết bị | Staff | Must | BO-03 | NEW_BA_DECISION |

## OFF — Offline Check-in

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-CHK-06 | FR-CHK-06 | Xác thực offline tạm thời | Staff | Must | BO-04 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-07 | FR-CHK-07 | Đồng bộ hàng đợi | Staff | Must | BO-04 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CHK-10 | FR-CHK-10 | Xem lịch sử lượt quét | Organizer/Admin, Staff | Should | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |

## CPN — Coupon & Bundle

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-CPN-01 | FR-CPN-01 | Tạo và xem coupon | Organizer/Admin | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CPN-02 | FR-CPN-02 | Bật/tắt coupon | Organizer/Admin | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-CPN-03 | FR-CPN-03 | Áp dụng coupon và bundle | Buyer | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## WLT — Waitlist

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-WLT-01 | FR-WLT-01 | Tham gia waitlist | Buyer | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-WLT-02 | FR-WLT-02 | Xem và rời waitlist | Buyer | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-WLT-03 | FR-WLT-03 | Cấp offer khi có quota | Hệ thống | Should | BO-08 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## GST — Guest Management

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-GST-01 | FR-GST-01 | Phát hành vé khách mời | Organizer/Admin | Should | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |

## NTF — Notification

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-NTF-01 | FR-NTF-01 | Gửi email vé và thông báo | Hệ thống | Must | BO-02 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-NTF-02 | FR-NTF-02 | Thông báo hủy sự kiện | Hệ thống/Organizer | Must | BO-02 | NEW_BA_DECISION |
| FEAT-NTF-03 | FR-NTF-03 | Theo dõi trạng thái gửi thông báo | Organizer/Admin | Should | BO-02 | RECONSTRUCTED_FROM_AS_BUILT_CODE |

## RPT — Reporting & Analytics

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-RPT-01 | FR-RPT-01 | Xem báo cáo sự kiện | Organizer/Admin | Must | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RPT-02 | FR-RPT-02 | Xuất CSV | Organizer/Admin | Should | BO-06 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RPT-03 | FR-RPT-03 | Theo dõi check-in | Organizer/Admin | Should | BO-05 | RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| FEAT-RPT-04 | FR-RPT-04 | Ghi nhận lượt xem | Guest/Buyer | Should | BO-05 | DOCUMENTED_SCOPE_GAP |
| FEAT-RPT-05 | FR-RPT-05 | Phân tích theo khoảng ngày | Organizer/Admin | Should | BO-05 | DOCUMENTED_SCOPE_GAP |

## AUD — Central Audit

| Feature | FR | Title | Actor | Priority | Outcome | Origin |
| --- | --- | --- | --- | --- | --- | --- |
| FEAT-AUD-01 | FR-AUD-01 | Tra cứu nhật ký kiểm toán tập trung | ADMIN | Must | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |
| FEAT-AUD-02 | FR-AUD-02 | Xem chi tiết và dòng thời gian kiểm toán | ADMIN | Must | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |
| FEAT-AUD-03 | FR-AUD-03 | Xuất nhật ký kiểm toán | ADMIN | Should | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |
| FEAT-AUD-04 | FR-AUD-04 | Theo dõi đối soát và ghi nhận xem xét sai lệch | ADMIN | Must | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |
| FEAT-AUD-05 | FR-AUD-05 | Phát lại bản ghi kiểm toán bị thiếu | ADMIN | Should | BO-06 | RECONSTRUCTED_FROM_AS_BUILT_CODE |
