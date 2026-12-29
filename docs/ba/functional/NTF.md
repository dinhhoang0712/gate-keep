# FSD — Notification

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-NTF-01 — Gửi email vé và thông báo

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-NTF-01 / US-NTF-01 |
| Actor / outcome | Hệ thống / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có sự kiện nghiệp vụ đủ điều kiện |
| Input | identity/ticket/waitlist events, recipient/template, eventId |
| Target behavior | Email verify/reset/ticket/resend/void/offer; durable delivery trạng thái; initial attempt + tối đa 3 retry transient 1/5/15 phút; duplicate event không nhân email logic; deliberate resend mới hợp lệ; failure không rollback payment/issuance. |
| Success postcondition | delivery sent, email đúng holder, không lộ QR cho organizer. |
| Failure guarantee | delivery failed/pending retry; ticket vẫn ISSUED, user xem được. |
| Interface audit lead | Internal events |
| Policy IDs | PD-15, PD-17 |
| Applicable layers | DB, BE, QA |
| Source candidate | [TicketNotificationApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/notification/application/service/TicketNotificationApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-01-01 / TC-NTF-01-01 | Ticket ISSUED, SMTP available | consume event | delivery sent, email đúng holder, không lộ QR cho organizer. |
| AC-NTF-01-02 / TC-NTF-01-02 | SMTP unavailable | consume | delivery failed/pending retry; ticket vẫn ISSUED, user xem được. |
| AC-NTF-01-03 / TC-NTF-01-03 | SMTP phục hồi ở retry1; duplicate cùng eventId | process | một logical delivery; không cam kết SMTP exactly-once nếu ack mất, log rõ. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-NTF-02 — Thông báo hủy sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-NTF-02 / US-NTF-02 |
| Actor / outcome | Hệ thống/Organizer / BO-02 |
| Priority / origin | Must / NEW_BA_DECISION |
| Precondition | Event chuyển CANCELLED |
| Input | event cancelled eventId, affected owner/holder recipients |
| Target behavior | Gửi thông báo hủy, trạng thái refund/chờ xử lý và hướng dẫn liên hệ; không nói đã hoàn khi chưa confirmed; dedup recipient+event+type; UI lịch sử vé/trạng thái accessible. |
| Success postcondition | notification đúng đối tượng, nêu canceled/pending, không hứa refund done. |
| Failure guarantee | event vẫn CANCELLED, retry recorded; UI thấy status. |
| Interface audit lead | Cancellation event/notification; UI event status |
| Policy IDs | PD-03, PD-17 |
| Applicable layers | DB, BE, WEB, MOBILE, QA |
| Source candidate | [TicketNotificationApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/notification/application/service/TicketNotificationApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-02-01 / TC-NTF-02-01 | Event có holders/owners distinct, payment pending | cancel | notification đúng đối tượng, nêu canceled/pending, không hứa refund done. |
| AC-NTF-02-02 / TC-NTF-02-02 | SMTP down | cancel notification | event vẫn CANCELLED, retry recorded; UI thấy status. |
| AC-NTF-02-03 / TC-NTF-02-03 | Same cancellation event redelivery | consume | một logical delivery/recipient; không nhầm email của event khác. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-NTF-03 — Theo dõi trạng thái gửi thông báo

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-NTF-03 / US-NTF-03 |
| Actor / outcome | Organizer/Admin / BO-02 |
| Priority / origin | Should / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | Chủ event hoặc ADMIN |
| Input | eventId, status, type, page, size |
| Target behavior | Chủ event hoặc ADMIN xem trạng thái gửi (PENDING, SENT, FAILED, UNKNOWN, SKIPPED) theo loại thông báo; size 1..100. Địa chỉ người nhận được che; không trả nội dung lỗi hay payload. SENT chỉ nghĩa là nhà cung cấp mail đã nhận, không khẳng định đã vào hộp thư. |
| Success postcondition | 200; trạng thái gửi với người nhận đã che. |
| Failure guarantee | 400/404; không lộ dữ liệu. |
| Interface audit lead | GET /api/manage/events/{eventId}/notifications |
| Policy IDs | PD-15, PD-17 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [NotificationStatusController.java](../../../backend/ticketing-platform/src/main/java/com/ticketing/notification/web/NotificationStatusController.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-NTF-03-01 / TC-NTF-03-01 | Event có thông báo ở nhiều trạng thái | lọc status=FAILED | 200; chỉ mục FAILED, người nhận đã che. |
| AC-NTF-03-02 / TC-NTF-03-02 | Organizer B đọc event của Organizer A | GET | 404; không lộ dữ liệu. |
| AC-NTF-03-03 / TC-NTF-03-03 | size=101 hoặc status không hợp lệ | GET | 400; không trả dữ liệu. |
