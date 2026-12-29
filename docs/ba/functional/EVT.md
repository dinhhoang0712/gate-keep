# FSD — Event Management

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-EVT-01 — Tạo sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-01 / US-EVT-01 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có quyền; startsAt ở tương lai |
| Input | name,startsAt,endsAt; venue,description,bannerUrl,category,status,lịch bán tùy chọn |
| Target behavior | Owner lấy từ JWT; startsAt>now, endsAt>startsAt; UI mặc định DRAFT, API giữ mặc định PUBLISHED nếu không truyền status theo contract cũ; chỉ DRAFT/PUBLISHED khi tạo; validate lịch và ảnh. |
| Success postcondition | 201; owner=A; công chúng không xem được. |
| Failure guarantee | 400; không tạo event. |
| Interface audit lead | POST /api/event |
| Policy IDs | PD-11, PD-14, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-01-01 / TC-EVT-01-01 | Organizer A nhập dữ liệu hợp lệ status DRAFT | tạo | 201; owner=A; công chúng không xem được. |
| AC-EVT-01-02 / TC-EVT-01-02 | startsAt ở quá khứ hoặc endsAt<=startsAt | tạo | 400; không tạo event. |
| AC-EVT-01-03 / TC-EVT-01-03 | USER thường gửi ownerEmail hoặc role giả | tạo event | 403; không tạo event. |
| AC-EVT-01-04 / TC-EVT-01-04 | Organizer gửi ownerEmail của người khác | tạo event | Ownership lấy từ danh tính đã xác thực, không đổi theo ownerEmail trong request. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-02 — Xuất bản sự kiện nháp

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-02 / US-EVT-02 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có quyền quản lý; DRAFT |
| Input | eventId,status=PUBLISHED |
| Target behavior | Chỉ owner/Admin; từ DRAFT chưa kết thúc sang PUBLISHED; có thể công bố chưa có loại vé (hiển thị chưa có vé); không tự tạo vé. |
| Success postcondition | PUBLISHED; có trong public list và detail. |
| Failure guarantee | 404; trạng thái không đổi. |
| Interface audit lead | PATCH /api/event/{eventId} |
| Policy IDs | PD-03, PD-11 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-02-01 / TC-EVT-02-01 | DRAFT của A, endsAt tương lai | A publish | PUBLISHED; có trong public list và detail. |
| AC-EVT-02-02 / TC-EVT-02-02 | Organizer B biết eventId A | publish | 404; trạng thái không đổi. |
| AC-EVT-02-03 / TC-EVT-02-03 | CANCELLED hoặc COMPLETED | publish | 409; không mở bán lại. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-03 — Hủy sự kiện nháp hoặc đã công bố

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-03 / US-EVT-03 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Owner/Admin; event DRAFT hoặc PUBLISHED chưa kết thúc |
| Input | eventId,status=CANCELLED,reason bắt buộc trong TO-BE |
| Target behavior | DRAFT/PUBLISHED → CANCELLED; ghi lý do và thời điểm; không reopen; khởi tạo nghĩa vụ xử lý FR-EVT-10, notification FR-NTF-02. |
| Success postcondition | CANCELLED; không còn mua mới, event ẩn công khai. |
| Failure guarantee | 404; không đổi state. |
| Interface audit lead | PATCH /api/event/{eventId} |
| Policy IDs | PD-03, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-03-01 / TC-EVT-03-01 | DRAFT và PUBLISHED chưa kết thúc của A | A hủy từng event | CANCELLED; không còn mua mới, event ẩn công khai. |
| AC-EVT-03-02 / TC-EVT-03-02 | B hủy event A | PATCH | 404; không đổi state. |
| AC-EVT-03-03 / TC-EVT-03-03 | Event đã CANCELLED | hủy lại | Retry không sinh nghĩa vụ trùng và không đánh dấu REFUNDED hàng loạt. |
| AC-EVT-03-04 / TC-EVT-03-04 | Event đã CANCELLED | publish | 409; không mở bán lại. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-04 — Tìm và xem sự kiện công khai

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-04 / US-EVT-04 |
| Actor / outcome | Khách / BO-05 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Sự kiện PUBLISHED chưa kết thúc |
| Input | q,category,page,size,eventId |
| Target behavior | Public chỉ PUBLISHED chưa kết thúc, kể cả chưa mở bán; search tên/venue không phân biệt hoa thường, ký tự wildcard literal; lọc trước phân trang, stable sort; detail nháp/hủy chỉ manager. |
| Success postcondition | 20+5, không trùng, không nháp; detail chỉ event đủ quyền. |
| Failure guarantee | 404; không lộ owner/PII. |
| Interface audit lead | GET /api/event?q=&category=&page=&size=; GET /api/event/{eventId} (paged TO-BE; legacy no page/size list) |
| Policy IDs | PD-11, PD-14 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-04-01 / TC-EVT-04-01 | Có 25 event công khai match, 5 nháp | search và page0/1 size20 | 20+5, không trùng, không nháp; detail chỉ event đủ quyền. |
| AC-EVT-04-02 / TC-EVT-04-02 | Guest biết UUID DRAFT/CANCELLED | GET detail | 404; không lộ owner/PII. |
| AC-EVT-04-03 / TC-EVT-04-03 | Event PUBLISHED endsAt=now | list/detail | không công khai; UI đã đóng, không thể reserve. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-05 — Xem danh sách sự kiện quản lý

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-05 / US-EVT-05 |
| Actor / outcome | Organizer/Admin / BO-07 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | JWT có quyền |
| Input | JWT, page/size hoặc bộ lọc quản lý |
| Target behavior | Organizer chỉ event của mình kể cả nháp/hủy; ADMIN tất cả; lọc/sort có phân trang; không lộ dữ liệu bên khác. |
| Success postcondition | chỉ 2 event A. |
| Failure guarantee | 403; không trả danh sách. |
| Interface audit lead | GET /api/manage/events?page=&size= (paged TO-BE; legacy no page/size list) |
| Policy IDs | PD-08, PD-14 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [EventAccessApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventAccessApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-05-01 / TC-EVT-05-01 | A và B mỗi người 2 event | A mở quản lý | chỉ 2 event A. |
| AC-EVT-05-02 / TC-EVT-05-02 | USER thường | manage events | 403; không trả danh sách. |
| AC-EVT-05-03 / TC-EVT-05-03 | ADMIN ACTIVE cùng Organizer A và Organizer B; mỗi Organizer có event riêng | ADMIN list quản lý, sau đó Organizer A gọi resource quản lý event của B | ADMIN thấy cả hai event; request của Organizer A tới event B trả 404. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-EVT-06 — Chỉnh sửa sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-06 / US-EVT-06 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Must / DOCUMENTED_SCOPE_GAP |
| Precondition | Đúng quyền, event chưa kết thúc/hủy |
| Input | eventId, optional name,venue,description,bannerUrl,category,startsAt,endsAt |
| Target behavior | Owner/Admin, PATCH chỉ trường gửi; không đổi owner; event chưa hủy/kết thúc; after first reservation/ticket không đổi starts/ends; lịch giữ nếu không gửi; validate toàn bộ resulting state. |
| Success postcondition | tên mới, lịch/owner/ticket data giữ nguyên. |
| Failure guarantee | 404/400; không sửa. |
| Interface audit lead | PATCH /api/event/{eventId} |
| Policy IDs | PD-11, PD-14, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-06-01 / TC-EVT-06-01 | A sửa tên event có lịch bán | PATCH name | tên mới, lịch/owner/ticket data giữ nguyên. |
| AC-EVT-06-02 / TC-EVT-06-02 | Organizer B sửa event của Organizer A | PATCH | 404; không sửa. |
| AC-EVT-06-03 / TC-EVT-06-03 | Event đã có reservation | sửa startsAt/endsAt | 409; name/description vẫn sửa được khi event chưa hủy/kết thúc. |
| AC-EVT-06-04 / TC-EVT-06-04 | Chủ event gửi endsAt<=startsAt | PATCH | 400; không sửa. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-07 — Lịch mở bán

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-07 / US-EVT-07 |
| Actor / outcome | Organizer/Admin / BO-01 |
| Priority / origin | Must / DOCUMENTED_SCOPE_GAP |
| Precondition | Đúng quyền quản lý |
| Input | salesStartAt,salesEndAt hoặc clearSalesSchedule=true |
| Target behavior | Cả hai mốc hoặc explicit clear; starts<ends<=event.ends; không gửi giữ nguyên; clear không kết hợp set; reserve server [start,end), hold cũ giữ TTL khi đổi lịch. |
| Success postcondition | lịch lưu, reserve được nếu đủ điều kiện. |
| Failure guarantee | 400; lịch cũ giữ nguyên. |
| Interface audit lead | POST /api/event; PATCH /api/event/{eventId} |
| Policy IDs | PD-11 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-07-01 / TC-EVT-07-01 | Lịch từ10:00 đến12:00, event end15:00 | save và reserve lúc10:00 | lịch lưu, reserve được nếu đủ điều kiện. |
| AC-EVT-07-02 / TC-EVT-07-02 | Chỉ một mốc hoặc close<=open hoặc sau event end | save | 400; lịch cũ giữ nguyên. |
| AC-EVT-07-03 / TC-EVT-07-03 | Lịch mở bán [10:00,12:00) và giờ server là 09:59 | reserve | 409; không giữ chỗ. |
| AC-EVT-07-04 / TC-EVT-07-04 | Lịch mở bán [10:00,12:00) và giờ server đúng 10:00 | reserve | Được giữ chỗ nếu các điều kiện khác đạt. |
| AC-EVT-07-05 / TC-EVT-07-05 | Lịch mở bán [10:00,12:00) và giờ server đúng 12:00 | reserve | 409; không giữ chỗ. |
| AC-EVT-07-06 / TC-EVT-07-06 | Đã có hold còn TTL, organizer sửa lịch mở bán sau đó | thanh toán hold | Hold cũ tiếp tục thanh toán được trong TTL. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-08 — Danh mục và lọc sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-08 / US-EVT-08 |
| Actor / outcome | Organizer/Admin, Guest / BO-05 |
| Priority / origin | Should / DOCUMENTED_SCOPE_GAP |
| Precondition | Sự kiện công khai hoặc đúng quyền quản lý |
| Input | category enum, q,page,size |
| Target behavior | Chọn enum, mặc định OTHER; lọc public toàn tập trước paging, giữ filter khi đổi trang, reset page0 khi filter đổi; manage scope vẫn áp dụng. |
| Success postcondition | 20+5 đúng category. |
| Failure guarantee | 400; không ghi event. |
| Interface audit lead | GET /api/event; POST/PATCH /api/event |
| Policy IDs | PD-14 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/web/EventController.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-08-01 / TC-EVT-08-01 | 25 event MUSIC phân bố nhiều trang, có SPORTS | lọc MUSIC size20 | 20+5 đúng category. |
| AC-EVT-08-02 / TC-EVT-08-02 | category=UNKNOWN | create/filter | 400; không ghi event. |
| AC-EVT-08-03 / TC-EVT-08-03 | UI đang page2 đổi filter có1 result | filter | reset page0, hiện1 kết quả; không chỉ lọc client trang cũ. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-09 — Ảnh bìa sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-09 / US-EVT-09 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Should / DOCUMENTED_SCOPE_GAP |
| Precondition | Đúng quyền, ảnh/URL hợp lệ |
| Input | multipart JPEG/PNG <=5 MiB, <=20M pixels hoặc HTTPS bannerUrl nhập ngoài, hoặc URL relative do server upload trả |
| Target behavior | Upload có role; validate actual file signature/dimensions/size; return URL, không thực thi file; form preview local, chỉ attach khi save; failed upload giữ form; server không fetch URL tùy ý. |
| Success postcondition | ảnh hiển thị, URL trả và persisted. |
| Failure guarantee | 400/413 theo contract; không attach. |
| Interface audit lead | POST /api/manage/event-images; POST/PATCH /api/event |
| Policy IDs | PD-14, PD-18 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventImageController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/web/EventImageController.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-09-01 / TC-EVT-09-01 | Organizer chọn PNG 1MiB hợp lệ | upload rồi save event | ảnh hiển thị, URL trả và persisted. |
| AC-EVT-09-02 / TC-EVT-09-02 | File mang đuôi .png nhưng nội dung là executable | upload | 400; không gắn banner. |
| AC-EVT-09-03 / TC-EVT-09-03 | USER không có quyền quản lý event | upload banner | 403; không đổi banner. |
| AC-EVT-09-04 / TC-EVT-09-04 | File ảnh lớn hơn 5MiB 1 byte | upload | 413; không gắn banner. |
| AC-EVT-09-05 / TC-EVT-09-05 | Ảnh có số điểm ảnh lớn hơn 20 triệu | upload | 400; không gắn banner. |
| AC-EVT-09-06 / TC-EVT-09-06 | Organizer lưu bannerUrl dạng javascript: | submit | 400; không đổi banner; dữ liệu trên form còn nguyên. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-EVT-10 — Xử lý nghĩa vụ sau hủy sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-EVT-10 / US-EVT-10 |
| Actor / outcome | Hệ thống/Admin / BO-02 |
| Priority / origin | Must / NEW_BA_DECISION |
| Precondition | Event CANCELLED |
| Input | eventId CANCELLED, affected holds/payments/tickets |
| Target behavior | Durable classification: unprotected hold cancel/release; pending reconcile; verified collection mark refund required; issued remain issued financially but check-in blocked; no new payments/guests/offers; admin can locate by reservation/payment; no external refund automatic. |
| Success postcondition | unpaid released, pending protected, issued không tự REFUNDED; cổng reject event; admin thấy nghĩa vụ. |
| Failure guarantee | không mất obligation hoặc double release/refund; pending giữ an toàn. |
| Interface audit lead | Existing cancel flow + background processing; API bổ sung nếu cần |
| Policy IDs | PD-03, PD-12, PD-17 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/application/service/EventApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-EVT-10-01 / TC-EVT-10-01 | Event có hold unpaid, pending và issued paid | cancel/process | unpaid released, pending protected, issued không tự REFUNDED; cổng reject event; admin thấy nghĩa vụ. |
| AC-EVT-10-02 / TC-EVT-10-02 | Cancellation job thất bại giữa batch | retry | không mất obligation hoặc double release/refund; pending giữ an toàn. |
| AC-EVT-10-03 / TC-EVT-10-03 | IPN success đồng thời cancellation | barrier | không cấp quyền mới sau cancel; khoản thu phải được track REFUND_REQUIRED/obligation, không tự hoàn. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
