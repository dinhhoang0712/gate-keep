# 34 - Round 2 Closure Decision Packet (Vietnamese; design only)

Trạng thái: gói quyết định đề xuất, **chưa tự phê duyệt**. Thay thế bảng R2 "PENDING_TEXT" trong doc 26 và blocker B-01 (văn bản R2 chính thức đã được cung cấp).
Mọi mục "DESIGN_RESOLVED" chỉ có bằng chứng thiết kế (88 check tĩnh, 21 fixture, 34 vector Python==Node). **Không mục nào RUNTIME_VERIFIED.** Java canonicalizer: NOT_EXECUTED.

## 1. Ma trận R2-01 … R2-15

Cột: Disposition | Tham chiếu | Thí nghiệm runtime cần | Hạn chế còn lại | Quyết định cuối đề xuất.

| ID | Disposition | Tham chiếu (doc, mục) | Runtime cần | Hạn chế còn lại | Đề xuất |
|---|---|---|---|---|---|
| R2-01 ledger bất biến / delivery state; claim ngắn; lease; không giữ lock khi publish | DESIGN_RESOLVED | 27 §2-§6; 03 ADR-AUD-05 | E-02; E-01 (overhead) | relay hiện tại giữ lock qua `send().get(5s)` (đã xác minh, không tái dùng); overhead chưa đo | Chấp nhận thiết kế; WP12-B/C chặn bởi E-02 |
| R2-02 reconciliation đúng (late commit, gap, thiếu/xung đột) | DESIGN_RESOLVED | 28 §2-§6, §9; 11 | E-03, E-04 | chi phí full-scope event_id chưa đo; DUPLICATE chỉ là metric (lệch so với brief, cần TL chấp nhận) | Chấp nhận; xác nhận lệch DUPLICATE |
| R2-03 phân loại retry, pause, backoff, DLT, offset ack | DESIGN_RESOLVED (một phần thực thi chưa rõ) | 29 §2; 03 ADR-AUD-13; 12 | E-07, E-06 | cách nối `ContainerPausingBackOffHandler` vào `DefaultErrorHandler` (spring-kafka 3.2.8) chưa xác minh; ngưỡng DLT = D-A14 | Chấp nhận phân loại; wiring chờ E-07 |
| R2-04 xác thực producer, ACL, source identity, threat model | PARTIALLY_RESOLVED | 29 §3-§5; 16 "Round-2 additions" | E-08 (nếu chọn SASL/ACL) | broker hiện PLAINTEXT; D-A15 OPEN | Topic theo nguồn ngay; SASL/SCRAM+ACL tuỳ E-08; ghi accepted risk |
| R2-05 retention, backup, restore, replay sau khi Kafka hết retention | DESIGN_RESOLVED | 30 §1-§4; 12 | E-05 (cấu hình thực), E-10 | retention broker thực tế chưa biết; restore drill chưa chạy | Chấp nhận (D-A08); không xoá tự động |
| R2-06 envelope canonical + fingerprint Java/Node/Python | PARTIALLY_RESOLVED | 06 "Canonical serialization v1.1", "Interoperability verification"; fixtures, vectors | E-09 (Java) | Java NOT_EXECUTED (TC-AUD-043); D-A16 OPEN | Giữ serializer tự viết; cổng E-09 trước implementation |
| R2-07 xác thực service-to-service quyền tối thiểu | PARTIALLY_RESOLVED | 28 §3; 32 §5; 16; 03 ADR-AUD-11 | test cô lập endpoint nội bộ | D-A06 đã duyệt nhưng **cơ chế credential chưa chọn** (shared secret/JWT dịch vụ/mTLS); cổng identity 8087, ticketing 8091 mở trên mọi interface | TL chọn cơ chế ở BATCH-12 design; credential riêng cho từng endpoint nội bộ |
| R2-08 audit nguyên tử cho thao tác thành công; audit riêng cho thao tác thất bại | DESIGN_RESOLVED | 27 §3; 08 §2-§3 | E-01; test rollback | `REQUIRES_NEW` cho denied/failed cần chứng minh không mất sự kiện khi crash giữa chừng | Chấp nhận |
| R2-09 khuếch đại audit, bảo toàn sự kiện bắt buộc | PARTIALLY_RESOLVED | 07 (catalog 46 sự kiện); 08 §2; 16 | đo khối lượng | chính sách riêng cho traffic ẩn danh/nhiễu (XA-22) chưa quyết | Sự kiện bắt buộc không bao giờ bị sample; XA-22 cần TL |
| R2-10 NGINX hiện có, `/api/admin/audit/**`, cô lập endpoint nội bộ | DESIGN_RESOLVED | 32 §1-§5 | E-11 | chưa thử precedence thực; chưa áp cấu hình | Chấp nhận; áp dụng ở BATCH-12 sau duyệt |
| R2-11 trách nhiệm bảng DB, quyền append-only | PARTIALLY_RESOLVED | 04 "Table classification", "Roles..."; 05; 16 "Database privileges" | test quyền trên Postgres cô lập | D-A10 OPEN (một role vs tách reader/writer) | Theo đề xuất D-A10 |
| R2-12 tương thích B07/B08, V19, D-15, quan sát offline | DESIGN_RESOLVED (phụ thuộc B07) | 31 §1-§6; 27 §7 | E-12 (id chuyển trạng thái tất định) | V19 chưa theo dõi; số migration phụ thuộc checkpoint B07 đã chấp nhận (D-A17) | Xem mục 5 |
| R2-13 tối thiểu hoá dữ liệu theo hành động, loại trừ bí mật | PARTIALLY_RESOLVED | 06 "Sanitization"; 16 "Never in audit events"; 07 | test sanitization theo từng hành động | allowlist theo hành động chỉ viết ở BATCH-12; D-A13 điều kiện | Chấp nhận nguyên tắc; allowlist là deliverable WP12 |
| R2-14 phân trang, export có kiểm soát, **chống CSV injection**, toàn vẹn dữ liệu | PARTIALLY_RESOLVED | 17 "Pagination and limits"; 03 ADR-AUD-17; mục 1.1 dưới đây | test export | doc 17 trước đây **chưa** có CSV injection; bổ sung ở 1.1 (đề xuất) | Chấp nhận 1.1 |
| R2-15 phủ QA và truy vết bằng chứng | DESIGN_RESOLVED | 21; requirements-traceability.csv; audit-test-cases.json; validation-report.json | toàn bộ TC ở NOT_EXECUTED | 46 TC + 50 AC chỉ là thiết kế | Chấp nhận như bằng chứng thiết kế |

### 1.1 Bổ sung R2-14 (đề xuất, normative nếu TL duyệt)
- **CSV injection:** mọi ô văn bản bắt đầu bằng `=`, `+`, `-`, `@`, TAB (0x09) hoặc CR (0x0D) (sau khi bỏ khoảng trắng đầu) được thêm tiền tố `'`; sau đó quote RFC 4180 (nháy kép gấp đôi, ô chứa dấu phẩy/xuống dòng/nháy được bao ngoặc kép). Áp dụng cho **mọi** cột (kể cả JSON đã serialize), không chỉ cột "nghi ngờ". Header cố định, không lấy từ dữ liệu.
- **Toàn vẹn/đầy đủ:** export dùng snapshot cố định (`as_of` + bộ lọc ghi trong phần metadata); trả kèm số dòng, SHA-256 của tệp và cờ `truncated=true/false`; vượt giới hạn thì **từ chối hoặc đánh dấu truncated rõ ràng**, không cắt im lặng; bản thân việc export được audit (người gọi, bộ lọc, số dòng, hash).
- Test mới cần (chưa tạo): ô `=HYPERLINK(...)`, `@SUM`, `\t=`, `\r=`, ô chứa nháy/xuống dòng; so khớp số dòng và hash.

## 2. Bảy quyết định chưa giải quyết (nguyên văn trong register, doc 23)

| ID | Nguyên văn | Phương án | Khuyến nghị | Hệ quả | Chặn |
|---|---|---|---|---|---|
| D-A05 | "Organizer-scoped audit reads" — đề xuất "Defer; ADMIN-only MVP" (ADR-AUD-12) | A) chỉ ADMIN; B) ADMIN + ORGANIZER xem sự kiện của mình qua `scope.eventId` | A | B cần dữ liệu sở hữu mà Audit Service không được đọc từ DB nguồn | Không chặn PoC; chặn chốt hợp đồng query/RBAC ở implementation |
| D-A07 | "Audit read-lag objective" — đề xuất "p95 < 30 s (proposal, unmeasured)" (ADR-AUD-10; relay poll 2 s) | giữ 30 s / chặt hơn / chỉ đo rồi mới cam kết | Giữ làm mục tiêu thiết kế, **không cam kết SLA** đến khi đo | UI hiển thị as-of watermark | Không chặn PoC; chặn công bố SLO |
| D-A10 | "Database roles: one runtime role vs split reader/writer pools" — đề xuất "One runtime role (INSERT/SELECT on events) + migrator + maintenance + human read-only" (doc 16: audit_migrator, audit_app, audit_maint, audit_readonly) | một role vận hành / tách reader-writer | Một role (đề xuất hiện tại) | Tách pool tăng cô lập nhưng thêm cấu hình | Không chặn PoC; chặn migration roles ở implementation |
| D-A14 | "DLT alert thresholds and max consumer pause" — đề xuất "TBD in BATCH-14" | chốt số ở thiết kế / sau khi có E-07 và đo | Chốt sau E-07 (ở BATCH-14 như đề xuất) | Không có ngưỡng thì chưa cấu hình cảnh báo | Chặn E-07 acceptance sign-off, không chặn chạy E-07 |
| D-A15 | "Kafka transport encryption/authentication (currently PLAINTEXT)" — đề xuất "Out of scope for MVP; record as accepted risk" (doc 29 phương án A–E) | A shared/PLAINTEXT; B topic theo nguồn; C +SASL/SCRAM+ACL; D mTLS; E chữ ký envelope | B ngay; C nếu E-08 khả thi; ghi accepted risk phần còn lại | Giả mạo producer còn khả thi nếu chỉ B | Không chặn PoC; chặn implementation topic/producer config |
| D-A16 | "Canonical JSON (RFC 8785) implementation: new library vs in-house deterministic serializer" — đề xuất "In-house serializer limited to allowlisted primitives; no new dependency without approval" | thư viện mới / tự viết | Tự viết (không dependency mới) | Phải qua E-09 (Java) | Chặn implementation envelope cho tới khi Java đạt 34/34 vector |
| D-A18 | "Historical import scope" — đề xuất "No import in MVP; if approved, origin=IMPORTED with explicit unknowns" (doc 18) | không import / import có `origin=IMPORTED` và ẩn số tường minh | Không import | Không bịa lịch sử; không dọn bản ghi mồ côi | Không chặn gì |

## 3. Định nghĩa thí nghiệm hiện có (doc 26; không đổi ý nghĩa)

- **E-01** "Overhead of the two ledger inserts on the check-in transaction": Testcontainers PostgreSQL cô lập + đường admission B07; so p50/p95 ledger on/off. Pass: overhead định lượng; TL chấp nhận hoặc yêu cầu thiết kế rẻ hơn. Chặn BATCH-12 acceptance của WP12-C.
- **E-02** "Claim/ack concurrency and absence of locks during Kafka I/O": N worker, broker pause giữa lúc send, soi `pg_locks`/`pg_stat_activity`. Pass: không row lock/transaction mở trong lúc send; không mất dòng; token cũ = no-op. Chặn relay WP12-B/C.
- **E-05** "Effective Kafka configuration": cp-kafka 7.5.0 cô lập; `kafka-configs --describe` (retention, auto-create, num.partitions); log ProducerConfig của relay. Pass: ghi giá trị thực; khẳng định acks=all và idempotence. Chặn chốt thiết kế topic.
- **E-06** "Topic provisioning and DLT partition mismatch": broker cô lập; chứng minh `DeadLetterPublishingRecoverer` gửi partition 2 vào DLT auto-created 1 partition; so sánh KafkaAdmin `NewTopic` với script. Pass: chọn cách provision; DLT ≥ source được chứng minh. Chặn WP12-I.
- **E-07** "Consumer pause during long DB outage": spring-kafka 3.2.8 `DefaultErrorHandler` + `ContainerPausingBackOffHandler`, outage ≥ 2 × max.poll.interval. Pass: không DLT, không rebalance loop, backlog xả hết. Chặn WP12-E.

## 4. Cô lập và phụ thuộc (đã kiểm tra chỉ-đọc, chưa chạy gì)

Chung: tài nguyên scratch có nhãn riêng (`label=qa-audit-r2`), network riêng, container tên `qa-audit-*`, `--memory` giới hạn (zookeeper 256m, broker 768m, postgres 256m), cổng chỉ bind 127.0.0.1 ngoài 5436/5437/9092/29092/2181, bước `down` chỉ xoá tài nguyên có nhãn, **kiểm tra dọn dẹp trước khi chạy** và sau khi chạy. Không dùng broker, zookeeper, postgres-identity-service, postgres-ticketing-platform, kafka-ui, object-storage đang chạy. Không pg_dump DB chính (khác với `scripts/qa-isolated-stack.ps1`, chỉ dùng làm mẫu cô lập).
Image sẵn có cục bộ: postgres:16-alpine, confluentinc/cp-kafka:7.5.0, cp-zookeeper:7.5.0, apache/kafka:3.7.0, testcontainers/ryuk. Docker 29.2.1, Java 21.0.1.

| Exp | Phụ thuộc | Có thể chạy trước checkpoint B07? | Ghi chú |
|---|---|---|---|
| E-01 | **mã production B07 đã sửa** (đường admission) | **Không** — chờ checkpoint B07 được chấp nhận | Baseline tổng hợp độc lập sẽ đổi phương pháp E-01 → cần TL đồng ý riêng |
| E-02 | Kafka + Postgres scratch, harness Java | Có | cần kafka-clients 3.7.2 và driver Postgres resolve được offline |
| E-05 | Kafka scratch (`kafka-configs` trong container); ProducerConfig từ harness | Có | phần ProducerConfig cần harness |
| E-06 | Kafka scratch bật auto-create | Có | |
| E-07 | Kafka + Postgres scratch, spring-kafka 3.2.8 | Có | cách wiring (constructor/setter) chưa xác minh — là một phần kết quả |

Rủi ro phụ thuộc: `~/.m2` có testcontainers (kafka, postgresql, junit-jupiter) và org/postgresql, nhưng **chưa xác nhận resolve offline**; chạy Maven có thể kéo tải về = dependency chưa duyệt. Đề xuất: chạy offline (`-o`), nếu thiếu artifact thì dừng và báo, không tải. Harness đặt trong scratchpad, không trong `backend/`. Thứ tự ưu tiên của TL (canonicalization Java, relay đồng thời + crash, late commit, idempotent persist + fingerprint xung đột, outage/replay/DB recovery) ứng với E-09, E-02, E-03, (TC-AUD idempotency), E-07/E-10; trong 5 thí nghiệm đã duyệt chỉ E-02, E-07 thuộc các ưu tiên này.

## 5. Tương thích B07

- **F7-12 vẫn là trách nhiệm B07:** B07 phải giữ nguyên actor và timestamp thu hồi ban đầu cùng bằng chứng bền vững nguyên tử (CLOSURE-05: cột `revoked_by` hoặc bảng append-only `checkin_device_audit`; `revoke` trả `outcome.transitioned()`).
- B12 chỉ tích hợp bằng chứng đó vào pipeline audit; không tạo lịch sử thẩm quyền cạnh tranh cho cùng chuyển trạng thái (id tất định, doc 27 §7, E-12).
- Không sửa mã/migration B07. Số migration theo checkpoint B07 thực tế được chấp nhận; V19 (`checkin_idempotency_scoping`) đang untracked → không giả định (D-A17).
- Khoá/D-15: doc 31 §3 (ledger insert là câu lệnh cuối, không giữ khoá dùng chung). Chưa kiểm chứng runtime.

## 6. Blocker còn lại cho implementation

1. Checkpoint B07 được chấp nhận + bằng chứng bền vững F7-12 (trách nhiệm B07); số migration/V19 (D-A17).
2. Bảy quyết định OPEN: D-A05, 07, 10, 14, 15, 16, 18 (mục 2).
3. Cơ chế credential service-to-service chưa chọn (R2-07); chính sách traffic ẩn danh XA-22 (R2-09).
4. Kết quả E-01, E-02, E-05, E-06, E-07 (+ E-08 cho D-A15, E-09 Java canonicalization/TC-AUD-043).
5. Hoàn thiện envelope phía B08 (XA-17); chứng minh D-A13 cho giới hạn export.
6. Xác nhận lệch "DUPLICATE chỉ là metric" (R2-02); bổ sung 1.1 vào doc 17 nếu TL duyệt.

## Gate

Dừng tại cổng TL review thí nghiệm có mục tiêu. Chưa thí nghiệm nào được chạy.
