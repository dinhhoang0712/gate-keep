# BATCH-12 – WP12-07 Reconciliation và Replay: báo cáo triển khai

Trạng thái: **đã triển khai và kiểm chứng có mục tiêu; chưa tự nghiệm thu** (chờ Technical Lead). Không stage/commit/tag/push.

## 1. Phạm vi và quyết định áp dụng
- TL "WP12-06 Final Closure" + "Regression Strategy Amendment": đóng 5 khoảng trống outcome, chuyển thẳng sang WP12-07, **hoãn full clean reactor regression** sang WP12-10 / cutover BATCH-12B.
- BATCH-08 đóng băng; không migration mới; không đụng `docker-compose.yml`, `.env`, Development dùng chung; VNPay không đổi; mọi thứ mới đều **tắt mặc định**.

## 2. Phần A – Đóng 5 khoảng trống outcome (kết quả thực thi)
| Cặp action/outcome | Test (đã chạy, pass 2026-12-16) |
|---|---|
| ADMIN_PASSWORD_THROTTLED / SUCCESS | `IdentityAuditIntegrationIT.repeatedWrongPasswordsOnTheOnlyActiveAdminThrottle…` |
| REFRESH_TOKEN_REVOKED / SUCCESS | `IdentityAuditIntegrationIT.logoutRecordsRefreshTokenRevoked…` |
| TICKET_REFUNDED / SUCCESS | `Wp1205AuditIT.refundingAReservationRecordsTicketRefundedOncePerIssuedTicket…` |
| TICKET_RESENT / SUCCESS | `Wp1205AuditIT.resendingATicketRecordsTicketResentWithTheRequesterRole…` |
| WAITLIST_ENTRY_CHANGED / SUCCESS | `Wp1205AuditIT.waitlistJoinOfferAndLeaveEachRecordOneWaitlistEntryChanged…` |

Mỗi test kiểm: kết quả nghiệp vụ thật (trạng thái DB), đúng một event nguồn bền vững, actor/resource/scope, payload qua `EnvelopeVerifier`, ngữ nghĩa transaction (rollback không để lại event; lặp lại không ghi thêm), không lộ QR/email/token thô.
- `TICKET_REFUNDED` chốt **SUCCESS-only** (đã đọc ngữ nghĩa chuyển trạng thái: ISSUED→REFUNDED chỉ là hệ quả hệ thống của hoàn tiền/hết hạn; từ chối nằm ở `PAYMENT_REFUND_REQUESTED DENIED`). Đã đồng bộ catalog (3 bản CSV + doc 07), classification; `audit-contract` 70 test pass (GoldenSync).
- **Ma trận outcome sửa lại**: chỉ 5 cặp trên là `VERIFIED_TEST_ASSERTED`. 70 dòng trước đây gắn `VERIFIED_*` chỉ vì file test nhắc cả action lẫn outcome nay hạ xuống `TEST_REFERENCED_ASSERTION_UNCONFIRMED` / `E2E_OBSERVED_TEST_ASSERTION_UNCONFIRMED`. **Còn tồn đọng:** xác nhận assertion cụ thể cho 70 dòng đó.

## 3. Phần B – WP12-07
### 3.1 Thiết kế đã cài đặt (theo doc 28)
- **API nguồn (identity-service, ticketing-platform)**: `GET /internal/audit-source/manifest?afterEventId&limit` (keyset theo `event_id`, tối đa 1000/trang, `limit<1`→400, mỗi trang một transaction READ COMMITTED chỉ đọc, trả `eventId, fingerprint, deliveryStatus, publishedAt, createdAt`, `nextAfterEventId`) và `GET /internal/audit-source/events/{eventId}` (envelope đã lưu hoặc 404).
- **Credential riêng, phạm vi hẹp**: header `X-Audit-Reconciliation-Credential`, so sánh hằng thời gian, ≥32 ký tự; chưa cấu hình → endpoint từ chối (401). Mỗi nguồn một credential (`AUDIT_RECONCILIATION_CREDENTIAL_IDENTITY` / `_TICKETING`); không dùng lại secret authority-check hay JWT người dùng (test xác nhận). Không route qua nginx (mặc định không có route `/internal`).
- **audit-service**: `Reconciler` (run → trang manifest → so khớp theo event_id + fingerprint → phân loại NOT_YET_PUBLISHED / PUBLISHED_NOT_INGESTED / IN_DLT / MISSING_IN_CENTRAL / CONFLICT / ORPHAN_IN_CENTRAL / SOURCE_UNAVAILABLE), `ReplayService`, `HttpSourceClient`, `ReconciliationRepository`, scheduler (`audit.reconcile.*`, mặc định tắt, auto-replay tắt).
- Không dùng MAX(sequence)/MAX(timestamp); tập hiệu được tính lại mỗi lần chạy nên commit muộn được phát hiện ở lần sau. Orphan không bị xoá; bản ghi conflict không bị ghi đè; item chỉ đóng khi event khớp/được replay (hoặc run-level SOURCE_UNAVAILABLE đóng khi một run COMPLETED), **không đóng theo tuổi**.
- **Replay** đi qua đúng pipeline ingest (`IngestionProcessor.processReplay`: verify schema/allowlist/fingerprint + kiểm tra source identity + insert idempotent); giữ nguyên eventId, fingerprint, occurredAt; không có vị trí Kafka; 404 ở nguồn → `UNRECOVERABLE`, item giữ mở, không tổng hợp gì; lỗi → dòng `audit_ingestion_failures` bền vững (không publish DLT). Replay chỉ sao chép bản ghi audit, không gọi lại bất kỳ nghiệp vụ hay quyết định admission nào.
- Checkpoint (`audit_source_checkpoints`) chỉ do run COMPLETED ghi, là bằng chứng của run đó, **không** là mốc bỏ qua.
- Metrics: `audit_reconciliation_runs_total{source,status}`, `audit_reconciliation_discrepancies_total{source,kind}`, `audit_replay_total{source,outcome}`.
- Thay đổi file hiện hữu: `IngestionProcessor` (tách `handle`, thêm `processReplay`), `IngestionFailureRepository` (tham số Integer/Long nullable), `application.properties` của 3 service (chỉ thêm khóa), `IngestFixtures` (public để dùng chung trong test).

### 3.2 Bằng chứng kiểm chứng (đã chạy)
| Phạm vi | Kết quả |
|---|---|
| `ReconciliationIT` (audit-service, PostgreSQL thật, role `audit_app`) | 11/11: khớp, ranh giới trang (page=3), phân loại 6 loại, lặp lại idempotent, commit muộn giữa run, orphan (+race lookup), SOURCE_UNAVAILABLE giữa run + credential bị từ chối, run bị gián đoạn → FAILED, replay (giữ định danh, idempotent, 404 UNRECOVERABLE), replay conflict/sai nguồn/rác, quyền runtime không xoá/sửa bằng chứng |
| `HttpSourceClientTest` | 5/5: header credential, 401/403/5xx ≠ trang rỗng, trang sai thứ tự/hỏng/cắt cụt không tin, 404 là câu trả lời còn lỗi khác thì không, timeout |
| `IdentityAuditIntegrationIT` (3 test manifest mới) | 27/27 tổng: credential, 401/400, duyệt trang kích thước 1/2/N/N+1/1000/100000 đều ra đúng tập, chỉ đọc, point lookup verify được, **giữ transaction (TC-AUD-013)**: chưa commit → vô hình, commit → xuất hiện dù id nhỏ hơn mọi id đã thấy |
| `AuditSourceEndpointIT` (ticketing) | 2/2: tương tự trên |
| E2E liên service, JAR thật, container cô lập (`phase07/e2e/recon-run-final.log`) | 41 assertion PASS, `FAILED: []`, container dọn sạch (`leftover: []`) |

E2E gồm: credential sai/chéo/secret authority → 401; trạng thái ổn định (manifest phân trang == ledger, checkpoint cả hai nguồn); relay nguồn tắt → NOT_YET_PUBLISHED (không thành MISSING dù quá SLA) rồi đóng khi khớp; mất publish → MISSING_IN_CENTRAL → auto-replay (fingerprint, occurredAt giữ nguyên, không vị trí Kafka, lặp lại không thêm gì, publish trễ là duplicate vô hại); orphan được báo và giữ lại; CONFLICT khi fingerprint nguồn bị giả lập đổi (trung tâm không đổi); credential bị từ chối / nguồn tắt → SOURCE_UNAVAILABLE, checkpoint không tiến, không bịa MISSING; phục hồi → COMPLETED; giữ transaction qua service thật. Kết thúc: chỉ còn mở đúng CONFLICT và ORPHAN cố ý.

Lịch sử chạy: lần 1 lỗi thật (item SOURCE_UNAVAILABLE cấp run không bao giờ đóng) → đã sửa (đóng `RECOVERED` khi run COMPLETED) + thêm assertion IT; lần 2–3 một assertion kịch bản R6 quá chặt (xem 4.2); lần 4 pass. Log lần 1 giữ làm `recon-run-1-superseded.log`.

## 4. Hạn chế còn lại (không che)
1. **Full clean reactor regression CHƯA chạy** (TL đã hoãn): nghĩa vụ nghiệm thu bắt buộc ở WP12-10 và cutover BATCH-12B. Chỉ chạy kiểm chứng có mục tiêu: audit-contract (70), audit-service (ReconciliationIT 11 + HttpSourceClientTest 5), IdentityAuditIntegrationIT 27, Wp1205AuditIT 17, AuditSourceEndpointIT 2, AccessDeniedAuditorCatalogTest 1. Các IT cũ khác (ingest IT, E-03/E-04 bản chạy trước) không được chạy lại riêng trong lượt này; E2E lần này lặp lại các tình huống conflict/orphan/outage ở mức reconciliation, không phải toàn bộ E-03/E-04 cũ.
2. **Độ trễ ingest sau khi kill cứng consumer**: ở R6 sự kiện commit muộn tới trung tâm sau >30 s và bị báo MISSING (đúng thiết kế với SLA 20 s của harness), rồi tự đóng `MATCHED`. Nguyên nhân dự đoán là Kafka chờ hết session của consumer bị kill cứng; **chưa xác minh bằng log**. Cần SLA thực tế theo vận hành (mặc định 10 phút) và đo lại ở BATCH-14.
3. CONFLICT/ORPHAN cố ý **không tự đóng** (cần quyết định con người); chưa có API/quy trình đóng thủ công (thuộc truy vấn/vận hành, BATCH-12B/WP12-08+).
4. Một run/nguồn được khóa trong JVM; nhiều instance audit-service có thể chạy trùng (unique index chặn item trùng; chưa có khóa phân tán). Run treo RUNNING được đóng FAILED sau 30 phút bởi run kế tiếp (không kiểm thử bằng kill thật giữa run – chỉ bằng IT chèn run cũ).
5. Chưa nối vào `docker-compose.yml`/`.env.example` (credential, URL nguồn) và nginx; việc đó thuộc cutover (hợp đồng chia sẻ, cần phê duyệt).
6. Replay chỉ xử lý MISSING_IN_CENTRAL; IN_DLT cần giải quyết thủ công. Replay lỗi không publish DLT (chỉ ghi failure row).
7. Hiệu năng/tải của reconciliation (trang 1000, nguồn lớn) chưa đo: đăng ký cho BATCH-14 cùng E-01 (overhead recorder được chấp nhận tạm, không có SLA sản xuất).

## 5. Truy vết nghiệm thu (cập nhật)
| AC | Bằng chứng |
|---|---|
| AC-35 (không dựa MAX seq/timestamp) | `anEventCommittedAtTheSourceMidRun…`, held-transaction IT ở cả hai service, E2E R6 |
| AC-36 (đối chiếu id+fingerprint) | `ReconciliationIT` (CONFLICT), E2E R4 |
| AC-37 (replay giữ định danh, idempotent) | `replayCopiesTheMissingEvent…`, E2E R3 |
| AC-43 (orphan/conflict không bị xoá/ghi đè) | `centralEventsTheSourceDoesNotHave…`, `replayOfAnEnvelopeThatDiffers…`, E2E R4 |
| TC-AUD-013 | IT held-transaction (identity + ticketing) + E2E R6 |
| Mới: credential riêng, phạm vi hẹp (D-A06) | IT 401/400, E2E R0 |
Trạng thái: PASS chỉ theo các test đã chạy ở mục 3.2; phần còn lại xem mục 4.

## 6. Mục đăng ký cho các batch sau
- WP12-10 / BATCH-12B cutover: **full clean reactor regression (`-Pintegration-tests`)**, xác nhận 70 dòng ma trận, wiring compose/env, vận hành đóng CONFLICT/ORPHAN.
- BATCH-14: kiểm thử tải/độ trễ lặp lại (recorder, reconciliation, ingest), đo SLA ingest thực.
- Dừng tại checkpoint phối hợp kế tiếp, chờ quyết định TL.
