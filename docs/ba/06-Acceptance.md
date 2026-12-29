# BA-06 — Acceptance pack (Given / When / Then)

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Mỗi kịch bản có fixture, action và oracle; tất cả NOT_RUN cho tới khi có bằng chứng ghi ở BA-15. Khi nhiều dữ liệu được liệt kê, thực hiện riêng từng case và lưu từng kết quả.

## US-IDN-01 — Đăng ký tài khoản USER

Là Khách, tôi cần đăng ký tài khoản user để đáp ứng BO-07 (xem BRD). Conversation: Chuẩn hóa email; kiểm tra trùng; tạo USER ACTIVE chưa xác minh; gửi yêu cầu email xác minh; không trả password/hash.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-01-01 / TC-IDN-01-01 | New email, an 8-code-point ASCII password and a nonblank name | đăng ký | 201; một user ACTIVE role USER, emailVerified=false; có yêu cầu xác minh. |
| AC-IDN-01-02 / TC-IDN-01-02 | Email a@example.test đã tồn tại | đăng ký với A@example.test | 409; không có user thứ hai. |
| AC-IDN-01-03 / TC-IDN-01-03 | New email with password below 8 or above 128 Unicode code points, or fullName blank/over 120 code points | đăng ký từng dữ liệu | 400; no user/outbox mutation; supplied ADMIN role is never granted. |
| AC-IDN-01-04 / TC-IDN-01-04 | Password is valid ASCII or multibyte Unicode at exactly 8 code points; fullName has 1 code point after trim | register | 201; exact password is accepted and later verified without transformation. |
| AC-IDN-01-05 / TC-IDN-01-05 | Password contains supplementary Unicode characters and has exactly 8 code points | register then login with the exact string | Registration and login accept the same 8 code points; UTF-16 surrogate pairs count as one code point each. |
| AC-IDN-01-06 / TC-IDN-01-06 | Two passwords differ only by composed versus decomposed Unicode sequence | register/login with each exact sequence | The sequences are not normalized or treated as interchangeable; only the exact registered sequence authenticates. |
| AC-IDN-01-07 / TC-IDN-01-07 | Password has exactly 128 code points, then a separate value has 129 | register each value | 128 is accepted; 129 returns 400 before user or outbox mutation. |

## US-IDN-02 — Đăng nhập

Là User, tôi cần đăng nhập để đáp ứng BO-07 (xem BRD). Conversation: Xác thực email chuẩn hóa; tài khoản ACTIVE chưa xác minh vẫn đăng nhập và nhận access/refresh với email_verified=false; tài khoản đã xác minh nhận true. Sai mật khẩu ghi thất bại; 5 sai liên tiếp khóa; thành công reset bộ đếm. Tình trạng ACTIVE/role hiện hành vẫn được kiểm tra.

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
## US-IDN-03 — Làm mới phiên

Là User, tôi cần làm mới phiên để đáp ứng BO-07 (xem BRD). Conversation: Kiểm tra hạn/thu hồi/account ACTIVE; rotate nguyên tử, cấp claim mới, token cũ hết hiệu lực; không giữ token thô trong log.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-03-01 / TC-IDN-03-01 | Refresh hợp lệ, role vừa đổi | refresh | cặp token mới mang role mới; token cũ không dùng lại. |
| AC-IDN-03-02 / TC-IDN-03-02 | Refresh hết hạn hoặc revoked | refresh | 401; không cấp token. |
| AC-IDN-03-03 / TC-IDN-03-03 | Một token dùng đồng thời hai request | refresh qua barrier | tối đa một cặp token mới hợp lệ; token cũ không tái sử dụng. |

## US-IDN-04 — Đăng xuất

Là User, tôi cần đăng xuất để đáp ứng BO-07 (xem BRD). Conversation: Logout idempotent với refresh token well-formed active/revoked/expired và trả 204, không cấp token. Input thiếu/malformed trả 400. Persistence failure không giả báo server đã revoke. Client xóa session local và phân biệt local logout với server revocation đã xác nhận. Logout thường không cam kết vô hiệu ngay access token đã cấp trước hạn.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-04-01 / TC-IDN-04-01 | User đăng nhập | logout | 204; client về trạng thái khách, refresh token không dùng được. |
| AC-IDN-04-02 / TC-IDN-04-02 | Refresh đã revoked | gọi refresh | không cấp token; không tạo phiên mới. |
| AC-IDN-04-03 / TC-IDN-04-03 | Refresh token well-formed đã revoked hoặc expired | gọi logout lặp | 204 idempotent; không cấp token; client đã clear local session. |
| AC-IDN-04-04 / TC-IDN-04-04 | Thiếu refreshToken hoặc token sai cấu trúc | logout | 400; không tuyên bố revoke thành công. |
| AC-IDN-04-05 / TC-IDN-04-05 | Kho persistence không xác nhận được việc revoke | logout | không trả kết quả thành công giả; client giữ phân biệt local logout và server revocation chưa xác nhận. |
## US-IDN-05 — Xác minh email

Là User, tôi cần xác minh email để đáp ứng BO-07 (xem BRD). Conversation: Kiểm tra token/hash/hạn; đánh dấu email verified; token đã dùng không tái tạo quyền; refresh/login để cập nhật claim.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-05-01 / TC-IDN-05-01 | User chưa xác minh, token hợp lệ | verify | 204; emailVerified=true; token mới có claim true. |
| AC-IDN-05-02 / TC-IDN-05-02 | Token sai hoặc hết hạn | verify | 400; trạng thái không đổi. |
| AC-IDN-05-03 / TC-IDN-05-03 | Token đã dùng thành công | gửi lại | không cấp quyền mới; user vẫn verified, không tạo token khác. |

## US-IDN-06 — Gửi lại email xác minh

Là User, tôi cần gửi lại email xác minh để đáp ứng BO-07 (xem BRD). Conversation: Yêu cầu email xác minh theo chủ JWT, tối đa 5 request/60s/IP mặc định nhóm auth; người đã verified không cần gửi lại.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-06-01 / TC-IDN-06-01 | User chưa verified | resend | 204; yêu cầu email cho chính user. |
| AC-IDN-06-02 / TC-IDN-06-02 | Anonymous | resend | 401; không gửi email. |
| AC-IDN-06-03 / TC-IDN-06-03 | Cùng IP thực hiện lần thứ 6 trong 60s | resend | 429; không tạo yêu cầu gửi mới cho lần bị từ chối. |

## US-IDN-07 — Yêu cầu đặt lại mật khẩu

Là Khách, tôi cần yêu cầu đặt lại mật khẩu để đáp ứng BO-07 (xem BRD). Conversation: Phản hồi 204 cho email hợp lệ tồn tại/không tồn tại; chỉ tài khoản có thật nhận reset token; rate limit; UI thông báo trung tính.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-07-01 / TC-IDN-07-01 | Email tài khoản tồn tại | forgot password | 204; tạo yêu cầu reset một lần cho request hợp lệ. |
| AC-IDN-07-02 / TC-IDN-07-02 | Email hợp lệ không tồn tại | forgot password | 204 cùng kiểu phản hồi; không tạo tài khoản/token. |
| AC-IDN-07-03 / TC-IDN-07-03 | Email sai định dạng | forgot password | 400; lần thứ 6/60s/IP với email hợp lệ trả 429. |

## US-IDN-08 — Đặt lại mật khẩu

Là Khách, tôi cần đặt lại mật khẩu để đáp ứng BO-07 (xem BRD). Conversation: Reset token một lần. Token hợp lệ và password hợp lệ đổi password, mở khóa, reset failed attempts và revoke toàn bộ refresh một cách nhất quán; trả 204. Token expired/consumed/nonexistent hoặc password sai trả 400. Cạnh tranh consume chỉ một request đổi password; replay không đổi password hoặc revoke session mới.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-08-01 / TC-IDN-08-01 | LOCKED user có token hợp lệ | reset password | 204; login password mới thành công; refresh cũ bị từ chối. |
| AC-IDN-08-02 / TC-IDN-08-02 | Reset token đã hết hạn | reset | 400; password và trạng thái không đổi. |
| AC-IDN-08-03 / TC-IDN-08-03 | Reset token đã được consume | reset với password khác | 400; password không đổi lần hai; session hợp lệ được thiết lập sau reset đầu không bị revoke bởi replay. |
| AC-IDN-08-04 / TC-IDN-08-04 | Reset token không tồn tại | reset | 400; credential và trạng thái không đổi. |
| AC-IDN-08-05 / TC-IDN-08-05 | Hai request đồng thời consume cùng reset token hợp lệ | reset qua barrier | đúng một request đổi password và trả 204; request còn lại 400; password/session state nhất quán. |
| AC-IDN-08-06 / TC-IDN-08-06 | Reset token hợp lệ nhưng newPassword ngoài giới hạn | reset | 400; password, token consumption và refresh session state không đổi. |
| AC-IDN-08-07 / TC-IDN-08-07 | User có nhiều refresh token/session đang tồn tại và reset token hợp lệ | reset password | 204; mọi refresh token cũ bị revoke cùng lần đổi password; trạng thái credential/token nhất quán. |
## US-IDN-09 — Xem hồ sơ của mình

Là User, tôi cần xem hồ sơ của mình để đáp ứng BO-07 (xem BRD). Conversation: Đọc hồ sơ theo sub, không theo email client; không trả password/hash/token; không có edit profile trong release.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-09-01 / TC-IDN-09-01 | User A có JWT | GET me | chỉ hồ sơ A gồm id,email,fullName,roles,status,emailVerified. |
| AC-IDN-09-02 / TC-IDN-09-02 | Thiếu JWT hoặc token hết hạn | GET me | 401; không trả hồ sơ. |
| AC-IDN-09-03 / TC-IDN-09-03 | User A thêm email B vào query | GET me | vẫn chỉ A hoặc reject input, không lộ B. |

## US-IDN-10 — Tra cứu người dùng

Là ADMIN, tôi cần tra cứu người dùng để đáp ứng BO-07 (xem BRD). Conversation: ADMIN đọc danh sách/chi tiết; mặc định page0,size20,max100; không trả credential; quản trị phải có role hiện hành.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-10-01 / TC-IDN-10-01 | ADMIN ACTIVE, có 21 users | list page0 size20 rồi page1 | 20 và 1, không trùng; detail đúng ID. |
| AC-IDN-10-02 / TC-IDN-10-02 | USER hoặc ORGANIZER | list/detail admin | 403; không lộ dữ liệu. |
| AC-IDN-10-03 / TC-IDN-10-03 | ADMIN yêu cầu detail với ID không đúng định dạng UUID | detail | 400; không tạo user. |
| AC-IDN-10-04 / TC-IDN-10-04 | ADMIN yêu cầu detail với UUID hợp lệ nhưng không tồn tại | detail | 404; không tạo user. |

## US-IDN-11 — Thay đổi role

Là ADMIN, tôi cần thay đổi role để đáp ứng BO-07 (xem BRD). Conversation: Thay role có audit actor/target/before/after; không loại role ADMIN khỏi ADMIN ACTIVE cuối; thay đổi role có hiệu lực cho authorization hiện hành, không chỉ claim JWT; tác vụ quản trị mới bằng JWT cũ sau revoke bị 403. Cạnh tranh cập nhật không thể để lại zero ACTIVE ADMIN.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-11-01 / TC-IDN-11-01 | ADMIN cấp ORGANIZER cho B | update và B refresh | roles mới có ORGANIZER; B được tạo event. |
| AC-IDN-11-02 / TC-IDN-11-02 | USER không có role ADMIN tự cấp ADMIN cho mình | PATCH roles | 403; không thay role. |
| AC-IDN-11-03 / TC-IDN-11-03 | Đây là ADMIN ACTIVE cuối cùng | gỡ role ADMIN | 409; role và audit state không đổi. |
| AC-IDN-11-04 / TC-IDN-11-04 | B giữ JWT phát hành trước khi ADMIN thu role | B gọi thao tác quản trị mới | 403; không đọc dữ liệu hạn chế hoặc ghi thay đổi quản trị. |
| AC-IDN-11-05 / TC-IDN-11-05 | Các cập nhật role/status ADMIN đồng thời có thể làm mất ADMIN cuối | chạy đồng thời qua barrier | mọi thao tác được tuần tự hóa/kiểm soát để luôn còn ít nhất một ADMIN ACTIVE; thao tác xung đột bị từ chối 409. |
| AC-IDN-11-06 / TC-IDN-11-06 | ADMIN gửi một role không tồn tại | PATCH roles | 400; không thay role. |
## US-IDN-12 — Khóa hoặc mở khóa tài khoản

Là ADMIN, tôi cần khóa hoặc mở khóa tài khoản để đáp ứng BO-07 (xem BRD). Conversation: ADMIN khóa/mở; audit; khóa thu hồi refresh và chặn protected writes cùng restricted personal/admin reads bằng access token đã phát hành trước đó; không xóa dữ liệu/vé. Không thể khóa ADMIN ACTIVE cuối. Cạnh tranh thay đổi role/status vẫn bảo toàn ít nhất một ADMIN ACTIVE.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-IDN-12-01 / TC-IDN-12-01 | ADMIN khóa B ACTIVE rồi mở | PATCH hai lần | LOCKED chặn login/refresh; ACTIVE cho login hợp lệ. |
| AC-IDN-12-02 / TC-IDN-12-02 | ORGANIZER khóa người khác | PATCH | 403; không đổi trạng thái. |
| AC-IDN-12-03 / TC-IDN-12-03 | B giữ access token phát hành trước khi tài khoản bị khóa | đọc restricted personal/admin data hoặc thực hiện protected write | 403; không có dữ liệu hạn chế hoặc mutation. |
| AC-IDN-12-04 / TC-IDN-12-04 | Tài khoản mục tiêu là ADMIN ACTIVE cuối | khóa tài khoản | 409; tài khoản vẫn ACTIVE. |
| AC-IDN-12-05 / TC-IDN-12-05 | Các thao tác lock/role đồng thời có thể làm mất ADMIN ACTIVE cuối | chạy song song qua barrier | ít nhất một ADMIN vẫn ACTIVE; thao tác xung đột bị từ chối 409. |
## US-PAY-09 — Tra cứu payment

Là ADMIN, tôi cần tra cứu payment để đáp ứng BO-06 (xem BRD). Conversation: ADMIN hiện hành có thể tra cứu payment mọi provider ở chế độ read-only, gồm unresolved risk/alert/REFUND_REQUIRED và lịch sử disposition/evidence đã ghi; không gọi VNPay chỉ để lookup và không tự ghi nhận settlement. Các action resolution có quyền riêng và lưu audit theo PAY-07/PAY-10.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-09-01 / TC-PAY-09-01 | ADMIN có ID payment FREE/MOCK/VNPAY | lookup | trả record đúng, không đổi state. |
| AC-PAY-09-02 / TC-PAY-09-02 | ORGANIZER hoặc USER | lookup | 403; không lộ payment. |
| AC-PAY-09-03 / TC-PAY-09-03 | ADMIN gửi ID payment không đúng định dạng UUID | lookup | 400; không gọi provider. |
| AC-PAY-09-04 / TC-PAY-09-04 | ADMIN gửi UUID hợp lệ nhưng không có payment | lookup | 404; không gọi provider. |
## US-EVT-01 — Tạo sự kiện

Là Organizer/Admin, tôi cần tạo sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Owner lấy từ JWT; startsAt>now, endsAt>startsAt; UI mặc định DRAFT, API giữ mặc định PUBLISHED nếu không truyền status theo contract cũ; chỉ DRAFT/PUBLISHED khi tạo; validate lịch và ảnh.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-01-01 / TC-EVT-01-01 | Organizer A nhập dữ liệu hợp lệ status DRAFT | tạo | 201; owner=A; công chúng không xem được. |
| AC-EVT-01-02 / TC-EVT-01-02 | startsAt ở quá khứ hoặc endsAt<=startsAt | tạo | 400; không tạo event. |
| AC-EVT-01-03 / TC-EVT-01-03 | USER thường gửi ownerEmail hoặc role giả | tạo event | 403; không tạo event. |
| AC-EVT-01-04 / TC-EVT-01-04 | Organizer gửi ownerEmail của người khác | tạo event | Ownership lấy từ danh tính đã xác thực, không đổi theo ownerEmail trong request. |

## US-EVT-02 — Xuất bản sự kiện nháp

Là Organizer/Admin, tôi cần xuất bản sự kiện nháp để đáp ứng BO-05 (xem BRD). Conversation: Chỉ owner/Admin; từ DRAFT chưa kết thúc sang PUBLISHED; có thể công bố chưa có loại vé (hiển thị chưa có vé); không tự tạo vé.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-02-01 / TC-EVT-02-01 | DRAFT của A, endsAt tương lai | A publish | PUBLISHED; có trong public list và detail. |
| AC-EVT-02-02 / TC-EVT-02-02 | Organizer B biết eventId A | publish | 404; trạng thái không đổi. |
| AC-EVT-02-03 / TC-EVT-02-03 | CANCELLED hoặc COMPLETED | publish | 409; không mở bán lại. |

## US-EVT-03 — Hủy sự kiện nháp hoặc đã công bố

Là Organizer/Admin, tôi cần hủy sự kiện nháp hoặc đã công bố để đáp ứng BO-05 (xem BRD). Conversation: DRAFT/PUBLISHED → CANCELLED; ghi lý do và thời điểm; không reopen; khởi tạo nghĩa vụ xử lý FR-EVT-10, notification FR-NTF-02.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-03-01 / TC-EVT-03-01 | DRAFT và PUBLISHED chưa kết thúc của A | A hủy từng event | CANCELLED; không còn mua mới, event ẩn công khai. |
| AC-EVT-03-02 / TC-EVT-03-02 | B hủy event A | PATCH | 404; không đổi state. |
| AC-EVT-03-03 / TC-EVT-03-03 | Event đã CANCELLED | hủy lại | Retry không sinh nghĩa vụ trùng và không đánh dấu REFUNDED hàng loạt. |
| AC-EVT-03-04 / TC-EVT-03-04 | Event đã CANCELLED | publish | 409; không mở bán lại. |

## US-EVT-04 — Tìm và xem sự kiện công khai

Là Khách, tôi cần tìm và xem sự kiện công khai để đáp ứng BO-05 (xem BRD). Conversation: Public chỉ PUBLISHED chưa kết thúc, kể cả chưa mở bán; search tên/venue không phân biệt hoa thường, ký tự wildcard literal; lọc trước phân trang, stable sort; detail nháp/hủy chỉ manager.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-04-01 / TC-EVT-04-01 | Có 25 event công khai match, 5 nháp | search và page0/1 size20 | 20+5, không trùng, không nháp; detail chỉ event đủ quyền. |
| AC-EVT-04-02 / TC-EVT-04-02 | Guest biết UUID DRAFT/CANCELLED | GET detail | 404; không lộ owner/PII. |
| AC-EVT-04-03 / TC-EVT-04-03 | Event PUBLISHED endsAt=now | list/detail | không công khai; UI đã đóng, không thể reserve. |

## US-EVT-05 — Xem danh sách sự kiện quản lý

Là Organizer/Admin, tôi cần xem danh sách sự kiện quản lý để đáp ứng BO-07 (xem BRD). Conversation: Organizer chỉ event của mình kể cả nháp/hủy; ADMIN tất cả; lọc/sort có phân trang; không lộ dữ liệu bên khác.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-05-01 / TC-EVT-05-01 | A và B mỗi người 2 event | A mở quản lý | chỉ 2 event A. |
| AC-EVT-05-02 / TC-EVT-05-02 | USER thường | manage events | 403; không trả danh sách. |
| AC-EVT-05-03 / TC-EVT-05-03 | ADMIN ACTIVE cùng Organizer A và Organizer B; mỗi Organizer có event riêng | ADMIN list quản lý, sau đó Organizer A gọi resource quản lý event của B | ADMIN thấy cả hai event; request của Organizer A tới event B trả 404. |
## US-EVT-06 — Chỉnh sửa sự kiện

Là Organizer/Admin, tôi cần chỉnh sửa sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Owner/Admin, PATCH chỉ trường gửi; không đổi owner; event chưa hủy/kết thúc; after first reservation/ticket không đổi starts/ends; lịch giữ nếu không gửi; validate toàn bộ resulting state.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-06-01 / TC-EVT-06-01 | A sửa tên event có lịch bán | PATCH name | tên mới, lịch/owner/ticket data giữ nguyên. |
| AC-EVT-06-02 / TC-EVT-06-02 | Organizer B sửa event của Organizer A | PATCH | 404; không sửa. |
| AC-EVT-06-03 / TC-EVT-06-03 | Event đã có reservation | sửa startsAt/endsAt | 409; name/description vẫn sửa được khi event chưa hủy/kết thúc. |
| AC-EVT-06-04 / TC-EVT-06-04 | Chủ event gửi endsAt<=startsAt | PATCH | 400; không sửa. |

## US-EVT-07 — Lịch mở bán

Là Organizer/Admin, tôi cần lịch mở bán để đáp ứng BO-01 (xem BRD). Conversation: Cả hai mốc hoặc explicit clear; starts<ends<=event.ends; không gửi giữ nguyên; clear không kết hợp set; reserve server [start,end), hold cũ giữ TTL khi đổi lịch.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-07-01 / TC-EVT-07-01 | Lịch từ10:00 đến12:00, event end15:00 | save và reserve lúc10:00 | lịch lưu, reserve được nếu đủ điều kiện. |
| AC-EVT-07-02 / TC-EVT-07-02 | Chỉ một mốc hoặc close<=open hoặc sau event end | save | 400; lịch cũ giữ nguyên. |
| AC-EVT-07-03 / TC-EVT-07-03 | Lịch mở bán [10:00,12:00) và giờ server là 09:59 | reserve | 409; không giữ chỗ. |
| AC-EVT-07-04 / TC-EVT-07-04 | Lịch mở bán [10:00,12:00) và giờ server đúng 10:00 | reserve | Được giữ chỗ nếu các điều kiện khác đạt. |
| AC-EVT-07-05 / TC-EVT-07-05 | Lịch mở bán [10:00,12:00) và giờ server đúng 12:00 | reserve | 409; không giữ chỗ. |
| AC-EVT-07-06 / TC-EVT-07-06 | Đã có hold còn TTL, organizer sửa lịch mở bán sau đó | thanh toán hold | Hold cũ tiếp tục thanh toán được trong TTL. |

## US-EVT-08 — Danh mục và lọc sự kiện

Là Organizer/Admin, Guest, tôi cần danh mục và lọc sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Chọn enum, mặc định OTHER; lọc public toàn tập trước paging, giữ filter khi đổi trang, reset page0 khi filter đổi; manage scope vẫn áp dụng.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-08-01 / TC-EVT-08-01 | 25 event MUSIC phân bố nhiều trang, có SPORTS | lọc MUSIC size20 | 20+5 đúng category. |
| AC-EVT-08-02 / TC-EVT-08-02 | category=UNKNOWN | create/filter | 400; không ghi event. |
| AC-EVT-08-03 / TC-EVT-08-03 | UI đang page2 đổi filter có1 result | filter | reset page0, hiện1 kết quả; không chỉ lọc client trang cũ. |

## US-EVT-09 — Ảnh bìa sự kiện

Là Organizer/Admin, tôi cần ảnh bìa sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Upload có role; validate actual file signature/dimensions/size; return URL, không thực thi file; form preview local, chỉ attach khi save; failed upload giữ form; server không fetch URL tùy ý.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-09-01 / TC-EVT-09-01 | Organizer chọn PNG 1MiB hợp lệ | upload rồi save event | ảnh hiển thị, URL trả và persisted. |
| AC-EVT-09-02 / TC-EVT-09-02 | File mang đuôi .png nhưng nội dung là executable | upload | 400; không gắn banner. |
| AC-EVT-09-03 / TC-EVT-09-03 | USER không có quyền quản lý event | upload banner | 403; không đổi banner. |
| AC-EVT-09-04 / TC-EVT-09-04 | File ảnh lớn hơn 5MiB 1 byte | upload | 413; không gắn banner. |
| AC-EVT-09-05 / TC-EVT-09-05 | Ảnh có số điểm ảnh lớn hơn 20 triệu | upload | 400; không gắn banner. |
| AC-EVT-09-06 / TC-EVT-09-06 | Organizer lưu bannerUrl dạng javascript: | submit | 400; không đổi banner; dữ liệu trên form còn nguyên. |

## US-EVT-10 — Xử lý nghĩa vụ sau hủy sự kiện

Là Hệ thống/Admin, tôi cần xử lý nghĩa vụ sau hủy sự kiện để đáp ứng BO-02 (xem BRD). Conversation: Durable classification: unprotected hold cancel/release; pending reconcile; verified collection mark refund required; issued remain issued financially but check-in blocked; no new payments/guests/offers; admin can locate by reservation/payment; no external refund automatic.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-10-01 / TC-EVT-10-01 | Event có hold unpaid, pending và issued paid | cancel/process | unpaid released, pending protected, issued không tự REFUNDED; cổng reject event; admin thấy nghĩa vụ. |
| AC-EVT-10-02 / TC-EVT-10-02 | Cancellation job thất bại giữa batch | retry | không mất obligation hoặc double release/refund; pending giữ an toàn. |
| AC-EVT-10-03 / TC-EVT-10-03 | IPN success đồng thời cancellation | barrier | không cấp quyền mới sau cancel; khoản thu phải được track REFUND_REQUIRED/obligation, không tự hoàn. |

## US-TYP-01 — Tạo loại vé

Là Organizer/Admin, tôi cần tạo loại vé để đáp ứng BO-01 (xem BRD). Conversation: Owner/Admin tạo loại vé với các giới hạn integer đã định. Giá và phân bổ bundle dùng integer monetary units; discounted total được chia cho physical ticket theo stable order, base=floor(T/N), remainder=T mod N, vé đầu remainder nhận base+1. Không floating-point; tổng ticket allocations bằng discounted total.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TYP-01-01 / TC-TYP-01-01 | Event hợp lệ, quota10,price5000000, entries2,bundle2 | tạo | 201; issued/reserved=0, remaining10. |
| AC-TYP-01-02 / TC-TYP-01-02 | quota0 hoặc maxEntries51 hoặc bundle21 hoặc window đảo | tạo riêng | 400; không tạo type. |
| AC-TYP-01-03 / TC-TYP-01-03 | Organizer B tạo type cho A | POST | 404; không tạo dữ liệu. |
## US-TYP-02 — Xem loại vé và báo giá

Là Khách, tôi cần xem loại vé và báo giá để đáp ứng BO-01 (xem BRD). Conversation: List type theo quyền visibility; quote cùng thuật toán pricing với reserve nhưng không chốt giá/quota; trả unitPrice,ticketCount,gross,discount,total; không trả QR.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TYP-02-01 / TC-TYP-02-01 | Type bundle2, giá10001 cents, quantity2 | quote | ticketCount4, gross20002; quota và coupon count không đổi. |
| AC-TYP-02-02 / TC-TYP-02-02 | Coupon đã hết hạn | quote | 400; không tiêu quota. |
| AC-TYP-02-03 / TC-TYP-02-03 | Giá/coupon đổi giữa quote và reserve | reserve sau đó | giá được tính lại theo chính sách tại reserve; UI hiển thị tổng mới trước thanh toán. |
| AC-TYP-02-04 / TC-TYP-02-04 | quantity=0 | quote | 400; không tiêu quota. |

## US-RES-01 — Đặt chỗ vé

Là Buyer, tôi cần đặt chỗ vé để đáp ứng BO-01 (xem BRD). Conversation: Áp dụng precedence cho request có cấu trúc hợp lệ: JWT 401; account không ACTIVE/authorized 403; email chưa verified 403; resource missing/out-of-scope 404; event ngoài sales state/window 409; account cap 429; thiếu quota vật lý 409; waitlist priority conflict 409; coupon sai 400. Transport validation và rate limit riêng. Request bị từ chối không mutation. Owner luôn là authenticated subject; ownerEmail từ client bị bỏ qua.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RES-01-01 / TC-RES-01-01 | Quota5, bundle2, buyer verified, quantity2 | reserve | 201; 4 vé RESERVED, remaining1, giá snapshot; expiresAt=now+10min. |
| AC-RES-01-02 / TC-RES-01-02 | Buyer ACTIVE chưa xác minh; event cũng ngoài sales window | reserve | 403 theo precedence; không tạo reservation/ticket/redemption và không mutation inventory. |
| AC-RES-01-03 / TC-RES-01-03 | Buyer eligible nhưng physical quota không đủ | reserve | 409; inventory và reservation không đổi. |
| AC-RES-01-04 / TC-RES-01-04 | Request hợp lệ về cấu trúc nhưng thiếu hoặc JWT không hợp lệ | reserve | 401 trước khi kiểm tra business state; không mutation. |
| AC-RES-01-05 / TC-RES-01-05 | JWT hợp lệ nhưng account hiện không ACTIVE/authorized | reserve | 403 trước email/event checks; không mutation. |
| AC-RES-01-06 / TC-RES-01-06 | Buyer verified; event resource không tồn tại hoặc ngoài visibility/ownership scope | reserve | 404; không mutation. |
| AC-RES-01-07 / TC-RES-01-07 | Buyer eligible; active reservation cap đã đạt | reserve | 429 trước quota check; không mutation. |
| AC-RES-01-08 / TC-RES-01-08 | Buyer eligible; physical ticket quota thiếu | reserve | 409; inventory và reservation không đổi. |
| AC-RES-01-09 / TC-RES-01-09 | Buyer eligible; waitlist priority đang có quyền ưu tiên quota | reserve | 409; inventory và waitlist state không đổi. |
| AC-RES-01-10 / TC-RES-01-10 | Buyer eligible; coupon invalid | reserve | 400; redemption, inventory và reservation không đổi. |
| AC-RES-01-11 / TC-RES-01-11 | Request eligible; body có ownerEmail khác email của authenticated buyer | reserve | 201 nếu các điều kiện khác đạt; owner lấy từ authenticated identity, không lấy ownerEmail. |
| AC-RES-01-12 / TC-RES-01-12 | Buyer ACTIVE đã xác minh; event đang ngoài sales window | reserve | 409; không đổi quota. |
## US-RES-02 — Bảo vệ quota khi đặt đồng thời

Là Buyer, tôi cần bảo vệ quota khi đặt đồng thời để đáp ứng BO-01 (xem BRD). Conversation: Bảo vệ issued+reserved<=quota ở persistence; request thất bại rollback toàn bộ, không dựa vào check UI; không dùng cache làm quyết định cuối.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RES-02-01 / TC-RES-02-01 | Quota còn1, hai buyer khác nhau | reserve 1 cùng barrier | đúng một 201, một 409; remaining0. |
| AC-RES-02-02 / TC-RES-02-02 | Quota0 | reserve | 409; không có vé mới. |
| AC-RES-02-03 / TC-RES-02-03 | 60 task tranh 10 vé, mỗi task 1 và buyer đủ cap | chạy đồng thời | tối đa 10 success, tổng counters không vượt quota, không 5xx ngoài lỗi có chủ đích. |

## US-RES-03 — Hủy giữ chỗ hết hạn

Là Hệ thống, tôi cần hủy giữ chỗ hết hạn để đáp ứng BO-01 (xem BRD). Conversation: Tại expiresAt trở đi, nếu không có payment bảo vệ thì CANCELLED và release đúng một lần. PENDING, COMPLETED hoặc provider-uncertain payment giữ hold; provider uncertainty không tự giải phóng hold. Job retry an toàn; waitlist chỉ được xét sau eligible release.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RES-03-01 / TC-RES-03-01 | Hold 1 không payment, expiresAt=now | chạy expiry | CANCELLED; reserved giảm1, coupon trả nếu có. |
| AC-RES-03-02 / TC-RES-03-02 | Hold quá hạn có PENDING/COMPLETED | chạy expiry | không giải phóng hoặc hủy chỉ vì TTL. |
| AC-RES-03-03 / TC-RES-03-03 | Job chạy 2 lần cùng hold | expiry | release quota/coupon đúng một lần; không negative count. |
| AC-RES-03-04 / TC-RES-03-04 | Payment result unresolved/provider timeout tại reservation expiry | expiry job | hold vẫn được bảo vệ; không cancel/release quota/coupon cho tới khi có verified eligible terminal result. |
## US-RES-04 — Giới hạn giữ chỗ

Là Buyer, tôi cần giới hạn giữ chỗ để đáp ứng BO-01 (xem BRD). Conversation: Cap mặc định 10 toàn tài khoản, bao gồm offer và hold chưa release; kiểm tra đồng thời giữa các type; rate limit 10/60s/IP; trả 429 kèm thông báo phù hợp.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RES-04-01 / TC-RES-04-01 | Owner có9 hold, reserve1 còn quota | gửi | 201; tổng10. |
| AC-RES-04-02 / TC-RES-04-02 | Owner có10 hold, reserve1 | gửi | 429; không tăng count. |
| AC-RES-04-03 / TC-RES-04-03 | Owner có9, 2 request đồng thời mỗi type1 | gửi qua barrier | tối đa một thành công; tổng<=10; lần 11/IP/60s cũng 429. |

## US-RES-05 — Người mua hủy giữ chỗ

Là Buyer, tôi cần người mua hủy giữ chỗ để đáp ứng BO-01 (xem BRD). Conversation: Authenticated ACTIVE owner may cancel an existing eligible hold without email verification; cancellation is only allowed when no payment exists or a verified FAILED payment exists. Atomically resolve against concurrent payment creation, release quota/coupon once and mark tickets CANCELLED.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RES-05-01 / TC-RES-05-01 | Hold RESERVED chưa pay, coupon used | cancel | CANCELLED, quota/coupon release đúng1. |
| AC-RES-05-02 / TC-RES-05-02 | Hold đang PENDING hoặc COMPLETED, người gọi là owner | cancel | 409; không giải phóng. |
| AC-RES-05-03 / TC-RES-05-03 | Create payment và cancel cùng hold | barrier | nếu payment thắng giữ hold; nếu cancel thắng không tạo payment; không mất tiền/quota. |
| AC-RES-05-04 / TC-RES-05-04 | Owner ACTIVE chưa verified có hold eligible chưa có payment | cancel hold | CANCELLED; release quota/coupon exactly once; email verification does not block resolving this eligible existing hold. |
| AC-RES-05-05 / TC-RES-05-05 | Người gọi không phải owner của hold | cancel | 404; không giải phóng và không lộ hold. |
## US-PAY-01 — Tạo payment request

Là Buyer, tôi cần tạo payment request để đáp ứng BO-02 (xem BRD). Conversation: Tạo payment mới yêu cầu owner ACTIVE và email verified; replay/tra cứu nghĩa vụ payment đã tồn tại không bị chặn chỉ vì chưa verified. Không tạo charge mới ngoài eligible hold/event. Tính amount từ snapshot server.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-01-01 / TC-PAY-01-01 | Hold tổng5000000, VNPay mode | create | 201 PENDING, amount đúng snapshot, txnRef/paymentUrl, vé chưa QR. |
| AC-PAY-01-02 / TC-PAY-01-02 | Buyer B gửi reservation của Buyer A | create payment | 404; không charge. |
| AC-PAY-01-03 / TC-PAY-01-03 | Client gửi amountCents=1; reservation total5000000 | create | amount vẫn5000000; forceOutcome trong VNPay/ngoài demo 400. |
| AC-PAY-01-04 / TC-PAY-01-04 | Owner ACTIVE chưa xác minh yêu cầu tạo payment mới cho hold chưa có payment | create payment | 403; không tạo payment/charge. |
| AC-PAY-01-05 / TC-PAY-01-05 | Owner ACTIVE chưa xác minh có payment/obligation đã tồn tại cần truy vấn hoặc giải quyết | truy vấn/tiếp tục resolution hiện hữu | không từ chối chỉ vì email chưa verified; áp dụng authorization, ownership và payment state hiện hành; không tạo charge mới. |
| AC-PAY-01-06 / TC-PAY-01-06 | Owner gửi reservation đã hết hạn giữ | create payment | 409; không charge. |
## US-PAY-02 — Lặp yêu cầu thanh toán

Là Buyer, tôi cần lặp yêu cầu thanh toán để đáp ứng BO-02 (xem BRD). Conversation: Owner ACTIVE may replay/read a payment already associated with the reservation without email verification; return the same payment state/link when applicable and never create a second charge. Creating a new payment remains subject to FR-PAY-01 verification and eligibility rules.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-02-01 / TC-PAY-02-01 | Payment đã tồn tại cho A | A create lại | cùng paymentRequestId/amount/txnRef; không tạo charge mới. |
| AC-PAY-02-02 / TC-PAY-02-02 | B biết reservation A có payment | create replay | 404; không lộ payment. |
| AC-PAY-02-03 / TC-PAY-02-03 | Hai request cùng reservation mới | gửi đồng thời | một payment row và một giao dịch logic; không nhân đôi event settlement. |
| AC-PAY-02-04 / TC-PAY-02-04 | Owner ACTIVE chưa verified có payment request hiện hữu trên reservation | retry/replay payment request | trả cùng payment state/link hiện hữu; không tạo charge mới và không từ chối chỉ vì chưa verified. |
## US-PAY-03 — Xem trạng thái payment

Là Buyer, tôi cần xem trạng thái payment để đáp ứng BO-02 (xem BRD). Conversation: Owner có account ACTIVE được đọc trạng thái payment/issuance/obligation hiện có theo ownership; email verification không chặn xem hoặc resolution của nghĩa vụ đã tồn tại. Không tạo payment/charge mới bằng thao tác tra cứu; ADMIN xem dữ liệu theo current authority.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-03-01 / TC-PAY-03-01 | A có MOCK hoặc VNPay payment đã lưu | GET trạng thái | trả đúng payment của A, không thay đổi tiền/state. |
| AC-PAY-03-02 / TC-PAY-03-02 | B đọc reservation A | GET | 404; không lộ dữ liệu. |
| AC-PAY-03-03 / TC-PAY-03-03 | Payment COMPLETED nhưng vé chưa ISSUED | mở checkout/result | hiển thị đã trả, đang phát hành; không có nút trả lại lần hai. |
| AC-PAY-03-04 / TC-PAY-03-04 | Owner ACTIVE chưa xác minh có payment/issuance obligation hiện hữu | GET trạng thái | trả đúng trạng thái sở hữu gồm pending/refund-required; không tạo charge mới và không từ chối chỉ do email chưa verified. |
## US-PAY-04 — Xác nhận IPN

Là VNPay, tôi cần xác nhận ipn để đáp ứng BO-02 (xem BRD). Conversation: Xác thực chữ ký, txnRef, amount; chỉ success khi cả responseCode và transactionStatus=00; settlement có durable transaction/outbox; business RspCode 00/01/02/04/97; persistence lỗi non-2xx, không báo success; duplicate không nhân event.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-04-01 / TC-PAY-04-01 | PENDING và IPN hợp lệ amount đúng, hai code00 | callback | 200 RspCode00; COMPLETED, một settlement event. |
| AC-PAY-04-02 / TC-PAY-04-02 | IPN có chữ ký sai | callback | RspCode 97; không đổi payment hoặc vé. |
| AC-PAY-04-03 / TC-PAY-04-03 | IPN hợp lệ nhưng DB/outbox ghi lỗi | callback | non-2xx; rollback; retry sau phục hồi xử lý đúng một lần logic. |
| AC-PAY-04-04 / TC-PAY-04-04 | IPN đúng chữ ký nhưng sai amount | callback | RspCode 04; không đổi payment hoặc vé. |

## US-PAY-05 — Đồng bộ kết quả từ VNPay

Là Buyer, tôi cần đồng bộ kết quả từ vnpay để đáp ứng BO-02 (xem BRD). Conversation: Owner yêu cầu server querydr; chỉ kết quả provider verified đổi state; transient transport/5xx tối đa 3 attempts, budget query 1.2s theo VT-048; không retry lỗi 4xx/business/signature/refund; persistence lỗi propagate.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-05-01 / TC-PAY-05-01 | PENDING, fake provider verified success sau 1 HTTP503 | sync | COMPLETED; 2 query, một event. |
| AC-PAY-05-02 / TC-PAY-05-02 | Query timeout hết budget hoặc signature sai | sync | không phát hành; giữ trạng thái chưa xác định, không coi success. |
| AC-PAY-05-03 / TC-PAY-05-03 | IPN và sync cùng verified success | chạy đồng thời | một transition/event; persistence failure không báo thành công. |

## US-PAY-06 — Đối soát payment pending

Là Hệ thống, tôi cần đối soát payment pending để đáp ứng BO-02 (xem BRD). Conversation: Đối soát eligible pending payment mỗi 60s. Trạng thái unresolved sau 5 phút tạo durable operational alert. Hold được bảo vệ khi collection chưa rõ. Sau expiry, tiếp tục kiểm tra late collection mỗi chu kỳ đối soát 60s trong 30 phút đầu; sau đó khoảng mỗi 60 phút đến 24h cho VNPay risk record chưa rõ. Sau 24h giữ trong ADMIN queue. Verified late callback xử lý mọi thời điểm. Không tự kết luận FAILED/REFUNDED do timeout/SLA. Provider querying capability phải được xác minh khi design/sandbox; không giả định. Alert được ADMIN acknowledge ≤24h; obligation cần resolution action ≤48h từ lúc xác định.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-06-01 / TC-PAY-06-01 | PENDING 91s provider verified success | job | COMPLETED, phát hành theo TKT-01. |
| AC-PAY-06-02 / TC-PAY-06-02 | Provider timeout/malformed/không xác minh | job | PENDING, hold không release chỉ vì timeout. |
| AC-PAY-06-03 / TC-PAY-06-03 | PENDING có xác nhận không thu tiền hoặc terminal failure | job | FAILED và cancel hold; nếu sau đó thu tiền verified chuyển PAY-10. |
| AC-PAY-06-04 / TC-PAY-06-04 | Giao dịch vẫn unresolved 5 phút | reconciliation | tạo durable operational alert; payment/hold không bị đánh dấu FAILED hoặc giải phóng vì timeout. |
| AC-PAY-06-05 / TC-PAY-06-05 | Expired VNPay risk record unresolved sau phút thứ 30 và trước 24h | scheduler follow-up | thực hiện bounded query khoảng mỗi 60 phút nếu provider interface hỗ trợ; nếu không, giữ trạng thái/alert và không bịa kết quả. |
| AC-PAY-06-06 / TC-PAY-06-06 | Risk record unresolved sau 24h | scheduled follow-up | giữ unresolved trong ADMIN follow-up queue; không tự đóng record. |
| AC-PAY-06-07 / TC-PAY-06-07 | Provider gửi late callback đã xác minh sau 30 phút hoặc sau 24h | process callback | xử lý idempotent theo trạng thái thực; nếu collection không thể fulfillment thì tạo đúng một REFUND_REQUIRED obligation. |
## US-PAY-08 — Xử lý đơn miễn phí

Là Hệ thống, tôi cần xử lý đơn miễn phí để đáp ứng BO-02 (xem BRD). Conversation: Đơn FREE không gọi provider ngoài; COMPLETED và payment-completed như luồng chung; giữ ownership/idempotency.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-08-01 / TC-PAY-08-01 | Coupon100%, hold hợp lệ | create | FREE COMPLETED, amount0, phát hành đúng vé. |
| AC-PAY-08-02 / TC-PAY-08-02 | Total dương | create | không dùng FREE; đúng provider cấu hình. |
| AC-PAY-08-03 / TC-PAY-08-03 | Gọi FREE hai lần cùng reservation | create | một payment và không thêm vé/outbox logic trùng. |

## US-PAY-10 — Thu tiền đến muộn và nghĩa vụ hoàn tiền

Là Hệ thống/Admin, tôi cần thu tiền đến muộn và nghĩa vụ hoàn tiền để đáp ứng BO-02 (xem BRD). Conversation: Verified collection không thể fulfillment tạo một durable, deduplicated REFUND_REQUIRED obligation với amount/reference; không issue vé. Callback late đã xác minh luôn được xử lý, kể cả ngoài cửa sổ query 30 phút/24h. Unresolved provider result giữ payment/hold và ADMIN follow-up; chỉ provider xác nhận full refund mới được ghi REFUNDED. ADMIN ghi disposition kèm evidence; acknowledge alert trong 24h và thực hiện action phù hợp trong 48h từ khi xác định refund obligation.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-10-01 / TC-PAY-10-01 | FAILED payment bị hủy hold, provider verified success đúng tiền | IPN/sync | REFUND_REQUIRED, vé không ISSUED, admin thấy record. |
| AC-PAY-10-02 / TC-PAY-10-02 | Late callback có chữ ký sai | receive | RspCode 97; không đổi state hoặc obligation. |
| AC-PAY-10-03 / TC-PAY-10-03 | Callback lặp và reconciliation đồng thời | process | một obligation, no duplicate refund; refund confirmed mới REFUNDED. |
| AC-PAY-10-04 / TC-PAY-10-04 | Collection được xác minh qua callback sau 30 phút/24h | xử lý callback | ghi trạng thái/obligation phù hợp một lần; không bỏ callback chỉ vì cửa sổ reconciliation đã qua. |
| AC-PAY-10-05 / TC-PAY-10-05 | Hai late callback verified trùng cùng transaction | process concurrent/replay | chỉ một durable REFUND_REQUIRED obligation; không tạo refund trùng. |
| AC-PAY-10-06 / TC-PAY-10-06 | Provider query chưa xác định được collection | reconcile và tới hạn operational SLA | giữ unresolved; không tự mark FAILED/REFUNDED/resolved; giữ hold khi collection chưa chắc. |
| AC-PAY-10-07 / TC-PAY-10-07 | ADMIN được authorize xử lý một unresolved/refund obligation | điều tra và lưu disposition | lưu disposition, actor, thời điểm và evidence/reference; alert acknowledgment ≤24h; action mục tiêu ≤48h từ khi obligation được xác định; SLA không chứng minh bank settlement. |
| AC-PAY-10-08 / TC-PAY-10-08 | Late callback đúng chữ ký nhưng sai amount | receive | RspCode 04; không đổi state hoặc obligation. |
## US-PAY-07 — Hoàn tiền VNPay

Là ADMIN, tôi cần hoàn tiền vnpay để đáp ứng BO-02 (xem BRD). Conversation: ADMIN hiện hành điều tra và thực hiện full refund VNPay theo eligibility/evidence; lưu request idempotent trước provider call, giữ quyền vé khi unresolved; chỉ provider xác nhận full refund mới ghi REFUNDED. Với late-payment obligation, lưu evidence-backed disposition, không dùng SLA làm bằng chứng settlement.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-07-01 / TC-PAY-07-01 | COMPLETED VNPay, unused, trước start>=24h | ADMIN refund, provider confirmed full | payment REFUNDED, vé sống REFUNDED, report refunded đúng amount. |
| AC-PAY-07-02 / TC-PAY-07-02 | Người gọi là USER hoặc ORGANIZER | refund | 403; không gửi lệnh tiền. |
| AC-PAY-07-03 / TC-PAY-07-03 | Provider timeout rồi retry trước20s và sau20s | refund/query | không gửi refund thứ hai; chưa confirmed không REFUNDED; confirmed một lần cập nhật. |
| AC-PAY-07-04 / TC-PAY-07-04 | Payment có provider MOCK hoặc FREE | ADMIN refund | 409; không gửi lệnh tiền. |
| AC-PAY-07-05 / TC-PAY-07-05 | Vé đã được quét trong trường hợp hoàn tiền tự nguyện | ADMIN refund | 409; không gửi lệnh tiền. |
## US-TKT-01 — Phát hành vé mua

Là Hệ thống, tôi cần phát hành vé mua để đáp ứng BO-02 (xem BRD). Conversation: Nếu hold hợp lệ và payment COMPLETED, chuyển RESERVED→ISSUED, ký QR, reserved giảm/issued tăng tương ứng, thông báo; một lần logic; cancellation/later refund không phát hành.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-01-01 / TC-TKT-01-01 | Hold 2 vé, payment COMPLETED | consume event | 2 ISSUED, QR mới, counters chuyển 2; email queued. |
| AC-TKT-01-02 / TC-TKT-01-02 | Payment chưa verified/PENDING hoặc event/reservation canceled | consume giả/lỗi | không ISSUED; nếu đã thu thì REFUND_REQUIRED. |
| AC-TKT-01-03 / TC-TKT-01-03 | Consumer redelivery cùng event | consume 2 lần | không tăng issued hoặc tạo QR/ticket logic mới. |

## US-TKT-02 — Hủy vé khi thanh toán thất bại

Là Hệ thống, tôi cần hủy vé khi thanh toán thất bại để đáp ứng BO-01 (xem BRD). Conversation: Kiểm tra state payment trước hủy; chỉ hold đủ điều kiện; cancel và release quota/coupon đúng một lần; không hủy issued/paid do event đến muộn.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-02-01 / TC-TKT-02-01 | Hold1, payment FAILED verified | consume | CANCELLED, quota release, coupon trả đúng. |
| AC-TKT-02-02 / TC-TKT-02-02 | Payment hiện COMPLETED, nhận failed event cũ | consume | không hủy vé/hold bảo vệ. |
| AC-TKT-02-03 / TC-TKT-02-03 | Redelivery payment-failed | consume hai lần | counter/coupon không giảm lần hai. |

## US-TKT-03 — Xem vé của mình

Là Buyer, tôi cần xem vé của mình để đáp ứng BO-02 (xem BRD). Conversation: Owner list own; detail owner/Admin; QR chỉ ISSUED và quyền sử dụng hiện hành; quản trị xem theo endpoint riêng không lộ QR; hiển thị trạng thái, holder và owner khác nhau.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-03-01 / TC-TKT-03-01 | A sở hữu issued ticket holder B | A xem detail | vé đúng, QR nếu eligible; B không tự có quyền owner chỉ vì holder. |
| AC-TKT-03-02 / TC-TKT-03-02 | Buyer B không owner | GET ticket A | 404; không lộ QR/PII. |
| AC-TKT-03-03 / TC-TKT-03-03 | Ticket RESERVED/VOID/REFUNDED/TRANSFERRED hoặc refund unresolved | xem | không hiển thị QR có thể dùng; state rõ; ADMIN detail theo quyền, organizer list không QR. |

## US-TKT-04 — Gửi lại vé

Là Buyer, tôi cần gửi lại vé để đáp ứng BO-02 (xem BRD). Conversation: Owner/Admin resend ISSUED eligible; gửi đến holderEmail đã lưu, không nhận email tùy ý; 202 async; rate 5/60s/IP.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-04-01 / TC-TKT-04-01 | A là owner issued ticket | resend | 202; yêu cầu email tới holderEmail cũ. |
| AC-TKT-04-02 / TC-TKT-04-02 | Buyer B không sở hữu vé | resend | 404; không gửi. |
| AC-TKT-04-03 / TC-TKT-04-03 | Lần thứ6 trong60s/IP | resend | 429; không sinh request email mới. |
| AC-TKT-04-04 / TC-TKT-04-04 | ADMIN được authorize; vé ISSUED và eligible; holderEmail đã persisted | request resend không truyền destination tùy ý | 202; tạo async delivery request duy nhất theo policy/rate limit tới persisted holderEmail. |
| AC-TKT-04-05 / TC-TKT-04-05 | Owner yêu cầu gửi lại vé đã VOID | resend | 409; không gửi. |
## US-TKT-05 — Chuyển nhượng vé

Là Buyer, tôi cần chuyển nhượng vé để đáp ứng BO-03 (xem BRD). Conversation: Chỉ owner; PD-06; verify không ACCEPTED, không refund unresolved; atomically old TRANSFERRED/new ISSUED; cùng reservation, transferCount+1, quota unchanged; response không QR mới.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-05-01 / TC-TKT-05-01 | Vé unused, count1, now trước cutoff, recipient B | transfer | old TRANSFERRED; new ISSUED id/QR khác, count2, quota như cũ. |
| AC-TKT-05-02 / TC-TKT-05-02 | Vé count2 hoặc now=startsAt−60min hoặc toEmail=owner | transfer riêng | 409; không đổi vé. |
| AC-TKT-05-03 / TC-TKT-05-03 | Check-in và transfer cùng vé đồng thời | barrier | nếu scan accepted trước, transfer fail; nếu transfer thắng, old QR bị reject; không cả hai thành công. |

## US-TKT-06 — Vô hiệu hóa vé

Là Organizer/Admin, tôi cần vô hiệu hóa vé để đáp ứng BO-03 (xem BRD). Conversation: Owner event/Admin; VOID chỉ từ ISSUED; QR bị từ chối ngay online khi commit; REFUNDED chỉ khi có xác nhận tiền tương ứng hoặc nghiệp vụ không thu tiền không gắn nhãn đã hoàn; dùng refund flow cho VNPay; audit và notify.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-06-01 / TC-TKT-06-01 | ISSUED, đúng organizer, reason gian lận | VOID | vé VOID, old QR reject, không đổi collected/refunded money. |
| AC-TKT-06-02 / TC-TKT-06-02 | Organizer B vô hiệu vé thuộc event của Organizer A | void | 404; không đổi. |
| AC-TKT-06-03 / TC-TKT-06-03 | Vé VNPay chưa refund confirmed | manual REFUNDED | 409; không ghi tiền đã hoàn; nếu confirmed dùng PAY-07. |
| AC-TKT-06-04 / TC-TKT-06-04 | Chủ event vô hiệu vé đang RESERVED hoặc TRANSFERRED | void | 409; không đổi. |

## US-TKT-07 — Xem vé sự kiện

Là Organizer/Admin, tôi cần xem vé sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Organizer owner/Admin; list tickets và trạng thái, no QR; trang cố định, không lộ event khác; view holder cần thiết cho vận hành.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-07-01 / TC-TKT-07-01 | Event A có 21 tickets | A list page0/1 | 20+1; qrPayload null. |
| AC-TKT-07-02 / TC-TKT-07-02 | Organizer B biết eventId A | list | 404; không dữ liệu. |
| AC-TKT-07-03 / TC-TKT-07-03 | Event có transferred/refunded/voided tickets | list | trạng thái đúng, không tính chúng là valid/ISSUED; không lộ QR. |

## US-TKT-08 — Phục hồi phát hành vé bị gián đoạn

Là Hệ thống, tôi cần phục hồi phát hành vé bị gián đoạn để đáp ứng BO-02 (xem BRD). Conversation: Recovery định kỳ phát hiện paid/unissued; retry fulfillment idempotent; eligible thì issue, canceled thì refund obligation; alert >5min; client không repurchase.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-08-01 / TC-TKT-08-01 | DB payment COMPLETED, Kafka consumer dừng, hold protected | restart/recover | vé ISSUED đúng số lượng trong 5 phút mục tiêu; không charge lại. |
| AC-TKT-08-02 / TC-TKT-08-02 | Event canceled trước recovery | recover | không issue mới; REFUND_REQUIRED. |
| AC-TKT-08-03 / TC-TKT-08-03 | Recovery và redelivered completed event chạy đồng thời | process | cùng số vé, không duplicate issuance/counter/email logic. |

## US-CHK-01 — Đăng ký thiết bị

Là Organizer/Admin, tôi cần đăng ký thiết bị để đáp ứng BO-03 (xem BRD). Conversation: Organizer đăng ký device cho owned event; thiếu eventId trả 403; event của Organizer khác trả 404. ADMIN được đăng ký global device không có eventId. Chỉ một event-scoped ACTIVE device được chỉ định offline admission mỗi event; designation chỉ khi authorized và online. Key raw chỉ trả một lần; lưu hash; list không lộ raw key/hash.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-01-01 / TC-CHK-01-01 | A quản lý event A | register device | 201, key một lần, device scope A. |
| AC-CHK-01-02 / TC-CHK-01-02 | Organizer đăng ký nhưng thiếu eventId | register | 403; không tạo device. |
| AC-CHK-01-03 / TC-CHK-01-03 | ADMIN tạo global device | register rồi GET list | global eventId null; key không xuất hiện lại. |
| AC-CHK-01-04 / TC-CHK-01-04 | Organizer A tham chiếu event thuộc Organizer B | register | 404; không tạo device. |
| AC-CHK-01-05 / TC-CHK-01-05 | ADMIN đăng ký thiết bị global không eventId | register | 201; scope global; key chỉ hiển thị một lần. |
| AC-CHK-01-06 / TC-CHK-01-06 | Event đã có ACTIVE offline-designated device | Organizer/Admin thử designation device thứ hai | 409; event vẫn chỉ có tối đa một ACTIVE offline authority. |
| AC-CHK-01-07 / TC-CHK-01-07 | Organizer/Admin đang online và device thuộc event được authorize, chưa có offline authority ACTIVE | register và designate device | device được designation duy nhất cho event; identity/key/cache cần thiết được provision trước khi cho phép offline admission. |
## US-CHK-02 — Xem thiết bị

Là Organizer/Admin, tôi cần xem thiết bị để đáp ứng BO-07 (xem BRD). Conversation: List devices theo scope, fields status/label/event/timestamps, never key/hash; pagination nếu cần, không lộ scope khác.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-02-01 / TC-CHK-02-01 | A có2 devices | list event A | 2 records không có key/hash. |
| AC-CHK-02-02 / TC-CHK-02-02 | Organizer list devices nhưng thiếu eventId | list | 403; không lộ dữ liệu device. |
| AC-CHK-02-03 / TC-CHK-02-03 | ADMIN list global/all | GET | thiết bị global và scoped, không có raw key/hash. |
| AC-CHK-02-04 / TC-CHK-02-04 | Organizer A list device của event thuộc Organizer B | list | 404; không lộ dữ liệu device. |
## US-CHK-03 — Thu hồi thiết bị

Là Organizer/Admin, tôi cần thu hồi thiết bị để đáp ứng BO-03 (xem BRD). Conversation: Owner event/Admin revoke vĩnh viễn; global admin only; audit; active key không thể accept sau commit; retry revoke an toàn.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-03-01 / TC-CHK-03-01 | Device ACTIVE thuộc A | A revoke | REVOKED; scan mới bằng key trả DEVICE_REVOKED. |
| AC-CHK-03-02 / TC-CHK-03-02 | B revoke device A | PATCH | 404; state không đổi. |
| AC-CHK-03-03 / TC-CHK-03-03 | Device offline có queue, đã revoked trước sync | sync | không ACCEPTED; kết quả lỗi ghi nhận, không xóa âm thầm. |

## US-CHK-04 — Xác thực vé online

Là Staff, tôi cần xác thực vé online để đáp ứng BO-03 (xem BRD). Conversation: Check device trước replay; xác minh QR signature/kid, event scope, event state (PUBLISHED only; canceled/closed reject), server time window, void/refund unresolved; cấp entryNo nếu còn; return structured outcome; target outcomes EVENT_CANCELLED and EVENT_NOT_ACTIVE (delta).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-04-01 / TC-CHK-04-01 | Device active A, QR issued event A, server time trong window | scan | 200 ACCEPTED, entryNo1, audit. |
| AC-CHK-04-02 / TC-CHK-04-02 | QR bị sửa nội dung hoặc chữ ký | scan | INVALID_SIGNATURE; không ACCEPTED. |
| AC-CHK-04-03 / TC-CHK-04-03 | Giờ server đúng bằng validFrom, vé đủ điều kiện | scan | ACCEPTED. |
| AC-CHK-04-04 / TC-CHK-04-04 | QR hợp lệ của event khác phạm vi thiết bị | scan | WRONG_EVENT; không ACCEPTED. |
| AC-CHK-04-05 / TC-CHK-04-05 | Vé đã bị VOID | scan | TICKET_VOIDED; không ACCEPTED. |
| AC-CHK-04-06 / TC-CHK-04-06 | X-Device-Key không tồn tại | scan | DEVICE_NOT_FOUND; không ACCEPTED. |
| AC-CHK-04-07 / TC-CHK-04-07 | Giờ server đúng bằng validUntil | scan | EXPIRED_WINDOW; không ACCEPTED. |
| AC-CHK-04-08 / TC-CHK-04-08 | Event đã CANCELLED | scan | EVENT_CANCELLED; không ACCEPTED. |
| AC-CHK-04-09 / TC-CHK-04-09 | Event đang DRAFT hoặc đã COMPLETED | scan | EVENT_NOT_ACTIVE; không ACCEPTED. |

## US-CHK-05 — Chống vượt lượt vào

Là Staff, tôi cần chống vượt lượt vào để đáp ứng BO-03 (xem BRD). Conversation: Server authoritative, atomically allocate 1..N distinct entries; replay xử lý CHK-09; transfer/void/refund race không tăng quyền.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-05-01 / TC-CHK-05-01 | Vé maxEntries2, 2 scan mới hợp lệ | scan | ACCEPTED entry1,entry2. |
| AC-CHK-05-02 / TC-CHK-05-02 | Lượt thứ3 với UUID mới | scan | DUPLICATE, không tăng accepted count. |
| AC-CHK-05-03 / TC-CHK-05-03 | 10 devices cùng quét vé N=2 | barrier | đúng2 ACCEPTED khác entryNo, còn lại DUPLICATE; không thêm lượt. |

## US-CHK-08 — Lưu audit check-in

Là Hệ thống, tôi cần lưu audit check-in để đáp ứng BO-06 (xem BRD). Conversation: Append-only audit business attempts, không sửa lịch sử; exact replay không thêm record; invalid/revoked request audit độc lập không chiếm key valid; dữ liệu không xác minh không tin event client; không raw QR/key.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-08-01 / TC-CHK-08-01 | Scan mới accepted, duplicate và invalid signature | submit | mỗi attempt mới có audit outcome; chỉ accepted có entryNo. |
| AC-CHK-08-02 / TC-CHK-08-02 | Exact same active device/payload/key | replay | không thêm record hoặc count. |
| AC-CHK-08-03 / TC-CHK-08-03 | Key sai dùng UUID trùng scan khác | submit | audit lỗi thiết bị riêng; không trả bản ghi cũ, không chiếm quyền replay hợp lệ. |

## US-CHK-09 — Replay check-in có ràng buộc thiết bị

Là Staff, tôi cần replay check-in có ràng buộc thiết bị để đáp ứng BO-03 (xem BRD). Conversation: Active device check trước replay; same device+same canonical data return prior outcome, khác device/payload 409 không record details; invalid/revoked structured outcome không lấy replay; batch conflict báo per-item protocol error hoặc response có mapping, không mất mục khác.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-09-01 / TC-CHK-09-01 | Device A gửi key X rồi retry cùng payload | submit | same outcome/entryNo/serverReceivedAt, không thêm lượt. |
| AC-CHK-09-02 / TC-CHK-09-02 | Device B dùng X hoặc A đổi QR/time với X | submit | 409 protocol conflict, không trả ticketId/outcome cũ. |
| AC-CHK-09-03 / TC-CHK-09-03 | Revoked A dùng X; fixture riêng active A đã ghi X, invalid key dùng X | submit | DEVICE_REVOKED/DEVICE_NOT_FOUND, không lộ record; ở fixture active A, replay hợp lệ vẫn trả kết quả cũ. |

## US-CHK-06 — Xác thực offline tạm thời

Là Staff, tôi cần xác thực offline tạm thời để đáp ứng BO-04 (xem BRD). Conversation: Offline provisional admission chỉ được dùng bởi duy nhất event-scoped ACTIVE device đã được Organizer/Admin chỉ định khi online. Device identity, designation, verification key và cache cần thiết phải được chuẩn bị trước khi mất mạng; device không thể tự chỉ định offline. Non-designated device chỉ admission online. Thiếu/sai key/cache, known cancellation/revocation hoặc thiếu designation thì không provisional. Không handover offline không an toàn; replacement chỉ được designation sau khi authority cũ đã kết thúc an toàn hoặc cessation được xác lập theo controlled documented procedure. Nếu chưa xác nhận authority cũ kết thúc, replacement online-only. Mọi local outcome PROVISIONAL; server adjudication cuối cùng. Không bảo đảm uniqueness vật lý toàn cục khi partition.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-06-01 / TC-CHK-06-01 | Đã chuẩn bị cache/device, network off, QR hợp lệ | scan | PROVISIONAL + queue persisted, hiển thị chưa được server xác nhận. |
| AC-CHK-06-02 / TC-CHK-06-02 | Cache thiếu key hoặc QR sai signature | scan offline | không cho vào tạm, ghi lỗi local; không giả ACCEPTED. |
| AC-CHK-06-03 / TC-CHK-06-03 | Defensive fixture chứa queue từ legacy device conflict | restart và server adjudication | queue không mất; kết quả local vẫn PROVISIONAL; test không cho phép vận hành nhiều offline authority. |
| AC-CHK-06-04 / TC-CHK-06-04 | Một device khác không được designation cho event | scan khi offline | không cấp PROVISIONAL; yêu cầu online. |
| AC-CHK-06-05 / TC-CHK-06-05 | Device offline không có designation đã chuẩn bị | thử self-designate rồi scan | self-designation thất bại; không cấp PROVISIONAL. |
| AC-CHK-06-06 / TC-CHK-06-06 | Authority cũ chưa được xác nhận đã kết thúc an toàn | thử enable offline cho replacement device | replacement chỉ online; không tạo second offline authority. |
| AC-CHK-06-07 / TC-CHK-06-07 | Thiết bị designated có key/cache sai hoặc đã biết event cancellation/device revocation | scan khi offline | không cấp PROVISIONAL; yêu cầu online hoặc quy trình thủ công không làm giả ACCEPTED. |
## US-CHK-07 — Đồng bộ hàng đợi

Là Staff, tôi cần đồng bộ hàng đợi để đáp ứng BO-04 (xem BRD). Conversation: Batch giữ thứ tự và UUID; server adjudication quyết định kết quả. Hai queued scan cùng vé single-entry sync trong valid window cho một ACCEPTED và một DUPLICATE theo server order. Sync tại hoặc sau validUntil trả EXPIRED_WINDOW dù local scan time sớm hơn. Giữ queue đến ACK; exact UUID retry an toàn. Cross-device conflict chỉ là defensive test, không cho phép nhiều designated offline devices.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-07-01 / TC-CHK-07-01 | Queue3 scan, mạng trở lại trong window | sync | 3 outcomes đúng thứ tự; mục đã ACK không gửi mới. |
| AC-CHK-07-02 / TC-CHK-07-02 | Mất response sau commit | retry cùng UUID | không thêm accepted; kết quả cũ cho same device. |
| AC-CHK-07-03 / TC-CHK-07-03 | Hai queued scan cùng single-entry ticket được sync trong valid window | sync theo thứ tự server nhận | một ACCEPTED và một DUPLICATE; retry UUID giữ nguyên result. |
| AC-CHK-07-04 / TC-CHK-07-04 | Local scan trước validUntil nhưng server nhận tại hoặc sau validUntil | sync | EXPIRED_WINDOW; giữ acknowledged result và không đổi timestamp. |
| AC-CHK-07-05 / TC-CHK-07-05 | Defensive fixture có hai queue/device cũ mâu thuẫn | server adjudicate | server trả kết quả theo thứ tự commit; test này không định nghĩa cho phép vận hành đồng thời nhiều offline device. |
## US-CPN-01 — Tạo và xem coupon

Là Organizer/Admin, tôi cần tạo và xem coupon để đáp ứng BO-08 (xem BRD). Conversation: Owner/Admin; code uppercase regex, unique event; PERCENT1..100/FIXED>=1 cents; optional max>=1; time [from,until), type cùng event; list scopes; không thay price snapshot.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-01-01 / TC-CPN-01-01 | A tạo PERCENT10 code SALE, max1 | create/list | coupon active, redeemed0; list A có code. |
| AC-CPN-01-02 / TC-CPN-01-02 | Code đã tồn tại trong cùng event | create coupon | 409; không tạo. |
| AC-CPN-01-03 / TC-CPN-01-03 | Cùng code ở hai event khác nhau | create mỗi event | được phép, không dùng coupon event A cho B. |
| AC-CPN-01-04 / TC-CPN-01-04 | Coupon PERCENT có value=101 | create coupon | 400; không tạo. |
| AC-CPN-01-05 / TC-CPN-01-05 | ticketTypeId thuộc event khác | create coupon | 404; không tạo. |

## US-CPN-02 — Bật/tắt coupon

Là Organizer/Admin, tôi cần bật/tắt coupon để đáp ứng BO-08 (xem BRD). Conversation: Owner/Admin thay active; disable chỉ ảnh hưởng quote/reserve mới, không sửa giá đã giữ; list hiển thị trạng thái.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-02-01 / TC-CPN-02-01 | Coupon active có hold cũ | disable | inactive; hold vẫn giá snapshot. |
| AC-CPN-02-02 / TC-CPN-02-02 | B sửa coupon A | PATCH | 404; không thay đổi. |
| AC-CPN-02-03 / TC-CPN-02-03 | Sau disable | reserve mới với code | 400; hold cũ vẫn thanh toán theo giá đã chốt nếu eligible. |

## US-CPN-03 — Áp dụng coupon và bundle

Là Buyer, tôi cần áp dụng coupon và bundle để đáp ứng BO-08 (xem BRD). Conversation: Tính gross/discount/net bằng integer monetary units; cap discount ở gross. Chia net T cho N physical tickets theo stable allocation order là ordinal vé trong reservation (1..N): base=floor(T/N), remainder=T mod N; remainder vé đầu nhận base+1, còn lại base. Tổng allocation bằng T; không floating-point. Coupon giữ một redemption/reservation; eligible hold cancellation restore đúng một lần; refund sau issuance không restore redemption.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-03-01 / TC-CPN-03-01 | Bundle3, quantity1, giá10001 không coupon | reserve | 3334+3334+3333; tổng10001, quota3. |
| AC-CPN-03-02 / TC-CPN-03-02 | Coupon hết lượt hoặc không đúng type | reserve | 400; không đổi counters. |
| AC-CPN-03-03 / TC-CPN-03-03 | Coupon maxRedemptions=1, hai buyer cạnh tranh đồng thời | reserve qua barrier | tối đa một redemption thành công; counter không vượt 1. |
| AC-CPN-03-04 / TC-CPN-03-04 | Hold chưa issue được hủy hợp lệ; lệnh cancel có thể retry | cancel lặp | coupon redemption được restore đúng một lần. |
| AC-CPN-03-05 / TC-CPN-03-05 | Ticket đã issue rồi được refund | refund | coupon redemption không được restore. |
| AC-CPN-03-06 / TC-CPN-03-06 | T=10001 monetary units, N=3 physical tickets, stable ticket order | allocate discounted net | giá lần lượt 3334, 3334, 3333; tổng đúng 10001; phép tính integer, không float. |
## US-WLT-01 — Tham gia waitlist

Là Buyer, tôi cần tham gia waitlist để đáp ứng BO-08 (xem BRD). Conversation: Join waitlist yêu cầu account ACTIVE và email verified; một entry sống/owner/type và cap áp dụng theo PD-07. Không được tạo entry nếu identity chưa đủ điều kiện.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-01-01 / TC-WLT-01-01 | Quota0, verified buyer quantity1 | join | WAITING, quota không đổi. |
| AC-WLT-01-02 / TC-WLT-01-02 | Đã có live entry same type hoặc có đủ quota không bị ưu tiên | join | 409; không tạo thêm. |
| AC-WLT-01-03 / TC-WLT-01-03 | Owner đã có 5 entry đang sống | join | 409; không thêm. |
| AC-WLT-01-04 / TC-WLT-01-04 | Account ACTIVE nhưng email chưa verified | join waitlist | 403; không tạo entry, hold hoặc thay đổi thứ tự waitlist. |
| AC-WLT-01-05 / TC-WLT-01-05 | quantity×bundle lớn hơn 10 | join | 400; không thêm. |
## US-WLT-02 — Xem và rời waitlist

Là Buyer, tôi cần xem và rời waitlist để đáp ứng BO-08 (xem BRD). Conversation: Owner có thể cancel entry WAITING thành CANCELLED mà không tạo hoặc release reservation không tồn tại. OFFERED chỉ decline khi không có payment protected; PENDING/COMPLETED không release hold. CONVERTED không cancel qua waitlist endpoint và trả 409. Wrong owner trả 404.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-02-01 / TC-WLT-02-01 | Owner có OFFERED chưa payment | decline | CANCELLED, hold release đúng một lần. |
| AC-WLT-02-02 / TC-WLT-02-02 | Buyer B xóa entry A | DELETE | 404; không thay đổi. |
| AC-WLT-02-03 / TC-WLT-02-03 | Owner decline OFFERED có payment PENDING | DELETE | 409; hold/payment vẫn được đối soát. |
| AC-WLT-02-04 / TC-WLT-02-04 | Owner có entry WAITING | cancel qua waitlist endpoint | CANCELLED; không tạo/release reservation và không mutation quota. |
| AC-WLT-02-05 / TC-WLT-02-05 | Entry đã CONVERTED | cancel qua waitlist endpoint | 409; reservation/ticket hiện hữu không đổi. |
| AC-WLT-02-06 / TC-WLT-02-06 | Owner ACTIVE chưa verified có entry WAITING của mình | cancel waitlist entry | CANCELLED; email verification không chặn giải quyết entry hiện hữu; không mutation quota. |
## US-WLT-03 — Cấp offer khi có quota

Là Hệ thống, tôi cần cấp offer khi có quota để đáp ứng BO-08 (xem BRD). Conversation: Job 30s mặc định; first-fitting ordered; bỏ qua entry chưa vừa/cap không đủ, giữ vị trí; tạo hold thật TTL10min, OFFERED, notify; paid→CONVERTED, expired→EXPIRED; ưu tiên trước direct/guest.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-03-01 / TC-WLT-03-01 | Quota2, entry1 cần3, entry2 cần2, cap đủ | promotion | entry2 OFFERED với reservation2; entry1 vẫn WAITING. |
| AC-WLT-03-02 / TC-WLT-03-02 | Event ngoài lịch/hủy hoặc mọi entry không vừa/cap | job | không tạo offer. |
| AC-WLT-03-03 / TC-WLT-03-03 | Hai job cùng quota2 và entry phù hợp | chạy đồng thời | một offer/entry và không oversell; direct reserve không chen ngang. |

## US-GST-01 — Phát hành vé khách mời

Là Organizer/Admin, tôi cần phát hành vé khách mời để đáp ứng BO-05 (xem BRD). Conversation: Owner/Admin invite 1..200 guests theo all-or-none. >200 hoặc invalid request data trả 400; canceled/otherwise ineligible event, thiếu quota hoặc waitlist priority conflict trả 409. Rejection không tạo ticket, redemption, revenue hoặc quota mutation. Guest giá 0, không QR trong response.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-GST-01-01 / TC-GST-01-01 | Quota2, DRAFT, 2 khách hợp lệ | invite | 201,2 ISSUED GUEST price0, quota giảm2, response no QR. |
| AC-GST-01-02 / TC-GST-01-02 | Quota1, 2 khách | invite | 409, không vé nào, counter không đổi. |
| AC-GST-01-03 / TC-GST-01-03 | Số guest >200 | invite | 400; không issue ticket và mọi quota/redemption/revenue state giữ nguyên. |
| AC-GST-01-04 / TC-GST-01-04 | Event CANCELLED hoặc otherwise ineligible | invite | 409; không mutation. |
| AC-GST-01-05 / TC-GST-01-05 | Event hợp lệ nhưng eligible waitlist priority conflict | invite | 409; all-or-none, quota/redemption/revenue giữ nguyên. |
| AC-GST-01-06 / TC-GST-01-06 | Guest count ≤200 nhưng một hay nhiều request fields invalid | invite | 400; không issue ticket và mọi quota/redemption/revenue state giữ nguyên. |
## US-NTF-01 — Gửi email vé và thông báo

Là Hệ thống, tôi cần gửi email vé và thông báo để đáp ứng BO-02 (xem BRD). Conversation: Email verify/reset/ticket/resend/void/offer; durable delivery trạng thái; initial attempt + tối đa 3 retry transient 1/5/15 phút; duplicate event không nhân email logic; deliberate resend mới hợp lệ; failure không rollback payment/issuance.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-01-01 / TC-NTF-01-01 | Ticket ISSUED, SMTP available | consume event | delivery sent, email đúng holder, không lộ QR cho organizer. |
| AC-NTF-01-02 / TC-NTF-01-02 | SMTP unavailable | consume | delivery failed/pending retry; ticket vẫn ISSUED, user xem được. |
| AC-NTF-01-03 / TC-NTF-01-03 | SMTP phục hồi ở retry1; duplicate cùng eventId | process | một logical delivery; không cam kết SMTP exactly-once nếu ack mất, log rõ. |

## US-NTF-02 — Thông báo hủy sự kiện

Là Hệ thống/Organizer, tôi cần thông báo hủy sự kiện để đáp ứng BO-02 (xem BRD). Conversation: Gửi thông báo hủy, trạng thái refund/chờ xử lý và hướng dẫn liên hệ; không nói đã hoàn khi chưa confirmed; dedup recipient+event+type; UI lịch sử vé/trạng thái accessible.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-02-01 / TC-NTF-02-01 | Event có holders/owners distinct, payment pending | cancel | notification đúng đối tượng, nêu canceled/pending, không hứa refund done. |
| AC-NTF-02-02 / TC-NTF-02-02 | SMTP down | cancel notification | event vẫn CANCELLED, retry recorded; UI thấy status. |
| AC-NTF-02-03 / TC-NTF-02-03 | Same cancellation event redelivery | consume | một logical delivery/recipient; không nhầm email của event khác. |

## US-RPT-01 — Xem báo cáo sự kiện

Là Organizer/Admin, tôi cần xem báo cáo sự kiện để đáp ứng BO-05 (xem BRD). Conversation: Owner/Admin report quota/issued/reserved/remaining, guest/refund/void/current eligible/checkedIn unique, verified captured/refunded money, và unresolved/refund-required obligation riêng. Unresolved obligation không được tính là refunded hoặc giảm collected history. Count lịch sử quota khác current ISSUED; no QR.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-01-01 / TC-RPT-01-01 | Một paid 5000000, một FREE, một GUEST, paid refunded confirmed | report | collected5000000, refunded5000000, net0; guest không tăng tiền. |
| AC-RPT-01-02 / TC-RPT-01-02 | B đọc report A | GET | 404; không lộ dữ liệu. |
| AC-RPT-01-03 / TC-RPT-01-03 | Payment REFUND_REQUIRED/timeout chưa confirmed | report | không cộng refunded; không suy giá hiện tại thành doanh thu. |
| AC-RPT-01-04 / TC-RPT-01-04 | Payment unresolved hoặc REFUND_REQUIRED chưa có provider-confirmed refund | view report | hiển thị obligation/status riêng; refundedCents không tăng cho obligation chưa confirmed; captured history không bị viết lại. |
## US-RPT-02 — Xuất CSV

Là Organizer/Admin, tôi cần xuất csv để đáp ứng BO-06 (xem BRD). Conversation: Owner/Admin; 2 file UTF-8 BOM CSV RFC4180; header ổn định, quote/escape comma/newline/quote; prefix apostrophe nếu ô text sau whitespace đầu là =,+,-,@; không QR/token.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-02-01 / TC-RPT-02-01 | Attendee tên =SUM(1,1), email hợp lệ | export attendees và payments | CSV parse đúng; tên được prefix; payments theo confirmed values. |
| AC-RPT-02-02 / TC-RPT-02-02 | Organizer B export A | GET | 404, không có file dữ liệu. |
| AC-RPT-02-03 / TC-RPT-02-03 | Tên tiếng Việt chứa dấu phẩy/quote/newline | export | parser đọc đúng field; không formula injection, không QR/device key. |

## US-RPT-03 — Theo dõi check-in

Là Organizer/Admin, tôi cần theo dõi check-in để đáp ứng BO-05 (xem BRD). Conversation: Owner/Admin stats totalIssued hiện hợp lệ; acceptedCount là lượt, unique attendees khác metric; duplicate/deviceRejected/invalid distinct; timeline min(client,server), bucket UTC, sắp xếp tăng; UI localize; refresh 5s ở live view.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-03-01 / TC-RPT-03-01 | Vé multi2 có2 ACCEPTED,1 DUPLICATE | stats/timeline | acceptedCount2, duplicate1, totalIssued1. |
| AC-RPT-03-02 / TC-RPT-03-02 | bucket=0 hoặc bucket=1441 | GET timeline | 400; không trả dữ liệu. |
| AC-RPT-03-03 / TC-RPT-03-03 | Client timestamp tương lai hoặc sớm hơn server | record | timeline dùng min; không ảnh hưởng accepted priority; eventId không xác minh không gán vào event dashboard. |
| AC-RPT-03-04 / TC-RPT-03-04 | Organizer B đọc dashboard event của Organizer A | GET stats hoặc timeline | 404; không trả dữ liệu. |

## US-RPT-04 — Ghi nhận lượt xem

Là Guest/Buyer, tôi cần ghi nhận lượt xem để đáp ứng BO-05 (xem BRD). Conversation: Chỉ published chưa kết thúc; viewId dedup per event; không cần PII, không tính admin preview; reload tạo viewId mới; analytics lỗi không chặn UI/checkout.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-04-01 / TC-RPT-04-01 | Guest mở detail một lần viewId X | record | views tăng1. |
| AC-RPT-04-02 / TC-RPT-04-02 | Event đang DRAFT | ghi nhận lượt xem | 404; bộ đếm không tăng. |
| AC-RPT-04-03 / TC-RPT-04-03 | Retry X rồi reload Y | record | tăng tổng2 cho X,Y; analytics timeout vẫn xem/đặt vé được. |
| AC-RPT-04-04 / TC-RPT-04-04 | eventId không đúng định dạng UUID | ghi nhận lượt xem | 400; bộ đếm không tăng. |

## US-RPT-05 — Phân tích theo khoảng ngày

Là Organizer/Admin, tôi cần phân tích theo khoảng ngày để đáp ứng BO-05 (xem BRD). Conversation: Owner/Admin; ngày địa phương gồm today và days−1 ngày trước, zero-fill, chronological; series views, sold paid tickets, collected/refunded per confirmation date; distinguish net and currency; failure riêng.

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-05-01 / TC-RPT-05-01 | Fixture views/payments 2 ngày, days7 Asia/Ho_Chi_Minh | analytics | 7 buckets, đúng ngày local, ngày trống0, tiền đúng. |
| AC-RPT-05-02 / TC-RPT-05-02 | Organizer B đọc analytics event của Organizer A | GET | 404; không lộ dữ liệu. |
| AC-RPT-05-03 / TC-RPT-05-03 | Payment at 17:30Z hôm trước tức 00:30+07 hôm sau | analytics với UTC và +07 zone | bucket đúng timezone; sum toàn khoảng theo fixture. |
| AC-RPT-05-04 / TC-RPT-05-04 | days=8 hoặc timezone không hợp lệ | GET | 400; không trả dữ liệu. |

## US-AUD-01 — Tra cứu nhật ký kiểm toán tập trung

Là ADMIN, tôi cần tra cứu nhật ký kiểm toán tập trung để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-01-01 / TC-AUD-01-01 | ADMIN ACTIVE; khoảng from-to 7 ngày có bản ghi | GET events | 200; items, nextCursor và asOf với completeness=NOT_ASSERTED. |
| AC-AUD-01-02 / TC-AUD-01-02 | Người gọi là USER hoặc ORGANIZER | GET events | 403; không trả bản ghi; lần từ chối được ghi lại. |
| AC-AUD-01-03 / TC-AUD-01-03 | Không có mỏ neo và khoảng thời gian thiếu hoặc dài hơn 31 ngày | GET events | 400 RANGE_REQUIRED. |
| AC-AUD-01-04 / TC-AUD-01-04 | limit=201 | GET events | 400 INVALID_LIMIT. |

## US-AUD-02 — Xem chi tiết và dòng thời gian kiểm toán

Là ADMIN, tôi cần xem chi tiết và dòng thời gian kiểm toán để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-02-01 / TC-AUD-02-01 | ADMIN xem chi tiết một bản ghi tồn tại | GET event detail | 200; before/after đã che; có một bản ghi đọc kiểm toán. |
| AC-AUD-02-02 / TC-AUD-02-02 | eventId hợp lệ nhưng không tồn tại | GET event detail | 404 EVENT_NOT_FOUND. |
| AC-AUD-02-03 / TC-AUD-02-03 | Không lưu được bản ghi đọc kiểm toán | GET event detail | 503 SELF_AUDIT_UNAVAILABLE; không trả dữ liệu. |

## US-AUD-03 — Xuất nhật ký kiểm toán

Là ADMIN, tôi cần xuất nhật ký kiểm toán để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-03-01 / TC-AUD-03-01 | Bộ lọc trả dưới 10.000 dòng | export csv | 200; tệp đính kèm, header số dòng và SHA-256; có bản ghi AUDIT_EXPORT_CREATED. |
| AC-AUD-03-02 / TC-AUD-03-02 | Bộ lọc trả hơn 10.000 dòng | export | 422 EXPORT_TOO_LARGE; không có tệp. |
| AC-AUD-03-03 / TC-AUD-03-03 | Cùng ADMIN đang có một lượt xuất chạy | export lần hai | 409 EXPORT_ALREADY_RUNNING. |
| AC-AUD-03-04 / TC-AUD-03-04 | format không phải csv hoặc ndjson | export | 400 INVALID_FORMAT. |

## US-AUD-04 — Theo dõi đối soát và ghi nhận xem xét sai lệch

Là ADMIN, tôi cần theo dõi đối soát và ghi nhận xem xét sai lệch để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-04-01 / TC-AUD-04-01 | Mục sai lệch đang mở | ADMIN ghi INVESTIGATING với lý do hợp lệ | 201; thêm một bản ghi xem xét; mục không đổi. |
| AC-AUD-04-02 / TC-AUD-04-02 | Lý do ngắn hơn 10 ký tự | ghi xem xét | 400 INVALID_JUSTIFICATION. |
| AC-AUD-04-03 / TC-AUD-04-03 | Mục đã được đối soát đóng | ghi xem xét | 409 ITEM_ALREADY_CLOSED. |

## US-AUD-05 — Phát lại bản ghi kiểm toán bị thiếu

Là ADMIN, tôi cần phát lại bản ghi kiểm toán bị thiếu để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-05-01 / TC-AUD-05-01 | Bản ghi được đối soát đánh dấu thiếu | replay | 200; bản ghi vào kho tập trung; dữ liệu nghiệp vụ không đổi. |
| AC-AUD-05-02 / TC-AUD-05-02 | Danh sách hơn 1000 ID | replay | 422 REPLAY_TOO_LARGE. |
| AC-AUD-05-03 / TC-AUD-05-03 | Đang có một lượt replay | replay | 409 REPLAY_ALREADY_RUNNING. |

## US-CHK-10 — Xem lịch sử lượt quét

Là Organizer/Admin, Staff, tôi cần xem lịch sử lượt quét để đáp ứng BO-06 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-10-01 / TC-CHK-10-01 | Chủ event có các lượt quét | xem lịch sử với outcome=DUPLICATE | 200; chỉ các lượt DUPLICATE của event đó, có phân trang. |
| AC-CHK-10-02 / TC-CHK-10-02 | Organizer B đọc lịch sử event của Organizer A | GET records | 404; không lộ dữ liệu. |
| AC-CHK-10-03 / TC-CHK-10-03 | Thiết bị đã thu hồi | GET device records | 401 DEVICE_NOT_AUTHORIZED. |

## US-NTF-03 — Theo dõi trạng thái gửi thông báo

Là Organizer/Admin, tôi cần theo dõi trạng thái gửi thông báo để đáp ứng BO-02 (xem BRD).

| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-03-01 / TC-NTF-03-01 | Event có thông báo ở nhiều trạng thái | lọc status=FAILED | 200; chỉ mục FAILED, người nhận đã che. |
| AC-NTF-03-02 / TC-NTF-03-02 | Organizer B đọc event của Organizer A | GET | 404; không lộ dữ liệu. |
| AC-NTF-03-03 / TC-NTF-03-03 | size=101 hoặc status không hợp lệ | GET | 400; không trả dữ liệu. |
