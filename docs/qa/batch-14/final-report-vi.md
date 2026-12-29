# BATCH-14 — Báo cáo cuối (2026-12-18)

**Trạng thái đề xuất: `BATCH_14_READY_FOR_QA_DEVOPS_FINALIZATION`** — CVE applicability đã hoàn tất (NOT_AFFECTED — VULNERABLE_CODE_NOT_REACHABLE), test IT đỏ đã đóng. Chờ Technical Advisor xác nhận đóng chính thức. Chưa commit, chưa deploy Dev.

Nhánh `feat/batch-14-hardening` (từ `2dcaea9`), chưa commit, chưa triển khai Development.

## 1. Baseline
Git sạch khi bắt đầu; Dev healthy, ticketing V29 / identity V8 / audit V4. BATCH-09/10/11/13 **chưa ACCEPTED**, nên đây là số đo trên code HEAD chứ không phải trên một baseline đã nghiệm thu.

## 2. Hiệu năng (NFR-11, 3 vòng, stack 4 vCPU)
Môi trường và kịch bản: [01-load-test-plan.md](01-load-test-plan.md). Số là khoảng min–max của 3 vòng.

| Chỉ số | Trước (HEAD) | Sau | Ngưỡng |
|---|---|---|---|
| Duyệt sự kiện p95 | 26–36 ms | 21–28 ms | ≤ 2 s |
| Đặt chỗ p95 | 260–479 ms | 297–510 ms | ≤ 2 s |
| Thanh toán p95 | 230–495 ms | 286–529 ms | ≤ 2 s |
| Check-in p95 | 204–243 ms | 182–257 ms | ≤ 2 s |
| 5xx | 0 | 0 | ≤ 1 % |
| Vi phạm bất biến | 0 | 0 | 0 |
| Trả tiền → phát vé, p50 | 24,5–30,2 s | 7,0–7,5 s | chưa có ngưỡng |
| Trả tiền → phát vé, p95 | 41,5–46,8 s | ~10 s | chưa có ngưỡng |
| Chờ outbox cạn sau tải | 60–62 s | 7 s | — |

- Đặt chỗ/thanh toán **không nhanh hơn**: phát vé giờ chạy đồng thời với tải thay vì dồn lại sau, nên tranh CPU.
- p95 phát vé "sau" được tính trong cửa sổ 6 phút gồm cả vòng liền trước.

**Bổ sung trên code cuối:** tải hỗn hợp S5 (đặt chỗ p95 847 ms, check-in 520 ms, duyệt 309 ms; 0 lỗi; 0 vi phạm). Stress S6 duyệt sự kiện 60→150→300→500 VU: p95 15 / 32 / 185 / 339 ms, hồi về 13 ms; 1.614 req/s trung bình; không restart, không OOM.

## 3. Bottleneck
| ID | Phát hiện | Xử lý |
|---|---|---|
| PERF-01 | Relay ticketing gửi từng dòng → vé phát trễ hàng chục giây | Đã sửa: pipeline, batch 500, chu kỳ 0,5 s |
| PERF-02 | "Vé của tôi" lọc `upper(owner_email)` không index | **V30 giữ lại.** 500k dòng/5000 chủ: 86,5 ms (Seq Scan+Sort) → 0,080 ms (Index Scan); index 28 MB; CREATE INDEX 763 ms (khóa SHARE ~1 s); 100k insert 7,65 s so với 7,58 s không index. Bằng chứng `evidence/v30` |
| PERF-03 | Consumer phát vé tuần tự ~83 vé/s (1 partition) | Không đổi partition: chưa có bằng chứng nghẽn ở tải đã đo (drain 7–11 s). Chuyển B15 kèm tiêu chí đo |
| PERF-OFF-01 | Đồng bộ offline 10 thiết bị: treo 60 s, 100% lỗi (cạn pool do OSIV + adapter JDBC ngoài transaction) | Đã sửa `@Transactional` cấp lớp. Đo lại 100/100 OK, p95 1,11 s; 0 vé vào quá max_entries, 0 trùng idempotency, 0 quan sát chéo sự kiện. Adapter dùng `ON CONFLICT DO NOTHING`, không bắt-và-tiếp-tục nên không có rủi ro transaction bị abort; `Batch08OfflineSyncIT` phủ idempotency (PASS) |

## 4. Bảo mật và độ tin cậy
- Register: [security-findings.md](security-findings.md); CVE: [cve-inventory.md](cve-inventory.md).
- SEC-02 FIXED (28/28 tích hợp), SEC-03 FIXED (compose), SEC-01, SEC-04 (một phần), SEC-22, REL-02 FIXED. SEC-31 giảm từ 9 Critical/53–57 High còn 2 Critical (+2 High ở ticketing); frontend 0.
- 2 CVE Spring còn lại: CVE-2026-47884 (Medium) và CVE-2026-47890 (Low) theo advisory chính thức (Trivy báo Critical). Điều kiện khai thác (XsltView + `/**` render view; SSE + view fragment) không tồn tại trong EventHub, xác minh bằng `ViewRenderingSurfaceIT` (ngữ cảnh thật, 81 mapping), `dependency:list`, grep nguồn. **NOT_AFFECTED — VULNERABLE_CODE_NOT_REACHABLE** cho cấu hình đã xác minh; không ghi FIXED, giữ nguyên scanner evidence; không nâng Boot 4.
- REL-01: dừng broker lúc 60 người mua → 360/360 thành công, p95 553 ms, relay giữ 1 kết nối, outbox cạn sau 11 s, 0 thanh toán thiếu vé. Chuyển B15 (claim/lease đa replica) kèm acceptance criteria. httpcore5: chuyển B15.
- Rà credential và rủi ro còn lại: cuối security-findings.md.

## 5. Monitoring
ServiceDown: dừng audit-service → `firing` sau ~100 s → `inactive` ~45 s sau khi bật lại. OutboxBacklog: dừng broker → `firing` → bật lại → outbox cạn 11 s → `inactive`. Không có Alertmanager nên không có thông báo ra ngoài. Bằng chứng `evidence/alerts`.

## 6. Cần Owner / Advisor quyết định
1. (Đã quyết) Giữ Boot 3.5.16; 2 CVE Spring NOT_AFFECTED theo cấu hình.
2. Triển khai Dev (V30, image mới, `API_BIND_ADDRESS`, `*_TRUSTED_PROXY_HOST`): chưa được cấp quyền.
3. Đóng BATCH-14 và chuyển B15 (danh sách mục 10).

## 7. Soak, frontend và các kịch bản đã chạy
- **Soak 30 phút** (duyệt 15/s, mua 1/s, cổng 0,5/s): 84.860 request, 0 lỗi, p95 7,2 ms, p99 14,9 ms, 0 restart, RAM ticketing 541→546 MiB, heap phẳng (~100–140 MiB), Hikari pending 0, outbox ≤ 2, 0 quét bất thường. `evidence/soak`. Giới hạn: stack 4 vCPU, không ép RAM đúng 8 GiB.
- **Lighthouse** (20 trang, mobile, Edge, trước/sau): CLS `/` 0,224→0, `/policies/tickets` 0,224→0, `/events` 0,224→0,084; SEO 82→91 (còn thiếu `robots.txt`). Performance 90–100. TBT đo lần sau cao hơn ở nhiều trang (≤ 406 ms), nghi nhiễu do máy chạy đồng thời; `/admin/audit/overview` CLS 0,121 và 722 KB chưa xử lý. Không khẳng định cải thiện TBT. `evidence/lighthouse`.
- Offline S4: `evidence/offline-s4`. Vẫn chưa chạy: lost-response/clock-skew đồng bộ offline, consumer restart/redelivery chủ động, DLT.

## 8. Test và hồi quy tích hợp (một lần, baseline cuối)
Phạm vi: toàn bộ `verify` cho 3 service qua reactor (`-pl <svc> -am`), cộng profile `integration-tests` (Testcontainers: PostgreSQL + Kafka) cho identity và ticketing, frontend và compose.
| Phần | Kết quả |
|---|---|
| audit-contract | 77 PASS |
| identity unit/slice | 65 PASS; IT (profile) 82 PASS |
| audit-service | 58 PASS (+10 failsafe mặc định) |
| ticketing unit/slice | 413 PASS |
| ticketing IT (52 lớp) | 624 chạy: 623 PASS, 1 FAIL lúc đầu → đã sửa, `CanonicalEventApiIT` chạy lại 85/85 PASS |
| frontend | `npm ci`, lint, `test:unit` 89/89, build: PASS |
| `docker compose config --quiet` | PASS |
- **Test đỏ đã đóng:** `CanonicalEventApiIT.TC_EVT_04_S6` thiếu `minPriceCents` trong danh sách field; field này là contract hợp lệ (BATCH-13: `docs/api/ticketing-platform.md`, `EventResponse`, `EventApiContractTest`, frontend). Chỉ thêm field vào danh sách mong đợi; assertion riêng tư (không `organizerId`, `cancelledBy`, email tổ chức) giữ nguyên. Không chạy lại full regression (Advisor).
- Test mới: `ViewRenderingSurfaceIT` (3 test PASS) làm guard CVE.
- Baseline: nhánh `feat/batch-14-hardening` từ `2dcaea9`, chưa commit; trước đó 35 test mục tiêu PASS trên Boot 3.5.16.
- Không chạy lại hồi quy để chọn kết quả; evidence manifest: [evidence/MANIFEST.md](evidence/MANIFEST.md).

## 9. Lưu ý khi đưa lên Dev (chưa được cấp quyền)
V30 (chỉ tạo index), image non-root, `API_BIND_ADDRESS`, `*_TRUSTED_PROXY_HOST`, header NGINX, Spring Boot 3.5.16. Cần `docker compose up -d --build`. `ci.yml` trùng với PR CI đã mở trước đó.

## 10. Đề xuất chuyển BATCH-15
REL-01 claim/lease đa replica; httpcore5 qua AWS SDK; mail bảo mật có ưu tiên riêng (NOTIF-01); rà `@Transactional` cho adapter JDBC request admin và IT cho pool starvation; (guard CVE đã có `ViewRenderingSurfaceIT`); đánh giá transaction boundary thực tế cho `EventImageService`/`AdminPaymentController` (không thêm `@Transactional` chỉ vì thiếu annotation); backlog hoàn thiện frontend: CLS và bundle của Admin Audit Overview, TBT chưa chứng minh cải thiện; `robots.txt`, CLS `/events` và `/admin/audit/overview`; SEC-32/SEC-23; cải thiện email xác minh cho tài khoản đăng ký trước; partition Kafka chỉ khi có bằng chứng nghẽn.

## 11. Dọn dẹp
Đã xóa container `b14-*`, project `eh-b14` (volume, network), image `*:b14`, volume cache Trivy, image công cụ Trivy/k6/Prometheus. Không dùng prune toàn cục; Dev (9 container) không bị đụng. Testcontainers tự dọn.
