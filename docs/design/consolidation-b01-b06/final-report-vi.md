# Báo cáo rà soát hợp nhất BATCH-01 → BATCH-06 — phát hành chỉ dùng thanh toán MOCK

Đối tượng đọc: Technical Lead (cổng duyệt) và Project Owner. Ngày rà soát: 2026-12-13. Phạm vi: chỉ đọc mã nguồn production và tài liệu đã nghiệm thu; chỉ ghi tài liệu mới vào `docs/design/consolidation-b01-b06/` và `docs/qa/consolidation-b01-b06/`.

**Nhãn bằng chứng:** [GIT] lệnh git; [ART] đọc/tính lại từ artifact; [SRC] đọc tĩnh mã/cấu hình; **[CHƯA-LIVE]** không chạy gì trên cơ sở dữ liệu, Kafka hay runtime. Mọi phát hiện về mã là *tĩnh*, không phải xác minh runtime.

## 0. Xác minh nền tảng

- Nhánh `main`; HEAD `01ad01fff18f9706ccfa13cce5d891aa7fbad530` **đúng** bằng checkpoint B06 được báo cáo [GIT]. `origin/main` = `d153b08` (B05); local trước 8 commit (chính là 8 commit B06) → B06 **chưa push**.
- 5 tag có chú thích (`batch-02…06-v1.0`) khớp commit đích; B01 là BA baseline nên không có tag.
- BA v2.1.1: 70 FR, 277 AC. Băm lại `requirements.json` và 59 file theo manifest: **khớp toàn bộ**; `docs/ba` không có thay đổi [ART].
- Migration V1–V18 đã nghiệm thu; **V19 chưa theo dõi, thuộc B07** [GIT]. Cây làm việc có 67 mục thay đổi của B07 (41 sửa, 26 chưa theo dõi); **mã `payment` và `catalog` không đổi so với HEAD**.
- `CR-SCOPE-002` chưa được dùng ở bất kỳ đâu → dùng được. Chỉ có `CR-SCOPE-001` (Web-first) và bản ghi cục bộ SCR-05-01 của B05 (hoãn cổng thanh toán ngoài, chưa sửa BA).

## 1. B01–B06 đã thực sự hoàn thành gì

| Batch | Trạng thái ghi nhận | Số liệu đã tính lại |
|---|---|---|
| B01 | BA v2.1.1 DECIDED_FOR_COURSE_SCOPE | 70 FR / 277 AC; băm khớp |
| B02 | ACCEPTED_WITH_DEFERRED | 77 TC: 76 PASS, 1 DEFERRED; 59/60 AC |
| B03 | ACCEPTED_WITH_DEFERRED | 148 TC: 145 PASS, 1 PARTIAL, 2 DEFERRED; 30 AC: 27 PASS, 3 PARTIAL |
| B04 | ACCEPTED_WITH_DEFERRED | 280 TC: 278 PASS, 1 DEFERRED, 1 SUPERSEDED; 28 AC PASS + 1 có assertion hoãn |
| B05 | MOCK/FREE chấp nhận, nhà cung cấp ngoài hoãn | 188 TC: 9 / 25 / 9 / 10 / 4 / 131 (**khớp chính xác** số báo cáo); không AC nào được tuyên bố PASS |
| B06 | ACCEPTED_WITH_DEFERRED | 140 TC: 138 PASS, 1 DEFERRED, 1 GAP; 803 test backend (số báo cáo, không chạy lại) |

Điểm cần nói thẳng: "accepted" ≠ "đã xác minh đầy đủ". B05 chỉ có 9/188 TC xác minh (đều là hồi quy test cũ).

## 2. Lỗi và nghĩa vụ còn lại (21 phát hiện, không có P0)

Quan trọng nhất (chi tiết `findings.csv`):

1. **F-01 (P1)** — `POST /api/payment/vnpay/sync/{txnRef}` gọi `provider.query()` ra ngoài **mà không kiểm tra** `vnpay.recovery-enabled`. Web `PaymentResult.jsx` và mobile (`checkout/[id].tsx`, tự động) đều gọi được. Khi bean VNPay tồn tại (cấu hình Dev của B05 có `vnpay.enabled=true`), chủ sở hữu payment lịch sử mở trang kết quả có thể kích hoạt một lệnh querydr thật. Mâu thuẫn với "không kích hoạt lại xử lý thanh toán ngoài".
2. **F-02 (P1)** — bảo vệ `forceOutcome`/MOCK chỉ nằm ở guard `VNPAY_PRODUCTION`; bản phát hành MOCK-only không bao giờ dùng giá trị đó nên guard vô hiệu; `.env.example` lại đặt `TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME=true`. Khi bật, mọi buyer đã đăng nhập ép được MOCK thành công.
3. **F-04 (P1)** — BRule-020 tính doanh thu từ thanh toán "simulated/sandbox", nhưng B05 `SUP-ENV-04` và B06 `XB-B11-01` dự kiến "chỉ VNPAY_PRODUCTION là doanh thu" → dashboard của bản MOCK-only sẽ bằng 0. Phải quyết định trước B11.
4. **F-07 (P2)** — 179/188 TC của B05 chưa xác minh; trong đó **57 bất biến tài chính/bảo mật chưa có bằng chứng theo TC + 22 một phần** (79 dòng P1).
5. F-03 (MOCK success-rate 0,9 → 10% giao dịch MOCK thất bại ngẫu nhiên), F-05 (không có cảnh báo bền vững 5 phút cho payment lịch sử khi recovery tắt), F-06 (hai điều kiện chấp nhận B05 chưa có văn bản quyết định riêng của TL), F-10 (B07 sửa file bảo mật dùng chung và 5 assertion của `Batch06LifecycleIT`: `TICKET_VOIDED`→`EVENT_CANCELLED`), F-12/F-15/F-17/F-18/F-19 và các mục P3.

Quan sát bổ sung: không có thành phần "Provider Simulator" triển khai được; simulator chỉ là bản giả VNPay có ký trong mã test + MOCK adapter (F-14, cần TL xác nhận).

## 3. Tác động của quyết định MOCK-only

BA đã khá tương thích: ràng buộc SRS C-01 ("VNPay sandbox **or mock**"), máy trạng thái payment đã có `FREE or mock success`, ma trận phân quyền không nhắc VNPay. Thay đổi hẹp: AC-PAY-01-01 nói "VNPay mode", BRule-008/PD-12/bảng quyết định/CT-03,09,15 gắn với VNPay, và ngữ nghĩa doanh thu. Không FR nào bị xóa/đánh số lại. Đề xuất `CR-SCOPE-002` (tài liệu 03) chỉ là đề xuất; BA gốc không bị sửa.

Giảm: cổng Sandbox (9 TC), tunnel, merchant, hoàn tiền nhà cung cấp, tối đa 10 TC chỉ-ngoài. **Không** giảm: 153 TC còn yêu cầu, 79 bất biến tài chính/bảo mật, bảo vệ payment lịch sử.

## 4. FR và AC bị ảnh hưởng chính xác

- **Trực tiếp (10 FR / 42 AC):** FR-PAY-01…10.
  - Giữ cho phát hành (20 AC): AC-PAY-01-02..05, 02-01..04, 03-01..04, 07-02, 08-01..03, 09-01..03, 10-07.
  - Sửa (1): AC-PAY-01-01 (thêm biến thể MOCK; biến thể VNPay loại khỏi nghiệm thu phát hành).
  - Chỉ simulator (17): AC-PAY-04-01..03, 05-01..03, 06-01, 06-03, 06-05, 06-07, 07-03, 10-01..06.
  - Bảo vệ lịch sử (3): AC-PAY-06-02, 06-04, 06-06.
  - Loại khỏi nghiệm thu phát hành (1): AC-PAY-07-01.
- **Gián tiếp (14 FR cần làm rõ/hồi quy):** FR-RES-03/04/05, FR-EVT-03, FR-EVT-10, FR-TKT-01/02/06/08, FR-CPN-03, FR-RPT-01/02, FR-NTF-02, FR-IDN-05.
- 46 FR còn lại không bị ảnh hưởng.

## 5. Chức năng thanh toán cần giữ (RETAIN_REQUIRED / QA_ONLY / HISTORICAL)

33 thành phần được phân loại (`payment-component-classification.csv`), **không xóa mã nào**. Giữ bắt buộc: checkout MOCK, hoàn tất FREE, capability registry, vòng đời/identity payment, outbox → cấp vé, tra cứu buyer/admin, financial cases + disposition phi tài chính, các adapter bảo vệ giữ chỗ/hủy sự kiện, guard hoàn tiền (D-15, dòng dõi, F-09). Chỉ QA: hook `forceOutcome`, simulator trong test, seeder dataset. Tương thích lịch sử: IPN, engine đối soát, `VnpayGateway`, provider events, migration V3/V6/V13/V17.

## 6. Tích hợp ngoài cần loại khỏi phát hành

Khởi tạo VNPay (đã tắt mặc định), thực thi hoàn tiền nhà cung cấp (`refund-enabled=false`), recovery theo lịch (`recovery-enabled=false`), tunnel/IPN proxy, truststore VNPay, 9 TC Sandbox (giữ DEFERRED_EXTERNAL, không PASS), MoMo/ZaloPay/Stripe. Lưu ý: bản nháp `docs/design/zalopay/` mà SCR-05-01 nhắc tới **không tồn tại** trong repo (F-08).

Kiểm toán phơi nhiễm (tĩnh, tài liệu 06): khởi tạo VNPay, hoàn tiền, job theo lịch, API khởi tạo thay thế đều **PASS_STATIC**; recovery và forceOutcome là **CONDITIONAL** vì F-01/F-02. Không có xác minh runtime.

## 7. Bảo toàn payment VNPay lịch sử

`d6344a95-3f9e-476f-8191-be5268d0a915` / reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`: lần ghi nhận gần nhất (B06, 2026-12-12) là PENDING / VNPAY_SANDBOX / 12.000.000 đơn vị nhỏ nội bộ (= 120.000 VND theo D-14) / refund NONE / reconciliation SCHEDULED / vé RESERVED, không đổi trước–sau hồi quy. **Không truy vấn lại** trong lần rà soát này. Không xóa, không ép FAILED, không nhả tồn kho, không sửa provenance, không mô phỏng callback, không đánh dấu REFUNDED. Rủi ro đang mở: F-01 và F-05. Kế hoạch kiểm tra live (chỉ đọc, không lưu lượng nhà cung cấp) ở tài liệu 07 mục 6, cần TL xác nhận lịch (D-07).

## 8. Nợ QA B05

Số liệu báo cáo đã được tính lại và **khớp** (188 = 9 + 25 + 9 + 10 + 4 + 131). Phân loại 188 TC (`b05-test-case-reconciliation.csv`): 33 MOCK/FREE, 62 simulator, 39 tích hợp dùng chung, 28 tương thích lịch sử, 2 bị thay thế (cần test thay thế: `TC-PAY-01-01-M` và ánh xạ SUP-LG-13), 14 nghĩa vụ batch sau, 10 chỉ-nhà-cung-cấp-ngoài. Bằng chứng B06 chỉ được ghi là *ứng viên* cho 17 TC (cần rà soát mức assertion): B06 không ghi mã TC của B05; 100/100 băm file test B06 khớp HEAD (96 khớp cây làm việc, 4 file bị B07 sửa). **Không TC nào đổi trạng thái, không TC nào PASS vì nhà cung cấp bị loại.** Danh sách assertion còn lại: 179 dòng (P1 79, P2 74, P3 16, P4 10).

## 9. B06: cấp vé và an toàn vé

Hoạt động độc lập với nhà cung cấp: vé được cấp từ sự kiện outbox `payment-completed`, MOCK/FREE dùng cùng đường. Giữ nguyên: enum `RESERVED/ISSUED/CANCELLED/VOID/REFUNDED/TRANSFERRED` (**không có USED**; việc dùng vé là bản ghi check-in), QR RS256 chỉ chứa id mờ, V18 (dòng dõi, tối đa 2 lần chuyển, cutoff 60 phút), QR cũ bị từ chối, VOID chỉ từ ISSUED và không ngụ ý hoàn tiền, `REFUNDED` chỉ khi tiền được xác nhận (F6-03), đóng phi tài chính cho MOCK/FREE, cổng online từ chối vé của sự kiện đã hủy. **Không trình bày MOCK/FREE là hoàn tiền thật.** Còn mở: TC-ND-05 → B11, TC-TKT-08-S1 → B12, D-15 → B08. Bất thường lịch sử (274 + 52 voided mồ côi, 8 check-in mồ côi) giữ nguyên; chênh 346 vs 350 được đối chiếu từ artifact: 346 = 326 + 6 + 14 lúc lập manifest (16:31Z), 350 = 326 + 6 + 18 sau hai lượt fixture live muộn hơn (16:52Z, 16:54Z) — **chưa truy vấn DB thật**.

## 10. Độ phủ yêu cầu APP-07

Ưu tiên theo đề bài gốc (chi tiết `assignment-traceability.csv`):

| Hạng mục | Tình trạng |
|---|---|
| Event, Ticket, đồng thời (đặt chỗ/vé) | mạnh, đã nghiệm thu |
| Thanh toán mô phỏng | đã cài đặt; **nợ QA** (179 TC) |
| QR ký RS256 | phát hành đã nghiệm thu; xác minh ở B07 |
| Check-in, chống trùng, audit | **B07 đang làm, chưa nghiệm thu** |
| Hàng đợi offline, test offline | **chưa nghiệm thu (B08)** |
| Dashboard | **chưa (B11)**; vướng F-04 |
| Clock-skew | **khoảng trống**: BA không có FR/AC riêng (D-10) |
| Load test | **chưa chạy cho bản phát hành (B16, CT-13)** |

Nhận xét: phần lớn công việc còn lại của đề bài nằm ở B07, B08, B11, B16 — việc loại bỏ VNPay giải phóng nguồn lực cho các mục này.

## 11. Thay đổi triển khai cần thiết (chưa làm gì)

1. F-01: chặn `vnpay/sync` theo công tắc recovery (+ IT âm tính) và/hoặc build phát hành với `vnpay.enabled=false`.
2. F-02: `.env.example` đặt `ALLOW_FORCE_OUTCOME=false`; guard khởi động theo hồ sơ phát hành.
3. F-03: quyết định success-rate MOCK.
4. Delta BA 2.1.2 theo CR-SCOPE-002 (không sửa v2.1.1).
5. Quyết định ngữ nghĩa doanh thu trước thiết kế B11.
6. Ghi nhận chính thức hai điều kiện chấp nhận B05.

## 12. Kế hoạch khắc phục ưu tiên

1) quyết định D-01…D-06 → 2) F-01/F-02 → 3) nghiệm thu B07 → 4) B08 (offline, clock-skew, D-15) → 5) B11 (dashboard) → 6) chạy song song 79 TC P1 của B05 → 7) B12 (đối soát bất thường, cảnh báo) → 8) B13/B09/B10 → 9) B14 → 10) B15/B16 + kiểm tra live. Chi tiết tài liệu 11.

## 13. Các quyết định cần Technical Lead

14 quyết định D-01…D-14 (tài liệu 12). Tối thiểu để tiến: **D-01** (duyệt CR-SCOPE-002 và ghi nhận điều kiện B05), **D-02** (đóng lỗ hổng sync). Còn lại gồm D-03 (forceOutcome), D-04 (success-rate), D-05 (doanh thu), D-06 (ngoại lệ AC-PAY-06-04/06), D-07 (lịch kiểm tra live), D-08 (định nghĩa simulator), D-09 (rà soát sửa đổi của B07), D-10 (clock-skew), D-11 (ủy quyền dọn bất thường), D-12 (loại hoàn tiền nhà cung cấp), D-13 (SUP-MG-09), D-14 (quy ước TC thay thế).

## 14. Có batch đã nghiệm thu nào thực sự phải mở lại không?

**Không.** Không có khuyết tật vật chất nào được chứng minh làm sai hành vi đã nghiệm thu. B05 cần *hiệu chỉnh có phạm vi* (F-01, F-02) và hoàn tất bằng chứng, không cần mở lại thiết kế. B01 chỉ cần tài liệu delta; B02, B03, B04, B06 không bị ảnh hưởng.

## 15. Giới hạn và trung thực

- Không build, không chạy test, không truy vấn DB, không khởi động runtime, không Kafka, không cài phụ thuộc, không stage/commit/tag/push, không tạo branch/worktree; không đọc `.env` thật.
- Tất cả con số "đã tính lại" lấy từ CSV/JSON trong repo; số 803 test và trạng thái payment lịch sử là số **được báo cáo** trong bằng chứng B06, chưa kiểm lại.
- Phân loại TC theo quy tắc xác định (`generators/gen_b05.py`); quy tắc có thể bị TL chỉnh, khi đó chạy lại script.
- Không dừng việc của B07; không chạm vào các file B07 đang sửa.
- Dừng tại cổng rà soát của Technical Lead. Chưa bắt đầu triển khai.
