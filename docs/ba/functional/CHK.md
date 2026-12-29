# FSD — Online Check-in

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-CHK-04 — Xác thực vé online

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-04 / US-CHK-04 |
| Actor / outcome | Staff / BO-03 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Thiết bị ACTIVE; QR đúng chữ ký, event, thời hạn |
| Input | X-Device-Key,qrPayload,idempotencyKey UUID,clientCheckinAt ISO |
| Target behavior | Check device trước replay; xác minh QR signature/kid, event scope, event state (PUBLISHED only; canceled/closed reject), server time window, void/refund unresolved; cấp entryNo nếu còn; return structured outcome; target outcomes EVENT_CANCELLED and EVENT_NOT_ACTIVE (delta). |
| Success postcondition | 200 ACCEPTED, entryNo1, audit. |
| Failure guarantee | INVALID_SIGNATURE/WRONG_EVENT/TICKET_VOIDED/DEVICE_NOT_FOUND, không ACCEPTED. |
| Interface audit lead | POST /api/checkin |
| Policy IDs | PD-03, PD-05, PD-12, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [SubmitCheckinApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-04-01 / TC-CHK-04-01 | Device active A, QR issued event A, server time trong window | scan | 200 ACCEPTED, entryNo1, audit. |
| AC-CHK-04-02 / TC-CHK-04-02 | QR bị sửa nội dung hoặc chữ ký | scan | INVALID_SIGNATURE; không ACCEPTED. |
| AC-CHK-04-03 / TC-CHK-04-03 | Giờ server đúng bằng validFrom, vé đủ điều kiện | scan | ACCEPTED. |
| AC-CHK-04-04 / TC-CHK-04-04 | QR hợp lệ của event khác phạm vi thiết bị | scan | WRONG_EVENT; không ACCEPTED. |
| AC-CHK-04-05 / TC-CHK-04-05 | Vé đã bị VOID | scan | TICKET_VOIDED; không ACCEPTED. |
| AC-CHK-04-06 / TC-CHK-04-06 | X-Device-Key không tồn tại | scan | DEVICE_NOT_FOUND; không ACCEPTED. |
| AC-CHK-04-07 / TC-CHK-04-07 | Giờ server đúng bằng validUntil | scan | EXPIRED_WINDOW; không ACCEPTED. |
| AC-CHK-04-08 / TC-CHK-04-08 | Event đã CANCELLED | scan | EVENT_CANCELLED; không ACCEPTED. |
| AC-CHK-04-09 / TC-CHK-04-09 | Event đang DRAFT hoặc đã COMPLETED | scan | EVENT_NOT_ACTIVE; không ACCEPTED. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CHK-05 — Chống vượt lượt vào

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-05 / US-CHK-05 |
| Actor / outcome | Staff / BO-03 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Vé có maxEntries=N |
| Input | ticketId từ signed QR, maxEntries N, key scan mới |
| Target behavior | Server authoritative, atomically allocate 1..N distinct entries; replay xử lý CHK-09; transfer/void/refund race không tăng quyền. |
| Success postcondition | ACCEPTED entry1,entry2. |
| Failure guarantee | DUPLICATE, không tăng accepted count. |
| Interface audit lead | POST /api/checkin |
| Policy IDs | PD-05, PD-06, PD-13 |
| Applicable layers | DB, BE, API, QA |
| Source candidate | [SubmitCheckinApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-05-01 / TC-CHK-05-01 | Vé maxEntries2, 2 scan mới hợp lệ | scan | ACCEPTED entry1,entry2. |
| AC-CHK-05-02 / TC-CHK-05-02 | Lượt thứ3 với UUID mới | scan | DUPLICATE, không tăng accepted count. |
| AC-CHK-05-03 / TC-CHK-05-03 | 10 devices cùng quét vé N=2 | barrier | đúng2 ACCEPTED khác entryNo, còn lại DUPLICATE; không thêm lượt. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CHK-08 — Lưu audit check-in

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-08 / US-CHK-08 |
| Actor / outcome | Hệ thống / BO-06 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Có lần gửi check-in mới |
| Input | scan attempt, device/event/ticket nếu xác minh được, outcome,timestamps,entryNo |
| Target behavior | Append-only audit business attempts, không sửa lịch sử; exact replay không thêm record; invalid/revoked request audit độc lập không chiếm key valid; dữ liệu không xác minh không tin event client; không raw QR/key. |
| Success postcondition | mỗi attempt mới có audit outcome; chỉ accepted có entryNo. |
| Failure guarantee | không thêm record hoặc count. |
| Interface audit lead | POST /api/checkin; POST /api/checkin/batch |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, QA |
| Source candidate | [SubmitCheckinApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-08-01 / TC-CHK-08-01 | Scan mới accepted, duplicate và invalid signature | submit | mỗi attempt mới có audit outcome; chỉ accepted có entryNo. |
| AC-CHK-08-02 / TC-CHK-08-02 | Exact same active device/payload/key | replay | không thêm record hoặc count. |
| AC-CHK-08-03 / TC-CHK-08-03 | Key sai dùng UUID trùng scan khác | submit | audit lỗi thiết bị riêng; không trả bản ghi cũ, không chiếm quyền replay hợp lệ. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CHK-09 — Replay check-in có ràng buộc thiết bị

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-09 / US-CHK-09 |
| Actor / outcome | Staff / BO-03 |
| Priority / origin | Must / NEW_BA_DECISION |
| Precondition | Request có UUID và device key |
| Input | device key, UUID idempotencyKey, canonical request payload |
| Target behavior | Active device check trước replay; same device+same canonical data return prior outcome, khác device/payload 409 không record details; invalid/revoked structured outcome không lấy replay; batch conflict báo per-item protocol error hoặc response có mapping, không mất mục khác. |
| Success postcondition | same outcome/entryNo/serverReceivedAt, không thêm lượt. |
| Failure guarantee | 409 protocol conflict, không trả ticketId/outcome cũ. |
| Interface audit lead | POST /api/checkin; POST /api/checkin/batch |
| Policy IDs | PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [SubmitCheckinApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-09-01 / TC-CHK-09-01 | Device A gửi key X rồi retry cùng payload | submit | same outcome/entryNo/serverReceivedAt, không thêm lượt. |
| AC-CHK-09-02 / TC-CHK-09-02 | Device B dùng X hoặc A đổi QR/time với X | submit | 409 protocol conflict, không trả ticketId/outcome cũ. |
| AC-CHK-09-03 / TC-CHK-09-03 | Revoked A dùng X; fixture riêng active A đã ghi X, invalid key dùng X | submit | DEVICE_REVOKED/DEVICE_NOT_FOUND, không lộ record; ở fixture active A, replay hợp lệ vẫn trả kết quả cũ. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-CHK-10 — Xem lịch sử lượt quét

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-10 / US-CHK-10 |
| Actor / outcome | Organizer/Admin, Staff / BO-06 |
| Priority / origin | Should / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | Chủ event hoặc ADMIN; thiết bị ACTIVE với khóa của chính nó |
| Input | eventId, outcome, deviceId, from, to, page, size; X-Device-Key, limit |
| Target behavior | Chủ event hoặc ADMIN xem lịch sử lượt quét của event, lọc theo kết quả, thiết bị và thời gian; size tối đa 100. Thiết bị chỉ xem phạm vi và tối đa 50 lượt gần nhất của chính nó; khóa thiếu, sai hoặc đã thu hồi bị từ chối. Khóa thiết bị không bao giờ được trả lại. |
| Success postcondition | 200; lịch sử đúng phạm vi. |
| Failure guarantee | 401/404; không lộ dữ liệu ngoài phạm vi. |
| Interface audit lead | GET /api/checkin/events/{eventId}/records; GET /api/checkin/device/session; GET /api/checkin/device/records |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [CheckinHistoryController.java](../../../backend/ticketing-platform/src/main/java/com/ticketing/checkin/web/CheckinHistoryController.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-10-01 / TC-CHK-10-01 | Chủ event có các lượt quét | xem lịch sử với outcome=DUPLICATE | 200; chỉ các lượt DUPLICATE của event đó, có phân trang. |
| AC-CHK-10-02 / TC-CHK-10-02 | Organizer B đọc lịch sử event của Organizer A | GET records | 404; không lộ dữ liệu. |
| AC-CHK-10-03 / TC-CHK-10-03 | Thiết bị đã thu hồi | GET device records | 401 DEVICE_NOT_AUTHORIZED. |
