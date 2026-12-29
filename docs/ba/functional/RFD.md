# FSD — Refund

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-PAY-07 — Hoàn tiền VNPay

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-PAY-07 / US-PAY-07 |
| Actor / outcome | ADMIN / BO-02 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Payment đủ điều kiện, quyền ADMIN |
| Input | paymentRequestId,reason; ADMIN ACTIVE |
| Target behavior | ADMIN hiện hành điều tra và thực hiện full refund VNPay theo eligibility/evidence; lưu request idempotent trước provider call, giữ quyền vé khi unresolved; chỉ provider xác nhận full refund mới ghi REFUNDED. Với late-payment obligation, lưu evidence-backed disposition, không dùng SLA làm bằng chứng settlement. |
| Success postcondition | payment REFUNDED, vé sống REFUNDED, report refunded đúng amount. |
| Failure guarantee | 403 hoặc 409; không gửi lệnh tiền. |
| Interface audit lead | POST /api/payment/requests/{paymentRequestId}/refund |
| Policy IDs | PD-12, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [PaymentRefundApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/PaymentRefundApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-PAY-07-01 / TC-PAY-07-01 | COMPLETED VNPay, unused, trước start>=24h | ADMIN refund, provider confirmed full | payment REFUNDED, vé sống REFUNDED, report refunded đúng amount. |
| AC-PAY-07-02 / TC-PAY-07-02 | Người gọi là USER hoặc ORGANIZER | refund | 403; không gửi lệnh tiền. |
| AC-PAY-07-03 / TC-PAY-07-03 | Provider timeout rồi retry trước20s và sau20s | refund/query | không gửi refund thứ hai; chưa confirmed không REFUNDED; confirmed một lần cập nhật. |
| AC-PAY-07-04 / TC-PAY-07-04 | Payment có provider MOCK hoặc FREE | ADMIN refund | 409; không gửi lệnh tiền. |
| AC-PAY-07-05 / TC-PAY-07-05 | Vé đã được quét trong trường hợp hoàn tiền tự nguyện | ADMIN refund | 409; không gửi lệnh tiền. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.