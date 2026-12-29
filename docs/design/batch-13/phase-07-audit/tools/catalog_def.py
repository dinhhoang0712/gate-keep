# -*- coding: utf-8 -*-
"""Human catalog for the Audit Center. Every action in backend/audit-contract/.../audit-event-catalog.csv MUST appear here (build_data.py asserts it).
Template language: {actor} {target} {reason} {outcome} resolve from the list DTO (always available).
{after.x} {before.x} {meta.x} resolve from the DETAIL DTO only (payload is not in list rows)."""

# action: (label, explain, icon, severity(S,F,D,O), list_template_success, detail_template_success, keyfacts[(path,label,fmt)], technical[paths])
# severity letters: i=info n=notice w=warning c=critical ; order = SUCCESS,FAILURE,DENIED,OBSERVED
A = {}
def add(action, label, explain, icon, sev, t, td=None, facts=(), tech=(), tf=None):
    A[action] = dict(label=label, explain=explain, icon=icon, sev=sev, t=t, td=td or t, facts=list(facts), tech=list(tech), tf=tf or {})

add("USER_REGISTERED","Đăng ký tài khoản","Một người dùng mới tạo tài khoản, hoặc yêu cầu đăng ký bị từ chối (ví dụ email đã tồn tại).","user","inww",
    "{actor} đăng ký tài khoản mới", "{actor} đăng ký tài khoản mới (vai trò {after.roles})",
    [("after.roles","Vai trò","list"),("after.status","Trạng thái","enum"),("after.email_verified","Email đã xác minh","bool")],["metadata.window_seconds"])
add("LOGIN","Đăng nhập","Một lần đăng nhập. Đăng nhập thành công liên tiếp được gộp theo cửa sổ thời gian để nhật ký không bị ngập.","lock","inww",
    "{actor} đăng nhập", "{actor} đăng nhập[[ (gộp thêm {meta.suppressed_count} lần tương tự)]]",
    [("meta.auth_method","Cách đăng nhập","enum"),("meta.failed_attempts","Số lần sai trước đó","int"),("meta.suppressed_count","Lần được gộp","int")],["metadata.window_seconds"],
    tf={"FAILURE":"{actor} đăng nhập không thành công — {reason}","DENIED":"Đăng nhập bị chặn — {reason}"})
add("ACCOUNT_LOCKED","Tài khoản bị khóa","Hệ thống tự khóa tài khoản sau nhiều lần đăng nhập sai để chống dò mật khẩu.","lock","wwww",
    "Tài khoản {target} bị khóa tự động", "Tài khoản {target} bị khóa sau {before.failed_attempts} lần đăng nhập sai",
    [("before.failed_attempts","Số lần sai","int"),("after.status","Trạng thái mới","enum"),("after.sessions_revoked","Phiên bị thu hồi","int")],["metadata.trigger","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("ADMIN_PASSWORD_THROTTLED","Giới hạn thử mật khẩu quản trị","Tài khoản quản trị bị nhập sai mật khẩu nhiều lần nên hệ thống tạm chặn thử tiếp. Đây là dấu hiệu dò mật khẩu.","shield","cccc",
    "Tài khoản quản trị {target} bị tạm chặn thử mật khẩu", "Tài khoản quản trị {target} bị chặn thử mật khẩu {after.throttle_seconds} giây sau {before.failed_attempts} lần sai",
    [("before.failed_attempts","Số lần sai","int"),("after.throttle_seconds","Thời gian chặn","sec")],["metadata.trigger","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("ROLE_CHANGED","Đổi vai trò người dùng","Quyền của một tài khoản được thay đổi (ví dụ USER thành ORGANIZER).","user","nwwi",
    "{actor} đổi vai trò của {target}", "{actor} đổi vai trò của {target}: {before.roles} thành {after.roles}",
    [("before.roles","Vai trò cũ","list"),("after.roles","Vai trò mới","list")],["metadata.legacy_source","metadata.legacy_id","metadata.actor_id_source","metadata.historical_import","metadata.actor_state"])
add("ACCOUNT_STATUS_CHANGED","Đổi trạng thái tài khoản","Một quản trị viên khóa, mở khóa hoặc kích hoạt tài khoản.","user","nwwi",
    "{actor} đổi trạng thái tài khoản {target}", "{actor} đổi trạng thái tài khoản {target}: {before.status} thành {after.status}",
    [("before.status","Trạng thái cũ","enum"),("after.status","Trạng thái mới","enum"),("after.sessions_revoked","Phiên bị thu hồi","int")],["metadata.legacy_source","metadata.legacy_id","metadata.actor_id_source","metadata.historical_import","metadata.actor_state"])
add("PASSWORD_RESET_COMPLETED","Đặt lại mật khẩu","Người dùng hoàn tất đặt lại mật khẩu bằng liên kết trong email.","lock","nwii",
    "{target} đặt lại mật khẩu", None,[("before.status","Trạng thái trước","enum"),("after.sessions_revoked","Phiên bị thu hồi","int")],[])
add("REFRESH_TOKEN_REVOKED","Thu hồi phiên đăng nhập","Một phiên đăng nhập bị chấm dứt (đăng xuất, đổi mật khẩu hoặc khóa tài khoản).","x","iiii",
    "Phiên đăng nhập của {target} bị thu hồi", None,[("meta.reason","Lý do","enum")],[])
add("EMAIL_VERIFIED","Xác minh email","Người dùng bấm liên kết xác minh email.","check","iwii",
    "{target} xác minh email", None,[("after.email_verified","Email đã xác minh","bool")],[])
add("EMAIL_VERIFICATION_REQUESTED","Yêu cầu gửi email xác minh","Hệ thống gửi (hoặc từ chối gửi) email xác minh. Các yêu cầu dồn dập được gộp.","send","iiwi",
    "Gửi email xác minh cho {target}", None,[("meta.suppressed_count","Lần được gộp","int")],["metadata.window_seconds"])
add("PASSWORD_RESET_REQUESTED","Yêu cầu đặt lại mật khẩu","Ai đó yêu cầu liên kết đặt lại mật khẩu. Nhiều yêu cầu liên tiếp có thể là dấu hiệu lạm dụng.","lock","niwi",
    "Yêu cầu đặt lại mật khẩu cho {target}", None,[("meta.suppressed_count","Lần được gộp","int")],["metadata.reset_window_seconds","metadata.window_seconds"])
add("TOKEN_REFRESHED","Gia hạn phiên đăng nhập","Ứng dụng tự gia hạn phiên đăng nhập của người dùng. Rất thường xuyên, thường chỉ là tiếng ồn nền.","refresh","iiwi",
    "Phiên của {actor} được gia hạn", None,[("meta.suppressed_count","Lần được gộp","int")],["metadata.auth_method","metadata.window_seconds"])

add("EVENT_CREATED","Tạo sự kiện","Ban tổ chức tạo một sự kiện mới (chưa mở bán).","calendar","iiwi",
    "{actor} tạo một sự kiện", "{actor} tạo sự kiện “{after.title}”",[("after.title","Tên sự kiện","text"),("after.category","Danh mục","enum"),("after.status","Trạng thái","enum")],[])
add("EVENT_UPDATED","Sửa sự kiện","Thông tin sự kiện được chỉnh sửa.","calendar","iiwi",
    "{actor} sửa sự kiện {target}", "{actor} sửa sự kiện “{after.title}”",[("before.title","Tên cũ","text"),("after.title","Tên mới","text"),("meta.changed_fields","Trường đã đổi","list"),("meta.note","Ghi chú","text")],[])
add("EVENT_PUBLISHED","Mở bán sự kiện","Sự kiện chuyển sang trạng thái mở bán, người mua bắt đầu thấy và đặt vé.","calendar","nnwi",
    "{actor} mở bán sự kiện {target}", None,[("before.status","Trước","enum"),("after.status","Sau","enum")],[])
add("EVENT_CANCELLED","Hủy sự kiện","Sự kiện bị hủy. Vé đã bán cần được hoàn tiền.","calendar","wwwi",
    "{actor} hủy sự kiện {target}", None,[("before.status","Trước","enum"),("after.status","Sau","enum")],[])
add("RESERVATION_CREATED","Giữ chỗ","Người mua giữ chỗ vé trong thời gian ngắn trước khi thanh toán.","ticket","inni",
    "{actor} giữ chỗ vé", "{actor} giữ {after.ticket_count} vé, tổng {after.total_cents}",
    [("after.ticket_count","Số vé","int"),("after.total_cents","Tổng tiền","money"),("after.discount_cents","Giảm giá","money"),("after.coupon_applied","Có dùng mã giảm giá","bool")],["metadata.ticket_type_id","metadata.source","metadata.coupon_id"],
    tf={"DENIED":"{actor} không giữ chỗ được — {reason}"})
add("RESERVATION_CONFIRMED","Xác nhận đơn giữ chỗ","Thanh toán xong, đơn giữ chỗ được xác nhận và vé sẽ được phát hành.","check","iiii",
    "Đơn {target} được xác nhận", "Đơn {target} được xác nhận ({meta.ticket_count} vé)",[("meta.ticket_count","Số vé","int"),("after.status","Trạng thái","enum")],[])
add("RESERVATION_EXPIRED_OR_CANCELLED","Đơn hết hạn hoặc bị hủy","Đơn giữ chỗ quá hạn thanh toán hoặc bị hủy, vé được trả về kho.","clock","iiii",
    "Đơn {target} hết hạn hoặc bị hủy", "Đơn {target} hết hạn hoặc bị hủy, trả {meta.ticket_count} vé về kho",[("meta.ticket_count","Số vé trả lại","int")],["metadata.coupon_id"])
add("TICKET_ISSUED","Phát hành vé","Vé được tạo cho người mua sau khi đơn được xác nhận.","ticket","iiii",
    "Vé {target} được phát hành", None,[("after.status","Trạng thái","enum"),("after.source","Nguồn","enum")],["metadata.reservation_id","metadata.ticket_type_id"])
add("TICKET_VOIDED","Vô hiệu hóa vé","Vé bị vô hiệu: không còn dùng để vào cổng.","x","wwwi",
    "{actor} vô hiệu hóa vé {target}", None,[("before.status","Trước","enum"),("after.status","Sau","enum")],["metadata.reservation_id"])
add("TICKET_TRANSFERRED","Chuyển nhượng vé","Chủ vé chuyển vé cho người khác. Vé cũ bị thay bằng vé mới.","send","nnwi",
    "{actor} chuyển nhượng vé {target}", "{actor} chuyển nhượng vé {target} (lần {meta.transfer_count})",[("meta.transfer_count","Lần chuyển","int"),("before.status","Trước","enum"),("after.status","Sau","enum")],["metadata.new_ticket_id"])
add("TICKET_REFUNDED","Hoàn tiền vé","Vé được hoàn tiền và không còn hiệu lực.","money","nwwi",
    "Vé {target} được hoàn tiền", None,[("before.status","Trước","enum"),("after.status","Sau","enum")],["metadata.reservation_id"])
add("TICKET_TYPE_CREATED","Tạo loại vé","Ban tổ chức thêm một hạng vé cho sự kiện.","ticket","iiwi",
    "{actor} tạo loại vé", "{actor} tạo loại vé “{after.name}” giá {after.price_cents}",[("after.name","Tên loại vé","text"),("after.price_cents","Giá","money"),("after.quota","Số lượng","int"),("after.max_entries","Lượt vào tối đa","int"),("after.bundle_size","Vé trong gói","int")],[])
add("COUPON_CREATED","Tạo mã giảm giá","Một mã giảm giá mới được tạo.","gift","iiwi",
    "{actor} tạo mã giảm giá", "{actor} tạo mã giảm {after.discount_value} ({after.discount_type})",[("after.discount_type","Loại giảm","enum"),("after.discount_value","Mức giảm","int"),("after.max_redemptions","Số lượt tối đa","int"),("after.active","Đang bật","bool")],["metadata.ticket_type_id"])
add("COUPON_UPDATED","Sửa mã giảm giá","Mã giảm giá được bật, tắt hoặc chỉnh.","gift","iiwi",
    "{actor} sửa mã giảm giá", "{actor} sửa mã giảm giá (đang bật: {after.active})",[("before.active","Trước (đang bật)","bool"),("after.active","Sau (đang bật)","bool")],[])
add("GUESTS_INVITED","Mời khách","Ban tổ chức gửi vé mời cho khách.","gift","iiwi",
    "{actor} mời khách", "{actor} mời {after.guest_count} khách",[("after.guest_count","Số khách","int")],["metadata.ticket_type_id"])
add("EVENT_IMAGE_UPLOADED","Tải ảnh sự kiện","Ảnh banner của sự kiện được tải lên.","brush","iiwi",
    "{actor} tải ảnh sự kiện", None,[("after.status","Trạng thái","enum")],["metadata.image_id"])
add("TICKET_RESENT","Gửi lại vé","Email chứa vé được gửi lại cho chủ vé.","send","iiii",
    "{actor} gửi lại email vé {target}", None,[("meta.requester_role","Người yêu cầu","enum")],[])
add("WAITLIST_ENTRY_CHANGED","Danh sách chờ thay đổi","Một người trong danh sách chờ được thêm, mời mua hoặc rút.","bell","iiii",
    "Danh sách chờ thay đổi", "Danh sách chờ: {before.status} thành {after.status} ({meta.quantity} vé)",[("before.status","Trước","enum"),("after.status","Sau","enum"),("meta.quantity","Số vé","int")],["metadata.ticket_type_id"])

add("PAYMENT_CAPTURED_OR_CONFIRMED","Thanh toán","Thanh toán (thử nghiệm MOCK/FREE) được xác nhận hoặc bị lỗi.","money","iwni",
    "Thanh toán thành công", "Thanh toán {after.amount_cents} qua {after.provider} thành công",
    [("after.amount_cents","Số tiền","money"),("after.provider","Cổng thanh toán","enum"),("after.status","Trạng thái","enum")],["metadata.reservation_id"],
    tf={"FAILURE":"Thanh toán bị lỗi — {reason}"})
add("PAYMENT_REFUND_REQUESTED","Yêu cầu hoàn tiền","Một yêu cầu hoàn tiền được gửi đi.","refresh","nwwi",
    "{actor} yêu cầu hoàn tiền cho {target}", "{actor} yêu cầu hoàn tiền ({after.refund_kind})",[("after.refund_kind","Loại hoàn tiền","enum"),("after.refund_state","Tình trạng","enum")],["metadata.reservation_id","metadata.refund_request_id"])
add("FINANCIAL_CASE_OPENED","Mở hồ sơ tài chính","Hệ thống phát hiện một khoản bất thường (ví dụ tiền về nhưng đơn đã hết hạn) và mở hồ sơ để người có thẩm quyền xử lý.","alert","wwww",
    "Hệ thống mở hồ sơ tài chính {target}", "Hệ thống mở hồ sơ tài chính loại {after.case_type}, mức {after.severity}",[("after.case_type","Loại hồ sơ","enum"),("after.severity","Mức độ","enum"),("after.state","Trạng thái","enum")],["metadata.payment_request_id","metadata.reservation_id","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("FINANCIAL_CASE_DISPOSITION","Xử lý hồ sơ tài chính","Người có thẩm quyền ra quyết định cho hồ sơ tài chính (hoàn, bỏ qua, đánh dấu đã xử lý).","money","nnwi",
    "{actor} xử lý hồ sơ tài chính {target}", "{actor} xử lý hồ sơ: {meta.disposition_action}",[("meta.disposition_action","Quyết định","enum"),("before.state","Trước","enum"),("after.state","Sau","enum")],["metadata.disposition_id","metadata.payment_request_id","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("FINANCIAL_CASE_ACKNOWLEDGED","Xác nhận đã xem hồ sơ tài chính","Một quản trị viên xác nhận đã xem hồ sơ (chưa quyết định).","eye","iiwi",
    "{actor} xác nhận đã xem hồ sơ {target}", None,[("before.state","Trước","enum"),("after.state","Sau","enum")],["metadata.disposition_id","metadata.payment_request_id","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])

add("DEVICE_REGISTERED","Đăng ký thiết bị cổng","Một thiết bị quét vé được cấp quyền hoạt động.","scan","nnwi",
    "{actor} đăng ký thiết bị cổng {target}", None,[("after.status","Trạng thái","enum")],["metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("DEVICE_REVOKED","Thu hồi thiết bị cổng","Thiết bị quét bị thu quyền: mọi lần quét sau đó sẽ bị từ chối.","stop","wwwi",
    "{actor} thu hồi thiết bị cổng {target}", None,[("before.status","Trước","enum"),("after.status","Sau","enum")],["metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("DEVICE_AUTHENTICATED","Thiết bị cổng xác thực","Máy quét xác thực với máy chủ trước khi quét.","scan","iwwi",
    "{actor} xác thực với máy chủ", None,[],[], tf={"FAILURE":"Thiết bị {actor} xác thực không thành công"})
add("ADMISSION_ACCEPTED","Cho vào cổng","Máy quét xác nhận vé hợp lệ và cho khách vào.","check","iiii",
    "{actor} cho một khách vào cổng", "{actor} cho vé {meta.ticket_id} vào cổng (lượt vào thứ {after.entry_no})",[("after.entry_no","Lượt vào thứ","int"),("meta.ticket_id","Vé","id")],["metadata.record_id","metadata.request_fingerprint_prefix","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("ADMISSION_REJECTED","Từ chối vào cổng","Máy quét từ chối vé: sai chữ ký, sai sự kiện, hết giờ hiệu lực hoặc vé đã bị vô hiệu.","stop","wwwi",
    "{actor} từ chối một vé", "{actor} từ chối vé {meta.ticket_id}",[("meta.ticket_id","Vé","id"),("after.outcome","Kết quả","enum")],["metadata.record_id","metadata.request_fingerprint_prefix","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("ADMISSION_DUPLICATE","Vé bị quét trùng","Vé đã được dùng để vào trước đó nhưng lại được quét lần nữa. Có thể là khách quét lại, hoặc vé bị sao chép.","copy","wwwi",
    "{actor} phát hiện một vé bị quét trùng", "{actor} phát hiện vé {meta.ticket_id} bị quét trùng, vé đã dùng trước đó",[("meta.ticket_id","Vé","id"),("after.outcome","Kết quả","enum")],["metadata.record_id","metadata.request_fingerprint_prefix","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])
add("ADMISSION_IDEMPOTENT_REPLAY","Máy quét gửi lại lượt quét","Máy quét gửi lại đúng lượt quét cũ (do mạng chập chờn). Không tính thêm lượt vào.","refresh","iiii",
    "{actor} gửi lại một lượt quét (không tính thêm)", None,[],[])
add("ADMISSION_IDEMPOTENCY_CONFLICT","Xung đột mã yêu cầu quét","Cùng mã yêu cầu nhưng nội dung khác nhau: máy quét hoặc mạng có thể đang bị can thiệp.","alert","cccc",
    "{actor} gửi hai yêu cầu quét khác nhau với cùng một mã", "{actor} gửi yêu cầu quét xung đột cho vé {meta.ticket_id}",[("meta.ticket_id","Vé","id")],["metadata.request_fingerprint_prefix"])
add("ADMISSION_REJECTED_UNAUTHENTICATED","Máy quét lạ bị từ chối","Một thiết bị chưa đăng ký hoặc đã bị thu hồi cố quét vé.","stop","wwwi",
    "Thiết bị không xác thực cố quét vé — bị từ chối", None,[("meta.ticket_id","Vé","id")],["metadata.record_id","metadata.legacy_source","metadata.legacy_id","metadata.historical_import","metadata.actor_state"])

add("OFFLINE_AUTHORITY_DESIGNATED","Chỉ định cổng ngoại tuyến","Một thiết bị được giao quyền cho vào khi mất mạng.","wifioff","nnwi",
    "{actor} chỉ định thiết bị làm cổng ngoại tuyến", None,[("after.state","Trạng thái","enum"),("after.epoch","Kỳ ủy quyền","int"),("meta.device_id","Thiết bị","id")],[])
add("OFFLINE_AUTHORITY_STATE_CHANGED","Đổi trạng thái quyền ngoại tuyến","Quyền ngoại tuyến của thiết bị chuyển trạng thái (ví dụ ACTIVE sang SUSPENDED).","wifioff","nnwi",
    "Quyền ngoại tuyến đổi trạng thái", "Quyền ngoại tuyến: {before.state} thành {after.state}",[("before.state","Trước","enum"),("after.state","Sau","enum"),("after.epoch","Kỳ ủy quyền","int"),("meta.reason","Lý do","enum")],["metadata.device_id"])
add("OFFLINE_AUTHORITY_CLOSED","Đóng quyền ngoại tuyến","Quyền ngoại tuyến kết thúc sau khi đối chiếu xong.","wifioff","nnwi",
    "Quyền ngoại tuyến được đóng", "Quyền ngoại tuyến được đóng: {after.resolution}",[("after.resolution","Kết luận","enum")],["metadata.device_id","metadata.evidence_kind","metadata.evidence_ref_digest"])
add("OFFLINE_SNAPSHOT_CREATED","Tạo gói dữ liệu ngoại tuyến","Máy chủ tạo gói danh sách vé bị chặn gửi cho thiết bị ngoại tuyến.","list","iiii",
    "Tạo gói dữ liệu ngoại tuyến", "Tạo gói dữ liệu ngoại tuyến v{after.version} ({after.denied_count} vé bị chặn)",[("after.version","Phiên bản","int"),("after.denied_count","Vé bị chặn","int")],["metadata.designation_id","metadata.deny_digest"])
add("CLOCK_UNCERTAINTY_OBSERVED","Đồng hồ thiết bị lệch","Giờ trên thiết bị khác giờ máy chủ nhiều hơn mức cho phép, nên giờ quét ngoại tuyến kém tin cậy.","clock","wwwi",
    "{actor} có đồng hồ lệch so với máy chủ", None,[],[])
add("LOCAL_PROVISIONAL_ADMISSION_OBSERVED","Cho vào tạm thời (ngoại tuyến)","Thiết bị mất mạng tự cho khách vào. Đây chỉ là ghi nhận TẠM THỜI, chưa được máy chủ xác nhận.","eye","nnnn",
    "{actor} cho vào TẠM THỜI khi mất mạng", "{actor} cho vé {meta.ticket_id} vào tạm thời ({after.local_decision}), chờ máy chủ xác nhận",
    [("after.local_decision","Quyết định tại cổng","enum"),("meta.authoritative_outcome","Kết luận của máy chủ","enum"),("meta.reconciliation_status","Đối chiếu","enum"),("meta.client_reported_at","Giờ thiết bị ghi","time"),("meta.server_received_at","Giờ máy chủ nhận","time"),("meta.ticket_id","Vé","id")],["metadata.offline_seq","metadata.designation_id","metadata.authority_epoch","metadata.source","metadata.local_reason","metadata.record_id"])
add("SYNC_BATCH_RECEIVED","Nhận lô đồng bộ","Thiết bị gửi một lô quan sát ngoại tuyến lên máy chủ.","refresh","iwwi",
    "{actor} gửi lô đồng bộ", "{actor} gửi lô đồng bộ {after.item_count} bản ghi",[("after.item_count","Số bản ghi","int"),("meta.closing","Lô cuối","bool")],["metadata.designation_id","metadata.authority_epoch"])
add("SYNC_BATCH_ACKNOWLEDGED","Xác nhận lô đồng bộ","Máy chủ xác nhận đã nhận lô đồng bộ.","check","iiii",
    "Máy chủ xác nhận lô đồng bộ", "Máy chủ xác nhận {after.acked_count}/{after.item_count} bản ghi",[("after.item_count","Gửi","int"),("after.acked_count","Đã nhận","int")],["metadata.designation_id","metadata.authority_epoch"])
add("SYNC_CONFLICT_DETECTED","Xung đột khi đồng bộ","Lượt vào ngoại tuyến mâu thuẫn với dữ liệu máy chủ (ví dụ vé đã được dùng ở cổng khác).","alert","wwwi",
    "Phát hiện xung đột khi đồng bộ", "Xung đột ở bản ghi ngoại tuyến số {meta.offline_seq}",[("meta.offline_seq","Bản ghi số","int")],["metadata.batch_id","metadata.designation_id","metadata.authority_epoch"])
add("OFFLINE_OBSERVATIONS_RECOVERED","Khôi phục quan sát ngoại tuyến","Quản trị viên lấy lại hàng đợi quan sát từ một thiết bị đã bị thu hồi.","refresh","nwwi",
    "{actor} khôi phục dữ liệu ngoại tuyến", "{actor} khôi phục {after.item_count} quan sát ngoại tuyến",[("after.item_count","Số quan sát","int")],["metadata.device_id","metadata.batch_id"])

add("AUDIT_SENSITIVE_READ","Xem chi tiết nhật ký","Một quản trị viên mở chi tiết một bản ghi hoặc một chuỗi truy vết. Chính việc xem này cũng được ghi lại.","eye","iiwi",
    "{actor} xem chi tiết nhật ký", "{actor} xem chi tiết nhật ký ({meta.target_kind}, {meta.result_count} kết quả)",[("meta.target_kind","Đã xem","enum"),("meta.result_count","Số kết quả","int")],[])
add("AUDIT_REPLAY_REQUESTED","Yêu cầu phát lại","Quản trị viên yêu cầu nạp lại các bản ghi bị thiếu từ dịch vụ nguồn.","refresh","nnwi",
    "{actor} yêu cầu phát lại bản ghi", "{actor} yêu cầu phát lại {meta.requested_count} bản ghi",[("meta.requested_count","Số bản ghi","int")],[])
add("AUDIT_EXPORT_CREATED","Xuất nhật ký","Quản trị viên xuất nhật ký ra tệp CSV hoặc NDJSON.","download","nnwi",
    "{actor} xuất nhật ký", "{actor} xuất {meta.row_count} bản ghi ({meta.format})",[("meta.row_count","Số dòng","int"),("meta.format","Định dạng","enum"),("meta.filter_names","Bộ lọc dùng","text")],[])
add("REPORT_EXPORTED","Xuất báo cáo","Một báo cáo (doanh thu, người tham dự...) được xuất ra tệp.","download","nnwi",
    "{actor} xuất báo cáo", "{actor} xuất báo cáo {meta.report_kind} ({meta.format})",[("meta.report_kind","Loại báo cáo","enum"),("meta.format","Định dạng","enum")],[])

SEV = {"i":"info","n":"notice","w":"warning","c":"critical"}
OUTCOMES = {
 "SUCCESS":("Thành công","check","Việc đã được thực hiện đúng như yêu cầu."),
 "FAILURE":("Lỗi hệ thống","alert","Hệ thống gặp sự cố khi xử lý. Không phải do bị chính sách từ chối."),
 "DENIED":("Bị từ chối","stop","Chính sách, quyền hoặc thông tin xác thực không cho phép việc này."),
 "OBSERVED":("Ghi nhận (chưa xác thực)","eye","Chỉ ghi nhận quan sát từ thiết bị, chưa phải quyết định của máy chủ."),
}
OUTCOME_PHRASE = {"FAILURE":"không thành công","DENIED":"bị từ chối","OBSERVED":"được ghi nhận, chưa xác thực"}
REASONS = {
 "INVALID_CREDENTIALS":"Sai email hoặc mật khẩu","UNKNOWN_ACCOUNT":"Tài khoản không tồn tại","ACCOUNT_LOCKED":"Tài khoản đang bị khóa","ACCOUNT_THROTTLED":"Đang bị giới hạn thử mật khẩu",
 "RATE_LIMITED":"Quá nhiều yêu cầu trong thời gian ngắn","INVALID_TOKEN":"Mã xác thực không hợp lệ","INVALID_REFRESH_TOKEN":"Phiên đăng nhập không hợp lệ","PASSWORD_POLICY":"Mật khẩu không đạt yêu cầu",
 "EMAIL_ALREADY_REGISTERED":"Email đã được đăng ký","LAST_ADMIN_PROTECTION":"Không thể bỏ quản trị viên cuối cùng","TARGET_NOT_FOUND":"Không tìm thấy đối tượng","UNEXPECTED_ERROR":"Lỗi không dự kiến",
 "ACCESS_DENIED":"Không đủ quyền","ANONYMOUS_DENIAL_OVERFLOW":"Quá nhiều lần bị từ chối ẩn danh (đã gộp)","NOT_FOUND_OR_NOT_PERMITTED":"Không tìm thấy hoặc không có quyền","FORBIDDEN":"Không được phép",
 "INVALID_TRANSITION":"Không thể chuyển sang trạng thái này","INVALID_STATE":"Trạng thái hiện tại không cho phép","ALREADY_EXISTS":"Đã tồn tại","NOT_ELIGIBLE":"Không đủ điều kiện","SOLD_OUT":"Đã hết vé",
 "ACTIVE_RESERVATION_LIMIT":"Đang giữ quá số đơn cho phép","EMAIL_NOT_VERIFIED":"Email chưa xác minh","TRANSFER_NOT_ALLOWED":"Vé không được phép chuyển","MANUAL_VOID":"Vô hiệu thủ công",
 "IDEMPOTENCY_KEY_REUSED":"Mã yêu cầu bị dùng lại với nội dung khác","INVALID_SIGNATURE":"Chữ ký mã QR không hợp lệ","WRONG_EVENT":"Vé thuộc sự kiện khác","EXPIRED_WINDOW":"Ngoài khung giờ vào cổng",
 "TICKET_VOIDED":"Vé đã bị vô hiệu","DEVICE_NOT_FOUND":"Thiết bị không tồn tại","DEVICE_REVOKED":"Thiết bị đã bị thu hồi","DUPLICATE":"Vé đã được dùng",
}
DOMAINS = {"IDENTITY":("Tài khoản","user"),"CATALOG":("Sự kiện & vé","calendar"),"PAYMENT":("Thanh toán","money"),"CHECKIN":("Cổng vào","scan"),"OFFLINE":("Ngoại tuyến","wifioff"),"AUDIT":("Quản trị audit","shield"),"REPORTING":("Báo cáo","chart")}
SOURCES = {"identity-service":"Dịch vụ tài khoản","ticketing-platform":"Dịch vụ bán vé","audit-service":"Dịch vụ audit"}
ACTOR_TYPES = {"USER":("Người dùng","user"),"DEVICE":("Thiết bị cổng","scan"),"SYSTEM":("Hệ thống","settings"),"UNAUTHENTICATED":("Chưa đăng nhập","lock")}
RESOURCE_TYPES = {"USER":"tài khoản","EVENT":"sự kiện","RESERVATION":"đơn giữ chỗ","TICKET":"vé","PAYMENT":"thanh toán","FINANCIAL_CASE":"hồ sơ tài chính","DEVICE":"thiết bị cổng","ADMISSION":"lượt vào cổng",
 "OFFLINE_DESIGNATION":"quyền ngoại tuyến","OFFLINE_SNAPSHOT":"gói ngoại tuyến","OFFLINE_OBSERVATION":"quan sát ngoại tuyến","SYNC_BATCH":"lô đồng bộ","TICKET_TYPE":"loại vé","COUPON":"mã giảm giá","EVENT_IMAGE":"ảnh sự kiện",
 "WAITLIST_ENTRY":"mục chờ","AUDIT_QUERY":"truy vấn audit","AUDIT_REPLAY":"lần phát lại","AUDIT_EXPORT":"lần xuất","REPORT_EXPORT":"lần xuất báo cáo"}
FIELDS = {  # payload key -> label (used by the viewer when an action does not list the key as a key fact)
 "status":"Trạng thái","roles":"Vai trò","email_verified":"Email đã xác minh","window_seconds":"Cửa sổ gộp (giây)","auth_method":"Cách đăng nhập","failed_attempts":"Số lần sai","suppressed_count":"Lần được gộp",
 "sessions_revoked":"Phiên bị thu hồi","throttle_seconds":"Thời gian chặn (giây)","trigger":"Nguyên nhân","legacy_source":"Nguồn bản ghi cũ","legacy_id":"Mã bản ghi cũ","historical_import":"Nhập từ lịch sử","actor_state":"Trạng thái tác nhân",
 "title":"Tên sự kiện","category":"Danh mục","note":"Ghi chú","changed_fields":"Trường đã đổi","ticket_count":"Số vé","total_cents":"Tổng tiền","discount_cents":"Giảm giá","coupon_applied":"Có dùng mã giảm giá",
 "ticket_type_id":"Mã loại vé","source":"Nguồn","coupon_id":"Mã giảm giá","reservation_id":"Mã đơn","new_ticket_id":"Vé mới","transfer_count":"Lần chuyển","provider":"Cổng thanh toán","amount_cents":"Số tiền",
 "refund_state":"Tình trạng hoàn","refund_kind":"Loại hoàn","refund_request_id":"Mã yêu cầu hoàn","state":"Trạng thái","case_type":"Loại hồ sơ","severity":"Mức độ","payment_request_id":"Mã yêu cầu thanh toán",
 "disposition_id":"Mã quyết định","disposition_action":"Quyết định","entry_no":"Lượt vào thứ","outcome":"Kết quả","record_id":"Số bản ghi cổng","request_fingerprint_prefix":"Dấu vân tay yêu cầu","ticket_id":"Vé",
 "epoch":"Kỳ ủy quyền","device_id":"Thiết bị","reason":"Lý do","resolution":"Kết luận","evidence_kind":"Loại bằng chứng","evidence_ref_digest":"Mã tham chiếu bằng chứng","version":"Phiên bản","denied_count":"Vé bị chặn",
 "designation_id":"Mã chỉ định","deny_digest":"Mã tóm tắt danh sách chặn","local_decision":"Quyết định tại cổng","offline_seq":"Số thứ tự ngoại tuyến","authority_epoch":"Kỳ ủy quyền","client_reported_at":"Giờ thiết bị ghi",
 "server_received_at":"Giờ máy chủ nhận","local_reason":"Lý do tại cổng","authoritative_outcome":"Kết luận của máy chủ","reconciliation_status":"Đối chiếu","item_count":"Số bản ghi","closing":"Lô cuối","acked_count":"Đã nhận",
 "batch_id":"Mã lô","target_kind":"Đã xem","result_count":"Số kết quả","requested_count":"Số bản ghi yêu cầu","format":"Định dạng","row_count":"Số dòng","filter_names":"Bộ lọc dùng","name":"Tên","price_cents":"Giá","quota":"Số lượng",
 "max_entries":"Lượt vào tối đa","bundle_size":"Vé trong gói","discount_type":"Loại giảm","discount_value":"Mức giảm","max_redemptions":"Số lượt tối đa","active":"Đang bật","guest_count":"Số khách","image_id":"Mã ảnh",
 "requester_role":"Người yêu cầu","quantity":"Số lượng","report_kind":"Loại báo cáo","revoked":"Đã thu hồi","reset_window_seconds":"Cửa sổ đặt lại (giây)","actor_id_source":"Nguồn tác nhân",
}
ENUMS = {"ACTIVE":"Đang hoạt động","LOCKED":"Bị khóa","PENDING":"Chờ xử lý","DRAFT":"Nháp","PUBLISHED":"Đang mở bán","CANCELLED":"Đã hủy","RESERVED":"Đang giữ chỗ","ISSUED":"Đã phát hành","VOID":"Vô hiệu","REFUNDED":"Đã hoàn tiền",
 "MOCK":"Thanh toán thử nghiệm","FREE":"Miễn phí","PROVISIONAL_ADMIT":"Cho vào tạm thời","ACCEPTED":"Cho vào","DUPLICATE":"Trùng","REJECTED":"Từ chối","PASSWORD":"Mật khẩu","csv":"CSV","ndjson":"NDJSON","LOGIN":"Đăng nhập",
 "HIGH":"Cao","MEDIUM":"Trung bình","LOW":"Thấp","OPEN":"Đang mở","EVENT":"Một bản ghi","CORRELATION":"Một chuỗi truy vết","ORGANIZER":"Ban tổ chức","ADMIN":"Quản trị","USER":"Người dùng"}

# Ingestion failure kinds (audit_ingestion_failures.kind) and reconciliation item kinds (audit_reconciliation_items.kind)
FAILURE_KINDS = {
 "INVALID_SCHEMA":("Bản ghi sai định dạng","sev:w","Dịch vụ nguồn gửi bản ghi không đúng khuôn mẫu audit nên trung tâm không lưu.","Báo đội phát triển sửa dịch vụ nguồn, sau đó phát lại bản ghi."),
 "FORBIDDEN_FIELD":("Bản ghi chứa trường bị cấm","sev:c","Bản ghi mang trường không được phép (ví dụ mật khẩu, token). Trung tâm từ chối để không lưu dữ liệu nhạy cảm.","Báo đội bảo mật ngay. Không phát lại cho đến khi nguồn được sửa."),
 "INTEGRITY_CONFLICT":("Bản ghi bị sửa so với bản đã lưu","sev:c","Cùng mã bản ghi nhưng nội dung khác bản đã lưu. Bản gốc được giữ nguyên.","Dấu hiệu nghiêm trọng: chuyển cho Technical Lead xem xét. Đừng phát lại bản ghi này."),
 "SEQ_COLLISION":("Trùng số thứ tự nguồn","sev:w","Hai bản ghi khác nhau cùng số thứ tự từ một nguồn.","Báo đội phát triển kiểm tra dịch vụ nguồn."),
 "SOURCE_MISMATCH":("Sai dịch vụ nguồn","sev:w","Bản ghi khai báo nguồn khác với nguồn thực sự gửi nó.","Báo đội phát triển sửa cấu hình nguồn."),
 "UNEXPECTED_ERROR":("Lỗi xử lý không dự kiến","sev:w","Trung tâm gặp lỗi lạ khi xử lý bản ghi.","Thử phát lại sau; nếu lặp lại, báo đội phát triển."),
 "DESERIALIZATION":("Không đọc được nội dung","sev:w","Nội dung gửi lên không phải JSON hợp lệ.","Báo đội phát triển sửa dịch vụ nguồn."),
}
ITEM_KINDS = {
 "NOT_YET_PUBLISHED":("Chưa gửi đi","sev:i","Dịch vụ nguồn đã ghi nhưng chưa gửi sang trung tâm.","Thường tự hết. Chỉ cần theo dõi nếu kéo dài."),
 "PUBLISHED_NOT_INGESTED":("Đã gửi, chưa kịp nhận","sev:i","Đã gửi đi nhưng trung tâm chưa nhận, vẫn trong thời gian chờ cho phép.","Chờ vài phút; lần đối soát sau sẽ tự cập nhật."),
 "IN_DLT":("Nằm trong hàng lỗi","sev:w","Bản ghi bị từ chối khi nhận và nằm ở hàng lỗi.","Xem mục Lỗi tiếp nhận, sửa nguyên nhân, rồi mới phát lại."),
 "MISSING_IN_CENTRAL":("Mất ở trung tâm","sev:w","Nguồn đã gửi đi từ lâu nhưng trung tâm không có bản ghi. Đây là trường hợp phát lại được.","Phát lại: trung tâm lấy lại bản ghi từ nguồn, không lặp lại giao dịch nghiệp vụ."),
 "CONFLICT":("Nội dung khác nhau","sev:c","Hai bên đều có bản ghi nhưng nội dung (dấu vân tay) khác nhau.","Không phát lại. Ghi chú đang điều tra và chuyển Technical Lead."),
 "SOURCE_UNAVAILABLE":("Không hỏi được nguồn","sev:w","Lần đối soát không liên lạc được dịch vụ nguồn nên không kết luận gì.","Kiểm tra dịch vụ nguồn đang chạy, rồi chờ lần chạy tiếp theo."),
 "ORPHAN_IN_CENTRAL":("Có ở trung tâm nhưng nguồn không có","sev:c","Trung tâm giữ một bản ghi mà nguồn không hề có. Có thể là bản ghi giả hoặc nguồn bị lùi dữ liệu.","Dấu hiệu nghiêm trọng: chuyển cho Technical Lead. Không phát lại."),
}
RUN_STATUS = {"RUNNING":("Đang chạy","clock","info"),"COMPLETED":("Hoàn tất","check","success"),"SOURCE_UNAVAILABLE":("Không liên lạc được nguồn","wifioff","warning"),"FAILED":("Thất bại","stop","danger")}
REVIEW_STATE = {"INVESTIGATING":("Đang điều tra","eye","Chưa kết luận, đang tìm nguyên nhân."),"ACKNOWLEDGED":("Đã xác nhận","check","Quản trị viên đã biết và chấp nhận theo dõi. Mục vẫn mở.")}
REPLAY_RESULTS = {"INSERTED":("Đã nạp lại","check","success"),"DUPLICATE":("Đã có sẵn","check","info"),"REPLAYED":("Đã nạp lại","check","success"),"ALREADY_PRESENT":("Đã có sẵn","check","info"),
 "NOT_ELIGIBLE":("Không đủ điều kiện (chỉ mục Mất ở trung tâm)","stop","warning"),"SOURCE_UNAVAILABLE":("Không liên lạc được nguồn","wifioff","warning"),"SKIPPED_SOURCE_UNAVAILABLE":("Bỏ qua vì nguồn không phản hồi","wifioff","warning"),
 "SKIPPED_LEASE_LOST":("Bỏ qua vì mất quyền chạy","clock","warning"),"UNRECOVERABLE":("Nguồn không còn bản ghi này","stop","danger"),"ID_MISMATCH":("Mã bản ghi không khớp","stop","danger"),
 "UNPARSEABLE":("Nội dung nguồn không đọc được","stop","danger"),"QUARANTINED":("Bị cách ly, cần xem xét","alert","danger")}
API_ERRORS = {
 "INVALID_FILTER":"Bộ lọc không hợp lệ. Hãy kiểm tra lại giá trị đã nhập.","RANGE_REQUIRED":"Cần chọn khoảng thời gian (tối đa 31 ngày), hoặc lọc theo một người, một đối tượng hay một mã truy vết.","INVALID_LIMIT":"Số dòng mỗi trang không hợp lệ.",
 "INVALID_CURSOR":"Con trỏ trang đã hết hiệu lực, hãy tải lại từ đầu.","INVALID_ID":"Mã không đúng định dạng.","EVENT_NOT_FOUND":"Không tìm thấy bản ghi này.","ITEM_NOT_FOUND":"Không tìm thấy mục đối soát.",
 "ITEM_ALREADY_CLOSED":"Mục này đã được đối soát đóng, không cần rà soát nữa.","INVALID_JUSTIFICATION":"Lý do cần từ 10 đến 1000 ký tự.","INVALID_REQUEST":"Yêu cầu không hợp lệ.","INVALID_FORMAT":"Định dạng xuất không hỗ trợ.",
 "EXPORT_ALREADY_RUNNING":"Bạn đang có một lần xuất khác. Hãy đợi nó xong.","EXPORT_TOO_LARGE":"Quá nhiều dòng để xuất một lần. Hãy thu hẹp khoảng thời gian hoặc bộ lọc.","REPLAY_ALREADY_RUNNING":"Đang có một lần phát lại khác. Hãy đợi nó xong.",
 "REPLAY_TOO_LARGE":"Chọn quá nhiều bản ghi cho một lần phát lại.","REPLAY_UNAVAILABLE":"Chức năng phát lại chưa được bật trên môi trường này.","SELF_AUDIT_UNAVAILABLE":"Không ghi được dấu vết việc xem nên hệ thống từ chối trả dữ liệu (bảo vệ an toàn).",
 "REVIEW_UNAVAILABLE":"Chưa lưu được ghi chú rà soát. Thử lại sau.","FORBIDDEN":"Chỉ quản trị viên đang hoạt động mới được dùng Trung tâm audit.",
}
