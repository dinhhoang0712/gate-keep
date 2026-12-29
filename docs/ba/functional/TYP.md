# FSD — Ticket Type & Inventory

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-TYP-01 — Tạo loại vé

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TYP-01 / US-TYP-01 |
| Actor / outcome | Organizer/Admin / BO-01 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Sự kiện thuộc quyền quản lý; quota >=1 |
| Input | eventId,name,priceCents,quota,validFrom,validUntil,maxEntries=1,bundleSize=1 |
| Target behavior | Owner/Admin tạo loại vé với các giới hạn integer đã định. Giá và phân bổ bundle dùng integer monetary units; discounted total được chia cho physical ticket theo stable order, base=floor(T/N), remainder=T mod N, vé đầu remainder nhận base+1. Không floating-point; tổng ticket allocations bằng discounted total. |
| Success postcondition | 201; issued/reserved=0, remaining10. |
| Failure guarantee | 400; không tạo type. |
| Interface audit lead | POST /api/event/{eventId}/ticket-types |
| Policy IDs | PD-05, PD-16, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [TicketTypeApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/TicketTypeApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TYP-01-01 / TC-TYP-01-01 | Event hợp lệ, quota10,price5000000, entries2,bundle2 | tạo | 201; issued/reserved=0, remaining10. |
| AC-TYP-01-02 / TC-TYP-01-02 | quota0 hoặc maxEntries51 hoặc bundle21 hoặc window đảo | tạo riêng | 400; không tạo type. |
| AC-TYP-01-03 / TC-TYP-01-03 | Organizer B tạo type cho A | POST | 404; không tạo dữ liệu. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-TYP-02 — Xem loại vé và báo giá

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-TYP-02 / US-TYP-02 |
| Actor / outcome | Khách / BO-01 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Loại vé tồn tại, số lượng 1..10 |
| Input | eventId hoặc ticketTypeId,quantity 1..10,coupon tùy chọn |
| Target behavior | List type theo quyền visibility; quote cùng thuật toán pricing với reserve nhưng không chốt giá/quota; trả unitPrice,ticketCount,gross,discount,total; không trả QR. |
| Success postcondition | ticketCount4, gross20002; quota và coupon count không đổi. |
| Failure guarantee | 400; không tiêu quota. |
| Interface audit lead | GET /api/event/{eventId}/ticket-types; GET /api/ticket-types/{ticketTypeId}/quote |
| Policy IDs | PD-16 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [TicketTypeApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/TicketTypeApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-TYP-02-01 / TC-TYP-02-01 | Type bundle2, giá10001 cents, quantity2 | quote | ticketCount4, gross20002; quota và coupon count không đổi. |
| AC-TYP-02-02 / TC-TYP-02-02 | Coupon đã hết hạn | quote | 400; không tiêu quota. |
| AC-TYP-02-03 / TC-TYP-02-03 | Giá/coupon đổi giữa quote và reserve | reserve sau đó | giá được tính lại theo chính sách tại reserve; UI hiển thị tổng mới trước thanh toán. |
| AC-TYP-02-04 / TC-TYP-02-04 | quantity=0 | quote | 400; không tiêu quota. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
