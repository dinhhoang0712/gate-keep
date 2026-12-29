# FSD — Ticket Lifecycle

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-TKT-01 — Phát hành vé mua

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-01 / US-TKT-01 |
| Actor / outcome | Hệ thống / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Payment được xác nhận thành công |
| Input | verified payment-completed, reservationId |
| Target behavior | Nếu hold hợp lệ và payment COMPLETED, chuyển RESERVED→ISSUED, ký QR, reserved giảm/issued tăng tương ứng, thông báo; một lần logic; cancellation/later refund không phát hành. |
| Success postcondition | 2 ISSUED, QR mới, counters chuyển 2; email queued. |
| Failure guarantee | không ISSUED; nếu đã thu thì REFUND_REQUIRED. |
| Interface audit lead | payment-completed event |
| Policy IDs | PD-03, PD-13, PD-17 |
| Applicable layers | DB, BE, QA |
| Source candidate | [ConfirmReservationApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/ConfirmReservationApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-01-01 / TC-TKT-01-01 | Hold 2 vé, payment COMPLETED | consume event | 2 ISSUED, QR mới, counters chuyển 2; email queued. |
| AC-TKT-01-02 / TC-TKT-01-02 | Payment chưa verified/PENDING hoặc event/reservation canceled | consume giả/lỗi | không ISSUED; nếu đã thu thì REFUND_REQUIRED. |
| AC-TKT-01-03 / TC-TKT-01-03 | Consumer redelivery cùng event | consume 2 lần | không tăng issued hoặc tạo QR/ticket logic mới. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-02 — Hủy vé khi thanh toán thất bại

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-02 / US-TKT-02 |
| Actor / outcome | Hệ thống / BO-01 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Kết quả FAILED đủ điều kiện hủy |
| Input | verified payment-failed, reservationId |
| Target behavior | Kiểm tra state payment trước hủy; chỉ hold đủ điều kiện; cancel và release quota/coupon đúng một lần; không hủy issued/paid do event đến muộn. |
| Success postcondition | CANCELLED, quota release, coupon trả đúng. |
| Failure guarantee | không hủy vé/hold bảo vệ. |
| Interface audit lead | payment-failed event |
| Policy IDs | PD-02, PD-16 |
| Applicable layers | DB, BE, QA |
| Source candidate | [CancelReservationApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/CancelReservationApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-02-01 / TC-TKT-02-01 | Hold1, payment FAILED verified | consume | CANCELLED, quota release, coupon trả đúng. |
| AC-TKT-02-02 / TC-TKT-02-02 | Payment hiện COMPLETED, nhận failed event cũ | consume | không hủy vé/hold bảo vệ. |
| AC-TKT-02-03 / TC-TKT-02-03 | Redelivery payment-failed | consume hai lần | counter/coupon không giảm lần hai. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-03 — Xem vé của mình

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-03 / US-TKT-03 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | JWT owner; ADMIN exception for detail only |
| Input | JWT,ticketId hoặc page/size |
| Target behavior | Owner list own; detail owner/Admin; QR chỉ ISSUED và quyền sử dụng hiện hành; quản trị xem theo endpoint riêng không lộ QR; hiển thị trạng thái, holder và owner khác nhau. |
| Success postcondition | vé đúng, QR nếu eligible; B không tự có quyền owner chỉ vì holder. |
| Failure guarantee | 404; không lộ QR/PII. |
| Interface audit lead | GET /api/my/tickets; GET /api/ticket/{ticketId} |
| Policy IDs | PD-08, PD-12 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [TicketQueryApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/TicketQueryApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-03-01 / TC-TKT-03-01 | A sở hữu issued ticket holder B | A xem detail | vé đúng, QR nếu eligible; B không tự có quyền owner chỉ vì holder. |
| AC-TKT-03-02 / TC-TKT-03-02 | Buyer B không owner | GET ticket A | 404; không lộ QR/PII. |
| AC-TKT-03-03 / TC-TKT-03-03 | Ticket RESERVED/VOID/REFUNDED/TRANSFERRED hoặc refund unresolved | xem | không hiển thị QR có thể dùng; state rõ; ADMIN detail theo quyền, organizer list không QR. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-04 — Gửi lại vé

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-04 / US-TKT-04 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Owner/Admin; eligible ISSUED |
| Input | ticketId,JWT |
| Target behavior | Owner/Admin resend ISSUED eligible; gửi đến holderEmail đã lưu, không nhận email tùy ý; 202 async; rate 5/60s/IP. |
| Success postcondition | 202; yêu cầu email tới holderEmail cũ. |
| Failure guarantee | 404 hoặc409; không gửi. |
| Interface audit lead | POST /api/ticket/{ticketId}/resend |
| Policy IDs | PD-13, PD-17 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [ResendTicketApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/ResendTicketApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-04-01 / TC-TKT-04-01 | A là owner issued ticket | resend | 202; yêu cầu email tới holderEmail cũ. |
| AC-TKT-04-02 / TC-TKT-04-02 | Buyer B không sở hữu vé | resend | 404; không gửi. |
| AC-TKT-04-03 / TC-TKT-04-03 | Lần thứ6 trong60s/IP | resend | 429; không sinh request email mới. |
| AC-TKT-04-04 / TC-TKT-04-04 | ADMIN được authorize; vé ISSUED và eligible; holderEmail đã persisted | request resend không truyền destination tùy ý | 202; tạo async delivery request duy nhất theo policy/rate limit tới persisted holderEmail. |
| AC-TKT-04-05 / TC-TKT-04-05 | Owner yêu cầu gửi lại vé đã VOID | resend | 409; không gửi. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-TKT-05 — Chuyển nhượng vé

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-05 / US-TKT-05 |
| Actor / outcome | Buyer / BO-03 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | ISSUED, chưa check-in, trong cutoff, còn lượt chuyển |
| Input | ticketId,toEmail,holderName tùy chọn |
| Target behavior | Chỉ owner; PD-06; verify không ACCEPTED, không refund unresolved; atomically old TRANSFERRED/new ISSUED; cùng reservation, transferCount+1, quota unchanged; response không QR mới. |
| Success postcondition | old TRANSFERRED; new ISSUED id/QR khác, count2, quota như cũ. |
| Failure guarantee | 409; không đổi vé. |
| Interface audit lead | POST /api/ticket/{ticketId}/transfer |
| Policy IDs | PD-06, PD-12, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [TransferTicketApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/TransferTicketApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-05-01 / TC-TKT-05-01 | Vé unused, count1, now trước cutoff, recipient B | transfer | old TRANSFERRED; new ISSUED id/QR khác, count2, quota như cũ. |
| AC-TKT-05-02 / TC-TKT-05-02 | Vé count2 hoặc now=startsAt−60min hoặc toEmail=owner | transfer riêng | 409; không đổi vé. |
| AC-TKT-05-03 / TC-TKT-05-03 | Check-in và transfer cùng vé đồng thời | barrier | nếu scan accepted trước, transfer fail; nếu transfer thắng, old QR bị reject; không cả hai thành công. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-06 — Vô hiệu hóa vé

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-06 / US-TKT-06 |
| Actor / outcome | Organizer/Admin / BO-03 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | ISSUED; đúng quyền quản lý |
| Input | ticketId,status VOID/REFUNDED,reason |
| Target behavior | Owner event/Admin; VOID chỉ từ ISSUED; QR bị từ chối ngay online khi commit; REFUNDED chỉ khi có xác nhận tiền tương ứng hoặc nghiệp vụ không thu tiền không gắn nhãn đã hoàn; dùng refund flow cho VNPay; audit và notify. |
| Success postcondition | vé VOID, old QR reject, không đổi collected/refunded money. |
| Failure guarantee | 404 hoặc409; không đổi. |
| Interface audit lead | PATCH /api/ticket/{ticketId}/status |
| Policy IDs | PD-12, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [VoidTicketApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/VoidTicketApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-06-01 / TC-TKT-06-01 | ISSUED, đúng organizer, reason gian lận | VOID | vé VOID, old QR reject, không đổi collected/refunded money. |
| AC-TKT-06-02 / TC-TKT-06-02 | Organizer B vô hiệu vé thuộc event của Organizer A | void | 404; không đổi. |
| AC-TKT-06-03 / TC-TKT-06-03 | Vé VNPay chưa refund confirmed | manual REFUNDED | 409; không ghi tiền đã hoàn; nếu confirmed dùng PAY-07. |
| AC-TKT-06-04 / TC-TKT-06-04 | Chủ event vô hiệu vé đang RESERVED hoặc TRANSFERRED | void | 409; không đổi. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-07 — Xem vé sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-07 / US-TKT-07 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền quản lý |
| Input | eventId,page,size |
| Target behavior | Organizer owner/Admin; list tickets và trạng thái, no QR; trang cố định, không lộ event khác; view holder cần thiết cho vận hành. |
| Success postcondition | 20+1; qrPayload null. |
| Failure guarantee | 404; không dữ liệu. |
| Interface audit lead | GET /api/event/{eventId}/tickets |
| Policy IDs | PD-08, PD-15 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [TicketQueryApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/TicketQueryApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-07-01 / TC-TKT-07-01 | Event A có 21 tickets | A list page0/1 | 20+1; qrPayload null. |
| AC-TKT-07-02 / TC-TKT-07-02 | Organizer B biết eventId A | list | 404; không dữ liệu. |
| AC-TKT-07-03 / TC-TKT-07-03 | Event có transferred/refunded/voided tickets | list | trạng thái đúng, không tính chúng là valid/ISSUED; không lộ QR. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-TKT-08 — Phục hồi phát hành vé bị gián đoạn

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TKT-08 / US-TKT-08 |
| Actor / outcome | Hệ thống / BO-02 |
| Priority / origin | Must / NEW_BA_DECISION |
| Precondition | Payment COMPLETED, reservation còn hợp lệ |
| Input | COMPLETED payment, unissued reservation, durable event state |
| Target behavior | Recovery định kỳ phát hiện paid/unissued; retry fulfillment idempotent; eligible thì issue, canceled thì refund obligation; alert >5min; client không repurchase. |
| Success postcondition | vé ISSUED đúng số lượng trong 5 phút mục tiêu; không charge lại. |
| Failure guarantee | không issue mới; REFUND_REQUIRED. |
| Interface audit lead | Background recovery; existing ticket/payment read APIs |
| Policy IDs | PD-03, PD-17 |
| Applicable layers | DB, BE, WEB, MOBILE, QA |
| Source candidate | [ConfirmReservationApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/ConfirmReservationApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TKT-08-01 / TC-TKT-08-01 | DB payment COMPLETED, Kafka consumer dừng, hold protected | restart/recover | vé ISSUED đúng số lượng trong 5 phút mục tiêu; không charge lại. |
| AC-TKT-08-02 / TC-TKT-08-02 | Event canceled trước recovery | recover | không issue mới; REFUND_REQUIRED. |
| AC-TKT-08-03 / TC-TKT-08-03 | Recovery và redelivered completed event chạy đồng thời | process | cùng số vé, không duplicate issuance/counter/email logic. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
