# BATCH-09 — Test Cases & Execution Results

Ngày chạy: 2026-12-17. Build: HEAD e686de8 + working tree (có thay đổi BATCH-09). PostgreSQL 16 Testcontainers cho IT; stack cô lập `qa-b09-live` (images build từ working tree) cho dataset/Playwright. Development không bị ghi.

**Ghi chú trung thực:** test biên coupon `[from,until)` KHÔNG có bằng chứng RED trước khi sửa (chỉ phân tích code) — không tuyên bố RED-GREEN.

## Lệnh đã chạy và kết quả (ACTUAL)
| # | Lệnh | Kết quả |
|---|---|---|
| 1 | `mvnw -o -pl ticketing-platform -am test -Dtest=PriceCalculatorTest,PriceCalculatorQaTest,WaitlistApplicationServiceTest,WaitlistPromotionServiceTest,CouponApplicationServiceTest,CancelReservationApplicationServiceTest,ReserveTicketApplicationServiceTest,WaitlistPromotionJobTest` | PASS 58/58 |
| 2 | `verify -Pintegration-tests -Dit.test=Batch04ApiMatrixIT,Batch04ConcurrencyMatrixIT` | PASS 94/94 (PostgreSQL thật) |
| 3 | `-Dtest=WaitlistControllerVerifiedEmailTest` + `-Dit.test=Batch09CouponBundleWaitlistIT,Wp1205AuditIT` | PASS 2 + 6 + 20 (lần đầu 1 lỗi: test refund thiếu hook MOCK test-only; sửa test, chạy lại PASS) |
| 4 | frontend `npm run lint` / `test:unit` / `build` (sau khi sửa MyTickets) | lint sạch; 75/75; build OK. `npm ci` KHÔNG chạy (dùng node_modules sẵn có) |
| 5 | Playwright `playwright.batch09.config.mjs` (stack thật 58173 + Dataset v8) | PASS 6/6 (lần đầu 2 lỗi selector/UI — xem F-B09-05; sửa rồi chạy lại) |
| 6 | Dataset v8: `apply` → `validate` → `apply` lại → `validate` | validate PASS ×2, `info` giống hệt (không trùng lặp) |
| 7 | API live: join waitlist 3×4=12 vé | 400 đúng; 2×4=8 → 409 "còn vé" |

## Closure (2026-12-17) — lệnh đã chạy
| # | Lệnh / hoạt động | Kết quả |
|---|---|---|
| 8 | `mvnw -o -pl audit-contract test` | PASS 77/77 (gồm `ReservationCouponIdContractTest` 3) |
| 9 | IT `Batch09WaitlistApiIT`(4), `Batch09CouponBundleWaitlistIT`(6), `Wp1205AuditIT`(20), `LifecycleIT`(5) — chạy trên BẢN SAO cây (xem F-B09-08) | PASS 35/35 |
| 10 | Live trên `qa-b09-live` (image build lại từ cây làm việc): reservation có/không coupon, cancel lặp; đối chiếu ledger ticketing ↔ Audit Service thật | PASS — evidence `evidence/audit-coupon-id-live.txt` |
| 11 | S9 theo giờ server | EXPIRED đúng hạn; inventory/reservation/outbox/audit khớp — `evidence/dataset/s9-offer-expiry-evidence.txt` |
| 12 | `qa-b09-live-up/down` | stack đã GỠ bằng `scripts/qa-b09-live.ps1 -Action down` (chỉ project qa-b09-live; Development và tài nguyên B10 không đụng) |

Ghi chú phương pháp: (a) live build chạy bởi một lệnh compose đã khởi động trước khi có chỉ thị Local-first; không còn rebuild nào sau đó. (b) Image live chứa cả mã BATCH-10 đang dở trong cây chung (chỉ cho QA cô lập). (c) Lần chạy IT đầu trên cây chung thất bại do test notification của B10 (không phải lỗi BATCH-09).

**Recovery:** test `aPromotionThatDiesBeforeCommit…` dùng rollback giao dịch; nó KHÔNG tương đương kill/restart tiến trình thật và không được tính là bằng chứng crash-recovery. Kafka redelivery thật của `waitlist-offered` được kiểm tra ở cổng tích hợp với BATCH-10.

## Test case mới (BATCH-09) → truy vết
| TC | FR/AC | Test | Kết quả |
|---|---|---|---|
| TC-CPN-01-WIN | FR-CPN-01 `[from,until)` | PriceCalculatorTest.couponWindowIsHalfOpenAtBothBoundaries | PASS |
| TC-WLT-01-03a/b | AC-WLT-01-03 | WaitlistApplicationServiceTest (12 vé → 400; 10 vé nhận) | PASS |
| TC-WLT-01-04 | AC-WLT-01-04 / 02-06 | WaitlistControllerVerifiedEmailTest (403 + use case không bị gọi; DELETE không bị chặn) | PASS |
| TC-CPN-03-04a | AC-CPN-03-04, hết hạn | Batch09…IT.couponRedemption…Expires (restore 1 lần, replay no-op, dùng lại được) | PASS |
| TC-CPN-03-04b | payment failure | Batch09…IT.aFailedPayment… (PAYMENT_FAILED, retry no-op) | PASS |
| TC-CPN-03-05 | AC-CPN-03-05 refund | Batch09…IT.aRefundAfterIssuance… (redeemed giữ nguyên; confirm lặp không phát thêm vé) | PASS |
| TC-BND-01 | BRule-016, FR-TYP-01 | Batch09…IT.aBundleHolds… (4 vé, 2501/2500×3, 12 vé bị từ chối nguyên khối, coupon 50% = 5001, hủy trả đủ) | PASS |
| TC-WLT-03-R | restart/redelivery | Batch09…IT.aPromotionThatDies… (rollback trước commit → vẫn WAITING; promote lặp false; settleOffers lặp 0; 1 outbox; hết hạn → EXPIRED 1 lần) | PASS (mô phỏng "restart" = giao dịch không commit; KHÔNG kill tiến trình thật) |
| TC-AUD-CPN | F-B09-04 | Batch09…IT.aCouponIsTraceable… (coupon_id ở cả 2 sự kiện; không coupon → không khóa; replay 1 sự kiện; mọi envelope qua EnvelopeVerifier; không mã thô) | PASS |
| TC-AUD-CTR | F-B09-04 contract | ReservationCouponIdContractTest (mới có/không coupon_id; coupon_code/code/coupon bị từ chối; không đặt ở `after`; action khác không nhận khóa) | PASS |
| TC-WLT-API-01..04 | F-B09-05 | Batch09WaitlistApiIT: field cũ giữ nguyên + eventName + offerExpiresAt null; offerExpiresAt = hạn hold thật rồi null khi offer hết; chỉ thấy của mình / 401; 1 truy vấn, mới nhất trước | PASS |
| TC-WEB-* | Web | batch09-coupon-bundle-waitlist.live.spec.mjs (6) | PASS |
| TC-DS8 | Dataset v8 | seed script apply/validate | PASS |

## Vẫn NOT_EXECUTED / DEFERRED
- Kill/restart tiến trình thật giữa phân bổ (DEFERRED, cổng tích hợp); Kafka redelivery thật của `waitlist-offered` (cổng tích hợp với BATCH-10).
- (đã đóng) Offer S9 hết hạn tự nhiên: quan sát EXPIRED trên stack live, xem evidence S9.
- Cổng hồi quy tích hợp đầy đủ (reactor, B04–B08, B12) — theo chỉ đạo TL chạy khi baseline ổn định, có thể cùng BATCH-10.
- Seed lên Development: không được phép.
