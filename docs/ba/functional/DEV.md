# FSD — Device Management

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-CHK-01 — Đăng ký thiết bị

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-01 / US-CHK-01 |
| Actor / outcome | Organizer/Admin / BO-03 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Organizer gắn với sự kiện của mình; ADMIN có thể toàn cục |
| Input | label,eventId optional ADMIN only |
| Target behavior | Organizer đăng ký device cho owned event; thiếu eventId trả 403; event của Organizer khác trả 404. ADMIN được đăng ký global device không có eventId. Chỉ một event-scoped ACTIVE device được chỉ định offline admission mỗi event; designation chỉ khi authorized và online. Key raw chỉ trả một lần; lưu hash; list không lộ raw key/hash. |
| Success postcondition | 201, key một lần, device scope A. |
| Failure guarantee | 403/404; không tạo device. |
| Interface audit lead | POST /api/checkin/devices |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [RegisterDeviceApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/RegisterDeviceApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-01-01 / TC-CHK-01-01 | A quản lý event A | register device | 201, key một lần, device scope A. |
| AC-CHK-01-02 / TC-CHK-01-02 | Organizer đăng ký nhưng thiếu eventId | register | 403; không tạo device. |
| AC-CHK-01-03 / TC-CHK-01-03 | ADMIN tạo global device | register rồi GET list | global eventId null; key không xuất hiện lại. |
| AC-CHK-01-04 / TC-CHK-01-04 | Organizer A tham chiếu event thuộc Organizer B | register | 404; không tạo device. |
| AC-CHK-01-05 / TC-CHK-01-05 | ADMIN đăng ký thiết bị global không eventId | register | 201; scope global; key chỉ hiển thị một lần. |
| AC-CHK-01-06 / TC-CHK-01-06 | Event đã có ACTIVE offline-designated device | Organizer/Admin thử designation device thứ hai | 409; event vẫn chỉ có tối đa một ACTIVE offline authority. |
| AC-CHK-01-07 / TC-CHK-01-07 | Organizer/Admin đang online và device thuộc event được authorize, chưa có offline authority ACTIVE | register và designate device | device được designation duy nhất cho event; identity/key/cache cần thiết được provision trước khi cho phép offline admission. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-CHK-02 — Xem thiết bị

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-02 / US-CHK-02 |
| Actor / outcome | Organizer/Admin / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền quản lý |
| Input | eventId query hoặc global ADMIN |
| Target behavior | List devices theo scope, fields status/label/event/timestamps, never key/hash; pagination nếu cần, không lộ scope khác. |
| Success postcondition | 2 records không có key/hash. |
| Failure guarantee | 403/404; không lộ devices. |
| Interface audit lead | GET /api/checkin/devices?eventId= |
| Policy IDs | PD-08, PD-15 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [ListDevicesApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/ListDevicesApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-02-01 / TC-CHK-02-01 | A có2 devices | list event A | 2 records không có key/hash. |
| AC-CHK-02-02 / TC-CHK-02-02 | Organizer list devices nhưng thiếu eventId | list | 403; không lộ dữ liệu device. |
| AC-CHK-02-03 / TC-CHK-02-03 | ADMIN list global/all | GET | thiết bị global và scoped, không có raw key/hash. |
| AC-CHK-02-04 / TC-CHK-02-04 | Organizer A list device của event thuộc Organizer B | list | 404; không lộ dữ liệu device. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-CHK-03 — Thu hồi thiết bị

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-03 / US-CHK-03 |
| Actor / outcome | Organizer/Admin / BO-03 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có quyền, thiết bị tồn tại |
| Input | deviceId,JWT |
| Target behavior | Owner event/Admin revoke vĩnh viễn; global admin only; audit; active key không thể accept sau commit; retry revoke an toàn. |
| Success postcondition | REVOKED; scan mới bằng key trả DEVICE_REVOKED. |
| Failure guarantee | 404; state không đổi. |
| Interface audit lead | PATCH /api/checkin/devices/{deviceId}/revoke |
| Policy IDs | PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [RevokeDeviceApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/RevokeDeviceApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-03-01 / TC-CHK-03-01 | Device ACTIVE thuộc A | A revoke | REVOKED; scan mới bằng key trả DEVICE_REVOKED. |
| AC-CHK-03-02 / TC-CHK-03-02 | B revoke device A | PATCH | 404; state không đổi. |
| AC-CHK-03-03 / TC-CHK-03-03 | Device offline có queue, đã revoked trước sync | sync | không ACCEPTED; kết quả lỗi ghi nhận, không xóa âm thầm. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
