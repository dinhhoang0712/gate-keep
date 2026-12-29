# BATCH-07 — Báo cáo cuối (tiếng Việt)

Trạng thái: **chờ Technical Lead / Project Owner nghiệm thu. Tôi không tự nghiệm thu.**
Đề xuất: **ACCEPTED_WITH_DEFERRED_DEPENDENCIES** (xem mục 42).
Nhánh `main`; **không staging, không commit, không tag, không push.** Ngày: 2026-12-13.

Chú thích mức bằng chứng: **[RT]** quan sát chạy thật trên runtime local · **[SRC]** đọc mã nguồn · **[SIM]** test mô phỏng/mock · **[PHONE]** thiết bị vật lý · **[—]** chưa thực hiện.

---

## 1. Baseline kho mã thực tế
HEAD `01ad01f` (docs batch-06), nhánh `main`, cây làm việc có thay đổi BATCH-07 chưa staging. Thay đổi của `docs/design/web-redesign/` và `docs/design/batch-08/` thuộc công việc khác, không đưa vào BATCH-07. V1–V18 không bị sửa (`git status` chỉ có V19 là file mới). Bằng chứng: `docs/qa/batch-07/evidence/baseline-before.txt`.

## 2. Docker và khởi động runtime
Postgres identity 5436, ticketing 5437, Kafka 9092 chạy sẵn; dịch vụ khởi động bằng `scripts/start-local.ps1`. Dịch vụ ticketing được khởi động lại bằng bản build cuối; máy chủ Vite (cổng 5173, do tôi khởi động) được dừng để `npm ci` rồi khởi động lại (dừng đúng pid do tôi chạy). Không dùng `docker compose down -v`, không xoá volume. Container tạm `b07-restore-check` (do tôi tạo để thử khôi phục) đã được gỡ. [RT]

## 3. Baseline cơ sở dữ liệu thực tế
Trước BATCH-07: events 80, tickets 801, payments 330, voided_tickets 350, checkin_devices 5, checkin_records 10. `evidence/baseline-before.txt`, `baseline-after-v19.txt`. [RT]

## 4. Đối soát dị thường lịch sử
350 voided_tickets = 326 dị thường giống hệt manifest BATCH-06 + 24 hợp lệ; 8 checkin_records mồ côi. **Không dọn dẹp** (thuộc BATCH-12). Fingerprint md5 trước/sau giống nhau (`voided_md5 0704c953…`). `evidence/before-full-regression.txt` so với `after-full-regression.txt`. [RT]

## 5. Thanh toán VNPay được bảo vệ
`d6344a95-3f9e-476f-8191-be5268d0a915` / reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`: PENDING, VNPAY_SANDBOX, 12.000.000, refund NONE, reconciliation SCHEDULED, vé RESERVED. Kiểm tra sau migration, sau hồi quy, sau dataset và sau lab: **không đổi**. [RT]

## 6. Xử lý các quyết định đã duyệt
`20-Decision-Register.md`. D-B07-02 (EVENT_CANCELLED, EVENT_NOT_ACTIVE), D-B07-03 (khoá L7 thiết bị sau L6), D-B07-04 (V19 chỉ cho tính toàn vẹn idempotency), D-B07-05 (đồng bộ sự kiện trước L6, lịch sử đã chấp nhận không bị xoá), D-B07-06 (web chỉ online), D-B07-09 (Docker), D-B07-10 (Git) — đã thực hiện đúng phạm vi.

## 7. F7-01 (P0): tái hiện và khắc phục
Thiết bị đã thu hồi bị "sống lại" do đọc trạng thái ngoài vùng khoá. Khắc phục: kiểm tra trạng thái thiết bị trong cùng giao dịch với khoá L7 (`CheckinRecordRepositoryAdapter.tryAccept`), `revoke` nguyên tử và có upsert audit. Kiểm thử: `Batch07AdmissionIT`, `CheckinRecordConcurrencyIT`, live spec "revocation locks the scanner out". [RT]

## 8. Đồng bộ thu hồi thiết bị
Quét lấy khoá FOR SHARE trên dòng thiết bị, thu hồi lấy khoá độc quyền, không nâng cấp khoá. **Đã chứng minh xác định cả hai thứ tự** bằng `Batch07ClosureConcurrencyIT#scanVersusRevocation_bothOrders` (giữ giao dịch tại checkpoint, đợi `pg_blocking_pids` báo bên kia bị chặn, rồi nhả; bằng chứng `evidence/closure-concurrency-evidence.txt`): thu hồi trước → quét `DEVICE_REVOKED`; quét trước → thu hồi chờ, lịch sử ACCEPTED được giữ. Vòng ngẫu nhiên 25 lần chỉ còn là bằng chứng bổ sung. Đã rà soát mọi đường ghi `checkin_devices`: không có đường nào đặt lại `ACTIVE` sau `REVOKED` (xem 26-Closure §CLOSURE-04). [RT]

## 9. Xác thực và phân quyền thiết bị
Xác thực thiết bị **trước** replay idempotency (F7-03). Quyền: ADMIN toàn cục; ORGANIZER chỉ sự kiện mình quản lý (non-owner → 404, sự kiện không tồn tại → 404 với admin); USER không truy cập (`Batch07HttpIT`). `CurrentAuthorityFilter` bổ sung route `GET /api/checkin/events/*/records`. [RT]

## 10. Lưu trữ thông tin xác thực
Khoá thiết bị chỉ giữ trong bộ nhớ của trang Scanner; `purgeLegacyStoredKey` xoá khoá cũ trong storage; không đặt khoá trong URL/query/log. Audit log máy chủ: 0 chuỗi dạng khoá/JWT/qrPayload. Live spec xác nhận không có thông tin xác thực trong URL/storage. [RT]

## 11. Idempotency của soát vé
Định danh yêu cầu **duy nhất toàn cục cho yêu cầu đã xác thực** (PD-13, AC-CHK-09-02): cùng thiết bị + cùng nội dung → trả kết quả cũ, không thêm dòng; thiết bị khác hoặc nội dung khác với cùng UUID → 409 `CHECKIN_REQUEST_CONFLICT` không lộ bản ghi; thiết bị lạ/đã thu hồi → kết quả có cấu trúc, audit riêng, **không chiếm UUID** (AC-CHK-08-03). V18: `UNIQUE (idempotency_key)`; V19: chỉ mục duy nhất một phần theo `idempotency_key` loại trừ `DEVICE_NOT_FOUND/DEVICE_REVOKED`, **không có device_id trong khoá**. **Cách viết "theo thiết bị" trong báo cáo trước là không chính xác; đã sửa: chỉ *replay* gắn với thiết bị, còn định danh là toàn cục.** Đã kiểm 9 trường hợp bằng PostgreSQL thật + HTTP (`Batch07ClosureConcurrencyIT#idempotencyMatrix_*`, `Batch07AdmissionIT#F7_03/F7_04`, `Batch07HttpIT#replayIsIdempotent…`); chi tiết và trích dẫn BA ở `26-Closure-Technical-Lead-Review.md` §CLOSURE-01. **V19 phù hợp BA chuẩn; không cần V20 cho idempotency.** [RT]

## 12. Kết quả migration V19
`V19__checkin_idempotency_scoping.sql` (chỉ tính toàn vẹn idempotency). Sao lưu `D:\Dev\backups\batch07\…`, diễn tập khôi phục, `MigrationV19CheckinIdempotencyIT` 1/1, áp dụng vào DB live (Flyway "Migrating schema public to version 19"); fingerprint trước/sau giống nhau ngoài `flyway_max=19`. Không có migration nào sau V19. [RT]

## 13. Xác minh QR
RS256; chữ ký sai → INVALID_SIGNATURE (không 5xx); payload rỗng hoặc >4096 ký tự → 400 (`@NotBlank @Size(max=4096)`, `Batch07HttpIT.inputLimitsAreEnforcedWith400`, lab "oversized payload"). QR chỉ được trả cho đúng chủ vé; admin/organizer không nhận `qrPayload`. [RT]

## 14. Kết quả cửa sổ soát vé chính xác
Quét ngoài cửa sổ thời gian được từ chối theo quy tắc BA PD-03/05; `Batch07AdmissionIT` (ranh giới trước/sau/tại mốc). [RT]

## 15. Hợp đồng kết quả theo trạng thái sự kiện
Thêm `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE`. Hợp đồng: `docs/qa/batch-07/admission-result-contract.json` (schema /2), `14-API-Contract-Delta.md`. Lab: sau huỷ sự kiện → EVENT_CANCELLED, lịch sử đã chấp nhận được giữ. [RT]

## 16. Quét trùng
Hàng đợi vé N=1 và N=2: đúng 1 / đúng 2 lần ACCEPTED (entry 1, 2) với 10 thiết bị song song; còn lại DUPLICATE. Lab 2 kịch bản + `CheckinRecordConcurrencyIT`. [RT]

## 17. Bằng chứng đồng thời và khoá
Thứ tự khoá L0→A→G→L1→L2→L5→L3→L4→L6→L7 (`11-Concurrency-and-Locking.md`). **Phát hiện thực tế:** open-in-view giữ 1 kết nối Hikari mỗi request; JDBC ngoài giao dịch cần kết nối thứ hai → ≥10 quét song song làm cạn pool (`total=10, active=10, waiting=11`); khắc phục bằng `@Transactional` trên adapter JDBC (`pool-starvation-reproduction.txt`). **Đã bổ sung test đua xác định cho cả hai thứ tự** trên PostgreSQL thật (`Batch07ClosureConcurrencyIT`, 11 test PASS): quét-vs-chuyển vé (A: quét trước → chuyển bị `ALREADY_USED`, không có vé kế nhiệm, quota không đổi; B: chuyển trước → QR cũ `TICKET_VOIDED`, đúng 1 vé hợp lệ, vé thay thế quét được), quét-vs-void (A: quét trước → void bị từ chối; B: void trước → quét `TICKET_VOIDED`, lý do/người thực hiện/thời điểm nhất quán, retry void trả lỗi miền có kiểm soát), quét-vs-thu hồi, quét-vs-huỷ sự kiện. Mỗi kịch bản ghi người giữ khoá, giao dịch bị chặn (`Lock/advisory` hoặc `Lock/transactionid`), thứ tự commit và trạng thái cuối. Đây là bằng chứng cho các lần chạy hữu hạn; **không khẳng định không bao giờ deadlock**. [RT]

## 18. Tích hợp an toàn tài chính BATCH-06
Vé VOID/REFUNDED/CANCELLED không được nhận; `Batch06LifecycleIT` 15/15, `LifecycleIT` 5/5 (kỳ vọng EVENT_CANCELLED cập nhật; TICKET_VOIDED cho ca void/refund thật được giữ). Thanh toán được bảo vệ không đổi. [RT]

## 19. Bảo toàn D-15
Không thay đổi chính sách D-15; ghi nhận trong `cross-batch-obligations.csv`.

## 20. Gỡ bỏ fallback offline
Web scanner chỉ online (D-B07-06): lỗi mạng không bao giờ tạo ACCEPTED hay "được phép vào"; hiển thị trạng thái **chưa xác định** và thử lại **cùng một yêu cầu** (cùng khoá) → không nhận vé hai lần. Kho offline giữ nguyên cho BATCH-08. Live spec "server admitted but response lost" đạt. [RT]

## 21. Giao diện quản lý thiết bị
`/admin/devices` cho ADMIN + ORGANIZER; organizer chỉ thấy sự kiện mình quản lý, không có lựa chọn toàn cục, loại sự kiện đã huỷ. Test: `screen17.spec` 12/12, `permissions.spec` 12/12. [SIM + RT]

## 22. Lịch sử soát vé
`/manage/events/:eventId/admissions`, API `GET /api/checkin/events/{id}/records`. **Đã có kiểm thử trình duyệt thật với backend thật** (`tests/batch07-history.live.spec.mjs`, 5 test PASS): ADMIN thấy 25 dòng thật (1 ACCEPTED + 24 DUPLICATE), phân trang 20+5, bộ lọc, nhãn thiết bị, thời điểm; ORGANIZER chủ sự kiện xem được, trạng thái đang tải và rỗng hiển thị đúng; organizer khác / sự kiện không tồn tại → cùng một thông báo trung tính; USER thường bị từ chối; trang, `sessionStorage` và phản hồi API không chứa khoá thiết bị, QR hay e-mail người giữ vé. Test lỗi API dùng route giả lập 500 (ghi rõ là kiểm thử xử lý lỗi, không phải bằng chứng API thật). [RT]

## 23. Kiến trúc Scanner Portal
`21-Scanner-Portal.md`; `/scanner` và `/checkin`; ba chế độ nhập (camera, ảnh, thủ công/HID). Không thêm dependency mới (`jsqr` đã có sẵn).

## 24. Xác minh camera
Chỉ qua **mock** `getUserMedia` (từ chối quyền và luồng giả) trong Playwright. **Không có thử nghiệm camera thật.** [SIM]

## 25. Xác minh QR từ ảnh
Tải ảnh PNG/JPEG ≤ 8 MB, giải mã bằng jsQR; test Playwright `screen13.spec` (20/20). [SIM]

## 26. Xác minh nhập thủ công/HID
Ô nhập thủ công và đầu đọc kiểu bàn phím được test trong `screen13.spec`. [SIM]

## 27. Cấu hình LAN/HTTPS cho điện thoại
`scripts/scanner-lan-cert.ps1` (CA local + chứng chỉ SAN, lưu ở `%USERPROFILE%\.gate-keep-dev-tls`, ngoài repo), `scripts/scanner-lan-start.ps1`, `vite.config.js` (`SCANNER_LAN=1`, chỉ proxy `/api/checkin…`). Kiểm tra **từ chính máy tính**: trang 200, khoá sai → 401/DEVICE_NOT_FOUND; các route khác (`/actuator`, `/api/payment`, JWKS…) **không** được proxy. Server LAN đã dừng (không còn listener 5174). Hướng dẫn: `scanner-lan-https-demo-vi.md`. [RT từ PC]

## 28. Trạng thái xác minh điện thoại vật lý
**Chưa thực hiện — không có điện thoại thật.** Không khẳng định kết quả [PHONE]. Cần Project Owner chạy Demo A.

## 29. Kết quả Virtual Scanner Lab thực tế
Chạy lại trên build cuối: **19/19 kiểm tra**, 94 yêu cầu trong 1,17 s (80,1 req/s), p50 60,1 ms, p95 186,0 ms, p99 238,2 ms (lần chạy mới nhất; lần trước trên cùng bản build p95 136,2 ms — dao động theo tải máy), 0×5xx. `evidence/scanner-lab-report.json`, `22-Virtual-Scanner-Lab.md`. Không phải benchmark công suất (thuộc BATCH-14). [RT]

## 30. Hồi quy backend cuối
`./mvnw.cmd -B -ntp verify -Pintegration-tests` (lần cuối, sau khi thêm/sửa test của đợt closure; mã production không đổi so với lần 3): `BUILD SUCCESS`, **358 unit + 490 integration = 848 đạt, 0 lỗi, 0 bỏ qua**. Dấu vân tay cây `backend/ticketing-platform/src` (SHA-256 16 ký tự đầu) = `c29082601bfe9094`.
Lịch sử trung thực: lần 1 dừng ở surefire (`EventAuthorityRoutesTest`, đã thêm route); lần 2 có 1 lỗi `CanonicalEventApiIT.TC_EVT_06_S1`; **nguyên nhân nay đã được xác định và tái hiện**: test dùng `OffsetDateTime.toString()` bỏ phần `:00` khi giây = 0 (xảy ra khoảng 1/60 lần chạy) nên API từ chối với 400; đã sửa trong test (production không đổi) và thêm biến thể xác định tại ranh giới phút (`TC_EVT_06_S1b…`); `CanonicalEventApiIT` 85/85. Bằng chứng: `evidence/flaky-TC_EVT_06_S1-reproduction.txt`, `evidence/full-regression-class-results.txt`. [RT]

## 31. Frontend và Playwright cuối
**Đã chạy `npm ci` sạch** (Node 20.20.1, npm 10.8.2, registry npmjs): 216 gói, exit 0; `package-lock.json` giống hệt trước/sau và không đổi trong git; `package.json` chỉ khác HEAD ở danh sách script `test:unit`/`test:screen15` (thêm `tests/checkinScanner.test.mjs`), không thêm dependency. Sau đó: lint sạch; `test:unit` 39/39; build OK; Playwright cấu hình hồi quy 147 đạt/1 bỏ qua; **live batch07 11/11 đạt** (history 5, organizer 2, purchase 1, scanner 3). Không chạy `npm audit fix`. `evidence/npm-ci-result.txt`. [RT/SIM]

## 32. FR / AC / TC / assertion
Kiểm kê cuối: **61 TC** (47 gốc + 14 TC-SCN) = **58 PASS, 3 PASS_WITH_LIMITATION, 0 FAIL, 0 NOT_EXECUTED**; **96 assertion = 90 bắt buộc + 6 bổ sung** (82 gốc: 76+6; thêm 14 bắt buộc) = **93 PASS, 3 bắt buộc PASS_WITH_LIMITATION**, 0 FAIL, 0 NOT_EXECUTED, 0 hoãn ngoài phần cứng. Trước đây 18 assertion bị gắn "giới hạn" (nhiều cái chỉ vì test còn là `NEW_TEST_REQUIRED`); nay đã viết và chạy thật. Còn 3 giới hạn (bắt buộc), nêu đúng phần thiếu: **A7-0056** (PARTIAL: trạng thái hoàn tiền `CLAIMED` và `UNCONFIRMED` chưa có fixture riêng tại cổng; `SUBMITTING`, `CONFIRMED`, `REJECTED`→nhả giữ chỗ đã chạy) · **A7-0090** (camera thật trên điện thoại vật lý — hoãn phần cứng đã duyệt) · **A7-0094** (yêu cầu từ thiết bị thứ hai trên LAN — hoãn phần cứng đã duyệt). Tệp: `assertion-coverage-matrix.csv` (cột `limitation_kind`, `limitation_missing`), `test-execution-results.csv`, `acceptance-criteria-matrix.csv`.

## 33. Xử lý toàn bộ phát hiện
16 phát hiện (`findings.csv`): **14 CLOSED, 1 CLOSED_WITH_LIMITATION (F7-14), 1 OPEN_DECISION_GATE (F7-12)**. F7-10 (lịch sử) nay CLOSED nhờ kiểm thử trình duyệt thật. **F7-12 (kiểm toán thu hồi bền vững) MỞ chờ quyết định Technical Lead**: hiện chỉ có dòng log có cấu trúc kèm correlation id (không bền), `revoked_at` gốc được giữ khi thu hồi lặp; không có `revoked_by`/bảng audit. Đề xuất V20 chỉ ở dạng văn bản trong `26-Closure-Technical-Lead-Review.md` §CLOSURE-05 — **chưa tạo, chưa áp dụng**. F7-14: sự kiện không tồn tại/không thuộc quyền → 404; trạng thái sự kiện (vd. CANCELLED) chưa được kiểm ở máy chủ khi đăng ký thiết bị.

## 34. Kết quả Dataset v6.0
`seed-standard-checkin-dataset-v6.mjs`: dry-run → apply (qua API) → `validate` **12/12 PASS** trên build cuối. Dataset v6.0 chỉ dùng **vé khách mời miễn phí** (không có thanh toán/đặt chỗ) và nói rõ điều đó trong manifest; nó không khẳng định phát hành vé có trả tiền. Validator nay trừ riêng các đơn của fixture `LIVE-B07-BUY-*` (thông báo `info`), và vẫn thất bại với bất kỳ thay đổi payment/reservation nào khác. `23-Dataset-v6-Result.md`, `dataset/seed-manifest-v6.json`. Khoá thiết bị demo chỉ nằm trong file git-ignored `output/local-runtime/dataset-v6-demo-devices.private.json`.

## 35. Chênh lệch số lượng DB chính xác
Baseline → cuối: events 80→**150**, ticket_types 220→**342**, tickets 801→**1380**, reservations 462→**483**, payments 330→**351**, voided_tickets 350→350, financial_cases 10→10, checkin_devices 5→**200**, checkin_records 10→**543**. Tập con baseline (checkin/devices/tickets) **giống hệt**; `voided_md5` không đổi; thanh toán VNPay được bảo vệ không đổi. Nguồn gốc từng dòng thêm (`evidence/fixture-provenance.txt`, `26-Closure…` §CLOSURE-10): dataset v6 3 sự kiện/11 vé; Lab 42/524; live scanner 4/16; live history 6/6; live organizer 2/0; **live purchase 12 sự kiện/21 vé — đây là đơn mua thật FREE/MOCK qua API (+21 reservation, +21 payment: FREE 11, MOCK 10 trong đó 1 FAILED do cổng MOCK thất bại ngẫu nhiên theo cấu hình)**; chẩn đoán `dbg` 1/1 (event `76847589-0af7-4475-8400-9d11dcd7d3fc`, vé `066b1cbb-4a46-4306-b8d1-fe13d6b829d6`; giữ nguyên, không xoá). Chỉ các vé của fixture `LIVE-B07-BUY-*` có chuỗi thanh toán→vé thật; vé khách mời không phải bằng chứng thanh toán.

## 36. Nghĩa vụ liên batch
20 nghĩa vụ (`cross-batch-obligations.csv`), thêm **XB-B14-02** (kiểm tra rộng việc lấy kết nối: open-in-view, JDBC/transaction propagation, Hikari, tải hỗn hợp, timeout). Các nghĩa vụ XB-B08-01..04 (offline, BATCH-08), XB-B11-01, XB-B12-01/02 (dị thường lịch sử), XB-B14-01/02, TC-TKT-08-S1, TC-ND-05, B05-PREREQ, DWP-EXT-PAY, BATCH-15/16 — không cái nào được tính là PASS khi chưa thuộc phạm vi. Không kích hoạt lại VNPay; bảo toàn thanh toán VNPay lịch sử; phạm vi chỉ MOCK/FREE là xác nhận của Project Owner, không sửa BA chuẩn tại đây.

## 37. Kết quả G0–G9
| Cổng | Kết quả | Ghi chú |
|---|---|---|
| G0 Baseline | PASS | DB live, checkpoint B06, khoản thanh toán được bảo vệ |
| G1 Design | PASS | Quyết định, phạm vi, kho QA |
| G2 Database | PASS | V19 đã sao lưu, diễn tập, IT, áp dụng |
| G3 Device Security | **PASS_WITH_LIMITATION** | F7-01, quyền, thu hồi, an toàn thông tin xác thực; **audit thu hồi bền vững chưa có (F7-12)** |
| G4 Admission | PASS | QR, trạng thái sự kiện, cửa sổ, vé |
| G5 Concurrency & tài chính | **PASS_WITH_LIMITATION** | test đua xác định đủ hai thứ tự đã có; A7-0056 PARTIAL (CLAIMED/UNCONFIRMED) |
| G6 Scanner Portal | **PASS_WITH_LIMITATION** | trang lịch sử đã có test trình duyệt thật; camera chỉ mock, không có điện thoại vật lý (hoãn phần cứng) |
| G7 Integration & Regression | PASS | 848 backend (358+490), `npm ci` sạch, lint/unit/build, Playwright 147 + live 11; lỗi chập chờn đã xác định nguyên nhân (fixture test) |
| G8 Dataset | PASS | 12/12 |
| G9 Acceptance prep | **PASS_WITH_LIMITATION** | F7-12 chờ quyết định V20; 3 assertion bắt buộc còn giới hạn (mục 32, 40); chờ nghiệm thu |

Đây là đánh giá của tôi dựa trên bằng chứng; không phải tuyên bố nghiệm thu.

## 38. Kiểm toán bí mật
Log `ticketing.log`: 0 JWT/khoá riêng/PGPASSWORD/qrPayload/khoá thiết bị; test `noDeviceKeyQrPayloadOrKeyHashIsWrittenToTheLogs` bắt log thật qua các kết quả accepted/replay/unknown/tampered/conflict/revoked và không thấy khoá, hash hay QR. Rà soát cuối trên tập tệp thay đổi: 0 mật khẩu `.env`, khối khoá riêng, JWT.
**Sự cố thông tin xác thực (CLOSURE-11):** khi `psql` của seeder lỗi một lần, dòng lệnh docker kèm một chuỗi mật khẩu đã in ra đầu ra công cụ. Đã xác minh (không in giá trị) rằng chuỗi đó **trùng với `TICKETING_DB_PASSWORD` đang dùng trong `.env` cục bộ và cũng là mặc định công khai trong `.env.example`** — tức là mật khẩu mặc định đang được dùng, không phải mật khẩu mới bị lộ khỏi Git. Cổng Postgres chỉ bind `127.0.0.1`, nên phạm vi ảnh hưởng là máy cục bộ và bản ghi phiên này. Seeder đã sửa (chỉ truyền qua biến môi trường, chỉ in dòng lỗi đầu tiên); tôi đã xoá chuỗi khỏi mọi tài liệu `docs/`. **Khuyến nghị Project Owner đổi mật khẩu** theo quy trình ở `26-Closure…` §CLOSURE-11 (không do tôi thực hiện). Chứng chỉ LAN: không có mục Gate-Keep trong kho tin cậy của hệ điều hành; các bước dọn dẹp ở `scanner-lan-https-demo-vi.md`; xoá thư mục `%USERPROFILE%\.gate-keep-dev-tls` sau demo.

## 39. Đề xuất commit (chỉ là văn bản — chưa thực hiện)
Không có trailer Co-Authored-By.
1. `feat(checkin): V19 idempotency scoping, device lock L7 and admission hardening` — migration V19, domain/port/service/adapter, `GlobalExceptionHandler`, `SecurityConfig`, `CurrentAuthorityFilter`, `RateLimitFilter`.
2. `feat(checkin): admission history and device session APIs`
3. `test(batch-07): admission, HTTP, rate-limit, migration and concurrency tests`
4. `feat(web): online-only Scanner Portal, device administration and admission history`
5. `test(web): scanner unit, route-mock and live Playwright specs`
6. `feat(tools): Virtual Scanner Lab, LAN/HTTPS scripts and dataset v6.0 seeder`
7. `docs(batch-07): design, QA evidence, Vietnamese reports and BATCH-08 handoff`

Loại khỏi commit: `docs/design/web-redesign/`, `docs/design/batch-08/`, mọi thứ trong `output/`.
Tag đề xuất (chưa tạo): `git tag -a batch-07-v1.0 -m "BATCH-07: online Scanner Portal, device security and admission hardening"` — chỉ sau khi nghiệm thu.

## 40. Hạn chế còn lại
- Không có kiểm thử điện thoại vật lý, không có camera thật (hoãn phần cứng đã duyệt: A7-0090, A7-0094).
- **F7-12 mở:** chưa có audit thu hồi bền vững (cần quyết định V20; chỉ có đề xuất).
- A7-0056 PARTIAL: trạng thái hoàn tiền CLAIMED/UNCONFIRMED chưa có fixture riêng tại cổng.
- Không có trigger CSDL cấm kích hoạt lại thiết bị đã thu hồi (chỉ mã ứng dụng bảo đảm).
- Vòng ngẫu nhiên revoke/cancel-vs-scan vẫn luôn cho quét thua, nhưng cả hai thứ tự nay đã được chứng minh xác định.
- API từ chối timestamp offset không có giây (ISO 8601 cho phép); chỉ ghi nhận.
- Test lỗi API của trang lịch sử dùng route giả lập; mua vé MOCK có thể thất bại ngẫu nhiên theo cấu hình (spec đã xử lý bằng đơn mới có giới hạn).
- Hiệu năng lab chỉ là minh hoạ chức năng, không phải công suất (BATCH-14); điều tra rộng về kết nối thuộc BATCH-14.
- Mật khẩu mặc định đang dùng cục bộ cần được Owner đổi (mục 38).

## 41. Bàn giao BATCH-08
`25-BATCH-08-Handoff.md`: kho offline và XB-B08-01..04, mô hình đồng bộ offline, hợp đồng kết quả schema /2. **Không bắt đầu BATCH-08.**

## 42. Khuyến nghị nghiệm thu cuối
**ACCEPTED_WITH_DEFERRED_DEPENDENCIES — đề xuất, chờ Technical Lead/Project Owner; không tự nghiệm thu.** Điều kiện còn lại: (a) quyết định V20 cho audit thu hồi bền vững (F7-12) — nếu không duyệt, ghi nhận là hạn chế có chủ đích; (b) chạy Demo A trên điện thoại thật khi có thiết bị; (c) đổi mật khẩu CSDL cục bộ (mục 38); (d) các nghĩa vụ liên batch ở mục 36. Không có cổng nào được đánh dấu PASS chỉ vì có tài liệu.

---

## Phần bổ sung — Technical Lead closure (CLOSURE-01 … CLOSURE-12)

Chi tiết đầy đủ, trích dẫn BA, SQL và đường dẫn bằng chứng: `26-Closure-Technical-Lead-Review.md`. Dấu vân tay mã đã kiểm thử: `backend/ticketing-platform/src` = `c29082601bfe9094`. **Không thay đổi mã production** trong đợt này; chỉ thêm/sửa test, spec trình duyệt, tài liệu và validator của seeder. Không staging/commit/tag/push; không tạo hay áp dụng migration nào sau V19.

| # | Vấn đề ban đầu | Nguyên nhân / quan sát | Thay đổi | Kiểm thử và kết quả thực | Bằng chứng | Giới hạn còn lại | Đề xuất |
|---|---|---|---|---|---|---|---|
| 01 | V19 có thu hẹp idempotency theo thiết bị không? | BA: định danh toàn cục cho yêu cầu đã xác thực (PD-13, AC-CHK-09-02, AC-CHK-08-03). V18 `UNIQUE(idempotency_key)`; V19 chỉ mục duy nhất một phần, **không có device_id**, loại trừ `DEVICE_NOT_FOUND/REVOKED`. Lời văn "theo thiết bị" của tôi là sai. | Chỉ sửa tài liệu; thêm test ma trận 9 trường hợp | `Batch07ClosureConcurrencyIT#idempotencyMatrix_*` (2 test) + HTTP 409 trong `Batch07HttpIT` PASS | `26-…` §01; `closure-concurrency-evidence.txt` | — | **CLOSED** (V19 phù hợp BA) |
| 02 | Cần test quét-vs-chuyển vé | Quét và chuyển cùng khoá L6 theo vé | Thêm 2 test xác định (A, B) | 2/2 PASS; waiter `Lock/advisory`; 0 vé kế nhiệm ở A, 1 vé hợp lệ ở B | `closure-concurrency-evidence.txt` | Bằng chứng hữu hạn, không khẳng định không deadlock | **CLOSED** |
| 03 | Cần test quét-vs-void | như trên | Thêm 2 test xác định (A, B) + retry void | 2/2 PASS; retry → lỗi miền có kiểm soát | như trên | — | **CLOSED** |
| 04 | Vòng ngẫu nhiên luôn cho quét thua | Chỉ một chiều đan xen | Thêm test xác định hai thứ tự cho thu hồi và huỷ sự kiện; rà soát đường ghi `checkin_devices` | 2/2 PASS | như trên | Không có trigger CSDL cấm kích hoạt lại | **CLOSED** |
| 05 | Audit thu hồi bền vững | Chỉ có dòng log (có correlation id); không có `revoked_by`/bảng audit; `revoked_at` gốc được giữ | Chỉ đề xuất V20 (chưa tạo) | `F7_12_*` PASS (giữ dữ kiện gốc) | `26-…` §05 | **Thiếu audit bền vững** | **OPEN — chờ quyết định Technical Lead** |
| 06 | Trang lịch sử chưa có test trình duyệt thật | — | Thêm `batch07-history.live.spec.mjs` | 5/5 PASS (ADMIN, organizer chủ, organizer khác, không tồn tại, USER, rỗng, phân trang, lọc, không lộ QR/khoá/e-mail) | `26-…` §06 | Test lỗi API dùng route giả lập (đã ghi rõ) | **CLOSED** (F7-10) |
| 07 | `TC_EVT_06_S1` chập chờn | `OffsetDateTime.toString()` bỏ `:00` giây → 400; ~1/60 lần chạy | Sửa test + thêm biến thể xác định (không đổi production) | Tái hiện 400; `CanonicalEventApiIT` 85/85; hồi quy cuối xanh | `flaky-TC_EVT_06_S1-reproduction.txt` | Ghi nhận: API từ chối timestamp thiếu giây | **CLOSED** |
| 08 | `node_modules` bị dùng lại | — | Chạy `npm ci` | 216 gói, lockfile không đổi; lint, unit 39/39, build, Playwright 147/1 skip, live 11/11 | `npm-ci-result.txt` | Không chạy `npm audit` | **CLOSED** |
| 09 | Kiểm kê QA | 18 assertion "giới hạn" (nhiều cái chưa có test) | Viết và chạy các test còn thiếu; sửa ma trận | 61 TC: 58 PASS/3 PWL; 96 assertion: 90 bắt buộc (87 PASS, 3 PWL) + 6 bổ sung PASS | `assertion-coverage-matrix.csv` | A7-0056 PARTIAL; A7-0090, A7-0094 hoãn phần cứng | **CLOSED_WITH_LIMITATION** |
| 10 | Nguồn gốc số liệu DB | Vé thêm đến từ Lab, live, dataset, mua thật, `dbg` | Đối soát theo tiền tố tên; validator trừ riêng fixture mua vé | Tập con baseline giống hệt; validate 12/12 | `fixture-provenance.txt`, `after-closure-*.txt` | Dữ liệu fixture vẫn nằm trong DB Development (không xoá) | **CLOSED** |
| 11 | Lộ chuỗi mật khẩu | Chuỗi trùng mật khẩu `.env` đang dùng và mặc định `.env.example`; DB chỉ bind 127.0.0.1 | Sửa seeder; xoá chuỗi khỏi `docs/`; quy trình đổi mật khẩu cho Owner | Rà soát bí mật cuối sạch; test log không lộ khoá | `26-…` §11 | **Owner nên đổi mật khẩu** | **CLOSED + hành động của Owner** |
| 12 | Cạn pool kết nối | OSIV + JDBC ngoài giao dịch | (đã có) `@Transactional`; đăng ký XB-B14-02 | `Batch07HttpIT#concurrentHttp…`, Lab 19/19, 0×5xx | `pool-starvation-reproduction.txt` | Không khẳng định toàn hệ thống | **CLOSED** (điều tra rộng → BATCH-14) |

### Số liệu cuối chính xác
- Backend: 358 unit + 490 integration = **848 đạt**, 0 lỗi, 0 bỏ qua (`BUILD SUCCESS`).
- Frontend: lint sạch; unit 39/39; build OK; Playwright regression 147 đạt/1 bỏ qua; live 11/11.
- Lab 19/19; Dataset v6.0 validate 12/12.
- QA: 61 TC (58 PASS, 3 PWL); 96 assertion (90 bắt buộc: 87 PASS + 3 PWL; 6 bổ sung PASS).
- Phát hiện: 16 (14 CLOSED, 1 CLOSED_WITH_LIMITATION, **1 OPEN_DECISION_GATE: F7-12**).
- Open issues 11; nghĩa vụ liên batch 20.
- DB: payments 351 (+21 đơn mua thật của fixture `LIVE-B07-BUY-*`), voided_tickets 350 và financial_cases 10 không đổi; thanh toán VNPay được bảo vệ không đổi; V1–V19 nguyên vẹn, V19 không bị sửa.

**Không tự nghiệm thu BATCH-07. Dừng tại cổng Technical Lead.**

## Phần bổ sung cuối — Final Closure & Acceptance Readiness (2026-12-16)

Chi tiết: `26-Closure-Technical-Lead-Review.md` §27; handoff: `25-BATCH-08-Handoff.md`; bằng chứng: `docs/qa/batch-07/evidence/final-closure-focused-run.txt`.

* **Chạy tập trung** trên cây làm việc hiện tại (có V20–V23 và audit), lệnh reactor theo AGENTS.md, **không chạy full regression**: 19 unit + 66 IT = **85 đạt, 0 lỗi** (DeviceApplicationServiceTest 4, SubmitCheckinApplicationServiceTest 15, Batch07AdmissionIT 24, Batch07ClosureConcurrencyIT 13, Batch07HttpIT 9, Wp1205AuditIT 17, MigrationV19 1, MigrationV22 2).
* **A7-0056 đã ĐÓNG**: thêm test tham số hoá CLAIMED và UNCONFIRMED tại cổng (không đổi production). Kiểm kê mới: 61 TC = **59 PASS + 2 PASS_WITH_LIMITATION** (TC-SCN-08, TC-SCN-12: phần cứng); assertion bắt buộc 90 = **88 PASS + 2 giới hạn phần cứng (A7-0090, A7-0094)**.
* **F7-12 / OI-B07-C09 đã ĐÓNG** nhờ V20/V21/V22 của SESSION-AUDIT: giữ nguyên người và thời điểm thu hồi gốc, thu hồi lặp không sinh sự kiện audit thứ hai, hàng cũ giữ NULL (không suy diễn). Chưa áp V20–V23 lên DB Development.
* Tương thích audit: đã kiểm chứng (đăng ký, thu hồi, kết quả vào cổng, xung đột idempotency, SUCCESS nguyên tử, DENIED tách riêng); không sửa audit-contract/audit-service/relay/Kafka.
* Số liệu 848 test cũ (2026-12-13) **không** còn bao phủ cây hiện tại; full regression thuộc WP12-10.
* **Việc còn lại cho Owner/TL:** nghiệm thu phần cứng 2 assertion; xoay mật khẩu DB cục bộ; cho phép áp migration lên Dev; xoá `%USERPROFILE%\.gate-keep-dev-tls`; cổng tích hợp + phê duyệt TL.
* **Khuyến nghị: READY_FOR_FINAL_INTEGRATION_VERIFICATION** (đề xuất; BATCH-07 **chưa** được nghiệm thu). Không stage/commit/tag/push.

## Phán quyết cuối của Technical Lead — ĐÓNG BATCH-07

**Trạng thái cuối: `ACCEPTED_WITH_DEFERRED_HARDWARE_VERIFICATION`** (trong phạm vi Development đã duyệt). Nghĩa vụ tích hợp cuối đã được đáp ứng qua BATCH-12 WP12-10, triển khai AUTH-3 và cutover AUTH-6. F7-12 và A7-0056 đã đóng. A7-0090 (camera thật) và A7-0094 (thiết bị vật lý thứ hai trong LAN) **giữ nguyên là xác minh thiết bị vật lý hoãn lại**. Không mở lại triển khai, không sửa production, không chạy thêm hồi quy riêng.

Bằng chứng tích hợp (trích từ báo cáo BATCH-12, không do BATCH-07 chạy lại):
| Nghĩa vụ | Bằng chứng thực tế |
|---|---|
| WP12-10 hồi quy backend | `mvnw -B -ntp clean verify -Pintegration-tests` trên cây nghiệm thu: BUILD SUCCESS, 1159 test (498 surefire + 661 failsafe), 0 lỗi, 0 bỏ qua; gồm `Wp1205AuditIT` (20) và các test `Batch07*`. Nguồn: `docs/design/centralized-audit/phase12-batch12b-final-closure-report-vi.md` §3; `docs/qa/centralized-audit/phase12/wp1210-reactor-counts.txt` |
| AUTH-3 triển khai Development | Dev chạy V1–V23 (V20–V23 đã áp, không có V24–V26), credential mới sinh ra ngoài git; smoke 74/74, trong đó check-in ACCEPTED rồi DUPLICATE và thu hồi thiết bị → DEVICE_REVOKED, ledger → relay → central có dữ liệu. Nguồn: `phase13-auth3-deployment-report-vi.md` §1, §4, §9 |
| AUTH-6 cutover | Audit tập trung chạy trên Dev; đối soát ledger = central, 0 sự kiện trùng, 0 ingestion failure; baseline hồi quy 1159 giữ nguyên. Nguồn: `phase13-auth6-final-report-vi.md` §1, §4, §7 |

Nghĩa vụ trước đây "chờ Owner" nay đã được xử lý qua cutover có kiểm soát: áp V20–V23 lên Dev và credential mới (AUTH-3). Việc đánh số migration do SESSION-AUDIT/BATCH-08 quản lý (V24–V26 là của BATCH-08, chưa áp).

**Giữ nguyên hoãn / mở (không thuộc phạm vi đóng này):** A7-0090, A7-0094; OI-B07-05 và OI-B07-08 (BATCH-08); OI-B07-C10 (BATCH-14, XB-B14-02); OI-B07-07 (chính sách push/tag của Project Owner). Giới hạn trung thực của AUTH-3: kiểm tra Service Worker mới ở mức HTTP/asset, chưa chạy trình duyệt thật. 49 bản ghi lịch sử audit của identity/security event vẫn hoãn (`DEFERRED_HISTORICAL_TIMEZONE_UNRESOLVED`) — thuộc BATCH-12, không liên quan thiết bị/vào cổng BATCH-07.
