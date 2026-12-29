# Nghiệm thu theo AC: đợt 1 (7 AC có thẻ trong mã test)

Ngày chạy: 26/12/2026 · Mã nguồn: commit `28adb64` (cây làm việc sạch) · Môi trường: Windows 11, Java 21, Maven wrapper, PostgreSQL 16 qua Testcontainers (cô lập, không dùng DB Dev), không Kafka thật.

## Vì sao ghi ở đây mà không sửa `docs/ba/`

Baseline BA 2.2.0 bị khóa: `docs/ba/manifest.json` có mã băm từng file và `docs/ba/validate_baseline.py` **bắt buộc** mọi AC là `NOT_RUN`. Sửa baseline sẽ làm validator và manifest sai. Vì vậy bảng này là **sổ bằng chứng đứng cạnh baseline**; baseline vẫn giữ nguyên `NOT_RUN` (đúng với việc "chưa ánh xạ đủ từng AC"). Máy đọc: [ac-results.json](ac-results.json). Muốn đưa kết quả vào baseline phải qua change control BA, sửa validator và lập lại manifest.

## Kết quả

| AC | Kết luận | Test (class > method) | Điều được chứng minh | Chưa được chứng minh |
|---|---|---|---|---|
| AC-GST-01-05 | **PASS** | `Batch04ClosureIT` > `GST_01_aGuestInvitationThatWouldTakeQuotaOwedToTheWaitlistIs409AndChangesNothing` | HTTP thật: mời 2 khách khi 1 chỗ còn lại thuộc hàng chờ trả 409; 0 vé, `issued_count` và `reserved_count` không đổi, outbox không thêm dòng, mục chờ vẫn `WAITING` | doanh thu không được kiểm trực tiếp (mời khách không tạo payment) |
| AC-CHK-09-02 | **PASS** (mức ứng dụng) | `Batch07ClosureConcurrencyIT` > `idempotencyMatrix_nineCases_andTheUniquenessDefinition` | thiết bị B dùng lại định danh X (cùng hoặc khác payload) và thiết bị A đổi payload với X đều bị `CheckinRequestConflictException`; không trả kết quả cũ; chỉ mục duy nhất V19 không theo thiết bị | ánh xạ ngoại lệ sang HTTP 409 không được assert trong test này |
| AC-CPN-03-05 | **PASS** | `Batch09CouponBundleWaitlistIT` > `aRefundAfterIssuanceDoesNotRestoreTheRedemptionAndReplayedConfirmationIssuesNothingMore` | sau khi vé đã phát hành rồi hoàn, `redeemed_count` vẫn 1 (không hoàn lại), phát lại xác nhận không phát thêm vé | |
| AC-RPT-05-03 | **PASS** | `Batch11ReportingIT` > `dailySeriesIsBucketedByLocalDayZeroFilledAndItsTotalsEqualTheSumOfTheDays` | thanh toán lúc 17:30Z rơi vào ngày khác nhau ở UTC và +07; từng ngày đúng 200.000 và 2 vé; tổng bằng tổng các ngày ở cả hai múi giờ (410.001 thu, 100.000 hoàn) | |
| AC-TKT-04-03 | **PASS** (mức bộ lọc) | `RateLimitFilterTest` > `theSixthResendWithinTheWindowIs429WithTheProductionDefaultOfFive` | lần gửi lại thứ 6 trong 60 giây từ một IP trả 429 kèm `Retry-After` 1..60, không đi tới controller (7 yêu cầu gửi vào nhưng chuỗi lọc chỉ chạy 6 lần: 5 yêu cầu đầu và yêu cầu của IP khác; lần thứ 6 bị chặn). IP khác không bị ảnh hưởng | không kiểm số dòng yêu cầu email trong DB |
| AC-WLT-02-06 | **PARTIAL** | `WaitlistControllerVerifiedEmailTest` > `leavingAnExistingEntryIsNotBlockedByTheVerificationRule` | khi bật yêu cầu xác minh email, `DELETE` hủy mục chờ không bị chặn bởi cổng xác minh | không assert trạng thái `CANCELLED` và không đổi quota |
| AC-PAY-07-01 | **PARTIAL** | `PaymentRefundBoundaryTest` (3 test biên 24 giờ) | hoàn tiền được phép khi còn đúng 24 giờ (biên gồm), từ chối khi thiếu 1 ms | không có luồng "nhà cung cấp xác nhận đủ, payment REFUNDED, vé REFUNDED, báo cáo đúng số tiền" trong một test; từng mảnh được phủ rời ở `Batch09CouponBundleWaitlistIT` (vé REFUNDED) và `Batch11ReportingIT` (số hoàn trong báo cáo) |

**Tổng: 5 PASS, 2 PARTIAL trên 7 AC.** 326 AC còn lại của baseline vẫn chưa có bằng chứng theo từng AC (`NOT_RUN`).

## Lệnh đã chạy

Từ `backend`:

```
.\mvnw.cmd -B -ntp -pl ticketing-platform -am -Pintegration-tests ^
  -Dtest=WaitlistControllerVerifiedEmailTest,PaymentRefundBoundaryTest,RateLimitFilterTest ^
  -Dit.test=Batch04ClosureIT,Batch07ClosureConcurrencyIT,Batch09CouponBundleWaitlistIT,Batch11ReportingIT ^
  -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false verify
```

Kết quả: unit 19/19 (2 + 12 + 5), IT 46/46 (14 + 13 + 6 + 13), 0 lỗi, 0 bỏ qua, `BUILD SUCCESS`. Dùng `-Dit.test=` (không phải `-Dtest=`) để chỉ chạy đúng lớp IT. Container Testcontainers đã tự dọn.

## Giới hạn của bằng chứng

Đây là test tự động ở tầng ứng dụng, bộ lọc và Postgres thật, không phải UAT trên giao diện hay môi trường Dev. Mỗi dòng ghi rõ phần chưa chứng minh; chỉ `PASS` khi test assert đủ kết quả mong đợi của AC.
