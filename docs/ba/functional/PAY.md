# FSD — Payment

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-PAY-01 — Tạo payment request

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-01 / US-PAY-01 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Chủ reservation còn hiệu lực |
| Input | reservationId; forceOutcome chỉ mock dev; bỏ qua amount client |
| Target behavior | Tạo payment mới yêu cầu owner ACTIVE và email verified; replay/tra cứu nghĩa vụ payment đã tồn tại không bị chặn chỉ vì chưa verified. Không tạo charge mới ngoài eligible hold/event. Tính amount từ snapshot server. |
| Success postcondition | 201 PENDING, amount đúng snapshot, txnRef/paymentUrl, vé chưa QR. |
| Failure guarantee | 404 hoặc 409; không charge. |
| Interface audit lead | POST /api/payment/requests |
| Policy IDs | PD-02, PD-03, PD-08, PD-13, PD-16 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [CreatePaymentRequestApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/CreatePaymentRequestApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-01-01 / TC-PAY-01-01 | Hold tổng5000000, VNPay mode | create | 201 PENDING, amount đúng snapshot, txnRef/paymentUrl, vé chưa QR. |
| AC-PAY-01-02 / TC-PAY-01-02 | Buyer B gửi reservation của Buyer A | create payment | 404; không charge. |
| AC-PAY-01-03 / TC-PAY-01-03 | Client gửi amountCents=1; reservation total5000000 | create | amount vẫn5000000; forceOutcome trong VNPay/ngoài demo 400. |
| AC-PAY-01-04 / TC-PAY-01-04 | Owner ACTIVE chưa xác minh yêu cầu tạo payment mới cho hold chưa có payment | create payment | 403; không tạo payment/charge. |
| AC-PAY-01-05 / TC-PAY-01-05 | Owner ACTIVE chưa xác minh có payment/obligation đã tồn tại cần truy vấn hoặc giải quyết | truy vấn/tiếp tục resolution hiện hữu | không từ chối chỉ vì email chưa verified; áp dụng authorization, ownership và payment state hiện hành; không tạo charge mới. |
| AC-PAY-01-06 / TC-PAY-01-06 | Owner gửi reservation đã hết hạn giữ | create payment | 409; không charge. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-PAY-02 — Lặp yêu cầu thanh toán

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-02 / US-PAY-02 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Payment request đã có |
| Input | reservationId cùng owner |
| Target behavior | Owner ACTIVE may replay/read a payment already associated with the reservation without email verification; return the same payment state/link when applicable and never create a second charge. Creating a new payment remains subject to FR-PAY-01 verification and eligibility rules. |
| Success postcondition | cùng paymentRequestId/amount/txnRef; không tạo charge mới. |
| Failure guarantee | 404; không lộ payment. |
| Interface audit lead | POST /api/payment/requests |
| Policy IDs | PD-13 |
| Applicable layers | DB, BE, API, QA |
| Source candidate | [CreatePaymentRequestApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/CreatePaymentRequestApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-02-01 / TC-PAY-02-01 | Payment đã tồn tại cho A | A create lại | cùng paymentRequestId/amount/txnRef; không tạo charge mới. |
| AC-PAY-02-02 / TC-PAY-02-02 | B biết reservation A có payment | create replay | 404; không lộ payment. |
| AC-PAY-02-03 / TC-PAY-02-03 | Hai request cùng reservation mới | gửi đồng thời | một payment row và một giao dịch logic; không nhân đôi event settlement. |
| AC-PAY-02-04 / TC-PAY-02-04 | Owner ACTIVE chưa verified có payment request hiện hữu trên reservation | retry/replay payment request | trả cùng payment state/link hiện hữu; không tạo charge mới và không từ chối chỉ vì chưa verified. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-PAY-03 — Xem trạng thái payment

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-03 / US-PAY-03 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Chủ reservation |
| Input | reservationId,JWT |
| Target behavior | Owner có account ACTIVE được đọc trạng thái payment/issuance/obligation hiện có theo ownership; email verification không chặn xem hoặc resolution của nghĩa vụ đã tồn tại. Không tạo payment/charge mới bằng thao tác tra cứu; ADMIN xem dữ liệu theo current authority. |
| Success postcondition | trả đúng payment của A, không thay đổi tiền/state. |
| Failure guarantee | 404; không lộ dữ liệu. |
| Interface audit lead | GET /api/payment/requests/by-reservation/{reservationId} |
| Policy IDs | PD-13, PD-17 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [GetReservationPaymentApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/GetReservationPaymentApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-03-01 / TC-PAY-03-01 | A có MOCK hoặc VNPay payment đã lưu | GET trạng thái | trả đúng payment của A, không thay đổi tiền/state. |
| AC-PAY-03-02 / TC-PAY-03-02 | B đọc reservation A | GET | 404; không lộ dữ liệu. |
| AC-PAY-03-03 / TC-PAY-03-03 | Payment COMPLETED nhưng vé chưa ISSUED | mở checkout/result | hiển thị đã trả, đang phát hành; không có nút trả lại lần hai. |
| AC-PAY-03-04 / TC-PAY-03-04 | Owner ACTIVE chưa xác minh có payment/issuance obligation hiện hữu | GET trạng thái | trả đúng trạng thái sở hữu gồm pending/refund-required; không tạo charge mới và không từ chối chỉ do email chưa verified. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-PAY-04 — Xác nhận IPN

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-04 / US-PAY-04 |
| Actor / outcome | VNPay / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Chữ ký và số tiền hợp lệ |
| Input | VNPay callback: txnRef,amount,response/status,signature theo contract |
| Target behavior | Xác thực chữ ký, txnRef, amount; chỉ success khi cả responseCode và transactionStatus=00; settlement có durable transaction/outbox; business RspCode 00/01/02/04/97; persistence lỗi non-2xx, không báo success; duplicate không nhân event. |
| Success postcondition | 200 RspCode00; COMPLETED, một settlement event. |
| Failure guarantee | RspCode97 hoặc04; không đổi payment/vé. |
| Interface audit lead | GET /api/payment/vnpay/ipn |
| Policy IDs | PD-13, PD-17 |
| Applicable layers | DB, BE, API, QA |
| Source candidate | [OnlinePaymentApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/OnlinePaymentApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-04-01 / TC-PAY-04-01 | PENDING và IPN hợp lệ amount đúng, hai code00 | callback | 200 RspCode00; COMPLETED, một settlement event. |
| AC-PAY-04-02 / TC-PAY-04-02 | IPN có chữ ký sai | callback | RspCode 97; không đổi payment hoặc vé. |
| AC-PAY-04-03 / TC-PAY-04-03 | IPN hợp lệ nhưng DB/outbox ghi lỗi | callback | non-2xx; rollback; retry sau phục hồi xử lý đúng một lần logic. |
| AC-PAY-04-04 / TC-PAY-04-04 | IPN đúng chữ ký nhưng sai amount | callback | RspCode 04; không đổi payment hoặc vé. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-PAY-05 — Đồng bộ kết quả từ VNPay

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-05 / US-PAY-05 |
| Actor / outcome | Buyer / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có txnRef và quyền tương ứng |
| Input | txnRef,JWT; browser return params không đáng tin |
| Target behavior | Owner yêu cầu server querydr; chỉ kết quả provider verified đổi state; transient transport/5xx tối đa 3 attempts, budget query 1.2s theo VT-048; không retry lỗi 4xx/business/signature/refund; persistence lỗi propagate. |
| Success postcondition | COMPLETED; 2 query, một event. |
| Failure guarantee | không phát hành; giữ trạng thái chưa xác định, không coi success. |
| Interface audit lead | POST /api/payment/vnpay/sync/{txnRef} |
| Policy IDs | PD-13, PD-17 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [OnlinePaymentApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/OnlinePaymentApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-05-01 / TC-PAY-05-01 | PENDING, fake provider verified success sau 1 HTTP503 | sync | COMPLETED; 2 query, một event. |
| AC-PAY-05-02 / TC-PAY-05-02 | Query timeout hết budget hoặc signature sai | sync | không phát hành; giữ trạng thái chưa xác định, không coi success. |
| AC-PAY-05-03 / TC-PAY-05-03 | IPN và sync cùng verified success | chạy đồng thời | một transition/event; persistence failure không báo thành công. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-PAY-06 — Đối soát payment pending

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-06 / US-PAY-06 |
| Actor / outcome | Hệ thống / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Payment PENDING đủ điều kiện đối soát |
| Input | pending payments, provider results, clock |
| Target behavior | Đối soát eligible pending payment mỗi 60s. Trạng thái unresolved sau 5 phút tạo durable operational alert. Hold được bảo vệ khi collection chưa rõ. Sau expiry, tiếp tục kiểm tra late collection mỗi chu kỳ đối soát 60s trong 30 phút đầu; sau đó khoảng mỗi 60 phút đến 24h cho VNPay risk record chưa rõ. Sau 24h giữ trong ADMIN queue. Verified late callback xử lý mọi thời điểm. Không tự kết luận FAILED/REFUNDED do timeout/SLA. Provider querying capability phải được xác minh khi design/sandbox; không giả định. Alert được ADMIN acknowledge ≤24h; obligation cần resolution action ≤48h từ lúc xác định. |
| Success postcondition | COMPLETED, phát hành theo TKT-01. |
| Failure guarantee | PENDING, hold không release chỉ vì timeout. |
| Interface audit lead | Scheduled reconciliation |
| Policy IDs | PD-02, PD-03, PD-12, PD-17 |
| Applicable layers | DB, BE, QA |
| Source candidate | [PaymentReconciliationJob.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/infrastructure/scheduling/PaymentReconciliationJob.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-06-01 / TC-PAY-06-01 | PENDING 91s provider verified success | job | COMPLETED, phát hành theo TKT-01. |
| AC-PAY-06-02 / TC-PAY-06-02 | Provider timeout/malformed/không xác minh | job | PENDING, hold không release chỉ vì timeout. |
| AC-PAY-06-03 / TC-PAY-06-03 | PENDING có xác nhận không thu tiền hoặc terminal failure | job | FAILED và cancel hold; nếu sau đó thu tiền verified chuyển PAY-10. |
| AC-PAY-06-04 / TC-PAY-06-04 | Giao dịch vẫn unresolved 5 phút | reconciliation | tạo durable operational alert; payment/hold không bị đánh dấu FAILED hoặc giải phóng vì timeout. |
| AC-PAY-06-05 / TC-PAY-06-05 | Expired VNPay risk record unresolved sau phút thứ 30 và trước 24h | scheduler follow-up | thực hiện bounded query khoảng mỗi 60 phút nếu provider interface hỗ trợ; nếu không, giữ trạng thái/alert và không bịa kết quả. |
| AC-PAY-06-06 / TC-PAY-06-06 | Risk record unresolved sau 24h | scheduled follow-up | giữ unresolved trong ADMIN follow-up queue; không tự đóng record. |
| AC-PAY-06-07 / TC-PAY-06-07 | Provider gửi late callback đã xác minh sau 30 phút hoặc sau 24h | process callback | xử lý idempotent theo trạng thái thực; nếu collection không thể fulfillment thì tạo đúng một REFUND_REQUIRED obligation. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-PAY-08 — Xử lý đơn miễn phí

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-08 / US-PAY-08 |
| Actor / outcome | Hệ thống / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Tổng giá bằng 0 |
| Input | reservationId totalCents=0 |
| Target behavior | Đơn FREE không gọi provider ngoài; COMPLETED và payment-completed như luồng chung; giữ ownership/idempotency. |
| Success postcondition | FREE COMPLETED, amount0, phát hành đúng vé. |
| Failure guarantee | không dùng FREE; đúng provider cấu hình. |
| Interface audit lead | POST /api/payment/requests |
| Policy IDs | PD-13, PD-16 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [CreatePaymentRequestApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/CreatePaymentRequestApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-08-01 / TC-PAY-08-01 | Coupon100%, hold hợp lệ | create | FREE COMPLETED, amount0, phát hành đúng vé. |
| AC-PAY-08-02 / TC-PAY-08-02 | Total dương | create | không dùng FREE; đúng provider cấu hình. |
| AC-PAY-08-03 / TC-PAY-08-03 | Gọi FREE hai lần cùng reservation | create | một payment và không thêm vé/outbox logic trùng. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-PAY-10 — Thu tiền đến muộn và nghĩa vụ hoàn tiền

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-10 / US-PAY-10 |
| Actor / outcome | Hệ thống/Admin / BO-02 |
| Priority / origin | Must / NEW_BA_DECISION |
| Precondition | Verified collection sau FAILED/cancelled reservation/event |
| Input | verified provider collection, closed payment/reservation/event state |
| Target behavior | Verified collection không thể fulfillment tạo một durable, deduplicated REFUND_REQUIRED obligation với amount/reference; không issue vé. Callback late đã xác minh luôn được xử lý, kể cả ngoài cửa sổ query 30 phút/24h. Unresolved provider result giữ payment/hold và ADMIN follow-up; chỉ provider xác nhận full refund mới được ghi REFUNDED. ADMIN ghi disposition kèm evidence; acknowledge alert trong 24h và thực hiện action phù hợp trong 48h từ khi xác định refund obligation. |
| Success postcondition | REFUND_REQUIRED, vé không ISSUED, admin thấy record. |
| Failure guarantee | 97/04, không đổi state hoặc obligation. |
| Interface audit lead | Existing IPN/sync/reconciliation; admin lookup |
| Policy IDs | PD-03, PD-12, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [OnlinePaymentApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/OnlinePaymentApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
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

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.