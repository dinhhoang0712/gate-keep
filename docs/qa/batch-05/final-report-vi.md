# BATCH-05 — Báo cáo triển khai và sẵn sàng Sandbox (25 mục)

Ngày: 2026-12-12 · Nhánh `main` · Không commit, không stage, không push. Báo cáo này không tự phê duyệt nghiệm thu: không có AC nào được tuyên bố đạt (xem mục 17).

## 1. Hiệu chỉnh thiết kế đã đóng băng
Mọi sai lệch so với tài liệu 00–11 được ghi ở `docs/design/batch-05/12-Implementation-Deviations.md` (11 mục): công tắc `initiation-enabled`/`recovery-enabled` mặc định tắt; lý do hoàn tiền bắt buộc 1..500 ký tự; F-22 là bí danh F-17; hook hủy sự kiện (D-10); DTO admin riêng; provider registry D-11; tham số `method`; chính sách số tiền F-14; từ chối hoàn tiền khi không xác định được việc dùng vé; lỗi `AMBIGUOUS` → `UNKNOWN`. Tài liệu đóng băng không bị sửa.

## 2. Kiểm kê TC cuối và phân loại bắt buộc
188 TC (182 bắt buộc, 6 bổ sung), giữ nguyên id. `test-cases.json` và `test-execution-results.csv` không bị sửa (validator yêu cầu tất cả NOT_RUN). Bằng chứng thực thi nằm riêng ở `implementation-evidence.csv/.md` (37 dòng dữ liệu, trạng thái PARTIAL_EVIDENCE). Validator: PASSED, chỉ là kiểm tra nhất quán, không phải xác minh chức năng.

## 3. OI-01..OI-08
Bảng đối chiếu nằm ở `g5-gate-disposition.md`. OI-01..04 và OI-07 đã quyết định và triển khai (OI-01 có test; OI-02..04 triển khai, chưa có dòng bằng chứng theo TC). **OI-05 (checksum querydr/refund), OI-06 (merchant chấp nhận Return URL localhost) và OI-08 (quyền querydr/refund và IP whitelist) là các khẳng định tương tác của G5**, chỉ kiểm chứng khi thực thi có kiểm soát, không còn là điều kiện phải xác nhận trước. Màn hình SIT của merchant chỉ có ô IPN URL, không có ô Return URL; `vnp_ReturnUrl` được gửi theo từng giao dịch. `obligation-traceability.csv` đóng băng vẫn ghi OPEN/NOT_RUN và không bị sửa.

## 4. Kết quả migration V17
V1–V16 không đổi. V17 áp dụng lên DB chính ngày 2026-12-12 sau khi bạn cho phép dừng PID 31484: 11 guard = 0; backup `ticketing_platform_pre_v17_final.dump` (SHA-256 `7ab0e0b2…ed914`); diễn tập khôi phục trong container tạm (đã xóa); Flyway 16→17 trong 0,135 s. Sau đó: payment 157, sự kiện 60, loại vé 190, vé 398, đặt chỗ 230 không đổi; backfill FREE=23, MOCK_SIMULATED=134; 3 bảng mới; 15 ràng buộc `chk_pr_*`; trigger có mặt; 0 financial case. `MigrationV17GuardIT` 9/9. Sự cố: hai lần khởi động đầu dùng sai thông tin/đích (lần hai trỏ vào máy chủ identity 5436 không có DB ticketing) — đã dừng, không có thay đổi dữ liệu.

## 5. State machine thanh toán
Trạng thái `status` giữ nguyên; thêm `statusDetail` (AWAITING_PAYMENT, UNDER_REVIEW, PAID, FAILED, REFUND_PENDING, REFUND_PROCESSING, REFUNDED). D-01: hết hạn, thiếu callback, NOT_FOUND, timeout, bị bỏ rơi **không bao giờ** thành FAILED. Không có endpoint ép FAILED. Đánh đổi: checkout bị bỏ rơi ở PENDING được bảo vệ vô thời hạn; hàng đợi case là đường xử lý.

## 6. Provider registry (D-11) và tương thích cấu hình
`PaymentCapabilities` trong module payment, không thêm service. Thuộc tính: `mock.enabled`, `mock.customer-checkout-enabled`, `mock.authorized-accounts`, `vnpay.enabled`, `vnpay.initiation-enabled`, `vnpay.recovery-enabled`, `vnpay.environment`, `allow-force-outcome`. Ưu tiên: biến tường minh > `TICKETING_PAYMENT_PROVIDER` (deprecated, có cảnh báo) > mặc định. Production (`VNPAY_PRODUCTION`) không khởi động nếu MOCK hoặc force-outcome bật. Chính sách khách hàng: VNPay là phương thức chính; MOCK chỉ cho tài khoản được phép, backend từ chối MOCK trực tiếp (403) dù frontend ẩn; không dùng header/cờ client; ADMIN không có ngoại lệ sở hữu; FREE luôn do server quyết định khi tổng bằng 0; gọi lại với phương thức khác → 409 và payment cũ không bị đổi. Test: `PaymentProviderRegistryIT` 7/7, `PaymentCapabilitiesTest` 7/7, `CreatePaymentRequestApplicationServiceTest` 17/17. `.env` đã bỏ `TICKETING_PAYMENT_PROVIDER`; MOCK checkout khách hàng đang tắt.
**F-14/XB-11**: `VnpayAmountPolicy` chỉ chặn theo giới hạn giao thức đã xác minh (số nguyên 1/100 VND, 1..999.999.999.999 đơn vị nhỏ), không làm tròn ngầm, kiểm tra tràn số; MOCK/FREE/dữ liệu lịch sử không bị hạn chế. Giới hạn merchant theo giao dịch **chưa xác minh** và **không được áp dụng** (4 test).

## 7. Đối soát bền vững
Lịch đối soát (bắt đầu 60 s, cảnh báo 5 phút, 30 phút nhanh, ~60 phút đến 24 giờ, theo dõi sau đó), SKIP LOCKED, khôi phục claim bị bỏ dở, cảnh báo vận hành bền vững. Gọi provider không nằm trong transaction/khóa (đã kiểm toán). Khi `recovery-enabled=false` mà vẫn có payment VNPay lịch sử cần khôi phục, chỉ thấy được qua bộ lọc `reconciliationState` và các case; **chưa có cảnh báo riêng** cho trạng thái này (rủi ro đã ghi nhận).

## 8. Financial case và disposition
Case có dedup, SLA, quá hạn; lịch sử xử lý chỉ ghi thêm (trigger). Hành động: RECORD_ACTION, RECHECK_PROVIDER, NON_FINANCIAL_CLOSE (chỉ MOCK/FREE), EXTERNAL_REFUND_RECORDED (cần bằng chứng, không ghi REFUNDED). D-10: hủy sự kiện mở case `CAPTURE_ON_CANCELLED_EVENT_ISSUED` cho payment COMPLETED MOCK/VNPAY có vé đã phát hành (FREE loại trừ). SUP-FC-09: FREE/khách không sinh case (PASS).

## 9. Lịch sử sự kiện provider
Sự kiện provider được làm sạch lưu riêng, truy vấn qua `GET /api/admin/payments/{id}/provider-events`.

## 10. Điều kiện hoàn tiền và an toàn claim
Trạng thái NONE/CLAIMED/SUBMITTING/UNCONFIRMED/CONFIRMED/REJECTED; lý do bắt buộc 1..500 (400 nếu sai). Claim khóa L2→L5→L6 (id vé theo thứ tự chuỗi). Từ chối hoàn tiền tự nguyện (409) khi không xác lập được việc dùng vé (D-15, Technical Lead quyết định cuối): có thiết bị được chỉ định cho sự kiện khi cửa soát vé đã mở; thu hồi thiết bị, thiết bị không hoạt động, hết cửa sổ hay thời gian trôi qua KHÔNG chứng minh quét offline đã đồng bộ nên không gỡ từ chối (cần chỉnh thêm trước G5-C, không chặn G5-A). Gửi lệnh hoàn tiền sang provider còn bị khoá thêm bởi `TICKETING_PAYMENT_VNPAY_REFUND_ENABLED=false` (mặc định tắt). **Quy tắc 15 phút im lặng đã bị bác bỏ làm tiêu chí điều kiện hoàn tiền**; 15 phút chỉ còn là cảnh báo vận hành. SUP-RF-18 PASS. SUP-RF-15 (3 cửa sổ crash) PASS nhưng crash mô phỏng trong một JVM, không phải kill tiến trình thật. SUP-RS-07 PASS. **F-09 ở mức nghiệp vụ:** claim hoàn tiền lưu bền, kết quả mơ hồ giữ `UNCONFIRMED` kèm case, ADMIN gọi lại không gửi lệnh thứ hai (số lệnh provider = 1), đối soát xác nhận qua lookup, ba cửa sổ crash không bao giờ gửi lại mù; `querydr` mã 91 không bao giờ xác nhận hay từ chối một lần hoàn tiền. Lỗi thật đã sửa: `refund_last_response_code` VARCHAR(8) bị gán `AMBIGUOUS`.

## 11. Bằng chứng đồng thời chuyển vé / check-in
Hoàn tiền vs quét vé (4 vòng) và hoàn tiền vs hủy sự kiện (3 vòng) PASS. Kiểm toán khóa (chỉ đọc, bằng subagent): không có vi phạm thứ tự L0–L6; hai quan sát đã sửa: (a) case vs L5 — `observeUnresolved`/`openAmountMismatch` nay cập nhật payment (L5) trước khi mở case; (b) nhiều L6 — `RefundReservationApplicationService` nay duyệt vé theo `ticketId.toString()`. **Không tái hiện được deadlock thật.** SUP-LK-01: `rounds=3 samples=221 maxBlockedSessions=2 waitingLockTypes=[advisory, transactionid] deadlocksDelta=0 threadFailures=0` — chỉ là quan sát của các vòng đó, không phải chứng minh; một ảnh chụp không phải bằng chứng. Chưa chạy hai instance ứng dụng thật.

## 12. API thanh toán cho người mua
`GET /api/payment/capabilities` (theo người gọi), `POST /api/payment/requests` có `method` tùy chọn, tra cứu theo reservation, `POST …/refund`. Mã lỗi: 400/403/409 như mục 6. Tài liệu: `docs/api/ticketing-platform.md`. `/api/payment/capabilities` đã thêm vào CurrentAuthorityFilter (test route phát hiện thiếu).

## 13. API tài chính cho admin
Danh sách có lọc (`status, provider, environment, reconciliationState, refundState, q`, size ≤ 100), chi tiết, provider-events, financial-cases (danh sách/chi tiết/acknowledge/dispositions). Test `PaymentRecoveryIT` (admin financial APIs) PASS.

## 14. Triển khai Web
Người mua: chọn phương thức theo capabilities (VNPay trước, MOCK chỉ khi server cho phép), `statusDetail` làm nguồn duy nhất, thông báo tiếng Việt, không hiện `failureReason`/lỗi nội bộ, tham số return của trình duyệt không phải xác nhận. Admin: lý do hoàn tiền bắt buộc, danh sách giao dịch có lọc/phân trang, hàng đợi case, chi tiết case với acknowledge và các disposition, trạng thái môi trường/đối soát/hoàn tiền. Mobile không đổi.

## 15. Bằng chứng simulator
Các IT dùng simulator VNPay cô lập (chữ ký, IPN, truy vấn, hoàn tiền) — **không phải Sandbox thật**. Chưa có lệnh gọi nào tới VNPay thật.

## 16. Hồi quy backend và frontend
**Backend (lần cuối, sau thay đổi D-15):** `./mvnw.cmd -B -ntp -Pintegration-tests verify` (gồm `EventAdmissionContentionIT`): BUILD SUCCESS, 11 phút 42 giây; surefire 305, failsafe 390 (28 lớp IT); 0 failure, 0 error, 0 skipped, không loại trừ gì. Fingerprint nguồn (`src`+`pom.xml`, 16 ký tự đầu, tính ngay trước khi chạy): `bc8b1e66c74d717b`; sau lần chạy này không có mã nguồn production nào đổi. Báo cáo: `backend/ticketing-platform/target/surefire-reports`, `target/failsafe-reports`; log: scratchpad `final-regression2.log`. Đối chiếu số liệu cũ: 303+389 (trước D-15, fingerprint `e5dcf1fe0037cfcf`) và 646 (chạy riêng các IT bằng cách gọi lệnh khác) đều bị thay thế; con số 646 không thể quy đổi một-một sang 28 lớp IT hiện tại. Từ nay theo yêu cầu của bạn tôi chỉ chạy test tập trung, không chạy lại toàn bộ.
**Test tập trung:** `PaymentRecoveryIT` 29/29 (3 test quyền admission offline, SUP-RF-15/18, SUP-RS-07, SUP-FC-09, SUP-LK-01), `VnpayGatewayTest` 15/15 (F-09, Return URL).
**Frontend:** `npm ci` thành công (dev server 5173 dừng đúng PID 20096/cmd 24936 rồi khởi động lại bằng `start-local.ps1`; hash lockfile không đổi); `lint` sạch; `test:unit` 34/34; `build` thành công; Playwright mock cả cấu hình: 146 đạt, 1 bỏ qua, 0 lỗi (chạy hai lần). Test bị bỏ qua là `auth-login.spec.mjs:133`, chỉ chạy khi đặt AUTH_TEST_EMAIL/AUTH_TEST_PASSWORD (đăng nhập tài khoản thật). **Playwright live BATCH-02/03/04/05 trên stack cô lập: CHƯA CHẠY** vì bạn đã bỏ yêu cầu chạy hồi quy toàn bộ; script `scripts/qa-isolated-stack.ps1` đã viết nhưng chưa thực thi, và helper live vẫn trỏ vào container chính nên cần tham số hóa trước. Đây là khoảng trống bằng chứng, không phải PASS.

## 17. Kết quả FR/AC/TC chuẩn
Không AC nào được tuyên bố đạt: nhiều TC mới ở PARTIAL_EVIDENCE và thiếu các khẳng định bắt buộc cần Sandbox thật. 5 TC bắt buộc của checkpoint 2 có thực thi (SUP-RF-18, SUP-RF-15, SUP-RS-07, SUP-LK-01, SUP-FC-09) nhưng kèm giới hạn ở mục 10–11.

## 18. Xử lý findings
`findings.json` (20) giữ nguyên và **chưa được đối chiếu lại từng finding** trong đợt này; việc đóng finding thuộc Technical Lead. Phát hiện mới trong lúc triển khai: thiếu route capabilities trong CurrentAuthorityFilter; fixture vi phạm ràng buộc V17 (đã sửa fixture, không nới ràng buộc); bug `AMBIGUOUS`; `SchedulingConfig` còn gắn provider cũ; `start-local.ps1` không chuyển biến VNPay (đã sửa).

## 19. Bảo toàn dataset chính
Sau lần khởi động lại backend cuối: payment 157 (0 VNPAY), vé 398, sự kiện 60, loại vé 190, đặt chỗ 230 (đếm theo `reservation_id` khác nhau của vé), tài khoản 120, financial case 0 — khớp baseline. Không seed Dataset v4.0; không đổi roster; không dọn dẹp rộng.

## 20. BA và artifact
BA chuẩn và artifact batch trước không bị sửa. Validator PASSED (188 TC) — kiểm tra nhất quán, không phải xác minh chức năng.

## 21. Docker và trạng thái runtime
Volume giữ nguyên, không prune, không xóa container không liên quan; không có container QA hay container tạm nào còn lại (`docker ps -a` chỉ có stack chính và TechRadar, không đụng tới). Backend ticketing chạy bản build mới (D-15) từ `scripts/start-local.ps1`, PID 29032, cổng 8091, không có ERROR; log: `mock(enabled=true, customerCheckout=false, authorizedAccounts=0), vnpay(enabled=true, initiation=false, recovery=false, environment=VNPAY_SANDBOX)`. Frontend 5173 chạy lại bằng `start-local.ps1 -Services web`. Identity 8087, mail sink 2525, proxy hạn chế (PID 18244) và Cloudflare Tunnel (PID 28632) được giữ nguyên, không khởi động lại. `docker-compose.yml` không đổi.

## 22. Sẵn sàng cấu hình VNPay thực tế
- Terminal Code `CPQT9H9Q` khớp `VNPAY_TMN_CODE` trong `.env`; hash secret đã đặt (không in). Endpoint thanh toán/truy vấn là mặc định `sandbox.vnpayment.vn` (`vnp_Url` khớp).
- Return URL: `http://localhost:5173/payment/result` — gửi theo từng giao dịch (`vnp_ReturnUrl`), đã có unit test về mã hóa phần trăm và chữ ký; merchant có chấp nhận localhost hay không là khẳng định G5, chưa được tuyên bố.
- IPN URL do Owner đăng ký: `https://<tunnel-host>.trycloudflare.com/api/payment/vnpay/ipn`; kiểm tra lại sau khi khởi động lại backend: chữ ký sai trả `RspCode 97`, các đường dẫn khác 404, POST 405, log không chứa query/chữ ký.
- Cấu hình hiệu lực: VNPay bật (nhận IPN), **initiation=false, recovery=false**, MOCK chỉ cho tài khoản được phép, `ALLOW_FORCE_OUTCOME=false`, `TICKETING_REQUIRE_VERIFIED_EMAIL=true` (65 người mua ACTIVE đã xác minh email có sẵn), môi trường `VNPAY_SANDBOX`.

## 23. Kết nối IPN hạn chế (đã triển khai theo quyết định G5 của Technical Lead)
Cloudflared 2026.12.0 (cài bằng winget, chữ ký Cloudflare, Inc., không tạo service). Proxy `scripts/vnpay-ipn-proxy.mjs` ở `127.0.0.1:8095` chỉ chuyển đúng `GET /api/payment/vnpay/ipn?...` sang backend; mọi đường dẫn/phương thức khác bị từ chối trước khi chuyển tiếp (404/405/400); header chuyển tiếp từ client không được tin cậy hay chuyển đi; giới hạn 2048 ký tự query, 20 kết nối, timeout 10 giây; không ghi query/chữ ký. Quick Tunnel chỉ trỏ vào proxy, không bao giờ trỏ vào 8091. Kiểm thử phủ định cục bộ (22 đường dẫn, 6 phương thức, header override, body, query quá dài) và qua URL công khai (17 đường dẫn bị cấm, 5 phương thức) đều đạt; IPN chữ ký sai bị backend từ chối (`RspCode 97`) và không làm đổi dữ liệu. Chi tiết: `g5-connectivity-evidence.md`. Tắt: `Stop-Process -Id 28632; Stop-Process -Id 18244`.
## 24. Việc Project Owner cần làm
1. Giữ tunnel và proxy chạy; nếu hostname tạm thời đổi, cập nhật lại IPN URL trong VNPay SIT.
2. Khi Technical Lead chấp nhận báo cáo này, cho phép bắt đầu G5-A; Owner thao tác thẻ test và OTP.
3. Thực hiện các test case chính thức của VNPay SIT (G5-D) và chuyển kết quả đã làm sạch cho QA.
4. Xóa các tệp sao lưu chứa bí mật nếu còn (`env.backup` đã được xóa).
5. Quyết định có đưa các biến thanh toán vào `docker-compose.yml` hay không (hợp đồng dùng chung, chưa sửa).

## 25. Blocker kích hoạt Sandbox thật
- Chưa chạy giao dịch Sandbox nào; G5-A/B/C/D chưa thực thi và không được đánh dấu PASS.
- OI-05, OI-06 (chấp nhận localhost) và OI-08 chỉ kiểm chứng được khi thực thi có kiểm soát.
- Khoảng trống bằng chứng cục bộ: Playwright live BATCH-02/03/04/05 trên stack cô lập chưa chạy (theo yêu cầu bỏ hồi quy toàn bộ); nhiều TC chưa có dòng bằng chứng riêng; chưa có cảnh báo riêng cho payment VNPay lịch sử cần khôi phục khi recovery tắt; chưa chạy hai instance ứng dụng thật.
- Thanh toán (initiation/recovery) vẫn tắt cho đến khi Technical Lead chấp nhận báo cáo và cho phép G5-A.

## 26. Quyết định chốt BATCH-05 theo hướng mock (Project Owner)
- Project Owner quyết định tạm dừng tích hợp cổng thanh toán thật và chốt BATCH-05 với cổng **mock**. Quyết định của Owner; chỉ thị điều chỉnh phạm vi (SCR-05-01) có ghi nhận phê duyệt của Technical Lead.
- Lý do: lần thử G5-A duy nhất dừng ở trang VNPay `Error.html` (mã 71, terminal `CPQT9H9Q` chưa được phê duyệt) và tài khoản VNPAY ID không tồn tại; blocker nằm ở VNPay, ngoài phạm vi mã nguồn. Chi tiết: `g5a-first-attempt-evidence.md`.
- G5-A/B/C/D: **hoãn, không PASS, không tuyên bố đạt**. Không có xác nhận Sandbox thật nào. Bằng chứng BATCH-05 chỉ gồm simulator cô lập và các IT đã ghi ở các mục trên.
- Hướng ZaloPay/Stripe/MoMo: chỉ có tài liệu đề xuất (`docs/design/zalopay/`); **không có mã, không có migration V18**. Nếu mở lại là batch mới cần Technical Lead phê duyệt.
- Còn tồn: payment VNPay `PENDING` (1 vé `RESERVED`) từ lần thử G5-A. Không tạo giao dịch khác để che; xử lý khi bật lại recovery hoặc theo hướng dẫn của Technical Lead (D-01).
- Cấu hình vận hành sau chốt: `MOCK_ENABLED=true`, VNPay initiation/recovery/refund tắt (xem việc cần Owner xác nhận bên dưới).


## 27. Kiến trúc thanh toán hoàn tất, chạy MOCK/FREE (Development/Demo)
- Giữ nguyên toàn bộ: registry nhà cung cấp, adapter VNPay, máy trạng thái, đối soát bền vững, case tài chính, lịch sử sự kiện nhà cung cấp, refund claim, ràng buộc V17, API buyer/admin, giao diện. Không xóa mã VNPay hay bản ghi VNPay lịch sử; không quay lại mô hình nhà cung cấp loại trừ nhau.
- Cấu hình thực tế (tên thuộc tính xác minh từ `PaymentCapabilities`; log khởi động: `mock(enabled=true, customerCheckout=true) vnpay(enabled=true, initiation=false, recovery=false)`): MOCK checkout bật cho Dev/Demo; VNPay initiation/recovery/refund tắt; `allow-force-outcome=false` (chỉ bật tạm khi chạy dataset rồi đã tắt và khởi động lại); `require-verified-email=true`. Production vẫn bị từ chối khởi động nếu bật MOCK/forceOutcome. Thông tin merchant giữ nguyên trong `.env` (không in ra).
- Frontend: Checkout hiển thị "Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật." khi chọn MOCK; không hiển thị VNPay khi server không cung cấp; trang quản trị có cảnh báo cho giao dịch VNPay lịch sử chưa có kết quả cuối (`UnresolvedVnpayNotice`). Lint sạch, 35 unit test đạt, build đạt.
- Tunnel Cloudflare và proxy IPN đã dừng sau khi xác minh tiến trình; hostname cũ không còn dùng được; script và thiết kế route hạn chế được giữ.

## 28. Payment VNPay còn tồn và Dataset v4.0
- Payment VNPay `PENDING` (reservation `5b57661f-…`, 120.000 VND, 1 vé RESERVED) được giữ nguyên, không xóa, không ép FAILED, không giải phóng tồn kho. Recovery tạm đình chỉ; quy trình khôi phục ở `docs/design/batch-05/13-Scope-Change-Record-Mock-Based-Acceptance.md` §5.
- Dataset v4.0 (seeder `seed-standard-reservation-dataset-v4.ps1`, qua API công khai, manifest `output/system-audit/ba-v2.1/remediation/BATCH-05/evidence/dataset/seed-manifest-v4.json`): 200/200 kịch bản hoàn tất, không kịch bản bị REJECTED: MOCK COMPLETED 106, MOCK FAILED 15, FREE 21, hủy bởi người mua 38, hết hạn tự nhiên 20. `validate` đạt.
- Số liệu thực tế (trước → sau): payment 158 → 304; vé 399 → 753; đặt chỗ 231 → 436; loại vé 190 → 200 (10 loại "Suất giới hạn" do organizer tạo qua API); sự kiện 60 → 60; tài khoản identity 120 → 120 (không đổi). Đây là kết quả thực, không phải mục tiêu cưỡng ép (mục tiêu kế hoạch 120 tài khoản/60 sự kiện/190 loại vé/~430 đặt chỗ/~768 vé/~350 payment). Ghi chú: v4.0 dùng tài khoản buyer của roster (như v3.0), không tạo tài khoản mới; không thay đổi vai trò/xác minh.
- Không có payment VNPay hư cấu, không có hoàn tiền giả; không reset/truncate. Payment theo nhà cung cấp/trạng thái sau seed: FREE COMPLETED 46, MOCK COMPLETED 229, MOCK FAILED 28, VNPAY PENDING 1.

## 29. Xác minh an toàn tài chính và kiểm thử
- Truy vấn bất biến trên DB chính sau seed: 0 reservation có hơn 1 payment COMPLETED; 0 loại vé vượt quota hoặc đếm âm; 0 lệch giữa `issued_count/reserved_count` và số vé thực; 0 payment có refund_state khác NONE; Flyway cao nhất V17.
- Trình duyệt thật (Edge/Playwright, đăng nhập buyer đã xác minh): J1–J12 đạt: capabilities chỉ MOCK, đặt chỗ, Checkout, thông báo thử nghiệm, không có VNPay, thanh toán MOCK thành công, vé ISSUED đúng một, tra cứu buyer và admin, khởi tạo lần hai idempotent (cùng payment, một dòng), FREE hoàn tất với 0 đồng không qua nhà cung cấp; banner admin hiển thị. Bằng chứng: `output/system-audit/ba-v2.1/remediation/BATCH-05/evidence/web/`. Thanh toán MOCK thất bại được phủ bởi 15 kịch bản dataset (vé CANCELLED); chưa chụp màn hình UI cho trường hợp này.
- Test backend: không có thay đổi mã sản xuất backend trong phạm vi điều chỉnh này nên dùng lại bằng chứng hợp lệ (PaymentRecoveryIT 29/29, PaymentProviderRegistryIT 8/8, VnpayPaymentFlowIT 4/4, toàn bộ lần chạy đã chấp nhận 305 unit + 390 IT); không chạy lại hồi quy đầy đủ. Hạn chế đã biết: chênh lệch 646-IT lịch sử chưa giải thích.
- Không tuyên bố hoàn tiền thật từ nhà cung cấp; MOCK/FREE/GUEST không có hoàn tiền tiền tệ giả.

## 30. Đối chiếu FR/AC/TC (`tc-disposition-mock-scope.csv`, 188 TC)
| Phân loại | Số TC |
|---|---|
| VERIFIED (PASS có chứng cứ hồi quy) | 9 |
| PARTIALLY_VERIFIED | 25 |
| DEFERRED_EXTERNAL_DEPENDENCY (Sandbox VNPay) | 9 |
| DEFERRED_ISOLATED_REGRESSION (Playwright live cô lập, BATCH-15/16) | 10 |
| OPERATIONAL/MIGRATION gate chưa chạy | 4 |
| Chưa có dòng chứng cứ riêng — KHÔNG tính PASS | 131 |
Trung thực: 131 TC (chủ yếu L2 do IT) chưa được ánh xạ từng TC sang test đã chạy; chúng được các bộ IT tổng hợp bao phủ nhưng không có dòng bằng chứng riêng nên không được ghi PASS. `test-execution-results.csv` giữ nguyên NOT_RUN. Đây là **khoảng trống còn lại của phạm vi nội bộ**: yêu cầu "hoàn tất mọi khẳng định bắt buộc trong phạm vi cục bộ" chưa đạt đầy đủ; cần Technical Lead quyết định chấp nhận hoặc giao bước ánh xạ TC→test.

## 31. Phát hiện, phụ thuộc hoãn, bàn giao và đề xuất
- Phát hiện: findings F-01…F-20 giữ nguyên; các khẳng định cần VNPay thật (F-05, F-07 đối chiếu thực, F-09 thực tế, OI-05/06/08) là DEFERRED được phê duyệt. D-15 (offline usage) và F-09 còn là nghĩa vụ trước G5-C.
- Gói việc hoãn: `docs/design/batch-05/14-Deferred-External-Payment-Integration-WP.md`; đánh giá lại trước bản phát hành cuối hoặc khi Owner có khóa merchant hoạt động.
- Bàn giao BATCH-06: payment VNPay PENDING cần xử lý khi có nhà cung cấp; refund MOCK/FREE qua case NON_FINANCIAL_CLOSE; D-15; ánh xạ 131 TC; hồi quy live cô lập (BATCH-15/16).
- Toàn vẹn DB/migration: chỉ có V17, không V18, không reset/truncate/xóa.
- **Đề xuất: `ACCEPTED_WITH_DEFERRED_DEPENDENCIES`**, kèm hai điều kiện Technical Lead cần xác nhận: (1) chấp nhận 131 TC chưa có chứng cứ riêng hoặc giao bước ánh xạ; (2) chấp nhận việc đình chỉ recovery VNPay cho payment PENDING lịch sử. Chưa bắt đầu BATCH-06.

## 32. Ghi nhận hai điều kiện (2026-12-12)
- Nguồn: thông báo của người dùng (Chủ dự án) trong phiên làm việc: chấp nhận (1) 131 TC chưa có dòng chứng cứ riêng, ánh xạ sau; (2) đình chỉ recovery VNPay cho payment PENDING lịch sử. **Chưa có văn bản quyết định riêng của Technical Lead cho hai điều kiện này**; chỉ chỉ thị điều chỉnh phạm vi (SCR-05-01) có ghi nhận phê duyệt của Technical Lead trong văn bản chỉ thị đã nhận.
- 131 TC giữ `NO_PER_TC_EVIDENCE_NOT_CLAIMED`, không PASS; đăng ký DWP-TC-MAP (`dwp-tc-map-outstanding.csv`).
- Trạng thái đề xuất: ACCEPTED_WITH_DEFERRED_DEPENDENCIES; nghiệm thu chính thức và việc tạo tag chờ Technical Lead rà soát. BATCH-06 chưa bắt đầu.

## 33. Chuẩn bị phát hành và rà soát kho mã (không stage/commit/tag/push)
**Giới hạn nghiệm thu (không tuyên bố 188 TC hay 42 AC đạt):**
- Đã triển khai và xác minh: kiến trúc thanh toán (V17, registry, đối soát, case, refund claim) bằng bộ IT đã chấp nhận (305 unit + 390 IT; hạn chế: chênh lệch 646-IT lịch sử chưa giải thích); luồng MOCK/FREE trên trình duyệt thật 12/12; Dataset v4.0; bất biến tài chính trên DB chính.
- Hoãn có phê duyệt: nhà cung cấp ngoài (9 TC Sandbox, G5-A/B/C/D); hồi quy live cô lập (10 TC, BATCH-15/16).
- Nợ QA: 9 TC xác minh đầy đủ, 25 một phần, 131 chưa có chứng cứ riêng (trong đó 43 khẳng định bất biến tài chính và 14 bảo mật), 4 cổng vận hành/migration chưa chạy (`dwp-tc-map-outstanding.csv`). AC: không AC nào được tuyên bố đạt.
- Nghĩa vụ tài chính chưa giải quyết: payment VNPay PENDING (recovery tạm đình chỉ), D-15, F-09 thực tế, OI-05/06/08.
- Không phát hiện lỗi an toàn tài chính cục bộ đã chứng minh làm BATCH-06 không an toàn để bắt đầu. Một rủi ro chưa kiểm chứng: hành vi hủy sự kiện/quét hết hạn đối với payment PENDING khi recovery tắt chưa có test riêng (xem `15-BATCH-06-Handoff.md` §3).

**Đối chiếu Dataset v4.0 (manifest + truy vấn DB):** 200 kịch bản đều có đặt chỗ → +200 đặt chỗ; thêm 5 đặt chỗ của kiểm thử trình duyệt (2e6a5fef… ngoquocdung, bị hủy do hết hạn; 841f11e8… + 47c87718… hoangphuongmy; ab77c282… + 33dc8a2a… lethuvy) → 231 → 436 (+205). Payment: 142 từ seed (106 MOCK COMPLETED + 15 MOCK FAILED + 21 FREE) + 4 từ trình duyệt (2 MOCK COMPLETED, 2 FREE) → 158 → 304 (+146). Loại vé +10 = 10 kịch bản LOW/SOLDOUT do organizer tạo qua API. Không xóa hay sửa dữ liệu để khớp mục tiêu kế hoạch.

**Toàn vẹn:** V1–V16 không đổi so với HEAD; 17/17 file migration khớp checksum Flyway đã áp dụng (V17 = 532635762); `docs/ba` không đổi. Quét bí mật: không có giá trị bí mật nào của `.env` trong các tệp mới/sửa; `.env.example` (đã commit từ trước) chứa mật khẩu DB dev trùng với `.env` — tồn tại sẵn, không do batch này thêm, khuyến nghị xoay vòng; hostname tunnel tạm đã được che; truststore và log nằm trong `output/local-runtime/` (git-ignored); truststore tái lập bằng `scripts/create-ticketing-truststore.ps1`.

**Runtime:** Identity, Ticketing, Web đều UP/200; MOCK checkout bật; VNPay initiation/recovery/refund tắt; forceOutcome tắt; email đã xác minh bắt buộc; tunnel/proxy đã dừng; Flyway V17 success. Kế hoạch commit: `git-commit-plan.md`; tag đề xuất `batch-05-v1.0`.

## 34. Duyệt của Technical Lead và phát hành
Technical Lead đã duyệt báo cáo chuẩn bị phát hành (theo thông báo của người dùng ngày 2026-12-12); kế hoạch commit được gộp còn 3 commit (`git-commit-plan.md`). Tag: `batch-05-v1.0`. Không push.
