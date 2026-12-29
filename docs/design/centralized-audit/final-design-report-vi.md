# Báo cáo kiến trúc đã hiệu chỉnh (Vòng 2, baseline v1.1): Centralized Audit Service

> **Trạng thái: ĐỀ XUẤT vòng 2, chờ Technical Lead duyệt. Không tự duyệt, không triển khai.** Hướng kiến trúc đã được TL phê duyệt (`ARCHITECTURE_DIRECTION_APPROVED`); các thay đổi thiết kế chi tiết dưới đây là đề xuất. Giai đoạn này chỉ thiết kế: không sửa mã production, không tạo/áp dụng migration, không tạo service hay topic Kafka, không cài dependency, không truy cập hay thay đổi DB/runtime dùng chung, không stage/commit/branch, không đụng B07/B08. Chỉ ghi trong `docs/design/centralized-audit/` và `docs/qa/centralized-audit/`. Báo cáo vòng 1 được giữ lại tại `final-design-report-vi-round1.md`.
> Quy ước: **VERIFIED** = đã đọc/chạy trong phiên này; **PROPOSED** = đề xuất; **UNVERIFIED** = chưa kiểm chứng ở runtime; **EXPERIMENT** = phải chứng minh trong môi trường cô lập trước khi triển khai.

## 0. Điều cần nói trước (blocker B-01)
Yêu cầu nhắc tới "R2-01 đến R2-15 đã phát hành trước đó", nhưng **nội dung 15 mục này không có trong repo, không có trong cuộc trò chuyện và không có trong chỉ thị** (đã tìm `R2-01`/`R2-15` trong `docs/`: không có kết quả). Tôi **không đoán** nội dung. Thay vào đó: mọi hạng mục ưu tiên A–I của chỉ thị đã được giải quyết đầy đủ (mục 2–10), và `26-Technical-Lead-Round-2-Review.md` có sẵn bảng khung R2-01…R2-15 để điền ngay khi bạn gửi danh sách. **Chưa có disposition từng mục R2 nào được khẳng định.**

## 1. Disposition 18 quyết định (D-A01…D-A18)
Chỉ những quyết định có disposition trong chỉ thị mới được ghi là đã duyệt; phần còn lại là **OPEN**, không suy diễn ý nghĩa hay phê duyệt.

| Id | Quyết định | Disposition | Hệ quả thiết kế |
|---|---|---|---|
| D-A01 | Audit Service độc lập | **APPROVED** | Giữ service mỏng; phương án module chỉ còn là lịch sử |
| D-A02 | Database logic `audit_service` riêng | **APPROVED** | TL chưa quyết topology instance (chung vs container riêng); khuyến nghị giữ: chung ở dev |
| D-A03 | Ledger nguồn bền; tách nội dung bất biến khỏi trạng thái giao nhận | **APPROVED** | `audit_source_event` + `audit_delivery_state` (doc 27) |
| D-A04 | Tối thiểu hóa dữ liệu theo action; mặc định không email/IP | **APPROVED** | allowlist theo action ở B12 |
| D-A05 | Đọc audit theo phạm vi Organizer | OPEN | ADMIN-only chỉ là giả định làm việc |
| D-A06 | Credential service-to-service riêng, quyền tối thiểu | **APPROVED** | thay đề xuất "API key" của v1.0; loại credential còn mở |
| D-A07 | Mục tiêu độ trễ đọc | OPEN | p95 < 30 giây vẫn là đề xuất chưa đo |
| D-A08 | Không tự động xóa ledger nguồn / audit_events trong MVP | **APPROVED** | bỏ hẳn cơ chế cleanup có rào chắn của v1.0 |
| D-A09 | Event bắt buộc không bị sampling; traffic ồn của thiết bị lạ cần chính sách riêng | **APPROVED** | mục mở mới XA-22 |
| D-A10 | Cấu trúc role DB | OPEN | danh sách role ở doc 16 vẫn là đề xuất |
| D-A11 | Checkpoint chống giả mạo bằng mật mã | **DEFERRED** | không tạo `audit_integrity_checkpoints`; ký envelope cũng hoãn |
| D-A12 | Audit truy cập dữ liệu nhạy cảm và export; bảng riêng không bắt buộc | **APPROVED** | self-event trong `audit_events`; `audit_access_logs` DEFERRED |
| D-A13 | Export đồng bộ có giới hạn | **APPROVED_WITH_CONDITIONS** | giới hạn cuối cần chứng minh bằng đo workload |
| D-A14 | Ngưỡng cảnh báo DLT / thời gian pause tối đa | OPEN | chỉ đề xuất metric, không đề xuất ngưỡng |
| D-A15 | Xác thực/mã hóa Kafka | OPEN | đã đánh giá theo yêu cầu (doc 29), chưa quyết |
| D-A16 | Hiện thực canonicalization / dependency | OPEN | quy tắc đã chốt; đề xuất bộ canonicalizer nội bộ, dùng thư viện cần duyệt |
| D-A17 | Số migration suy ra từ checkpoint đã nghiệm thu; không sửa migration đã áp dụng | **APPROVED** | không số nào được giả định (V19 là mã B07 chưa tracked) |
| D-A18 | Phạm vi import lịch sử | OPEN | mặc định: không import, không bịa |

Tổng: 9 APPROVED, 1 APPROVED_WITH_CONDITIONS, 1 DEFERRED, 7 OPEN.

## 2. Kiến trúc ledger nguồn cuối cùng (Area A, doc 27)
**Vấn đề đã kiểm chứng:** relay hiện tại `relayPendingEvents()` là `@Transactional`, lấy tối đa 100 dòng `FOR UPDATE SKIP LOCKED` rồi gọi `kafkaTemplate.send(...).get(5s)` **bên trong** transaction đó, tức giữ khóa dòng và connection DB suốt thao tác mạng. Không sao chép mẫu này.

- **`audit_source_event` (BẤT BIẾN)**: `source_seq BIGSERIAL`, `event_id UUID UNIQUE`, `fingerprint`, `envelope JSONB`, `occurred_at`, `created_at`. Trigger chặn UPDATE/DELETE/TRUNCATE; không role nào có quyền đó.
- **`audit_delivery_state` (KHẢ BIẾN)**: `event_id` (FK cùng DB), `status ∈ {PENDING, CLAIMED, PUBLISHED}`, `claim_owner`, `claim_token`, `lease_expires_at`, `attempts`, `next_attempt_at`, `last_error`, `published_at`.
- **Tạo nguyên tử:** cả hai dòng được INSERT trong transaction nghiệp vụ (hoặc `REQUIRES_NEW` cho thao tác bị từ chối/thất bại); rollback thì cả hai mất. Insert ledger là câu lệnh **cuối** của transaction, không khóa dòng dùng chung nào.
- **Relay (không giữ khóa DB khi gọi Kafka):**
  1. **T1 claim (ngắn):** chọn các dòng `PENDING` hoặc `CLAIMED` đã hết lease bằng `FOR UPDATE SKIP LOCKED`, đặt `CLAIMED` + `claim_token` mới + `lease_expires_at = now() + lease`, COMMIT.
  2. **Gửi Kafka** (`acks=all`, idempotence, `delivery.timeout.ms` có giới hạn), **không có transaction nào đang mở**.
  3. **T2 ack (ngắn):** `UPDATE ... SET status='PUBLISHED' WHERE event_id=? AND claim_token=? AND status='CLAIMED'`. 0 dòng bị ảnh hưởng nghĩa là lease đã mất: vô hại (trùng lặp được consumer hấp thụ).
  4. Gửi lỗi: về `PENDING`, `next_attempt_at` theo backoff.
- Thời gian lease dùng `now()` của DB (một đồng hồ duy nhất). Tham số đề xuất (chờ E-02): batch 100, lease 60 s, backoff 1 s → 5 phút.
- **Không đảm bảo thứ tự** giữa các event; consumer không được dựa vào thứ tự.
- **Event chuyển trạng thái duy nhất** (thu hồi thiết bị, void vé, hủy event…) dùng `event_id` xác định (UUID theo tên của resource + transition) để hai đường mã không thể tạo hai bản ghi vĩnh viễn.

## 3. Thuật toán đối soát chính xác (Area B, doc 28)
**Sai sót của v1.0 đã loại bỏ:** `BIGSERIAL` cấp phát lúc insert, không theo thứ tự commit; giao dịch T1 có thể lấy seq 100, T2 lấy 101 và commit trước, T1 commit sau vài phút. Watermark theo seq hoặc cửa sổ 120 giây sẽ bỏ sót vĩnh viễn. **`MAX(source_seq)`, thứ tự seq và cửa sổ thời gian không còn dùng cho tính đúng đắn.**

**Nguyên tắc:** tính đầy đủ là hiệu tập hợp `event_id` trên **toàn bộ phạm vi**, tính lại mỗi lần chạy; không mang trạng thái "đã kiểm đến đâu" sang lần sau.

```
run = tạo audit_reconciliation_runs(source, started_at, RUNNING); cursor = null
lặp:
  page = GET /internal/audit-source/manifest?afterEventId=cursor&limit=1000   (sắp theo event_id, keyset)
  lỗi gọi nguồn -> run=SOURCE_UNAVAILABLE, DỪNG (không sinh MISSING từ trang lỗi)
  central = các event_id của nguồn đó trong audit_events thuộc khoảng (cursor, hi]
  so khớp hai danh sách đã sắp:
     có ở nguồn, không có trung tâm   -> phân loại (NOT_YET_PUBLISHED / PUBLISHED_NOT_INGESTED / IN_DLT / MISSING_IN_CENTRAL)
     có cả hai, fingerprint khác      -> CONFLICT
     có cả hai, giống                 -> khớp, đóng item đang mở
     chỉ có ở trung tâm               -> tra điểm GET /internal/audit-source/events/{id}; 404 => ORPHAN_IN_CENTRAL
  cursor = hi
đến trang cuối;  run=COMPLETED;  ghi checkpoint (thông tin, không phải watermark)
```

**Chứng minh ngắn:** event e commit lúc t sẽ được kiểm bởi lần chạy **bắt đầu sau t** (trang đọc READ COMMITTED sau t), bất kể thứ tự seq, thời gian giao dịch hay thời gian trôi qua. Lần chạy trước t có thể không thấy e nhưng không để lại trạng thái nào che e.
Các nhãn phân loại (tuổi, SLA) chỉ mang tính vận hành; item mở không bao giờ bị đóng vì quá hạn. `DUPLICATE` là chỉ số (metric), không lưu từng dòng vì `audit_events` append-only (ngoại lệ cần TL chấp nhận). `ORPHAN_IN_CENTRAL` là loại thứ 8, thêm do mô hình đe dọa Kafka. Event của chính audit-service không đối soát.
Chi phí O(N) mỗi lần chạy (1.000 dòng/trang); các tối ưu chính xác (digest theo bucket, nhịp giao dịch `xid8`) được ghi nhận nhưng **hoãn**, không cần cho MVP (đo bằng E-04).

## 4. Ngữ nghĩa phục hồi sự cố
| Điểm hỏng | Trạng thái | Phục hồi |
|---|---|---|
| Trước commit nghiệp vụ | không có gì | không cần |
| Sau commit, trước claim | `PENDING` | claim kế tiếp |
| Worker chết sau claim / trong lúc gửi / sau khi gửi trước ack | `CLAIMED` | hết lease → claim lại → gửi lại (trùng lặp được hấp thụ) |
| Worker chậm ack sau khi bị claim lại | token lệch | UPDATE 0 dòng, không lùi trạng thái |
| Consumer chết trước commit DB / sau commit trước offset | offset chưa commit | nhận lại; idempotent, một dòng |
| **Audit DB lỗi dài (kể cả vượt `max.poll.interval`)** | — | consumer **pause partition và vẫn poll**, retry vô hạn; **không** DLT, không bỏ event; hết lỗi thì xả backlog |
| Kafka hết retention / mất topic | ledger còn | đối soát thấy MISSING_IN_CENTRAL → kéo từ endpoint nguồn qua cùng đường validate |
| Restore audit DB cũ hơn | ledger còn; offset Kafka đi trước DB | khôi phục vào DB **mới**; chạy đối soát đầy đủ; mọi event sau bản backup thành MISSING → kéo về; hội tụ về 0 item mở |
| Restore DB nguồn cũ hơn trung tâm | bản trung tâm | `ORPHAN_IN_CENTRAL` (SOURCE_LEDGER_REGRESSION); không xóa, không tái tạo ledger; TL quyết định |

Ghi chú: self-event của audit-service (export/replay/đọc nhạy cảm) chỉ tồn tại ở trung tâm nên **bắt buộc backup trung tâm**.

## 5. Độ tin cậy và bảo mật Kafka (Areas C và D, doc 29)
**Đã kiểm chứng (VERIFIED):** Boot 3.3.10 → kafka-clients **3.7.2**, spring-kafka **3.2.8** (BOM và jar trong `.m2`, đọc không cài); broker `cp-kafka:7.5.0` + ZooKeeper, một broker; **không có** `NewTopic`/`KafkaAdmin`, compose không cấu hình auto-create hay retention (chỉ script QA cô lập đặt auto-create); producer chỉ cấu hình serializer (acks/idempotence để mặc định thư viện: ≥3.0 là acks=all + idempotence, **phải xác nhận bằng test**); outbox của identity **không bao giờ bị xóa** (không có mã xóa); listener PLAINTEXT, cổng broker bind 127.0.0.1 nhưng mọi container trong mạng compose đều ghi được; cổng identity 8087 và ticketing 8091 mở trên mọi interface.

**Bẫy đã phát hiện:** `DeadLetterPublishingRecoverer` gửi sang `<topic>.DLT` **cùng số partition**; DLT tự tạo chỉ có 1 partition → lỗi ở partition 2 sẽ nhắm tới partition không tồn tại (UNVERIFIED ở runtime, E-06). Vì vậy topic audit phải được cấp phát tường minh, DLT ≥ source.

**Phân loại lỗi của audit consumer (handler riêng, không dùng handler 30 giây chung):** TRANSIENT (DB/kết nối/deadlock/timeout) → retry vô hạn + pause, **không bao giờ DLT**; VALIDATION / INTEGRITY / SOURCE_MISMATCH → failure row đã làm sạch + DLT đã làm sạch; UNEXPECTED → retry có giới hạn rồi cách ly + cảnh báo; không ghi được failure row do DB chết → coi là TRANSIENT. Consumer tự parse và **không chuyển tiếp văn bản exception** (Jackson trích đoạn input, header DLT mặc định mang exception message/stack → có thể làm lộ bí mật).

**Xác thực producer:** trường `sourceService` và SHA-256 không xác thực producer (fingerprint công khai, không có khóa). Đánh giá 5 phương án (chung + PLAINTEXT; topic theo nguồn; + SASL/SCRAM + ACL; mTLS; ký envelope). **Khuyến nghị:** topic theo nguồn `audit.events.identity.v1` / `audit.events.ticketing.v1` ngay bây giờ (chi phí gần 0, là điều kiện cho ACL, consumer kiểm `SOURCE_MISMATCH`), SASL/SCRAM + ACL làm đích nếu E-08 chứng minh khả thi; mTLS và ký envelope hoãn. **Rủi ro còn lại nếu chưa có ACL:** bất kỳ tiến trình nào chạm được `broker:29092` có thể phát event giả; chỉ **phát hiện sau** (ORPHAN_IN_CENTRAL / INTEGRITY_CONFLICT), không ngăn được. D-A15 vẫn OPEN.

## 6. Chiến lược khôi phục database (Area E, doc 30)
Không có xóa tự động ở bất kỳ đâu (D-A08). Đối soát thành công **không** phải giấy phép xóa nguồn phục hồi duy nhất. Khôi phục không phụ thuộc offset hay checkpoint: là hiệu tập hợp `event_id` thuần túy nên checkpoint cũ không thể gây bỏ sót. Backup trung tâm bằng `pg_dump` (+ lịch sử Flyway) theo `docs/postgres-migration.md`, chỉ khôi phục vào DB/volume **mới**, không xóa volume. Ledger nằm trong backup DB nguồn; chu kỳ backup nguồn không được thấp hơn trung tâm.

## 7. Fingerprint chuẩn (Area F, doc 06 + `canonicalization-vectors.json`)
Quy tắc v1.1: parse nghiêm ngặt (từ chối khóa trùng, surrogate đơn lẻ, phẩy thừa, NaN, nội dung thừa); **chỉ số nguyên** |n| ≤ 2^53−1, từ chối `-0`, phân số, mũ; mọi trường luôn hiện diện, giá trị không rõ là `null` rõ ràng (vắng mặt là không hợp lệ); timestamp đúng `YYYY-MM-DDTHH:mm:ss.SSSZ` do **producer** chuẩn hóa (cắt bớt, không làm tròn), consumer không chuẩn hóa mà từ chối dạng sai; **không chuẩn hóa Unicode** (NFC ≠ NFD, có chủ đích); escape theo RFC 8785; thứ tự khóa theo UTF-16.

**Đã chạy trong giai đoạn này:** 34 vector (Unicode BMP/astral, escape, số, khoảng trắng, thứ tự khóa UTF-16, NFC/NFD, khóa trùng, float, số quá lớn, surrogate đơn, timestamp, 6 phép chuẩn hóa thời gian) → **Python và Node (cài đặt độc lập) cho kết quả giống nhau 34/34**; schema JSON: 6 fixture hợp lệ (có Unicode/escape) đều qua và khớp fingerprint, 15 fixture không hợp lệ đều bị từ chối. **Java: NOT_EXECUTED, không tuyên bố tương thích** cho đến khi TC-AUD-043 (Jackson `STRICT_DUPLICATE_DETECTION` + writer riêng) qua cả 34 vector.

## 8. Tương thích B07/B08 (Area G, doc 31)
Quy tắc: **một transition, một bản ghi bền vững có thẩm quyền, một audit event suy ra từ nó.** B07 CLOSURE-05 (durable revoke) vẫn đang OPEN: nếu thêm `revoked_by` thì event phát trong cùng transaction khi `transitioned=true`; nếu chọn `checkin_device_audit` thì bản ghi đó là nguồn có thẩm quyền và audit chỉ suy ra; nếu không chọn gì thì AE-DEV-002 không được dùng ledger audit để âm thầm trở thành kho duy nhất. Event id xác định + `UNIQUE(event_id)` chặn hai bản ghi cạnh tranh; retry idempotent không phát event chuyển trạng thái.

Giữ nguyên: định danh request toàn cục V19 (`idempotency_key`, `request_fingerprint`), guard tài chính (`payment_requests_guard`, disposition append-only, VNPay được bảo vệ), khóa admission (thứ tự L0>A>G>L1>L2>L5>L3>L4>L6>L7; insert ledger là câu lệnh cuối, không khóa dòng chung) và D-15. Quan sát offline `OBSERVED`/provisional **không bao giờ** thành `ACCEPTED` chính thức (schema và CHECK DB cấm; kết quả chính thức sau sync là event riêng, nối bằng `causationId`). B08 hiện chỉ là hợp đồng, chưa có dữ liệu thật.

## 9. Định tuyến NGINX (Area H, doc 32)
Dùng lại `frontend/nginx.conf`; **không** có Spring Cloud Gateway. Namespace `/api/admin/audit/**` (cùng kiểu với `/api/admin/payments` đang có; không có phân đoạn phiên bản). Thêm một `location ^~ /api/admin/audit/` (có `limit_req`) và `location ^~ /internal/ { return 404; }`. Thứ tự ưu tiên: nginx chọn **tiền tố dài nhất**, nên `^~ /api/admin/audit/` thắng `^~ /api/` bất kể thứ tự khai báo; `/api/admin/payments`, `/api/user`, `/api/**` không đổi. Đường dẫn nội bộ `/internal/audit-source/**` ở identity/ticketing không bao giờ đi qua nginx; do cổng 8087/8091 mở trên host nên endpoint nội bộ **bắt buộc** có credential service riêng (D-A06), từ chối JWT người dùng, chỉ đọc. Chưa áp dụng gì (hợp đồng dùng chung, chờ duyệt ở B12).

## 10. Kiểm kê QA đã chỉnh (Area I)
- Test: **39 → 46** (tất cả `NOT_EXECUTED`). **12 test hiện có được bổ sung assertion** (không nhân đôi), **2 test được đổi mục đích** (TC-AUD-016: "cleanup guard" → "không có đường xóa" vì D-A08; TC-AUD-020 gồm kết quả Python/Node và cũng được thêm assertion), 25 test giữ nguyên, **7 test mới** chỉ khi không test cũ nào chứa được: TC-AUD-040 (không khóa DB khi gửi Kafka), 041 (lease/stale token), 042 (cấu hình producer hiệu lực + cấp phát topic), 043 (vector Java), 044 (phân loại lỗi consumer), 045 (khóa B07/D-15 khi bật ledger), 046 (định tuyến nginx).
- Tiêu chí nghiệm thu: **30 → 50** (AC-31…AC-50), mỗi cái ánh xạ tới test; `round2-test-reconciliation.csv` ghi hành động (NEW_TC / EXTENDED_ASSERTION / COVERED_ROUND1) cho từng AC.
- Ma trận lỗi: **24 → 33** kịch bản (F-25…F-33 mới; F-06, F-13…F-16, F-18 viết lại).
- Nguồn bằng chứng: 28 → 37 (SRC-29…SRC-37). Thí nghiệm bắt buộc: E-01…E-12, **tất cả NOT_EXECUTED**.

## 11. Cơ sở dữ liệu baseline (doc 04)
Nguồn (`identity_service`, `ticketing_platform`): `audit_source_event`, `audit_delivery_state`. Trung tâm (`audit_service`) đúng 5 bảng REQUIRED_MVP: `audit_events`, `audit_ingestion_failures`, `audit_reconciliation_runs`, `audit_reconciliation_items`, `audit_source_checkpoints` (+ lịch sử Flyway). Không tạo: `audit_access_logs`, `audit_export_jobs`, `audit_integrity_checkpoints` (DEFERRED), `audit_retention_runs` (REJECTED). Self-event dùng một đối tượng sequence (không phải bảng). `audit_source_checkpoints` được định nghĩa lại: chỉ thông tin của lần chạy đầy đủ gần nhất, **không** phải watermark và **không** phải giấy phép xóa.

## 12. Blocker còn lại và điều chưa chắc chắn
| Id | Nội dung |
|---|---|
| B-01 | Thiếu nội dung R2-01…R2-15 (mục 0) |
| B-02 | B07 CLOSURE-05 chưa chốt: chặn AE-DEV-002 |
| B-03 | Số migration phải suy ra từ checkpoint nghiệm thu; V19 chưa tracked (D-A17 đã duyệt nhưng chưa có số) |
| B-04 | D-A15 (xác thực Kafka, E-08), và D-A05, D-A07, D-A10, D-A14, D-A16, D-A18 còn OPEN |
| B-05 | D-A13 cần đo workload để chốt giới hạn export; chính sách riêng cho traffic ồn của thiết bị lạ (XA-22) |
| B-06 | B08 phải chốt envelope offline (XA-17) |
| B-07 | Thí nghiệm tối thiểu trước khi B12 bắt đầu: E-01 (chi phí 2 insert trên đường check-in), E-02 (không khóa khi gửi), E-05 (cấu hình Kafka hiệu lực), E-06 (cấp phát topic/DLT), E-07 (pause consumer trong spring-kafka 3.2.8) |

Chưa chắc chắn: giá trị mặc định thực tế của broker/producer; cách nối `ContainerPausingBackOffHandler` vào `DefaultErrorHandler` (lớp có, setter không tìm thấy bằng quét chuỗi); chi phí đối soát toàn phạm vi ở quy mô lớn; ngữ nghĩa `TIMESTAMP` không múi giờ của identity nếu sau này import lịch sử; mọi đường từ chối check-in có commit `checkin_records` trước exception hay không.

## 13. Gói công việc BATCH-12 (đã sửa)
| WP | Nội dung | Phụ thuộc |
|---|---|---|
| WP12-A | Thư viện hợp đồng: envelope, canonicalizer nghiêm ngặt, sanitizer (mỗi service một bản; kiểm bằng vector Java) | D-A16 |
| WP12-B | Identity: migration ledger + delivery state, recorder (SOURCE_TX / REQUIRES_NEW), relay lease, endpoint manifest/lookup, correlation filter | B-03, A |
| WP12-C | Ticketing: tương tự + event catalog/payment/checkin, id xác định cho transition, suy ra revoke từ bản ghi B07 | B-02, B-03, A |
| WP12-D | Khung audit-service, Flyway, role DB, JWKS, health | D-A02, D-A10 |
| WP12-E | Ingest consumer: validate, kiểm topic↔source, insert idempotent, phân loại lỗi, pause, DLT đã làm sạch | A, D, E-07 |
| WP12-F | Đối soát toàn phạm vi, checkpoint, xác nhận orphan, nạp gap, replay có kiểm soát | B, C, E |
| WP12-G | Query API + self-audit + export có giới hạn | E, D-A13 |
| WP12-H | Hạ tầng: cấp phát topic tường minh, compose, `init.sql` + script provision cho volume cũ, nginx, `.env.example`, credential service, (tùy chọn) SASL/ACL | D-A15, E-06, E-08, E-11 |
| WP12-I | Bộ 46 test + bằng chứng QA | tăng dần |

## 14. Kiểm chứng đã thực hiện trong giai đoạn này
- Schema JSON (draft-07) bằng `ajv` có sẵn trong `frontend/node_modules`, **không cài thêm**: 6/6 fixture hợp lệ, 15/15 không hợp lệ.
- 34 vector canonicalization: Python và Node khớp 34/34.
- Kiểm tra nhất quán các artifact (ID duy nhất, tham chiếu chéo, đủ tài liệu 00–33, đủ 18 quyết định, mọi AC có test): `docs/qa/centralized-audit/validation-report.json`.
- **Không** chạy test Java, **không** chạy Docker/compose, **không** chạy thí nghiệm nào trên runtime dùng chung; mọi con số dung lượng/hiệu năng vẫn là giả định.

## 15. Cổng duyệt
Dừng tại cổng Technical Lead design review. Tôi **không tự duyệt** và **không bắt đầu triển khai**. Cần từ TL: danh sách R2-01…R2-15; quyết định B07 CLOSURE-05; các quyết định OPEN (đặc biệt D-A15, D-A16, D-A10); xác nhận ngoại lệ DUPLICATE-chỉ-là-metric; phê duyệt chạy các thí nghiệm E-01, E-02, E-05, E-06, E-07 trong môi trường cô lập.
