# Từ điển sự kiện audit (event-catalog)

Nguồn sự thật: `backend/audit-contract/.../audit-event-catalog.csv` (58 action) và `payload-allowlist.json`. Bản máy đọc được: `event-catalog.json`. Mọi action trong CSV đều có mục ở đây (kiểm bằng `tools/build_data.py`).

Cách dùng: mã gốc (ví dụ `ADMISSION_DUPLICATE`) luôn hiển thị phụ; tên tiếng Việt và câu tóm tắt là lớp đọc cho người. **Action lạ** (nguồn thêm action mới, chưa có trong từ điển) hiển thị: biểu tượng `scroll`, nhãn = mã gốc, mức `notice`, câu = `{actor} · {mã gốc} · {kết quả}`, payload ở dạng thô. Không bao giờ lỗi trắng trang.

## 1. Quy ước câu tóm tắt

- `{actor}`, `{target}`, `{reason}`, `{outcome}` lấy từ DTO danh sách (luôn có). `{after.x}`, `{before.x}`, `{meta.x}` chỉ có ở DTO chi tiết (`GET /events/{id}`). **Dòng danh sách không có payload**, nên mỗi action có hai mẫu: *mẫu danh sách* (chỉ actor/target/reason) và *mẫu chi tiết* (thêm số liệu payload). Đoạn `[[...]]` chỉ hiện khi đủ dữ liệu.
- Kết quả không phải SUCCESS dùng mẫu riêng nếu có; nếu không: `{actor} · <nhãn> · không thành công | bị từ chối | được ghi nhận, chưa xác thực — {reason}`.
- Mức: **info** bình thường, **notice** nên biết, **warning** cần xem, **critical** cần xử lý ngay. Cột *Mức* theo thứ tự SUCCESS/FAILURE/DENIED/OBSERVED (chỉ các kết quả action cho phép).

## 2. Bảng action

| Mã gốc | Nhãn | Giải thích | Mức | Biểu tượng | Câu danh sách | Câu chi tiết | Facts chính | Chỉ kỹ thuật |
|---|---|---|---|---|---|---|---|---|
| `USER_REGISTERED` | Đăng ký tài khoản | Một người dùng mới tạo tài khoản, hoặc yêu cầu đăng ký bị từ chối (ví dụ email đã tồn tại). | S=i/D=w | `user` | {actor} đăng ký tài khoản mới | {actor} đăng ký tài khoản mới (vai trò {after.roles}) | Vai trò, Trạng thái, Email đã xác minh | window_seconds |
| `LOGIN` | Đăng nhập | Một lần đăng nhập. Đăng nhập thành công liên tiếp được gộp theo cửa sổ thời gian để nhật ký không bị ngập. | S=i/F=n/D=w | `lock` | {actor} đăng nhập | {actor} đăng nhập[[ (gộp thêm {meta.suppressed_count} lần tương tự)]] | Cách đăng nhập, Số lần sai trước đó, Lần được gộp | window_seconds |
| `ACCOUNT_LOCKED` | Tài khoản bị khóa | Hệ thống tự khóa tài khoản sau nhiều lần đăng nhập sai để chống dò mật khẩu. | S=w | `lock` | Tài khoản {target} bị khóa tự động | Tài khoản {target} bị khóa sau {before.failed_attempts} lần đăng nhập sai | Số lần sai, Trạng thái mới, Phiên bị thu hồi | trigger, legacy_source, legacy_id, historical_import, actor_state |
| `ADMIN_PASSWORD_THROTTLED` | Giới hạn thử mật khẩu quản trị | Tài khoản quản trị bị nhập sai mật khẩu nhiều lần nên hệ thống tạm chặn thử tiếp. Đây là dấu hiệu dò mật khẩu. | S=c | `shield` | Tài khoản quản trị {target} bị tạm chặn thử mật khẩu | Tài khoản quản trị {target} bị chặn thử mật khẩu {after.throttle_seconds} giây sau {before.failed_attempts} lần sai | Số lần sai, Thời gian chặn | trigger, legacy_source, legacy_id, historical_import, actor_state |
| `ROLE_CHANGED` | Đổi vai trò người dùng | Quyền của một tài khoản được thay đổi (ví dụ USER thành ORGANIZER). | S=n/D=w/F=w | `user` | {actor} đổi vai trò của {target} | {actor} đổi vai trò của {target}: {before.roles} thành {after.roles} | Vai trò cũ, Vai trò mới | legacy_source, legacy_id, actor_id_source, historical_import, actor_state |
| `ACCOUNT_STATUS_CHANGED` | Đổi trạng thái tài khoản | Một quản trị viên khóa, mở khóa hoặc kích hoạt tài khoản. | S=n/D=w/F=w | `user` | {actor} đổi trạng thái tài khoản {target} | {actor} đổi trạng thái tài khoản {target}: {before.status} thành {after.status} | Trạng thái cũ, Trạng thái mới, Phiên bị thu hồi | legacy_source, legacy_id, actor_id_source, historical_import, actor_state |
| `PASSWORD_RESET_COMPLETED` | Đặt lại mật khẩu | Người dùng hoàn tất đặt lại mật khẩu bằng liên kết trong email. | S=n/F=w | `lock` | {target} đặt lại mật khẩu | (như danh sách) | Trạng thái trước, Phiên bị thu hồi | - |
| `REFRESH_TOKEN_REVOKED` | Thu hồi phiên đăng nhập | Một phiên đăng nhập bị chấm dứt (đăng xuất, đổi mật khẩu hoặc khóa tài khoản). | S=i | `x` | Phiên đăng nhập của {target} bị thu hồi | (như danh sách) | Lý do | - |
| `EVENT_CREATED` | Tạo sự kiện | Ban tổ chức tạo một sự kiện mới (chưa mở bán). | S=i/D=w | `calendar` | {actor} tạo một sự kiện | {actor} tạo sự kiện “{after.title}” | Tên sự kiện, Danh mục, Trạng thái | - |
| `EVENT_UPDATED` | Sửa sự kiện | Thông tin sự kiện được chỉnh sửa. | S=i/D=w | `calendar` | {actor} sửa sự kiện {target} | {actor} sửa sự kiện “{after.title}” | Tên cũ, Tên mới, Trường đã đổi, Ghi chú | - |
| `EVENT_PUBLISHED` | Mở bán sự kiện | Sự kiện chuyển sang trạng thái mở bán, người mua bắt đầu thấy và đặt vé. | S=n/D=w | `calendar` | {actor} mở bán sự kiện {target} | (như danh sách) | Trước, Sau | - |
| `EVENT_CANCELLED` | Hủy sự kiện | Sự kiện bị hủy. Vé đã bán cần được hoàn tiền. | S=w/D=w | `calendar` | {actor} hủy sự kiện {target} | (như danh sách) | Trước, Sau | - |
| `RESERVATION_CREATED` | Giữ chỗ | Người mua giữ chỗ vé trong thời gian ngắn trước khi thanh toán. | S=i/D=n | `ticket` | {actor} giữ chỗ vé | {actor} giữ {after.ticket_count} vé, tổng {after.total_cents} | Số vé, Tổng tiền, Giảm giá, Có dùng mã giảm giá | ticket_type_id, source, coupon_id |
| `RESERVATION_CONFIRMED` | Xác nhận đơn giữ chỗ | Thanh toán xong, đơn giữ chỗ được xác nhận và vé sẽ được phát hành. | S=i | `check` | Đơn {target} được xác nhận | Đơn {target} được xác nhận ({meta.ticket_count} vé) | Số vé, Trạng thái | - |
| `RESERVATION_EXPIRED_OR_CANCELLED` | Đơn hết hạn hoặc bị hủy | Đơn giữ chỗ quá hạn thanh toán hoặc bị hủy, vé được trả về kho. | S=i | `clock` | Đơn {target} hết hạn hoặc bị hủy | Đơn {target} hết hạn hoặc bị hủy, trả {meta.ticket_count} vé về kho | Số vé trả lại | coupon_id |
| `TICKET_ISSUED` | Phát hành vé | Vé được tạo cho người mua sau khi đơn được xác nhận. | S=i | `ticket` | Vé {target} được phát hành | (như danh sách) | Trạng thái, Nguồn | reservation_id, ticket_type_id |
| `TICKET_VOIDED` | Vô hiệu hóa vé | Vé bị vô hiệu: không còn dùng để vào cổng. | S=w/D=w | `x` | {actor} vô hiệu hóa vé {target} | (như danh sách) | Trước, Sau | reservation_id |
| `TICKET_TRANSFERRED` | Chuyển nhượng vé | Chủ vé chuyển vé cho người khác. Vé cũ bị thay bằng vé mới. | S=n/D=w | `send` | {actor} chuyển nhượng vé {target} | {actor} chuyển nhượng vé {target} (lần {meta.transfer_count}) | Lần chuyển, Trước, Sau | new_ticket_id |
| `TICKET_REFUNDED` | Hoàn tiền vé | Vé được hoàn tiền và không còn hiệu lực. | S=n | `money` | Vé {target} được hoàn tiền | (như danh sách) | Trước, Sau | reservation_id |
| `PAYMENT_CAPTURED_OR_CONFIRMED` | Thanh toán | Thanh toán (thử nghiệm MOCK/FREE) được xác nhận hoặc bị lỗi. | S=i/F=w | `money` | Thanh toán thành công | Thanh toán {after.amount_cents} qua {after.provider} thành công | Số tiền, Cổng thanh toán, Trạng thái | reservation_id |
| `PAYMENT_REFUND_REQUESTED` | Yêu cầu hoàn tiền | Một yêu cầu hoàn tiền được gửi đi. | S=n/F=w/D=w | `refresh` | {actor} yêu cầu hoàn tiền cho {target} | {actor} yêu cầu hoàn tiền ({after.refund_kind}) | Loại hoàn tiền, Tình trạng | reservation_id, refund_request_id |
| `FINANCIAL_CASE_OPENED` | Mở hồ sơ tài chính | Hệ thống phát hiện một khoản bất thường (ví dụ tiền về nhưng đơn đã hết hạn) và mở hồ sơ để người có thẩm quyền xử lý. | S=w | `alert` | Hệ thống mở hồ sơ tài chính {target} | Hệ thống mở hồ sơ tài chính loại {after.case_type}, mức {after.severity} | Loại hồ sơ, Mức độ, Trạng thái | payment_request_id, reservation_id, legacy_source, legacy_id, historical_import, actor_state |
| `FINANCIAL_CASE_DISPOSITION` | Xử lý hồ sơ tài chính | Người có thẩm quyền ra quyết định cho hồ sơ tài chính (hoàn, bỏ qua, đánh dấu đã xử lý). | S=n/D=w | `money` | {actor} xử lý hồ sơ tài chính {target} | {actor} xử lý hồ sơ: {meta.disposition_action} | Quyết định, Trước, Sau | disposition_id, payment_request_id, legacy_source, legacy_id, historical_import, actor_state |
| `DEVICE_REGISTERED` | Đăng ký thiết bị cổng | Một thiết bị quét vé được cấp quyền hoạt động. | S=n/D=w | `scan` | {actor} đăng ký thiết bị cổng {target} | (như danh sách) | Trạng thái | legacy_source, legacy_id, historical_import, actor_state |
| `DEVICE_REVOKED` | Thu hồi thiết bị cổng | Thiết bị quét bị thu quyền: mọi lần quét sau đó sẽ bị từ chối. | S=w/D=w | `stop` | {actor} thu hồi thiết bị cổng {target} | (như danh sách) | Trước, Sau | legacy_source, legacy_id, historical_import, actor_state |
| `DEVICE_AUTHENTICATED` | Thiết bị cổng xác thực | Máy quét xác thực với máy chủ trước khi quét. | S=i/F=w | `scan` | {actor} xác thực với máy chủ | (như danh sách) | (không có) | - |
| `ADMISSION_ACCEPTED` | Cho vào cổng | Máy quét xác nhận vé hợp lệ và cho khách vào. | S=i | `check` | {actor} cho một khách vào cổng | {actor} cho vé {meta.ticket_id} vào cổng (lượt vào thứ {after.entry_no}) | Lượt vào thứ, Vé | record_id, request_fingerprint_prefix, legacy_source, legacy_id, historical_import, actor_state |
| `ADMISSION_REJECTED` | Từ chối vào cổng | Máy quét từ chối vé: sai chữ ký, sai sự kiện, hết giờ hiệu lực hoặc vé đã bị vô hiệu. | D=w | `stop` | {actor} từ chối một vé | {actor} từ chối vé {meta.ticket_id} | Vé, Kết quả | record_id, request_fingerprint_prefix, legacy_source, legacy_id, historical_import, actor_state |
| `ADMISSION_DUPLICATE` | Vé bị quét trùng | Vé đã được dùng để vào trước đó nhưng lại được quét lần nữa. Có thể là khách quét lại, hoặc vé bị sao chép. | D=w | `copy` | {actor} phát hiện một vé bị quét trùng | {actor} phát hiện vé {meta.ticket_id} bị quét trùng, vé đã dùng trước đó | Vé, Kết quả | record_id, request_fingerprint_prefix, legacy_source, legacy_id, historical_import, actor_state |
| `ADMISSION_IDEMPOTENT_REPLAY` | Máy quét gửi lại lượt quét | Máy quét gửi lại đúng lượt quét cũ (do mạng chập chờn). Không tính thêm lượt vào. | S=i | `refresh` | {actor} gửi lại một lượt quét (không tính thêm) | (như danh sách) | (không có) | - |
| `ADMISSION_IDEMPOTENCY_CONFLICT` | Xung đột mã yêu cầu quét | Cùng mã yêu cầu nhưng nội dung khác nhau: máy quét hoặc mạng có thể đang bị can thiệp. | D=c | `alert` | {actor} gửi hai yêu cầu quét khác nhau với cùng một mã | {actor} gửi yêu cầu quét xung đột cho vé {meta.ticket_id} | Vé | request_fingerprint_prefix |
| `ADMISSION_REJECTED_UNAUTHENTICATED` | Máy quét lạ bị từ chối | Một thiết bị chưa đăng ký hoặc đã bị thu hồi cố quét vé. | D=w | `stop` | Thiết bị không xác thực cố quét vé — bị từ chối | (như danh sách) | Vé | record_id, legacy_source, legacy_id, historical_import, actor_state |
| `OFFLINE_AUTHORITY_DESIGNATED` (chưa phát) | Chỉ định cổng ngoại tuyến | Một thiết bị được giao quyền cho vào khi mất mạng. | S=n/D=w | `wifioff` | {actor} chỉ định thiết bị làm cổng ngoại tuyến | (như danh sách) | Trạng thái, Kỳ ủy quyền, Thiết bị | - |
| `OFFLINE_AUTHORITY_STATE_CHANGED` (chưa phát) | Đổi trạng thái quyền ngoại tuyến | Quyền ngoại tuyến của thiết bị chuyển trạng thái (ví dụ ACTIVE sang SUSPENDED). | S=n | `wifioff` | Quyền ngoại tuyến đổi trạng thái | Quyền ngoại tuyến: {before.state} thành {after.state} | Trước, Sau, Kỳ ủy quyền, Lý do | device_id |
| `OFFLINE_AUTHORITY_CLOSED` (chưa phát) | Đóng quyền ngoại tuyến | Quyền ngoại tuyến kết thúc sau khi đối chiếu xong. | S=n | `wifioff` | Quyền ngoại tuyến được đóng | Quyền ngoại tuyến được đóng: {after.resolution} | Kết luận | device_id, evidence_kind, evidence_ref_digest |
| `OFFLINE_SNAPSHOT_CREATED` (chưa phát) | Tạo gói dữ liệu ngoại tuyến | Máy chủ tạo gói danh sách vé bị chặn gửi cho thiết bị ngoại tuyến. | S=i | `list` | Tạo gói dữ liệu ngoại tuyến | Tạo gói dữ liệu ngoại tuyến v{after.version} ({after.denied_count} vé bị chặn) | Phiên bản, Vé bị chặn | designation_id, deny_digest |
| `CLOCK_UNCERTAINTY_OBSERVED` | Đồng hồ thiết bị lệch | Giờ trên thiết bị khác giờ máy chủ nhiều hơn mức cho phép, nên giờ quét ngoại tuyến kém tin cậy. | S=w | `clock` | {actor} có đồng hồ lệch so với máy chủ | (như danh sách) | (không có) | - |
| `LOCAL_PROVISIONAL_ADMISSION_OBSERVED` (chưa phát) | Cho vào tạm thời (ngoại tuyến) | Thiết bị mất mạng tự cho khách vào. Đây chỉ là ghi nhận TẠM THỜI, chưa được máy chủ xác nhận. | O=n | `eye` | {actor} cho vào TẠM THỜI khi mất mạng | {actor} cho vé {meta.ticket_id} vào tạm thời ({after.local_decision}), chờ máy chủ xác nhận | Quyết định tại cổng, Kết luận của máy chủ, Đối chiếu, Giờ thiết bị ghi, Giờ máy chủ nhận, Vé | offline_seq, designation_id, authority_epoch, source, local_reason, record_id |
| `SYNC_BATCH_RECEIVED` (chưa phát) | Nhận lô đồng bộ | Thiết bị gửi một lô quan sát ngoại tuyến lên máy chủ. | S=i/F=w | `refresh` | {actor} gửi lô đồng bộ | {actor} gửi lô đồng bộ {after.item_count} bản ghi | Số bản ghi, Lô cuối | designation_id, authority_epoch |
| `SYNC_BATCH_ACKNOWLEDGED` (chưa phát) | Xác nhận lô đồng bộ | Máy chủ xác nhận đã nhận lô đồng bộ. | S=i | `check` | Máy chủ xác nhận lô đồng bộ | Máy chủ xác nhận {after.acked_count}/{after.item_count} bản ghi | Gửi, Đã nhận | designation_id, authority_epoch |
| `SYNC_CONFLICT_DETECTED` (chưa phát) | Xung đột khi đồng bộ | Lượt vào ngoại tuyến mâu thuẫn với dữ liệu máy chủ (ví dụ vé đã được dùng ở cổng khác). | D=w | `alert` | Phát hiện xung đột khi đồng bộ | Xung đột ở bản ghi ngoại tuyến số {meta.offline_seq} | Bản ghi số | batch_id, designation_id, authority_epoch |
| `OFFLINE_OBSERVATIONS_RECOVERED` (chưa phát) | Khôi phục quan sát ngoại tuyến | Quản trị viên lấy lại hàng đợi quan sát từ một thiết bị đã bị thu hồi. | S=n | `refresh` | {actor} khôi phục dữ liệu ngoại tuyến | {actor} khôi phục {after.item_count} quan sát ngoại tuyến | Số quan sát | device_id, batch_id |
| `AUDIT_SENSITIVE_READ` | Xem chi tiết nhật ký | Một quản trị viên mở chi tiết một bản ghi hoặc một chuỗi truy vết. Chính việc xem này cũng được ghi lại. | S=i/D=w | `eye` | {actor} xem chi tiết nhật ký | {actor} xem chi tiết nhật ký ({meta.target_kind}, {meta.result_count} kết quả) | Đã xem, Số kết quả | - |
| `AUDIT_REPLAY_REQUESTED` | Yêu cầu phát lại | Quản trị viên yêu cầu nạp lại các bản ghi bị thiếu từ dịch vụ nguồn. | S=n/D=w | `refresh` | {actor} yêu cầu phát lại bản ghi | {actor} yêu cầu phát lại {meta.requested_count} bản ghi | Số bản ghi | - |
| `AUDIT_EXPORT_CREATED` | Xuất nhật ký | Quản trị viên xuất nhật ký ra tệp CSV hoặc NDJSON. | S=n/D=w | `download` | {actor} xuất nhật ký | {actor} xuất {meta.row_count} bản ghi ({meta.format}) | Số dòng, Định dạng, Bộ lọc dùng | - |
| `EMAIL_VERIFIED` | Xác minh email | Người dùng bấm liên kết xác minh email. | S=i/F=w | `check` | {target} xác minh email | (như danh sách) | Email đã xác minh | - |
| `PASSWORD_RESET_REQUESTED` | Yêu cầu đặt lại mật khẩu | Ai đó yêu cầu liên kết đặt lại mật khẩu. Nhiều yêu cầu liên tiếp có thể là dấu hiệu lạm dụng. | S=n/D=w | `lock` | Yêu cầu đặt lại mật khẩu cho {target} | (như danh sách) | Lần được gộp | reset_window_seconds, window_seconds |
| `EMAIL_VERIFICATION_REQUESTED` | Yêu cầu gửi email xác minh | Hệ thống gửi (hoặc từ chối gửi) email xác minh. Các yêu cầu dồn dập được gộp. | S=i/D=w | `send` | Gửi email xác minh cho {target} | (như danh sách) | Lần được gộp | window_seconds |
| `TOKEN_REFRESHED` | Gia hạn phiên đăng nhập | Ứng dụng tự gia hạn phiên đăng nhập của người dùng. Rất thường xuyên, thường chỉ là tiếng ồn nền. | S=i/D=w | `refresh` | Phiên của {actor} được gia hạn | (như danh sách) | Lần được gộp | auth_method, window_seconds |
| `TICKET_TYPE_CREATED` | Tạo loại vé | Ban tổ chức thêm một hạng vé cho sự kiện. | S=i/D=w | `ticket` | {actor} tạo loại vé | {actor} tạo loại vé “{after.name}” giá {after.price_cents} | Tên loại vé, Giá, Số lượng, Lượt vào tối đa, Vé trong gói | - |
| `COUPON_CREATED` | Tạo mã giảm giá | Một mã giảm giá mới được tạo. | S=i/D=w | `gift` | {actor} tạo mã giảm giá | {actor} tạo mã giảm {after.discount_value} ({after.discount_type}) | Loại giảm, Mức giảm, Số lượt tối đa, Đang bật | ticket_type_id |
| `COUPON_UPDATED` | Sửa mã giảm giá | Mã giảm giá được bật, tắt hoặc chỉnh. | S=i/D=w | `gift` | {actor} sửa mã giảm giá | {actor} sửa mã giảm giá (đang bật: {after.active}) | Trước (đang bật), Sau (đang bật) | - |
| `GUESTS_INVITED` | Mời khách | Ban tổ chức gửi vé mời cho khách. | S=i/D=w | `gift` | {actor} mời khách | {actor} mời {after.guest_count} khách | Số khách | ticket_type_id |
| `EVENT_IMAGE_UPLOADED` | Tải ảnh sự kiện | Ảnh banner của sự kiện được tải lên. | S=i/D=w | `brush` | {actor} tải ảnh sự kiện | (như danh sách) | Trạng thái | image_id |
| `TICKET_RESENT` | Gửi lại vé | Email chứa vé được gửi lại cho chủ vé. | S=i | `send` | {actor} gửi lại email vé {target} | (như danh sách) | Người yêu cầu | - |
| `WAITLIST_ENTRY_CHANGED` | Danh sách chờ thay đổi | Một người trong danh sách chờ được thêm, mời mua hoặc rút. | S=i | `bell` | Danh sách chờ thay đổi | Danh sách chờ: {before.status} thành {after.status} ({meta.quantity} vé) | Trước, Sau, Số vé | ticket_type_id |
| `FINANCIAL_CASE_ACKNOWLEDGED` | Xác nhận đã xem hồ sơ tài chính | Một quản trị viên xác nhận đã xem hồ sơ (chưa quyết định). | S=i/D=w | `eye` | {actor} xác nhận đã xem hồ sơ {target} | (như danh sách) | Trước, Sau | disposition_id, payment_request_id, legacy_source, legacy_id, historical_import, actor_state |
| `REPORT_EXPORTED` | Xuất báo cáo | Một báo cáo (doanh thu, người tham dự...) được xuất ra tệp. | S=n/D=w | `download` | {actor} xuất báo cáo | {actor} xuất báo cáo {meta.report_kind} ({meta.format}) | Loại báo cáo, Định dạng | - |

Ghi chú: `S/F/D/O` = SUCCESS/FAILURE/DENIED/OBSERVED; `i/n/w/c` = info/notice/warning/critical. "(chưa phát)" = catalog ghi *DESIGN ONLY* (BATCH-08), chưa xuất hiện trong dữ liệu nhưng UI phải sẵn sàng.

## 3. Kết quả (outcome)

| Mã | Nhãn | Biểu tượng | Ý nghĩa |
|---|---|---|---|
| `SUCCESS` | Thành công | `check` | Việc đã được thực hiện đúng như yêu cầu. |
| `FAILURE` | Lỗi hệ thống | `alert` | Hệ thống gặp sự cố khi xử lý. Không phải do bị chính sách từ chối. |
| `DENIED` | Bị từ chối | `stop` | Chính sách, quyền hoặc thông tin xác thực không cho phép việc này. |
| `OBSERVED` | Ghi nhận (chưa xác thực) | `eye` | Chỉ ghi nhận quan sát từ thiết bị, chưa phải quyết định của máy chủ. |

DENIED (bát giác) khác FAILURE (tam giác). OBSERVED luôn kèm nhãn "chưa xác thực".

## 4. Lý do (reasonCode)

Mã lạ: hiện nguyên mã trong chip xám.

| Mã | Tiếng Việt |
|---|---|
| `INVALID_CREDENTIALS` | Sai email hoặc mật khẩu |
| `UNKNOWN_ACCOUNT` | Tài khoản không tồn tại |
| `ACCOUNT_LOCKED` | Tài khoản đang bị khóa |
| `ACCOUNT_THROTTLED` | Đang bị giới hạn thử mật khẩu |
| `RATE_LIMITED` | Quá nhiều yêu cầu trong thời gian ngắn |
| `INVALID_TOKEN` | Mã xác thực không hợp lệ |
| `INVALID_REFRESH_TOKEN` | Phiên đăng nhập không hợp lệ |
| `PASSWORD_POLICY` | Mật khẩu không đạt yêu cầu |
| `EMAIL_ALREADY_REGISTERED` | Email đã được đăng ký |
| `LAST_ADMIN_PROTECTION` | Không thể bỏ quản trị viên cuối cùng |
| `TARGET_NOT_FOUND` | Không tìm thấy đối tượng |
| `UNEXPECTED_ERROR` | Lỗi không dự kiến |
| `ACCESS_DENIED` | Không đủ quyền |
| `ANONYMOUS_DENIAL_OVERFLOW` | Quá nhiều lần bị từ chối ẩn danh (đã gộp) |
| `NOT_FOUND_OR_NOT_PERMITTED` | Không tìm thấy hoặc không có quyền |
| `FORBIDDEN` | Không được phép |
| `INVALID_TRANSITION` | Không thể chuyển sang trạng thái này |
| `INVALID_STATE` | Trạng thái hiện tại không cho phép |
| `ALREADY_EXISTS` | Đã tồn tại |
| `NOT_ELIGIBLE` | Không đủ điều kiện |
| `SOLD_OUT` | Đã hết vé |
| `ACTIVE_RESERVATION_LIMIT` | Đang giữ quá số đơn cho phép |
| `EMAIL_NOT_VERIFIED` | Email chưa xác minh |
| `TRANSFER_NOT_ALLOWED` | Vé không được phép chuyển |
| `MANUAL_VOID` | Vô hiệu thủ công |
| `IDEMPOTENCY_KEY_REUSED` | Mã yêu cầu bị dùng lại với nội dung khác |
| `INVALID_SIGNATURE` | Chữ ký mã QR không hợp lệ |
| `WRONG_EVENT` | Vé thuộc sự kiện khác |
| `EXPIRED_WINDOW` | Ngoài khung giờ vào cổng |
| `TICKET_VOIDED` | Vé đã bị vô hiệu |
| `DEVICE_NOT_FOUND` | Thiết bị không tồn tại |
| `DEVICE_REVOKED` | Thiết bị đã bị thu hồi |
| `DUPLICATE` | Vé đã được dùng |

## 5. Miền, nguồn, tác nhân, đối tượng

| Miền | Nhãn | Biểu tượng |
|---|---|---|
| `IDENTITY` | Tài khoản | `user` |
| `CATALOG` | Sự kiện & vé | `calendar` |
| `PAYMENT` | Thanh toán | `money` |
| `CHECKIN` | Cổng vào | `scan` |
| `OFFLINE` | Ngoại tuyến | `wifioff` |
| `AUDIT` | Quản trị audit | `shield` |
| `REPORTING` | Báo cáo | `chart` |

| Nguồn | Nhãn |
|---|---|
| `identity-service` | Dịch vụ tài khoản |
| `ticketing-platform` | Dịch vụ bán vé |
| `audit-service` | Dịch vụ audit |

| Loại tác nhân | Nhãn | Biểu tượng | Ghi chú |
|---|---|---|---|
| `USER` | Người dùng | `user` |  |
| `DEVICE` | Thiết bị cổng | `scan` |  |
| `SYSTEM` | Hệ thống | `settings` |  |
| `UNAUTHENTICATED` | Chưa đăng nhập | `lock` | id luôn null |

| Loại đối tượng | Tên gọi |
|---|---|
| `USER` | tài khoản |
| `EVENT` | sự kiện |
| `RESERVATION` | đơn giữ chỗ |
| `TICKET` | vé |
| `PAYMENT` | thanh toán |
| `FINANCIAL_CASE` | hồ sơ tài chính |
| `DEVICE` | thiết bị cổng |
| `ADMISSION` | lượt vào cổng |
| `OFFLINE_DESIGNATION` | quyền ngoại tuyến |
| `OFFLINE_SNAPSHOT` | gói ngoại tuyến |
| `OFFLINE_OBSERVATION` | quan sát ngoại tuyến |
| `SYNC_BATCH` | lô đồng bộ |
| `TICKET_TYPE` | loại vé |
| `COUPON` | mã giảm giá |
| `EVENT_IMAGE` | ảnh sự kiện |
| `WAITLIST_ENTRY` | mục chờ |
| `AUDIT_QUERY` | truy vấn audit |
| `AUDIT_REPLAY` | lần phát lại |
| `AUDIT_EXPORT` | lần xuất |
| `REPORT_EXPORT` | lần xuất báo cáo |

## 6. Lỗi tiếp nhận (ingestion-failures.kind)

| Mã | Nhãn | Mức | Giải thích | Việc cần làm |
|---|---|---|---|---|
| `INVALID_SCHEMA` | Bản ghi sai định dạng | warning | Dịch vụ nguồn gửi bản ghi không đúng khuôn mẫu audit nên trung tâm không lưu. | Báo đội phát triển sửa dịch vụ nguồn, sau đó phát lại bản ghi. |
| `FORBIDDEN_FIELD` | Bản ghi chứa trường bị cấm | critical | Bản ghi mang trường không được phép (ví dụ mật khẩu, token). Trung tâm từ chối để không lưu dữ liệu nhạy cảm. | Báo đội bảo mật ngay. Không phát lại cho đến khi nguồn được sửa. |
| `INTEGRITY_CONFLICT` | Bản ghi bị sửa so với bản đã lưu | critical | Cùng mã bản ghi nhưng nội dung khác bản đã lưu. Bản gốc được giữ nguyên. | Dấu hiệu nghiêm trọng: chuyển cho Technical Lead xem xét. Đừng phát lại bản ghi này. |
| `SEQ_COLLISION` | Trùng số thứ tự nguồn | warning | Hai bản ghi khác nhau cùng số thứ tự từ một nguồn. | Báo đội phát triển kiểm tra dịch vụ nguồn. |
| `SOURCE_MISMATCH` | Sai dịch vụ nguồn | warning | Bản ghi khai báo nguồn khác với nguồn thực sự gửi nó. | Báo đội phát triển sửa cấu hình nguồn. |
| `UNEXPECTED_ERROR` | Lỗi xử lý không dự kiến | warning | Trung tâm gặp lỗi lạ khi xử lý bản ghi. | Thử phát lại sau; nếu lặp lại, báo đội phát triển. |
| `DESERIALIZATION` | Không đọc được nội dung | warning | Nội dung gửi lên không phải JSON hợp lệ. | Báo đội phát triển sửa dịch vụ nguồn. |

## 7. Mục đối soát (reconciliation items.kind)

| Mã | Nhãn | Mức | Giải thích | Việc cần làm |
|---|---|---|---|---|
| `NOT_YET_PUBLISHED` | Chưa gửi đi | info | Dịch vụ nguồn đã ghi nhưng chưa gửi sang trung tâm. | Thường tự hết. Chỉ cần theo dõi nếu kéo dài. |
| `PUBLISHED_NOT_INGESTED` | Đã gửi, chưa kịp nhận | info | Đã gửi đi nhưng trung tâm chưa nhận, vẫn trong thời gian chờ cho phép. | Chờ vài phút; lần đối soát sau sẽ tự cập nhật. |
| `IN_DLT` | Nằm trong hàng lỗi | warning | Bản ghi bị từ chối khi nhận và nằm ở hàng lỗi. | Xem mục Lỗi tiếp nhận, sửa nguyên nhân, rồi mới phát lại. |
| `MISSING_IN_CENTRAL` | Mất ở trung tâm | warning | Nguồn đã gửi đi từ lâu nhưng trung tâm không có bản ghi. Đây là trường hợp phát lại được. | Phát lại: trung tâm lấy lại bản ghi từ nguồn, không lặp lại giao dịch nghiệp vụ. |
| `CONFLICT` | Nội dung khác nhau | critical | Hai bên đều có bản ghi nhưng nội dung (dấu vân tay) khác nhau. | Không phát lại. Ghi chú đang điều tra và chuyển Technical Lead. |
| `SOURCE_UNAVAILABLE` | Không hỏi được nguồn | warning | Lần đối soát không liên lạc được dịch vụ nguồn nên không kết luận gì. | Kiểm tra dịch vụ nguồn đang chạy, rồi chờ lần chạy tiếp theo. |
| `ORPHAN_IN_CENTRAL` | Có ở trung tâm nhưng nguồn không có | critical | Trung tâm giữ một bản ghi mà nguồn không hề có. Có thể là bản ghi giả hoặc nguồn bị lùi dữ liệu. | Dấu hiệu nghiêm trọng: chuyển cho Technical Lead. Không phát lại. |

Chỉ `MISSING_IN_CENTRAL` phát lại được (`POST /replay` trả `NOT_ELIGIBLE` cho loại khác).

## 8. Trạng thái lần chạy, rà soát, kết quả phát lại

| Nhóm | Mã | Nhãn |
|---|---|---|
| Lần chạy | `RUNNING` | Đang chạy |
| Lần chạy | `COMPLETED` | Hoàn tất |
| Lần chạy | `SOURCE_UNAVAILABLE` | Không liên lạc được nguồn |
| Lần chạy | `FAILED` | Thất bại |
| Rà soát | `INVESTIGATING` | Đang điều tra: Chưa kết luận, đang tìm nguyên nhân. |
| Rà soát | `ACKNOWLEDGED` | Đã xác nhận: Quản trị viên đã biết và chấp nhận theo dõi. Mục vẫn mở. |
| Phát lại | `INSERTED` | Đã nạp lại |
| Phát lại | `DUPLICATE` | Đã có sẵn |
| Phát lại | `REPLAYED` | Đã nạp lại |
| Phát lại | `ALREADY_PRESENT` | Đã có sẵn |
| Phát lại | `NOT_ELIGIBLE` | Không đủ điều kiện (chỉ mục Mất ở trung tâm) |
| Phát lại | `SOURCE_UNAVAILABLE` | Không liên lạc được nguồn |
| Phát lại | `SKIPPED_SOURCE_UNAVAILABLE` | Bỏ qua vì nguồn không phản hồi |
| Phát lại | `SKIPPED_LEASE_LOST` | Bỏ qua vì mất quyền chạy |
| Phát lại | `UNRECOVERABLE` | Nguồn không còn bản ghi này |
| Phát lại | `ID_MISMATCH` | Mã bản ghi không khớp |
| Phát lại | `UNPARSEABLE` | Nội dung nguồn không đọc được |
| Phát lại | `QUARANTINED` | Bị cách ly, cần xem xét |

## 9. Nhãn trường payload

Khóa không phải fact chính vẫn hiện trong "Chi tiết đầy đủ" với nhãn dưới đây; khóa lạ hiện nguyên khóa.

| Khóa | Nhãn |
|---|---|
| `status` | Trạng thái |
| `roles` | Vai trò |
| `email_verified` | Email đã xác minh |
| `window_seconds` | Cửa sổ gộp (giây) |
| `auth_method` | Cách đăng nhập |
| `failed_attempts` | Số lần sai |
| `suppressed_count` | Lần được gộp |
| `sessions_revoked` | Phiên bị thu hồi |
| `throttle_seconds` | Thời gian chặn (giây) |
| `trigger` | Nguyên nhân |
| `legacy_source` | Nguồn bản ghi cũ |
| `legacy_id` | Mã bản ghi cũ |
| `historical_import` | Nhập từ lịch sử |
| `actor_state` | Trạng thái tác nhân |
| `title` | Tên sự kiện |
| `category` | Danh mục |
| `note` | Ghi chú |
| `changed_fields` | Trường đã đổi |
| `ticket_count` | Số vé |
| `total_cents` | Tổng tiền |
| `discount_cents` | Giảm giá |
| `coupon_applied` | Có dùng mã giảm giá |
| `ticket_type_id` | Mã loại vé |
| `source` | Nguồn |
| `coupon_id` | Mã giảm giá |
| `reservation_id` | Mã đơn |
| `new_ticket_id` | Vé mới |
| `transfer_count` | Lần chuyển |
| `provider` | Cổng thanh toán |
| `amount_cents` | Số tiền |
| `refund_state` | Tình trạng hoàn |
| `refund_kind` | Loại hoàn |
| `refund_request_id` | Mã yêu cầu hoàn |
| `state` | Trạng thái |
| `case_type` | Loại hồ sơ |
| `severity` | Mức độ |
| `payment_request_id` | Mã yêu cầu thanh toán |
| `disposition_id` | Mã quyết định |
| `disposition_action` | Quyết định |
| `entry_no` | Lượt vào thứ |
| `outcome` | Kết quả |
| `record_id` | Số bản ghi cổng |
| `request_fingerprint_prefix` | Dấu vân tay yêu cầu |
| `ticket_id` | Vé |
| `epoch` | Kỳ ủy quyền |
| `device_id` | Thiết bị |
| `reason` | Lý do |
| `resolution` | Kết luận |
| `evidence_kind` | Loại bằng chứng |
| `evidence_ref_digest` | Mã tham chiếu bằng chứng |
| `version` | Phiên bản |
| `denied_count` | Vé bị chặn |
| `designation_id` | Mã chỉ định |
| `deny_digest` | Mã tóm tắt danh sách chặn |
| `local_decision` | Quyết định tại cổng |
| `offline_seq` | Số thứ tự ngoại tuyến |
| `authority_epoch` | Kỳ ủy quyền |
| `client_reported_at` | Giờ thiết bị ghi |
| `server_received_at` | Giờ máy chủ nhận |
| `local_reason` | Lý do tại cổng |
| `authoritative_outcome` | Kết luận của máy chủ |
| `reconciliation_status` | Đối chiếu |
| `item_count` | Số bản ghi |
| `closing` | Lô cuối |
| `acked_count` | Đã nhận |
| `batch_id` | Mã lô |
| `target_kind` | Đã xem |
| `result_count` | Số kết quả |
| `requested_count` | Số bản ghi yêu cầu |
| `format` | Định dạng |
| `row_count` | Số dòng |
| `filter_names` | Bộ lọc dùng |
| `name` | Tên |
| `price_cents` | Giá |
| `quota` | Số lượng |
| `max_entries` | Lượt vào tối đa |
| `bundle_size` | Vé trong gói |
| `discount_type` | Loại giảm |
| `discount_value` | Mức giảm |
| `max_redemptions` | Số lượt tối đa |
| `active` | Đang bật |
| `guest_count` | Số khách |
| `image_id` | Mã ảnh |
| `requester_role` | Người yêu cầu |
| `quantity` | Số lượng |
| `report_kind` | Loại báo cáo |
| `revoked` | Đã thu hồi |
| `reset_window_seconds` | Cửa sổ đặt lại (giây) |
| `actor_id_source` | Nguồn tác nhân |

## 10. Mã lỗi API sang thông báo

| Mã | Thông báo |
|---|---|
| `INVALID_FILTER` | Bộ lọc không hợp lệ. Hãy kiểm tra lại giá trị đã nhập. |
| `RANGE_REQUIRED` | Cần chọn khoảng thời gian (tối đa 31 ngày), hoặc lọc theo một người, một đối tượng hay một mã truy vết. |
| `INVALID_LIMIT` | Số dòng mỗi trang không hợp lệ. |
| `INVALID_CURSOR` | Con trỏ trang đã hết hiệu lực, hãy tải lại từ đầu. |
| `INVALID_ID` | Mã không đúng định dạng. |
| `EVENT_NOT_FOUND` | Không tìm thấy bản ghi này. |
| `ITEM_NOT_FOUND` | Không tìm thấy mục đối soát. |
| `ITEM_ALREADY_CLOSED` | Mục này đã được đối soát đóng, không cần rà soát nữa. |
| `INVALID_JUSTIFICATION` | Lý do cần từ 10 đến 1000 ký tự. |
| `INVALID_REQUEST` | Yêu cầu không hợp lệ. |
| `INVALID_FORMAT` | Định dạng xuất không hỗ trợ. |
| `EXPORT_ALREADY_RUNNING` | Bạn đang có một lần xuất khác. Hãy đợi nó xong. |
| `EXPORT_TOO_LARGE` | Quá nhiều dòng để xuất một lần. Hãy thu hẹp khoảng thời gian hoặc bộ lọc. |
| `REPLAY_ALREADY_RUNNING` | Đang có một lần phát lại khác. Hãy đợi nó xong. |
| `REPLAY_TOO_LARGE` | Chọn quá nhiều bản ghi cho một lần phát lại. |
| `REPLAY_UNAVAILABLE` | Chức năng phát lại chưa được bật trên môi trường này. |
| `SELF_AUDIT_UNAVAILABLE` | Không ghi được dấu vết việc xem nên hệ thống từ chối trả dữ liệu (bảo vệ an toàn). |
| `REVIEW_UNAVAILABLE` | Chưa lưu được ghi chú rà soát. Thử lại sau. |
| `FORBIDDEN` | Chỉ quản trị viên đang hoạt động mới được dùng Trung tâm audit. |
