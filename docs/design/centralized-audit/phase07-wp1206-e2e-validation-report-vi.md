# BATCH-12 — Báo cáo kiểm chứng end-to-end WP12-06 (checkpoint sau quyết định TL)

Trạng thái: **chờ checkpoint tiếp theo**. Không stage, commit, tag hay push. Không đụng dữ liệu Development dùng chung; không áp migration nào ngoài các migration đã duyệt.

## 1. Quyết định TL đã thực hiện
| Quyết định | Thực hiện |
|---|---|
| Duyệt `EVENT_CREATED` có `DENIED` | Catalog (docs/qa, thư viện `audit-contract`, bản golden, doc 07), route 403 `POST /api/event` và test đồng bộ. `AccessDeniedAuditorCatalogTest` kiểm mọi route đều là cặp action/outcome hợp lệ của catalog. |
| Giữ partition khi DLT không khả dụng | Đã chứng minh ở E2E (I): bằng chứng lỗi lưu bền vững, offset không ack, partition bị giữ, tạo DLT → giải phóng và vào DLT. Không tuyên bố exactly-once cho DLT. |
| E2E bằng hai relay thật + consumer thật | Đã chạy (mục 2). |
| Chạy lại E-01, E-07, E-07b | Đã chạy (mục 3). |
| Biến thể DENIED còn lại | `REPORT_EXPORTED` (403 cho 2 route CSV), `EVENT_IMAGE_UPLOADED` (403), `EVENT_CREATED` (403), `PAYMENT_REFUND_REQUESTED` (nghiệp vụ). **`TICKET_REFUNDED` DENIED không có đường từ chối**: hoàn vé là hệ quả của refund thanh toán hoặc hết hạn giữ chỗ, việc từ chối được ghi ở `PAYMENT_REFUND_REQUESTED` DENIED. Đề nghị TL thu hẹp catalog về SUCCESS; tôi không tự bịa event. |

## 2. E2E thật (isolated)
Môi trường: 3 container riêng (PostgreSQL nguồn, PostgreSQL trung tâm, Kafka 3.7 KRaft) tên `qa-b12-e2e-*`, cổng 55501-55503; 3 JAR thật chạy dưới dạng tiến trình (Identity, Ticketing, Audit Service) với relay bật. Chạy bằng nghiệp vụ HTTP thật (đăng ký, đăng nhập, đổi vai trò, tạo sự kiện, đặt vé, thanh toán MOCK…). Sau khi chạy, container đã được xóa (`leftover owned containers: []`); không đụng container khác của dự án (broker, postgres-*, object-storage… vẫn nguyên).

Chuỗi được kiểm: nghiệp vụ → sổ cái nguồn → delivery state → relay thật → Kafka → consumer thật → PostgreSQL trung tâm. Với mỗi kịch bản, script đối chiếu **toàn bộ** event id và fingerprint giữa nguồn và trung tâm, và trạng thái delivery phải là `PUBLISHED`.

| Kịch bản | Kết quả |
|---|---|
| A Identity (đăng ký, trùng, đăng nhập sai, đổi vai trò admin/không phải admin, refresh, quên mật khẩu, xác minh, đổi trạng thái) | khớp 100%, các cặp SUCCESS/DENIED quan sát được |
| B Ticketing (sự kiện, loại vé, đặt vé, vượt quota = rollback, thanh toán, TICKET_ISSUED, 403 tạo sự kiện) | khớp 100%; chỉ 1 `RESERVATION_CREATED` SUCCESS, phần vượt quota chỉ có DENIED |
| C Hai relay đồng thời (80 request song song) | khớp 100% (74 identity + 58 ticketing) |
| D Kafka broker dừng | 16 event chưa publish trong lúc dừng, nghiệp vụ vẫn chạy; khớp 100% sau khi broker lên |
| E Kill cứng cả Identity và Ticketing khi có tải, khởi động lại | khớp 100% |
| F Audit Service kill + restart | khớp 100% |
| G DB trung tâm mất 30 giây và 120 giây | khớp 100%; Audit Service không chết, **không** tạo dòng lỗi, **không** dùng DLT; bắt kịp sau 7,5 giây kể từ khi DB lên; chỉ 2 lần tham gia group (khởi động + restart ở F), không vòng rebalance |
| H Publish trùng (5+5 envelope) | trung tâm không đổi (303→303), không dòng lỗi mới |
| I Xung đột fingerprint khi DLT chưa tồn tại | lỗi lưu bền vững, partition bị giữ (lag 1), tạo DLT → vào DLT và giải phóng; sự kiện sau không mất |
| J Xung đột sequence, sai nguồn, JSON hỏng | phân loại `SEQ_COLLISION`, `SOURCE_MISMATCH`, `DESERIALIZATION`; vào DLT; đối chiếu vẫn khớp |
| Sổ cái nguồn bất biến | UPDATE bị trigger từ chối |
Tổng cuối: 309 event ở trung tâm (169 Identity + 140 Ticketing), 4 dòng lỗi, 4 bản DLT. `FAILED: []`. Bằng chứng: `docs/qa/centralized-audit/phase06/e2e/e2e-run-final.log` (lần đầu `e2e-run-1-superseded.log` có một assertion sai do lỗi script, đã sửa và chạy lại toàn bộ).

Kịch bản bổ sung ở mức tích hợp: `IngestionKafkaIT.crashAfterDltPublication…` (crash sau khi publish DLT, trước khi ack): bản ghi được giao lại, quarantine lần hai (`occurrences=2`), DLT có hai bản của cùng một nguồn (at-least-once), event sau không bị bỏ qua.

**Không tuyên bố exactly-once** ở bất kỳ tầng nào; delivery là at-least-once với chèn idempotent.

## 3. E-01, E-07, E-07b với thành phần thật
- **E-01** (recorder thật; bật/tắt `audit.recording.enabled`, 600 lần quét hợp lệ mỗi chế độ, 2 thứ tự chạy): tắt p50 10,43/10,06 ms, p95 26,14/18,67 ms; bật p50 14,11/16,20 ms, p95 29,77/35,81 ms. Chi phí p50 +3,7 đến +6,1 ms, p95 +3,6 đến +17,1 ms; dao động giữa hai lần là nhiễu của môi trường (chung JVM, máy không chuyên dụng). Kết quả mô phỏng cũ: +1,86/+7,45 ms. Bằng chứng: `.../e2e/e01-production-overhead.txt`, mã thăm dò đã lưu dạng `.txt` (không còn trong cây test).
- **E-07** (DB mất dài): kịch bản G ở trên, với consumer thật (không phải mô phỏng): không DLT, không vòng rebalance, backlog thoát sau 7,5 giây.
- **E-07b** (poison + DLT lỗi): kịch bản I và `IngestionKafkaIT`: không bỏ qua, không ack, đã publish rồi mới ack.

## 4. Đối chiếu số test (thành thật về giới hạn)
- Cây sạch, test đơn vị (`mvnw clean test`, 4 module): audit-contract 70, audit-service 0, identity-service 46, ticketing-platform 363; BUILD SUCCESS.
- Giải thích chênh lệch số liệu đã báo: các con số "363", "513", "878/879" **không mâu thuẫn**: 363 = Surefire (đơn vị), 513 = Failsafe (tích hợp, 39 class) của Ticketing; tổng 876 theo cây sạch cộng thêm các test mới. Các số 365/879 tôi đọc được trước đó đến từ thư mục báo cáo cũ lẫn kết quả các lần chạy riêng lẻ (không `clean`).
- Identity "80 đơn vị + 47 tích hợp" trước đây so với "46 + 53" nay: phần lớn chênh lệch đơn vị là các test hợp đồng/vector đã chuyển sang `audit-contract` (đây là suy luận từ việc di chuyển file, chưa kiểm từng test); tích hợp tăng do các test DENIED/refusal mới.
- Một phát hiện thực tế: lần build trước báo thành công nhưng bỏ sót `PaymentControllerTest` bị hỏng sau khi thêm tham số vào `PaymentController` (Maven không biên dịch lại test chưa đổi). Đã sửa; `clean package` và `clean test` sau đó xanh.
- **Chưa chạy** hồi quy đầy đủ `clean verify -Pintegration-tests` toàn reactor sau thay đổi cuối `PAYMENT_REFUND_REQUESTED` DENIED, theo chỉ đạo của người dùng ở checkpoint này (bỏ vì tốn khoảng 25 phút). Do đó điều kiện hồi quy của TL **chưa đáp ứng đầy đủ**. Lần chạy đầy đủ gần nhất (21 phút 52 giây, xanh: 70 + 363 + 513 và identity 46 + 53, audit-service) xảy ra trước các thay đổi này. Sau thay đổi chỉ chạy: các IT mục tiêu (`Wp1205AuditIT` 14 test, `Batch04RoutePolicyIT`, `IngestionKafkaIT`, `IngestionProcessorIT`), 2 IT E-01 và toàn bộ test đơn vị trên cây sạch. Việc đối chiếu số test theo từng class phía IT không làm lại được vì thiếu lần chạy sạch này (`inventory.py` đã sẵn sàng để chạy khi có).

## 5. Ma trận độ phủ theo cặp action/outcome
`docs/qa/centralized-audit/phase06/outcome-coverage-matrix.csv` (cùng `catalog-coverage-classification.csv`). **Lưu ý phương pháp**: trạng thái `VERIFIED_TEST` được suy từ việc tệp test nhắc tới đồng thời action và outcome, **không** phải bằng chứng thực thi từng cặp; `VERIFIED_E2E_AND_TEST` thì cặp đó đã được quan sát trong DB trung tâm ở E2E (23 cặp). Kết quả: 47 `VERIFIED_TEST`, 23 `VERIFIED_E2E_AND_TEST`, 15 hoãn BATCH-08, 6 chờ tính năng query/replay/export, 4 không áp dụng/hoãn có chủ đích, 5 `IMPLEMENTED_NOT_TESTED_BY_OUTCOME` (`ADMIN_PASSWORD_THROTTLED` SUCCESS, `REFRESH_TOKEN_REVOKED` SUCCESS, `TICKET_REFUNDED` SUCCESS, `TICKET_RESENT` SUCCESS, `WAITLIST_ENTRY_CHANGED` SUCCESS): **khoảng trống kiểm thử cần đóng trước khi tuyên bố độ phủ mandatory**, đặc biệt `ADMIN_PASSWORD_THROTTLED` và `TICKET_REFUNDED` (mandatory). Không tuyên bố 100% độ phủ mandatory: 13 cặp OFFLINE (BATCH-08) và 6 cặp AUDIT_* còn hoãn có chủ đích.

## 6. Rủi ro còn lại
1. Hồi quy đầy đủ sau thay đổi cuối chưa chạy (mục 4).
2. 5 cặp implemented nhưng chưa có test theo outcome (mục 5).
3. `TICKET_REFUNDED` DENIED cần quyết định TL (thu hẹp catalog).
4. E-01: overhead ghi audit trên đường check-in thay đổi 3,6–17 ms ở p95 tùy lần đo; nên đo lại trên máy chuyên dụng ở BATCH-14.
5. Giữ partition khi DLT hỏng kéo dài làm trễ ingestion của partition đó; cần cảnh báo (BATCH-14) — số liệu ngưỡng chưa chốt (D-A14).
6. Giới hạn ngân sách từ chối ẩn danh (theo instance, trong bộ nhớ) như tài liệu handoff.
7. E2E chạy trên máy phát triển, một broker, không xác thực; chưa kiểm tải lớn hay nhiều replica relay.
8. Docker image chưa build thật sau khi đổi context (mới kiểm `docker compose config`).
9. Phạm vi BATCH-12B (dữ liệu lịch sử, kiểm tra kiến trúc, cutover, dọn dẹp) vẫn là điều kiện nghiệm thu bắt buộc, chưa thực hiện. BATCH-08 và VNPay vẫn không đụng tới.

## 7. Đánh giá sẵn sàng cho WP12-07 (Reconciliation và Replay)
Đường ingestion cho cả hai nguồn đã được chứng minh end-to-end với bằng chứng định lượng (đối chiếu id + fingerprint 100% qua mọi kịch bản lỗi trên). **Khuyến nghị tiến thẳng WP12-07 mà không cần thêm giai đoạn nghiên cứu kiến trúc**, với hai điều kiện đi kèm: (a) chạy hồi quy đầy đủ `clean verify -Pintegration-tests` ở đầu WP12-07 hoặc trước khi nghiệm thu; (b) TL quyết định `TICKET_REFUNDED` DENIED và các khoảng trống kiểm thử ở mục 5.
