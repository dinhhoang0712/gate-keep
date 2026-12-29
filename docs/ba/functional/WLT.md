# FSD — Waitlist

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-WLT-01 — Tham gia waitlist

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-WLT-01 / US-WLT-01 |
| Actor / outcome | Buyer / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Email xác minh; không đủ vé; chưa có entry sống cùng loại |
| Input | ticketTypeId,quantity1..10,holderName,holderEmail |
| Target behavior | Join waitlist yêu cầu account ACTIVE và email verified; một entry sống/owner/type và cap áp dụng theo PD-07. Không được tạo entry nếu identity chưa đủ điều kiện. |
| Success postcondition | WAITING, quota không đổi. |
| Failure guarantee | 409; không tạo thêm. |
| Interface audit lead | POST /api/ticket-types/{id}/waitlist |
| Policy IDs | PD-01, PD-07, PD-08 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [WaitlistApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/WaitlistApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-01-01 / TC-WLT-01-01 | Quota0, verified buyer quantity1 | join | WAITING, quota không đổi. |
| AC-WLT-01-02 / TC-WLT-01-02 | Đã có live entry same type hoặc có đủ quota không bị ưu tiên | join | 409; không tạo thêm. |
| AC-WLT-01-03 / TC-WLT-01-03 | Owner đã có 5 entry đang sống | join | 409; không thêm. |
| AC-WLT-01-04 / TC-WLT-01-04 | Account ACTIVE nhưng email chưa verified | join waitlist | 403; không tạo entry, hold hoặc thay đổi thứ tự waitlist. |
| AC-WLT-01-05 / TC-WLT-01-05 | quantity×bundle lớn hơn 10 | join | 400; không thêm. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-WLT-02 — Xem và rời waitlist

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-WLT-02 / US-WLT-02 |
| Actor / outcome | Buyer / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Chủ entry |
| Input | entryId,JWT hoặc GET my list |
| Target behavior | Owner có thể cancel entry WAITING thành CANCELLED mà không tạo hoặc release reservation không tồn tại. OFFERED chỉ decline khi không có payment protected; PENDING/COMPLETED không release hold. CONVERTED không cancel qua waitlist endpoint và trả 409. Wrong owner trả 404. |
| Success postcondition | CANCELLED, hold release đúng một lần. |
| Failure guarantee | 404; không thay đổi. |
| Interface audit lead | GET /api/my/waitlist; DELETE /api/waitlist/{entryId} |
| Policy IDs | PD-02, PD-07 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [WaitlistApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/WaitlistApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-02-01 / TC-WLT-02-01 | Owner có OFFERED chưa payment | decline | CANCELLED, hold release đúng một lần. |
| AC-WLT-02-02 / TC-WLT-02-02 | Buyer B xóa entry A | DELETE | 404; không thay đổi. |
| AC-WLT-02-03 / TC-WLT-02-03 | Owner decline OFFERED có payment PENDING | DELETE | 409; hold/payment vẫn được đối soát. |
| AC-WLT-02-04 / TC-WLT-02-04 | Owner có entry WAITING | cancel qua waitlist endpoint | CANCELLED; không tạo/release reservation và không mutation quota. |
| AC-WLT-02-05 / TC-WLT-02-05 | Entry đã CONVERTED | cancel qua waitlist endpoint | 409; reservation/ticket hiện hữu không đổi. |
| AC-WLT-02-06 / TC-WLT-02-06 | Owner ACTIVE chưa verified có entry WAITING của mình | cancel waitlist entry | CANCELLED; email verification không chặn giải quyết entry hiện hữu; không mutation quota. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-WLT-03 — Cấp offer khi có quota

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-WLT-03 / US-WLT-03 |
| Actor / outcome | Hệ thống / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có entry WAITING phù hợp số vé |
| Input | available quota, WAITING entries, cap, server clock |
| Target behavior | Job 30s mặc định; first-fitting ordered; bỏ qua entry chưa vừa/cap không đủ, giữ vị trí; tạo hold thật TTL10min, OFFERED, notify; paid→CONVERTED, expired→EXPIRED; ưu tiên trước direct/guest. |
| Success postcondition | entry2 OFFERED với reservation2; entry1 vẫn WAITING. |
| Failure guarantee | không tạo offer. |
| Interface audit lead | Scheduled promotion |
| Policy IDs | PD-01, PD-03, PD-07, PD-11 |
| Applicable layers | DB, BE, QA |
| Source candidate | [WaitlistPromotionService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/WaitlistPromotionService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-WLT-03-01 / TC-WLT-03-01 | Quota2, entry1 cần3, entry2 cần2, cap đủ | promotion | entry2 OFFERED với reservation2; entry1 vẫn WAITING. |
| AC-WLT-03-02 / TC-WLT-03-02 | Event ngoài lịch/hủy hoặc mọi entry không vừa/cap | job | không tạo offer. |
| AC-WLT-03-03 / TC-WLT-03-03 | Hai job cùng quota2 và entry phù hợp | chạy đồng thời | một offer/entry và không oversell; direct reserve không chen ngang. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
