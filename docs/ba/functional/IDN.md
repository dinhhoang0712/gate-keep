# FSD — Identity & Account

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-IDN-01 — Đăng ký tài khoản USER

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-01 / US-IDN-01 |
| Actor / outcome | Khách / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Email chưa đăng ký, dữ liệu hợp lệ |
| Input | email,password,fullName bắt buộc; không nhận role từ client |
| Target behavior | Normalize email under the existing identity contract; validate password as 8..128 Unicode code points without trim, case conversion or Unicode normalization; trim fullName before validating 1..120 Unicode code points. Server validation is authoritative and precedes account/outbox mutation. Web/Mobile mirror exact password code-point counting and preserve password input. Create one ACTIVE USER with emailVerified=false; never return or persist plaintext password. |
| Success postcondition | 201; một user ACTIVE role USER, emailVerified=false; có yêu cầu xác minh. |
| Failure guarantee | 409; không có user thứ hai. |
| Interface audit lead | POST /api/user/register |
| Policy IDs | PD-08, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-01-01 / TC-IDN-01-01 | New email, an 8-code-point ASCII password and a nonblank name | đăng ký | 201; một user ACTIVE role USER, emailVerified=false; có yêu cầu xác minh. |
| AC-IDN-01-02 / TC-IDN-01-02 | Email a@example.test đã tồn tại | đăng ký với A@example.test | 409; không có user thứ hai. |
| AC-IDN-01-03 / TC-IDN-01-03 | New email with password below 8 or above 128 Unicode code points, or fullName blank/over 120 code points | đăng ký từng dữ liệu | 400; no user/outbox mutation; supplied ADMIN role is never granted. |
| AC-IDN-01-04 / TC-IDN-01-04 | Password is valid ASCII or multibyte Unicode at exactly 8 code points; fullName has 1 code point after trim | register | 201; exact password is accepted and later verified without transformation. |
| AC-IDN-01-05 / TC-IDN-01-05 | Password contains supplementary Unicode characters and has exactly 8 code points | register then login with the exact string | Registration and login accept the same 8 code points; UTF-16 surrogate pairs count as one code point each. |
| AC-IDN-01-06 / TC-IDN-01-06 | Two passwords differ only by composed versus decomposed Unicode sequence | register/login with each exact sequence | The sequences are not normalized or treated as interchangeable; only the exact registered sequence authenticates. |
| AC-IDN-01-07 / TC-IDN-01-07 | Password has exactly 128 code points, then a separate value has 129 | register each value | 128 is accepted; 129 returns 400 before user or outbox mutation. |


### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-02 — Đăng nhập

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-02 / US-IDN-02 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Tài khoản hợp lệ |
| Input | email,password |
| Target behavior | Normalize email under the existing identity contract. ACTIVE USER/ORGANIZER and ADMIN accounts accrue consecutive failed password attempts under a deterministic serialized account window. At five failures, USER/ORGANIZER lock; an ADMIN locks only if another ACTIVE ADMIN remains. If the target is the final ACTIVE ADMIN, leave status ACTIVE, set a 15-minute password-login throttle, return 429 with Retry-After, issue no new tokens, and do not revoke existing sessions solely due to those failures. During an active throttle, return the remaining Retry-After and do not extend its original expiry. On expiry, atomically clear the throttle and failed-attempt window before a new eligible attempt; successful password login resets the ordinary failure counter. A successful authorized password reset clears failure and throttle state. Serialize automatic lockout under the same PostgreSQL invariant guard as admin role/status changes. Retain source rate limiting and acknowledge targeted denial-of-service risk. |
| Success postcondition | 200; tài khoản ACTIVE nhận access/refresh với role và trạng thái email hiện hành; claim email_verified phản ánh trạng thái thực. |
| Failure guarantee | 401 sai thông tin; 423 tài khoản LOCKED; không cấp token. |
| Interface audit lead | POST /api/user/login |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-02-01 / TC-IDN-02-01 | User ACTIVE đã xác minh, mật khẩu đúng | login | 200 có Bearer access, refresh; exp mặc định 900s; claim email_verified=true. |
| AC-IDN-02-02 / TC-IDN-02-02 | User ACTIVE, mật khẩu sai | login | 401, không có token. |
| AC-IDN-02-03 / TC-IDN-02-03 | ACTIVE non-ADMIN account has five consecutive failed password attempts | login đúng mật khẩu sau đó | 423 LOCKED; no new token; its failure state is serialized and persisted. |
| AC-IDN-02-04 / TC-IDN-02-04 | ACTIVE USER account with valid unverified email and correct password | login | 200 access/refresh; claim email_verified=false; may use allowed recovery/profile/logout actions. |
| AC-IDN-02-05 / TC-IDN-02-05 | ACTIVE ADMIN target and at least one other ACTIVE ADMIN; five consecutive wrong passwords | submit the fifth failed password login | Target becomes LOCKED under the shared ADMIN serialization guard; security event is recorded without credential data; another ACTIVE ADMIN remains. |
| AC-IDN-02-06 / TC-IDN-02-06 | Exactly one ACTIVE ADMIN has reached five consecutive wrong passwords | submit the threshold attempt | Return 429 with Retry-After; ADMIN remains ACTIVE; no token is issued; existing sessions are not revoked solely for the failures. |
| AC-IDN-02-07 / TC-IDN-02-07 | Final ADMIN is within its 15-minute throttle window | submit another password login before expiry | Return 429 with remaining Retry-After; expiry is unchanged; no new token and no session revocation. |
| AC-IDN-02-08 / TC-IDN-02-08 | Final ADMIN throttle expiry is reached at a known server time | submit a password login at/after expiry | Throttle and previous failure window are cleared atomically before evaluation; the next eligible window starts at zero and receives the normal five-attempt threshold. |
| AC-IDN-02-09 / TC-IDN-02-09 | Final ACTIVE ADMIN is throttled and presents a valid authorized password-reset token | complete password reset | 204; throttle and failure state are cleared; existing refresh sessions are revoked as the established reset contract requires; new password login is eligible. |
| AC-IDN-02-10 / TC-IDN-02-10 | Automatic ADMIN lockout races with a role/status mutation under separate database transactions | release both mutations through a barrier | Shared serialization guard preserves at least one ACTIVE ADMIN; conflicting reduction returns 409 and rolls back its user/audit/session effects. |


### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-IDN-03 — Làm mới phiên

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-03 / US-IDN-03 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Refresh token hợp lệ |
| Input | refreshToken |
| Target behavior | Kiểm tra hạn/thu hồi/account ACTIVE; rotate nguyên tử, cấp claim mới, token cũ hết hiệu lực; không giữ token thô trong log. |
| Success postcondition | cặp token mới mang role mới; token cũ không dùng lại. |
| Failure guarantee | 401; không cấp token. |
| Interface audit lead | POST /api/user/refresh |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-03-01 / TC-IDN-03-01 | Refresh hợp lệ, role vừa đổi | refresh | cặp token mới mang role mới; token cũ không dùng lại. |
| AC-IDN-03-02 / TC-IDN-03-02 | Refresh hết hạn hoặc revoked | refresh | 401; không cấp token. |
| AC-IDN-03-03 / TC-IDN-03-03 | Một token dùng đồng thời hai request | refresh qua barrier | tối đa một cặp token mới hợp lệ; token cũ không tái sử dụng. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-04 — Đăng xuất

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-04 / US-IDN-04 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có refresh token |
| Input | refreshToken hiện hành |
| Target behavior | Logout idempotent với refresh token well-formed active/revoked/expired và trả 204, không cấp token. Input thiếu/malformed trả 400. Persistence failure không giả báo server đã revoke. Client xóa session local và phân biệt local logout với server revocation đã xác nhận. Logout thường không cam kết vô hiệu ngay access token đã cấp trước hạn. |
| Success postcondition | 204 cho logout với refresh token well-formed active, revoked hoặc expired. |
| Failure guarantee | 400 với input thiếu/sai cấu trúc; lỗi persistence không được xác nhận thu hồi thành công. |
| Interface audit lead | POST /api/user/logout |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-04-01 / TC-IDN-04-01 | User đăng nhập | logout | 204; client về trạng thái khách, refresh token không dùng được. |
| AC-IDN-04-02 / TC-IDN-04-02 | Refresh đã revoked | gọi refresh | không cấp token; không tạo phiên mới. |
| AC-IDN-04-03 / TC-IDN-04-03 | Refresh token well-formed đã revoked hoặc expired | gọi logout lặp | 204 idempotent; không cấp token; client đã clear local session. |
| AC-IDN-04-04 / TC-IDN-04-04 | Thiếu refreshToken hoặc token sai cấu trúc | logout | 400; không tuyên bố revoke thành công. |
| AC-IDN-04-05 / TC-IDN-04-05 | Kho persistence không xác nhận được việc revoke | logout | không trả kết quả thành công giả; client giữ phân biệt local logout và server revocation chưa xác nhận. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-IDN-05 — Xác minh email

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-05 / US-IDN-05 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có token xác minh hợp lệ |
| Input | token xác minh dùng một lần |
| Target behavior | Kiểm tra token/hash/hạn; đánh dấu email verified; token đã dùng không tái tạo quyền; refresh/login để cập nhật claim. |
| Success postcondition | 204; emailVerified=true; token mới có claim true. |
| Failure guarantee | 400; trạng thái không đổi. |
| Interface audit lead | POST /api/user/email/verify |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-05-01 / TC-IDN-05-01 | User chưa xác minh, token hợp lệ | verify | 204; emailVerified=true; token mới có claim true. |
| AC-IDN-05-02 / TC-IDN-05-02 | Token sai hoặc hết hạn | verify | 400; trạng thái không đổi. |
| AC-IDN-05-03 / TC-IDN-05-03 | Token đã dùng thành công | gửi lại | không cấp quyền mới; user vẫn verified, không tạo token khác. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-06 — Gửi lại email xác minh

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-06 / US-IDN-06 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có JWT |
| Input | JWT; không nhận email người khác |
| Target behavior | Yêu cầu email xác minh theo chủ JWT, tối đa 5 request/60s/IP mặc định nhóm auth; người đã verified không cần gửi lại. |
| Success postcondition | 204; yêu cầu email cho chính user. |
| Failure guarantee | 401; không gửi email. |
| Interface audit lead | POST /api/user/email/verify/resend |
| Policy IDs | PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-06-01 / TC-IDN-06-01 | User chưa verified | resend | 204; yêu cầu email cho chính user. |
| AC-IDN-06-02 / TC-IDN-06-02 | Anonymous | resend | 401; không gửi email. |
| AC-IDN-06-03 / TC-IDN-06-03 | Cùng IP thực hiện lần thứ 6 trong 60s | resend | 429; không tạo yêu cầu gửi mới cho lần bị từ chối. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-07 — Yêu cầu đặt lại mật khẩu

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-07 / US-IDN-07 |
| Actor / outcome | Khách / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Nhập email |
| Input | email |
| Target behavior | Phản hồi 204 cho email hợp lệ tồn tại/không tồn tại; chỉ tài khoản có thật nhận reset token; rate limit; UI thông báo trung tính. |
| Success postcondition | 204; tạo yêu cầu reset một lần cho request hợp lệ. |
| Failure guarantee | 204 cùng kiểu phản hồi; không tạo tài khoản/token. |
| Interface audit lead | POST /api/user/password/forgot |
| Policy IDs | PD-08, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-07-01 / TC-IDN-07-01 | Email tài khoản tồn tại | forgot password | 204; tạo yêu cầu reset một lần cho request hợp lệ. |
| AC-IDN-07-02 / TC-IDN-07-02 | Email hợp lệ không tồn tại | forgot password | 204 cùng kiểu phản hồi; không tạo tài khoản/token. |
| AC-IDN-07-03 / TC-IDN-07-03 | Email sai định dạng | forgot password | 400; lần thứ 6/60s/IP với email hợp lệ trả 429. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-IDN-08 — Đặt lại mật khẩu

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-08 / US-IDN-08 |
| Actor / outcome | Khách / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Token reset hợp lệ |
| Input | token,newPassword 8..128 |
| Target behavior | Reset token một lần. Token hợp lệ và password hợp lệ đổi password, mở khóa, reset failed attempts và revoke toàn bộ refresh một cách nhất quán; trả 204. Token expired/consumed/nonexistent hoặc password sai trả 400. Cạnh tranh consume chỉ một request đổi password; replay không đổi password hoặc revoke session mới. |
| Success postcondition | 204 khi reset hợp lệ; mật khẩu mới đăng nhập được và refresh token cũ bị revoke. |
| Failure guarantee | 400 cho token hết hạn/đã dùng/không tồn tại hoặc mật khẩu mới không hợp lệ; không đổi credential. |
| Interface audit lead | POST /api/user/password/reset |
| Policy IDs | PD-08, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-08-01 / TC-IDN-08-01 | LOCKED user có token hợp lệ | reset password | 204; login password mới thành công; refresh cũ bị từ chối. |
| AC-IDN-08-02 / TC-IDN-08-02 | Reset token đã hết hạn | reset | 400; password và trạng thái không đổi. |
| AC-IDN-08-03 / TC-IDN-08-03 | Reset token đã được consume | reset với password khác | 400; password không đổi lần hai; session hợp lệ được thiết lập sau reset đầu không bị revoke bởi replay. |
| AC-IDN-08-04 / TC-IDN-08-04 | Reset token không tồn tại | reset | 400; credential và trạng thái không đổi. |
| AC-IDN-08-05 / TC-IDN-08-05 | Hai request đồng thời consume cùng reset token hợp lệ | reset qua barrier | đúng một request đổi password và trả 204; request còn lại 400; password/session state nhất quán. |
| AC-IDN-08-06 / TC-IDN-08-06 | Reset token hợp lệ nhưng newPassword ngoài giới hạn | reset | 400; password, token consumption và refresh session state không đổi. |
| AC-IDN-08-07 / TC-IDN-08-07 | User có nhiều refresh token/session đang tồn tại và reset token hợp lệ | reset password | 204; mọi refresh token cũ bị revoke cùng lần đổi password; trạng thái credential/token nhất quán. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-IDN-09 — Xem hồ sơ của mình

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-IDN-09 / US-IDN-09 |
| Actor / outcome | User / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | JWT hợp lệ |
| Input | JWT |
| Target behavior | Đọc hồ sơ theo sub, không theo email client; không trả password/hash/token; không có edit profile trong release. |
| Success postcondition | chỉ hồ sơ A gồm id,email,fullName,roles,status,emailVerified. |
| Failure guarantee | 401; không trả hồ sơ. |
| Interface audit lead | GET /api/user/me |
| Policy IDs | PD-08, PD-09 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [UserApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/identity-service/src/main/java/com/ticketing/identity/application/service/UserApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-09-01 / TC-IDN-09-01 | User A có JWT | GET me | chỉ hồ sơ A gồm id,email,fullName,roles,status,emailVerified. |
| AC-IDN-09-02 / TC-IDN-09-02 | Thiếu JWT hoặc token hết hạn | GET me | 401; không trả hồ sơ. |
| AC-IDN-09-03 / TC-IDN-09-03 | User A thêm email B vào query | GET me | vẫn chỉ A hoặc reject input, không lộ B. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
