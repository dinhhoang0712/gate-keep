# FSD — Coupon & Bundle

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-CPN-01 — Tạo và xem coupon

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CPN-01 / US-CPN-01 |
| Actor / outcome | Organizer/Admin / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền; code duy nhất theo event |
| Input | eventId,code,type,value,ticketTypeId?,maxRedemptions?,validFrom?,validUntil? |
| Target behavior | Owner/Admin; code uppercase regex, unique event; PERCENT1..100/FIXED>=1 cents; optional max>=1; time [from,until), type cùng event; list scopes; không thay price snapshot. |
| Success postcondition | coupon active, redeemed0; list A có code. |
| Failure guarantee | 409 hoặc400; không tạo. |
| Interface audit lead | POST/GET /api/manage/events/{eventId}/coupons |
| Policy IDs | PD-16, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [CouponApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/CouponApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-01-01 / TC-CPN-01-01 | A tạo PERCENT10 code SALE, max1 | create/list | coupon active, redeemed0; list A có code. |
| AC-CPN-01-02 / TC-CPN-01-02 | Code đã tồn tại trong cùng event | create coupon | 409; không tạo. |
| AC-CPN-01-03 / TC-CPN-01-03 | Cùng code ở hai event khác nhau | create mỗi event | được phép, không dùng coupon event A cho B. |
| AC-CPN-01-04 / TC-CPN-01-04 | Coupon PERCENT có value=101 | create coupon | 400; không tạo. |
| AC-CPN-01-05 / TC-CPN-01-05 | ticketTypeId thuộc event khác | create coupon | 404; không tạo. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CPN-02 — Bật/tắt coupon

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CPN-02 / US-CPN-02 |
| Actor / outcome | Organizer/Admin / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền |
| Input | eventId,couponId,active boolean |
| Target behavior | Owner/Admin thay active; disable chỉ ảnh hưởng quote/reserve mới, không sửa giá đã giữ; list hiển thị trạng thái. |
| Success postcondition | inactive; hold vẫn giá snapshot. |
| Failure guarantee | 404; không thay đổi. |
| Interface audit lead | PATCH /api/manage/events/{eventId}/coupons/{couponId} |
| Policy IDs | PD-16 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [CouponApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/CouponApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-02-01 / TC-CPN-02-01 | Coupon active có hold cũ | disable | inactive; hold vẫn giá snapshot. |
| AC-CPN-02-02 / TC-CPN-02-02 | B sửa coupon A | PATCH | 404; không thay đổi. |
| AC-CPN-02-03 / TC-CPN-02-03 | Sau disable | reserve mới với code | 400; hold cũ vẫn thanh toán theo giá đã chốt nếu eligible. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CPN-03 — Áp dụng coupon và bundle

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CPN-03 / US-CPN-03 |
| Actor / outcome | Buyer / BO-08 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Coupon hợp lệ; đủ quota |
| Input | quantity,bundleSize,unitPriceCents,couponCode |
| Target behavior | Tính gross/discount/net bằng integer monetary units; cap discount ở gross. Chia net T cho N physical tickets theo stable allocation order là ordinal vé trong reservation (1..N): base=floor(T/N), remainder=T mod N; remainder vé đầu nhận base+1, còn lại base. Tổng allocation bằng T; không floating-point. Coupon giữ một redemption/reservation; eligible hold cancellation restore đúng một lần; refund sau issuance không restore redemption. |
| Success postcondition | 3334+3334+3333; tổng10001, quota3. |
| Failure guarantee | 400; không đổi counters. |
| Interface audit lead | POST /api/ticket-types/{ticketTypeId}/reservations |
| Policy IDs | PD-01, PD-16 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [ReserveTicketApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/ReserveTicketApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CPN-03-01 / TC-CPN-03-01 | Bundle3, quantity1, giá10001 không coupon | reserve | 3334+3334+3333; tổng10001, quota3. |
| AC-CPN-03-02 / TC-CPN-03-02 | Coupon hết lượt hoặc không đúng type | reserve | 400; không đổi counters. |
| AC-CPN-03-03 / TC-CPN-03-03 | Coupon maxRedemptions=1, hai buyer cạnh tranh đồng thời | reserve qua barrier | tối đa một redemption thành công; counter không vượt 1. |
| AC-CPN-03-04 / TC-CPN-03-04 | Hold chưa issue được hủy hợp lệ; lệnh cancel có thể retry | cancel lặp | coupon redemption được restore đúng một lần. |
| AC-CPN-03-05 / TC-CPN-03-05 | Ticket đã issue rồi được refund | refund | coupon redemption không được restore. |
| AC-CPN-03-06 / TC-CPN-03-06 | T=10001 monetary units, N=3 physical tickets, stable ticket order | allocate discounted net | giá lần lượt 3334, 3334, 3333; tổng đúng 10001; phép tính integer, không float. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.