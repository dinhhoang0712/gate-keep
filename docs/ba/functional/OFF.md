# FSD — Offline Check-in

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-CHK-06 — Xác thực offline tạm thời

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-06 / US-CHK-06 |
| Actor / outcome | Staff / BO-04 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đã có dữ liệu xác minh cục bộ |
| Input | cache public key, device/event context, qrPayload, local clock |
| Target behavior | Offline provisional admission chỉ được dùng bởi duy nhất event-scoped ACTIVE device đã được Organizer/Admin chỉ định khi online. Device identity, designation, verification key và cache cần thiết phải được chuẩn bị trước khi mất mạng; device không thể tự chỉ định offline. Non-designated device chỉ admission online. Thiếu/sai key/cache, known cancellation/revocation hoặc thiếu designation thì không provisional. Không handover offline không an toàn; replacement chỉ được designation sau khi authority cũ đã kết thúc an toàn hoặc cessation được xác lập theo controlled documented procedure. Nếu chưa xác nhận authority cũ kết thúc, replacement online-only. Mọi local outcome PROVISIONAL; server adjudication cuối cùng. Không bảo đảm uniqueness vật lý toàn cục khi partition. |
| Success postcondition | PROVISIONAL + queue persisted, hiển thị chưa được server xác nhận. |
| Failure guarantee | không cho vào tạm, ghi lỗi local; không giả ACCEPTED. |
| Interface audit lead | Client local queue |
| Policy IDs | PD-04, PD-05 |
| Applicable layers | WEB, MOBILE, QA |
| Source candidate | [business-flows.md](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/business-flows.md) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-06-01 / TC-CHK-06-01 | Đã chuẩn bị cache/device, network off, QR hợp lệ | scan | PROVISIONAL + queue persisted, hiển thị chưa được server xác nhận. |
| AC-CHK-06-02 / TC-CHK-06-02 | Cache thiếu key hoặc QR sai signature | scan offline | không cho vào tạm, ghi lỗi local; không giả ACCEPTED. |
| AC-CHK-06-03 / TC-CHK-06-03 | Defensive fixture chứa queue từ legacy device conflict | restart và server adjudication | queue không mất; kết quả local vẫn PROVISIONAL; test không cho phép vận hành nhiều offline authority. |
| AC-CHK-06-04 / TC-CHK-06-04 | Một device khác không được designation cho event | scan khi offline | không cấp PROVISIONAL; yêu cầu online. |
| AC-CHK-06-05 / TC-CHK-06-05 | Device offline không có designation đã chuẩn bị | thử self-designate rồi scan | self-designation thất bại; không cấp PROVISIONAL. |
| AC-CHK-06-06 / TC-CHK-06-06 | Authority cũ chưa được xác nhận đã kết thúc an toàn | thử enable offline cho replacement device | replacement chỉ online; không tạo second offline authority. |
| AC-CHK-06-07 / TC-CHK-06-07 | Thiết bị designated có key/cache sai hoặc đã biết event cancellation/device revocation | scan khi offline | không cấp PROVISIONAL; yêu cầu online hoặc quy trình thủ công không làm giả ACCEPTED. |

### Cross-layer acceptance obligations
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-CHK-07 — Đồng bộ hàng đợi

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-CHK-07 / US-CHK-07 |
| Actor / outcome | Staff / BO-04 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Kết nối trở lại |
| Input | queue items 1..500, original UUID/timestamp, X-Device-Key |
| Target behavior | Batch giữ thứ tự và UUID; server adjudication quyết định kết quả. Hai queued scan cùng vé single-entry sync trong valid window cho một ACCEPTED và một DUPLICATE theo server order. Sync tại hoặc sau validUntil trả EXPIRED_WINDOW dù local scan time sớm hơn. Giữ queue đến ACK; exact UUID retry an toàn. Cross-device conflict chỉ là defensive test, không cho phép nhiều designated offline devices. |
| Success postcondition | 3 outcomes đúng thứ tự; mục đã ACK không gửi mới. |
| Failure guarantee | không thêm accepted; kết quả cũ cho same device. |
| Interface audit lead | POST /api/checkin/batch |
| Policy IDs | PD-04, PD-05, PD-13 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [SubmitCheckinApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-CHK-07-01 / TC-CHK-07-01 | Queue3 scan, mạng trở lại trong window | sync | 3 outcomes đúng thứ tự; mục đã ACK không gửi mới. |
| AC-CHK-07-02 / TC-CHK-07-02 | Mất response sau commit | retry cùng UUID | không thêm accepted; kết quả cũ cho same device. |
| AC-CHK-07-03 / TC-CHK-07-03 | Hai queued scan cùng single-entry ticket được sync trong valid window | sync theo thứ tự server nhận | một ACCEPTED và một DUPLICATE; retry UUID giữ nguyên result. |
| AC-CHK-07-04 / TC-CHK-07-04 | Local scan trước validUntil nhưng server nhận tại hoặc sau validUntil | sync | EXPIRED_WINDOW; giữ acknowledged result và không đổi timestamp. |
| AC-CHK-07-05 / TC-CHK-07-05 | Defensive fixture có hai queue/device cũ mâu thuẫn | server adjudicate | server trả kết quả theo thứ tự commit; test này không định nghĩa cho phép vận hành đồng thời nhiều offline device. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.