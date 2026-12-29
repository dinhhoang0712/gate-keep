# FSD — Guest Management

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-GST-01 — Phát hành vé khách mời

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-GST-01 / US-GST-01 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền; tối đa 200 khách; đủ quota toàn bộ |
| Input | eventId,ticketTypeId,guests[{name,email}]1..200 |
| Target behavior | Owner/Admin invite 1..200 guests theo all-or-none. >200 hoặc invalid request data trả 400; canceled/otherwise ineligible event, thiếu quota hoặc waitlist priority conflict trả 409. Rejection không tạo ticket, redemption, revenue hoặc quota mutation. Guest giá 0, không QR trong response. |
| Success postcondition | 201,2 ISSUED GUEST price0, quota giảm2, response no QR. |
| Failure guarantee | 409, không vé nào, counter không đổi. |
| Interface audit lead | POST /api/manage/events/{eventId}/guests |
| Policy IDs | PD-03, PD-07, PD-16 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [InviteGuestsApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/InviteGuestsApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-GST-01-01 / TC-GST-01-01 | Quota2, DRAFT, 2 khách hợp lệ | invite | 201,2 ISSUED GUEST price0, quota giảm2, response no QR. |
| AC-GST-01-02 / TC-GST-01-02 | Quota1, 2 khách | invite | 409, không vé nào, counter không đổi. |
| AC-GST-01-03 / TC-GST-01-03 | Số guest >200 | invite | 400; không issue ticket và mọi quota/redemption/revenue state giữ nguyên. |
| AC-GST-01-04 / TC-GST-01-04 | Event CANCELLED hoặc otherwise ineligible | invite | 409; không mutation. |
| AC-GST-01-05 / TC-GST-01-05 | Event hợp lệ nhưng eligible waitlist priority conflict | invite | 409; all-or-none, quota/redemption/revenue giữ nguyên. |
| AC-GST-01-06 / TC-GST-01-06 | Guest count ≤200 nhưng một hay nhiều request fields invalid | invite | 400; không issue ticket và mọi quota/redemption/revenue state giữ nguyên. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.