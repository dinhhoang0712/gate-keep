# BATCH-06 — Báo cáo đóng assertion bắt buộc và xác minh nghiệm thu cuối

**Quyết định Technical Lead: `ACCEPTED_WITH_DEFERRED_DEPENDENCIES`** (ghi tại `21-Acceptance-Record.md`). Phần dưới là báo cáo đã gửi khi khuyến nghị; số liệu không đổi.
Nền: HEAD `d153b08`, nhánh `main`; không stage, không commit, không tag, không push. Build fingerprint: `docs/qa/batch-06/progress.json` (`d153b08+worktree:8b91f5aa8eb820a0`).
Quy ước: **[QS]** = quan sát từ lần chạy thật; **[TĨNH]** = đọc mã; **[GT]** = giả thuyết chưa chứng minh. Đường dẫn bằng chứng tính từ gốc repo; `E/` = `docs/qa/batch-06/evidence/`.

## 1. Kết quả đóng 40 assertion bắt buộc còn mở
**[QS]** Danh sách chi tiết (FR, AC, TC, assertion, mức, phương pháp test, bằng chứng, xử lý): `docs/qa/batch-06/remaining-assertion-closure.csv` (42 dòng = 40 bắt buộc + A6-0097 bổ sung + A6-0123 hoãn). **40/40 assertion bắt buộc đã PASS** bằng test chạy thật; A6-0123 = hoãn có phê duyệt (mục 16); A6-0097 (bổ sung: cảnh báo vé chưa phát hành >5 phút) **chưa triển khai**, không tính là đạt (mục 23).
Test mới: `Batch06MessagingIT` 5 (Kafka thật), `Batch06ClosureIT` 13 (Postgres + Kafka thật), `PaymentRefundBoundaryTest` 12, `PaymentRecoveryIT` +9, `BuyerEndpointsSecurityTest` +3, `ResendTicketApplicationServiceTest` +1, Playwright live +5.
**Lỗi sản xuất mới, đã sửa — F6-13:** `FinancialCaseJdbcAdapter.closeOpen` luôn ghi `previous_state='OPEN'` cho dòng `SYSTEM_CLOSED` dù ca đã ACKNOWLEDGED; test đua đóng-ca × thanh toán muộn (assertion chuỗi liên tục) làm lộ lỗi; sửa bằng CTE `FOR UPDATE` lấy trạng thái thật, không đổi schema, test 25 vòng pass. Chỉ ảnh hưởng chuỗi kiểm toán.
**Lỗi UI mới, đã sửa — F6-14:** sau chuyển nhượng, thẻ vé hiển thị TRANSFERRED nhưng nút Chuyển nhượng/Gửi lại email vẫn bật (cập nhật cục bộ không xóa cờ năng lực/QR). Đã sửa trong `MyTickets.jsx`, thêm assertion live; không đổi hợp đồng API.

## 2. Kiểm kê TC và assertion cuối
**[QS]** 140 TC: **138 PASS, 0 PARTIAL, 0 NOT_RUN, 0 FAIL, 1 DEFERRED (TC-ND-05, phê duyệt), 1 GAP bổ sung (TC-TKT-08-S1)**. Mục tiêu "139 PASS" không đạt đúng vì TC-TKT-08-S1 là yêu cầu vận hành (cảnh báo) chưa có trong sản phẩm; không bịa kết quả đạt.
178 assertion: bắt buộc PASS **172**, bắt buộc DEFERRED 1; bổ sung PASS 4, bổ sung mở 1. **Không còn assertion bắt buộc cục bộ chưa giải quyết.** Nguồn: `docs/qa/batch-06/{test-cases.json,test-execution-results.csv,assertion-coverage-matrix.csv,validation-report.json}`; mọi mẫu test đối chiếu với XML surefire/failsafe (803/803 pass).

## 3. Bằng chứng ranh giới hoàn tiền 24 giờ
**[QS]** `PaymentRefundBoundaryTest` (Clock cố định, 12/12): trước mốc +1 ms → cho phép; **đúng mốc → cho phép** (BA chuẩn RFD AC-PAY-07-01 "trước start ≥ 24h" là bao gồm cận); −1 ms → từ chối. Còn kiểm: thiếu lý do, capture chưa xác minh, thanh toán chưa COMPLETED, đơn có vé đã chuyển nhượng, vé không dùng được, bất định offline, vé đã vào, claim đang hoạt động được tái sử dụng, hủy sự kiện bỏ qua mốc 24h/chuyển nhượng. `PaymentRecoveryIT` (Provider Simulator, mã 95 = từ chối dứt khoát) giải phóng hold mà không đổi đơn; hoàn tiền sau chuyển nhượng trỏ payment gốc + vé hiện tại, không hoàn quota. Không gọi nhà cung cấp thật.

## 4. Đồng thời và bằng chứng pg_locks
**[QS]** Thứ bậc L0→A→G→L1→L2→L5→L3→L4→L6. `LockOrderProbe` (điểm dừng có kiểm soát + `pg_locks` + dò NOWAIT/advisory từ kết nối khác): transfer [G,L1,L2,T,L6], void [L2,T,L6,C], cancel [G,L1], confirm [G,L1,L2,L3], refund-claim [L2,L5,L6]; tại mỗi điểm dừng tập khóa đang giữ đúng bằng các mức đứng trước trong chuỗi khai báo. JSON: `E/locks/{transfer,void,cancel,confirm,refund-claim}.json`. **[TĨNH]** đồ thị gọi: admin disposition L5→case, claim/late-settlement payment→case, void L2→T→L6→C; không có đường đảo ngược.
Đua (quan sát được cả hai thứ tự): transfer×refund 25 vòng (transfer thắng 11, refund thắng 14); void×refund 15 vòng + hai thứ tự xác định; đóng ca×thanh toán muộn 25 vòng (disposition trước 20, settlement trước 5); `Batch06LifecycleIT` đã có transfer×transfer, ×cancel, ×check-in, void×check-in, issuance×cancel. Không tuyên bố "không bao giờ deadlock": chỉ là không quan sát thấy trong các vòng đã chạy và thứ tự khóa nhất quán.

## 5. Bằng chứng route tài chính admin
**[QS]** `PaymentRecoveryIT#theAdminFinancialRoutesRequire…` qua HTTP thật, 8 route: không đăng nhập 401; buyer 403; organizer 403; admin bị hạ quyền (JWT ADMIN nhưng authority hiện tại USER) 403; admin 200. Acknowledge idempotent; thiếu/trống lý do 400; `NON_FINANCIAL_CLOSE` trên VNPAY 409; chuỗi kiểm toán SYSTEM_OPENED/ACKNOWLEDGE/RECORD_ACTION gán cho admin; không có refund bị bịa. `PATCH /api/ticket/*/status`: buyer 403, organizer lạ 404, REFUNDED 400/409. Không có token/secret trong bằng chứng.

## 6. Xác minh chuyển nhượng live thật (trình duyệt)
**[QS]** `frontend/tests/batch06-live-transfer.live.spec.mjs` (Playwright, Edge, **không dùng `page.route`**), fixture riêng `QA-B06-LIVE <run>` tạo qua API thật (không seed lại Dataset v5.0): đăng nhập buyer → Vé của tôi → chuyển nhượng lần 1 qua UI (vé cũ TRANSFERRED, không QR, người nhận có QR mới, `remainingTransfers`/hạn hiển thị) → lần 2 qua UI → lần 3 bị server từ chối `TRANSFER_LIMIT` và nút bị khóa; người chuyển vẫn thấy lịch sử; kiểm tra thẻ sau khi gửi (F6-14). Thêm: TC-UIB-01 (vé sự kiện bị hủy: không QR, nút vô hiệu), TC-UIA-01 (admin thấy trạng thái, không QR), TC-UIA-03 (hàng đợi ca tài chính + tra cứu payment, không có "Hoàn tiền thủ công", payment vẫn COMPLETED), TC-UIA-04 (buyer/organizer bị từ chối ở UI và API). **17/17 Playwright pass** (11 live + 6 route-mock, tách báo cáo). Bằng chứng: `E/playwright-live/` (ảnh đã xem: không có QR/JWT; ID fixture trong `live-fixtures-*.json`). Minh bạch: 9 lượt chạy tạo 9 bộ fixture (một số lượt đầu dừng giữa chừng do giới hạn tốc độ 429 hoặc do tôi sửa test); tất cả được giữ và ghi ID — 18 sự kiện `QA-B06-LIVE*`, 37 vé, kéo theo 18 dòng `voided_tickets` hợp lệ gắn vé thật. Thanh toán fixture dùng MOCK checkout qua API công khai (thử lại đến khi COMPLETED; không bật `forceOutcome`).

## 7. Xác minh hủy sự kiện (SUP-EC)
**[QS]** `Batch06ClosureIT`: EC-01 hủy trước thanh toán (hold giải phóng, không ca); EC-02 đang PENDING (đối soát, nghĩa vụ hoàn nếu đã capture; cùng `CanonicalLateIpnIT`); EC-05 hủy sau chuyển nhượng (ca trên payment gốc, chỉ vé hiện tại hợp lệ); EC-08/09 (dấu vân tay vé/thanh toán không đổi, quota không đổi, void không hoàn quota). `PaymentRecoveryIT`: EC-06 claim chờ xử lý được giữ, nghĩa vụ mở một lần; EC-07 payment VNPay chưa giải quyết (đơn VNPAY thật trong DB test) không bị chạm.

## 8. Xác minh phát hành vé
**[QS]** `Batch06MessagingIT` (Kafka + Postgres thật, Testcontainers): payment-completed giao 2 lần → không thêm vé/QR/bộ đếm/outbox, signer không gọi lại; signer lỗi ở vé thứ hai → không có vé ISSUED một phần, retry của broker phát hành đủ; consumer dừng/khởi động lại cùng 4 lời gọi phục hồi → đúng một lần; payment-failed cũ sau COMPLETED không hủy gì; bundle 3×2 giá 1.000.001 → 6 vé, tổng `price_cents` = số tiền thanh toán = tổng đặt chỗ (chênh phân bổ ≤ 1). Cộng `Batch06LifecycleIT`, `LifecycleIT`, `ReservationPaymentFlowIT` (MOCK/FREE/Simulator). `TC_QR_01`: claims `tid,eid,tt,vf,vu,iat,me`, không PII (tài liệu TC ghi `ttid` — chỉ khác tên, không phải lỗi).

## 9. D-15 và F-09
**[QS]** D-15: 8 kịch bản `D15_*` (`Batch06LifecycleIT`) + `TC_D15_06` (thiết bị bị thu hồi + thiết bị thay thế đang hoạt động vẫn chặn vì thu hồi không chứng minh gì); guard thận trọng giữ nguyên; bằng chứng đồng bộ offline thuộc BATCH-08. F-09: kết quả hoàn tiền mơ hồ không cho phép hoàn lần hai — xác nhận bởi RF-11 (từ chối dứt khoát mã 95 chỉ giải phóng hold), đua refund×reconciliation, refund×scan, refund×cancellation. Đối chiếu: `docs/qa/batch-06/cross-batch-obligations.csv` (D-15 `GUARD_SATISFIED_BATCH08_OPEN`, F-09 `SATISFIED_LOCAL`).

## 10. Cô lập Kafka và bằng chứng messaging thật
**[QS]** Phân loại Category A (Kafka inert/mock, không chứng minh messaging) và B (broker Testcontainers): `docs/design/batch-06/20-Kafka-Isolation-And-Messaging-Audit.md`. Các khẳng định "giao trùng" cũ ở `Batch04ClosureIT` INT_13/14 là mức A (gọi use case hai lần) nên không còn dùng cho FR-TKT-01/02; thay bằng `Batch06MessagingIT` (5/5 qua broker thật). Cô lập được xác minh bằng guard khởi động (JDBC/Kafka cổng dev bị từ chối) và ảnh chụp trước/sau toàn hồi quy: `E/isolation-before-final-closure-regression.txt` vs `…after…` → **diff rỗng** (`E/isolation-diff-final-closure.txt`); Kafka dev không nhận bản ghi từ test. Không tắt messaging production.

## 11. Hồi quy backend cuối
**[QS]** `./mvnw -B -ntp verify -Pintegration-tests`: **354 unit/slice + 449 IT = 803, 0 lỗi/error/skip, BUILD SUCCESS, 20:25 phút**, Testcontainers cô lập. Không cộng đôi với các lần chạy tập trung. Chi tiết `E/regression-summary-closure.txt`; báo cáo thô `backend/ticketing-platform/target/{surefire,failsafe}-reports/` (đầu ra build, bị ignore). Trước khi đếm đã xóa một XML surefire cũ của `Batch06LifecycleIT` (từ lần chạy tập trung); lớp này chỉ tính một lần, ở failsafe.

## 12. Hồi quy frontend cuối
**[QS]** `npm run lint` sạch; `npm run test:unit` 35/35; `npm run build` OK; Playwright batch06 **17/17** (11 live, 6 `[route-mock]` — route-mock không là bằng chứng backend), `E/playwright-live/playwright-final-results.json`. Không chạy `npm ci` (phụ thuộc không đổi).

## 13. Bảo toàn Dataset v5.0
**[QS]** Không seed lại. Manifest (`E/dataset/`), bất biến dòng dõi (0 vi phạm) và DS5-01..08 không đổi. Fixture live bổ sung được ghi riêng (mục 6) và không thuộc manifest Dataset v5.0.

## 14. Bảo toàn payment VNPay lịch sử
**[QS]** `d6344a95-3f9e-476f-8191-be5268d0a915` / reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`: `12000000 | PENDING | VNPAY | VNPAY_SANDBOX | refund NONE | reconciliation SCHEDULED | vé RESERVED` — **không đổi** trước/sau hồi quy cuối và sau chạy live (`E/protected-payment-before-final-closure.txt`, `…after…`, `…final-runtime.txt`).

## 15. Xử lý dị thường lịch sử
**[QS]** Không dọn dẹp. Manifest có sha256: `E/anomalies/manifest.txt`, `voided-historical-274.txt`, `voided-test-contamination-52.txt`, `checkin-orphans-8.txt` (326 `voided_tickets` không khớp vé + 8 `checkin_records` mồ côi). Xác minh chỉ đọc: **0** dòng trong 326 khớp một vé hiện tại → không thể vô hiệu hóa vé hợp lệ; `voided_tickets` chỉ là danh sách từ chối, không thể cho phép vào cổng; 8 bản ghi mồ côi không làm vé nào hiện là đã dùng. Nguồn gốc 274 dòng **chưa chứng minh**; không khẳng định cùng nguyên nhân với 52 dòng nhiễm bẩn test. Khắc phục đăng ký BATCH-12 (XB-B06-ISO-01). Tổng `voided_tickets` hiện cao hơn 326 vì có thêm dòng hợp lệ: 6 của Dataset v5.0 + 18 của fixture live.

## 16. TC-ND-05 — hoãn có phê duyệt
Assertion A6-0123 **DEFERRED sang BATCH-11** (XB-B11-01). Giới hạn hiện tại: module `reporting` không phân biệt MOCK_SIMULATED. Yêu cầu BATCH-11: loại tiền mô phỏng khỏi doanh thu đã thu, phân biệt MOCK_SIMULATED, giữ ngữ nghĩa FREE/GUEST, không tạo hoàn tiền hư cấu, giữ nghĩa vụ chưa giải quyết; bằng chứng nghiệm thu: test reporting với tổ hợp MOCK/FREE/VNPay + đối soát báo cáo live. Không sửa module reporting; không tuyên bố đạt; không mở rộng việc hoãn sang assertion khác. Ghi tại `cross-batch-obligations.csv` (`APPROVED_DEFERRAL`).

## 17. Tổng hợp FR/AC cuối
**[QS]** 14 FR, 28 AC: 26 AC `VERIFIED`; AC gắn TC-ND-05 = OPEN (hoãn có phê duyệt); AC gắn TC-TKT-08-S1 = OPEN (bổ sung). Truy vết FR→AC→assertion→TC→phương pháp test→bằng chứng→xử lý: `docs/qa/batch-06/{requirements-inventory,acceptance-criteria-matrix,assertion-coverage-matrix}.csv`.

## 18. Xử lý các phát hiện
`findings.csv`: F6-01…F6-11 **FIXED_VERIFIED** (F6-09 `FIXED_VERIFIED_LOCAL`, F6-10 `FIXED_VERIFIED_UI`); F6-12 (sự cố cô lập P0) **FIXED_VERIFIED**; **F6-13** (audit `closeOpen`) **FIXED_VERIFIED**; **F6-14** (UI sau chuyển nhượng) **FIXED_VERIFIED_UI**. Open issues OI-B06-01..08: `open-issues.csv` (OI-B06-05 → BATCH-12).

## 19. Kết quả cổng G0–G9
| Cổng | Nội dung | Kết quả |
|---|---|---|
| G0 | Baseline, backup, restore | PASS [QS] |
| G1 | Cách ly test (P0) | PASS [QS] (diff cô lập rỗng) |
| G2 | V18 + bảo toàn dữ liệu | PASS [QS] |
| G3 | Chức năng backend bắt buộc | PASS [QS] |
| G4 | An toàn tài chính (ranh giới 24h, khóa, đua, route admin, VNPay bảo vệ) | PASS [QS] |
| G5 | Frontend + trình duyệt live thật | PASS [QS] (17/17; test live không dùng route-mock) |
| G6 | PostgreSQL + Kafka thật | PASS [QS] (`Batch06MessagingIT`, `Batch06ClosureIT`, `PaymentRecoveryIT`) |
| G7 | Hồi quy cuối | PASS [QS] 803/803 |
| G8 | Bảo toàn Dataset v5.0 | PASS [QS] |
| G9 | Truy vết QA, hồ sơ, secret audit | PASS (còn 1 hoãn phê duyệt, 1 bổ sung mở); chờ Technical Lead |

## 20. Quan sát DB cuối
**[QS]** `E/isolation-final.txt`: voided_tickets 350 (= 326 bất thường + 6 Dataset v5.0 + 18 fixture live), checkin_records 10 (8 mồ côi + 2 hợp lệ), payment_requests 330, tickets 801, events 80, outbox_events 1842; Flyway 18 migration, 0 lỗi; `payment_financial_cases` 10. Chênh lệch so với trước hồi quy cuối chỉ do fixture live (hồi quy dùng Testcontainers, không chạm DB chính).

## 21. Rà soát secret
**[QS]** Quét regex 146 file đã đổi/chưa theo dõi (JWT, khóa riêng PEM, `vnp_HashSecret`, mật khẩu/secret gán cứng): **0 kết quả**; cây thay đổi không chứa `.env`, truststore, log, auth state, trace; ảnh bằng chứng đã xem: không có QR/JWT (chỉ email tài khoản giả lập). `.env` không bị chạm (`ALLOW_FORCE_OUTCOME=false`).

## 22. Đề xuất commit (chưa thực hiện)
Không stage/commit/tag/push; không `git add -f` (đã sửa `frontend/.gitignore` bằng ba dòng bỏ-qua-ngoại-lệ hẹp cho file BATCH-06; báo cáo, kết quả, trace, auth state vẫn bị ignore).
1. `fix(test): isolate integration tests from Development Kafka and database` (test properties, `support/`).
2. `feat(catalog): ticket lineage integrity migration V18` (V18 + entity/adapter + `MigrationV18LineageIT`).
3. `feat(catalog): transfer, void, availability, QR and admission-guard rules for the ticket lifecycle` (+ mã lỗi, refund lineage guard, F6-09, sửa audit `FinancialCaseJdbcAdapter`).
4. `feat(web): ticket capability fields, transfer errors and notices` (`MyTickets.jsx`, `ticketService.js`).
5. `test(batch-06): lifecycle, messaging, concurrency, lock-order and security tests` (backend tests).
6. `test(web): batch-06 Playwright live and route-mock specs and ignore-rule correction` (`frontend/playwright.batch06.config.mjs`, `frontend/tests/batch06-tickets.live.spec.mjs`, `frontend/tests/batch06-live-transfer.live.spec.mjs`, `frontend/.gitignore`).
7. `feat(dataset): Standard Dataset v5.0 seeder`.
8. `docs(batch-06): design, QA evidence, anomaly manifest, incident report and handoff` (+ `docs/api/ticketing-platform.md`).
Tag đề xuất (chỉ khi Technical Lead chấp nhận): annotated `batch-06-v1.0`. Không trailer Co-Authored-By.

## 23. Phụ thuộc còn lại đã được phê duyệt hoặc chuyển giao
TC-ND-05 → BATCH-11 (phê duyệt); TC-TKT-08-S1 (bổ sung; cảnh báo vé chưa phát hành >5 phút; OI-B06-05) → BATCH-12; dọn dẹp dị thường lịch sử → BATCH-12; cổng quét đầy đủ → BATCH-07; đồng bộ offline/nới lỏng D-15 → BATCH-08; interop nhà cung cấp thanh toán ngoài: không tuyên bố (chỉ Provider Simulator). Không có blocker cục bộ.

## 24. Bàn giao BATCH-07
Cổng quét đầy đủ (offline, thiết bị, đồng bộ), hồi quy toàn diện `TC-XB-CHK-EC-01`, giữ guard F6-08; dùng `Batch06MessagingIT`/`LockOrderProbe` làm mẫu bằng chứng messaging/khóa; hồ sơ QA ở `docs/qa/batch-06/`. **Không bắt đầu BATCH-07.**

## 25. Khuyến nghị nghiệm thu cuối
**`ACCEPTED_WITH_DEFERRED_DEPENDENCIES` (khuyến nghị, chờ Technical Lead).** Mọi assertion bắt buộc cục bộ đã PASS bằng thực thi thật (backend 803/803, unit frontend 35/35, Playwright 17/17, 40/40 assertion còn mở đã đóng); cô lập Kafka/PostgreSQL được chứng minh trước/sau; payment VNPay bảo vệ và Dataset v5.0 nguyên vẹn. Runtime cuối **[QS]**: Ticketing khởi động lại từ mã mới nhất (PID 3232, cổng 8091), Identity 8087, frontend 5173; `/api/payment/capabilities` chỉ MOCK, FREE hỗ trợ; `forceOutcome` tắt; VNPay khởi tạo/phục hồi/hoàn tiền tắt; Flyway 18 migration hợp lệ; không có tiến trình tunnel/IPN proxy. Điều kiện kèm: (1) TC-ND-05 hoãn sang BATCH-11 theo phê duyệt; (2) TC-TKT-08-S1 (bổ sung) chưa triển khai, chuyển BATCH-12; (3) 326 + 8 dị thường lịch sử được bảo toàn, chưa dọn.
