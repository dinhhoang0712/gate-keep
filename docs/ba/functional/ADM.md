# FSD — Administration

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-IDN-10 — Tra cứu người dùng

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-10 / US-IDN-10 |
| Actor / outcome | ADMIN / BO-07 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | JWT ADMIN |
| Input | page,size,userId tùy thao tác |
| Target behavior | ADMIN đọc danh sách/chi tiết; mặc định page0,size20,max100; không trả credential; quản trị phải có role hiện hành. |
| Success postcondition | 20 và 1, không trùng; detail đúng ID. |
| Failure guarantee | 403; không lộ dữ liệu. |
| Interface audit lead | GET /api/user/admin/users; GET /api/user/admin/users/{id} |
| Policy IDs | PD-08, PD-18 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [AdminUserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/AdminUserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-10-01 / TC-IDN-10-01 | ADMIN ACTIVE, có 21 users | list page0 size20 rồi page1 | 20 và 1, không trùng; detail đúng ID. |
| AC-IDN-10-02 / TC-IDN-10-02 | USER hoặc ORGANIZER | list/detail admin | 403; không lộ dữ liệu. |
| AC-IDN-10-03 / TC-IDN-10-03 | ADMIN yêu cầu detail với ID không đúng định dạng UUID | detail | 400; không tạo user. |
| AC-IDN-10-04 / TC-IDN-10-04 | ADMIN yêu cầu detail với UUID hợp lệ nhưng không tồn tại | detail | 404; không tạo user. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-11 — Thay đổi role

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-11 / US-IDN-11 |
| Actor / outcome | ADMIN / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Role thuộc USER/ADMIN/ORGANIZER, danh sách không rỗng |
| Input | userId,roles[] không rỗng, chỉ USER/ADMIN/ORGANIZER |
| Target behavior | Thay role có audit actor/target/before/after; không loại role ADMIN khỏi ADMIN ACTIVE cuối; thay đổi role có hiệu lực cho authorization hiện hành, không chỉ claim JWT; tác vụ quản trị mới bằng JWT cũ sau revoke bị 403. Cạnh tranh cập nhật không thể để lại zero ACTIVE ADMIN. |
| Success postcondition | roles mới có ORGANIZER; B được tạo event. |
| Failure guarantee | 403 nếu thiếu role; 400 nếu role lạ; không thay role. |
| Interface audit lead | PATCH /api/user/admin/users/{id}/roles |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [AdminUserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/AdminUserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-11-01 / TC-IDN-11-01 | ADMIN cấp ORGANIZER cho B | update và B refresh | roles mới có ORGANIZER; B được tạo event. |
| AC-IDN-11-02 / TC-IDN-11-02 | USER không có role ADMIN tự cấp ADMIN cho mình | PATCH roles | 403; không thay role. |
| AC-IDN-11-03 / TC-IDN-11-03 | Đây là ADMIN ACTIVE cuối cùng | gỡ role ADMIN | 409; role và audit state không đổi. |
| AC-IDN-11-04 / TC-IDN-11-04 | B giữ JWT phát hành trước khi ADMIN thu role | B gọi thao tác quản trị mới | 403; không đọc dữ liệu hạn chế hoặc ghi thay đổi quản trị. |
| AC-IDN-11-05 / TC-IDN-11-05 | Các cập nhật role/status ADMIN đồng thời có thể làm mất ADMIN cuối | chạy đồng thời qua barrier | mọi thao tác được tuần tự hóa/kiểm soát để luôn còn ít nhất một ADMIN ACTIVE; thao tác xung đột bị từ chối 409. |
| AC-IDN-11-06 / TC-IDN-11-06 | ADMIN gửi một role không tồn tại | PATCH roles | 400; không thay role. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-IDN-12 — Khóa hoặc mở khóa tài khoản

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-12 / US-IDN-12 |
| Actor / outcome | ADMIN / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | JWT ADMIN, user tồn tại |
| Input | userId,status ACTIVE/LOCKED |
| Target behavior | ADMIN khóa/mở; audit; khóa thu hồi refresh và chặn protected writes cùng restricted personal/admin reads bằng access token đã phát hành trước đó; không xóa dữ liệu/vé. Không thể khóa ADMIN ACTIVE cuối. Cạnh tranh thay đổi role/status vẫn bảo toàn ít nhất một ADMIN ACTIVE. |
| Success postcondition | LOCKED chặn login/refresh; ACTIVE cho login hợp lệ. |
| Failure guarantee | 403; không đổi trạng thái. |
| Interface audit lead | PATCH /api/user/admin/users/{id}/status |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [AdminUserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/AdminUserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-12-01 / TC-IDN-12-01 | ADMIN khóa B ACTIVE rồi mở | PATCH hai lần | LOCKED chặn login/refresh; ACTIVE cho login hợp lệ. |
| AC-IDN-12-02 / TC-IDN-12-02 | ORGANIZER khóa người khác | PATCH | 403; không đổi trạng thái. |
| AC-IDN-12-03 / TC-IDN-12-03 | B giữ access token phát hành trước khi tài khoản bị khóa | đọc restricted personal/admin data hoặc thực hiện protected write | 403; không có dữ liệu hạn chế hoặc mutation. |
| AC-IDN-12-04 / TC-IDN-12-04 | Tài khoản mục tiêu là ADMIN ACTIVE cuối | khóa tài khoản | 409; tài khoản vẫn ACTIVE. |
| AC-IDN-12-05 / TC-IDN-12-05 | Các thao tác lock/role đồng thời có thể làm mất ADMIN ACTIVE cuối | chạy song song qua barrier | ít nhất một ADMIN vẫn ACTIVE; thao tác xung đột bị từ chối 409. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-PAY-09 — Tra cứu payment

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-09 / US-PAY-09 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có quyền ADMIN |
| Input | paymentRequestId hoặc reservationId UUID, ADMIN |
| Target behavior | ADMIN hiện hành có thể tra cứu payment mọi provider ở chế độ read-only, gồm unresolved risk/alert/REFUND_REQUIRED và lịch sử disposition/evidence đã ghi; không gọi VNPay chỉ để lookup và không tự ghi nhận settlement. Các action resolution có quyền riêng và lưu audit theo PAY-07/PAY-10. |
| Success postcondition | trả record đúng, không đổi state. |
| Failure guarantee | 403; không lộ payment. |
| Interface audit lead | GET /api/admin/payments/{paymentRequestId}; GET /api/admin/payments/by-reservation/{reservationId} |
| Policy IDs | PD-08, PD-12 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [GetAdminPaymentApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/GetAdminPaymentApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-09-01 / TC-PAY-09-01 | ADMIN có ID payment FREE/MOCK/VNPAY | lookup | trả record đúng, không đổi state. |
| AC-PAY-09-02 / TC-PAY-09-02 | ORGANIZER hoặc USER | lookup | 403; không lộ payment. |
| AC-PAY-09-03 / TC-PAY-09-03 | ADMIN gửi ID payment không đúng định dạng UUID | lookup | 400; không gọi provider. |
| AC-PAY-09-04 / TC-PAY-09-04 | ADMIN gửi UUID hợp lệ nhưng không có payment | lookup | 404; không gọi provider. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.