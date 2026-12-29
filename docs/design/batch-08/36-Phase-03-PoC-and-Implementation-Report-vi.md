# BATCH-08 Phase 03 - Báo cáo PoC cô lập và triển khai tăng dần

Trạng thái: kết quả thực nghiệm trên **Edge 159 máy desktop (Windows 11), Node 20.20.1, postgres:16-alpine 16.14 (Docker 29.2.1)**. Không có kết quả nào là bằng chứng cho thiết bị Android/iOS vật lý. Không sửa mã production, không tạo/áp migration, không đụng DB dùng chung, không tạo topic Kafka, không khởi động/dừng dịch vụ dùng chung, không stage/commit.

Ký hiệu: IMPLEMENTED (đã code) · VERIFIED (đã chạy kiểm tra, ghi rõ mức) · NOT_EXECUTED · DEFERRED · BLOCKED · UNVERIFIED.

## 1. Baseline thực tế
- HEAD hiện tại `e686de8` (commit mới của phiên khác, "update doc and audit service"), không phải `01ad01f` như Phase 01/02. B07 backend (V19, `AdmissionRequest`, `CheckinHistoryController`...) đã nằm trong commit này; B07 vẫn chưa được chấp nhận cuối. Tin nhắn từ phiên B07: sẵn sàng "READY_FOR_FINAL_INTEGRATION_VERIFICATION"; V20-V23 chưa áp lên DB Dev dùng chung; mọi migration sau V23 phải đánh số cùng SESSION-AUDIT.
- Working tree có nhiều thay đổi của phiên khác (backend audit, identity, `frontend/nginx.conf`...). Tôi không đụng vào các tệp đó.
- Docker chạy được; Chromium của Playwright 1.64.1 (build 1248) chưa cài, nhưng Edge hệ thống chạy được (cấu hình sẵn của repo dùng `channel: msedge`). Không tải gì về. Firefox/WebKit chưa cài: các thí nghiệm cần chúng là NOT_EXECUTED, cần bạn duyệt riêng nếu muốn cài.
- Chưa đọc lại toàn bộ tài liệu B07/audit; đã đọc đủ phần liên quan (tài liệu 15 audit offline, mã `EventRepositoryAdapter`, `checkinPwa.js`, `checkinCrypto.js`, `checkinStore.js`).

## 2. Kết quả PoC thực tế (đăng ký: `docs/qa/batch-08/poc-plan.json`, trường `execution`)
| PoC | Trạng thái | Tóm tắt kết quả |
|---|---|---|
| PoC-01 Mật mã/bundle | PARTIAL | 11 vector QR + 5 vector bundle cho kết quả như nhau ở Node và Edge; khóa nhập vào là non-extractable (`exportKey` lỗi); p95 xác minh 0,2-0,3 ms. Firefox/WebKit và đối chiếu verdict với server: NOT_EXECUTED |
| PoC-02 IndexedDB | PASS_WITH_LIMITATION | 1000 lượt: seq liên tục, còn sau reload; trùng key / vượt maxEntries / lỗi clone không để lại dữ liệu thừa; đóng trang giữa lúc enqueue: 0 entry mồ côi; khởi động lại trình duyệt (profile bền) giữ hàng đợi và phục hồi SENDING→PENDING; nâng schema v1→v2 giữ dữ liệu; hạn mức (override CDP 5 byte) trả lỗi QUOTA rõ ràng, không dư dữ liệu. UNVERIFIED: hạn mức/eviction thực tế |
| PoC-03 Dexie | DEFERRED | theo phán quyết |
| PoC-04 Đa tab | PASS_WITH_LIMITATION | 2 trang đua 300 lượt enqueue (64/236, 8 lần đổi bên ghi): mỗi vé/key đúng 1 người thắng; Web Locks: 1 PRIMARY, tab sau SECONDARY, khóa được nhả khi tab chính bị đóng đột ngột; không hỗ trợ Web Locks → chế độ DEGRADED rõ ràng, khóa duy nhất vẫn đúng |
| PoC-05 Đồng bộ | PARTIAL | Phía client: ack theo từng mục, phản hồi một phần, mục thiếu, xung đột, batch bị từ chối (thiết bị thu hồi), mất phản hồi, khởi động lại, watermark không bao giờ xóa. Phía server: **BLOCKED** (chưa có endpoint sync v2, hợp đồng D-B08-04/25/35 chưa duyệt) |
| PoC-06 Sleep/suspend | NOT_EXECUTED | cần phần cứng (A7-0094 hoãn) |
| PoC-07 StorageManager | NOT_EXECUTED | |
| PoC-08 NGINX | NOT_EXECUTED | `frontend/nginx.conf` đang bị phiên khác sửa |
| PoC-09 Đồng hồ | PASS_WITH_LIMITATION | `ServerClock` hiệu chuẩn với server local: u_cal 0,10 s, RTT 2-5 ms; đổi giờ tường +5 s (giả lập bằng ghi đè `Date.now`) → CALIBRATION_LOST, hiệu chuẩn lại thì khôi phục; tải lại trang → UNCALIBRATED (đóng an toàn). UNVERIFIED: drift (200 ppm), eps (0,1 s) vẫn là giá trị giả định; đổi giờ OS thật, ngủ máy thật chưa chạy |
| PoC-10 Tài chính (GAP-2) | PASS_MODEL_ONLY | DB cô lập: **nhóm đối chứng tái hiện được race** (cùng một vé vừa bị giữ hoàn tiền vừa nằm trong snapshot) với giao thức hiện tại; giao thức đề xuất (claim/transfer/void lấy G shared + L1 FOR SHARE; designation lấy G exclusive + L1 FOR UPDATE rồi chụp snapshot) giữ bất biến ở cả hai thứ tự cho refund, transfer, manual void; có quan sát chờ khóa qua `pg_locks`, rollback hai phía, ngoại lệ hủy sự kiện, shared/shared chạy song song. Chỉ là mô hình lược đồ tối giản, **chưa chạy mã production** |
| PoC-11 Xoay khóa | PARTIAL | vector keyring ở client; server chưa kid-aware: NOT_EXECUTED |
| PoC-12 Service Worker (nhóm G, mới) | **FAIL - phát hiện lỗi** | xem 3 |

## 3. Phát hiện quan trọng
1. **F8-21 (P1): bản build production hiện tại không cài được Service Worker.** `checkinPwa.js` liệt kê `/assets/admin-devices-kvCwaaVD.js` nhưng tệp này không tồn tại trong output; `cache.addAll` bị từ chối, bản cài đặt thất bại và đăng ký bị hủy (0 đăng ký sau 2,5 s). Nghĩa là "tải lại offline" của B07/B08 chưa hoạt động ở production build. Đây là tệp dùng chung của B07: **tôi không sửa**, chỉ đề xuất (D-B08-39). Trên bản sao scratch đã bỏ đúng 1 mục đó, vòng đời hoạt động: cài đặt; tải lại offline hiển thị shell; bản mới chờ (không skipWaiting), sau khi đóng hết tab thì cache mới được tạo và cache cũ bị xóa; tải lại offline ở phiên bản mới; không có đường `/api` nào được cache, `/api/ping` offline thất bại; hàng đợi IndexedDB được giữ. Hạn chế: bản v2 là bản đổi tên tài nguyên, không phải build thật lần hai; mới kiểm tra render shell, chưa kiểm tra quét vé offline đầy đủ.
2. **F8-22 (P1):** `EventRepositoryAdapter.acquireGate` ở chế độ `off` không lấy khóa nào. Dịch vụ designation phải tự kiểm tra chế độ và từ chối (fail-closed), không được dựa vào `lockForLifecycle`.
3. Nâng cấp schema IndexedDB v1→v2 để lại các lượt admission cũ không có dòng `entries` (D-B08-41): vì chưa có bản v1 nào được phát hành, đề xuất coi v2 là phiên bản đầu.
4. Thiết kế khóa GAP-2 ở doc 35 được thực nghiệm xác nhận ở mức mô hình; phần này đụng tới `PaymentRefundApplicationService`, chuyển nhượng và void thủ công, nên **chưa sửa** (cần TL duyệt + phối hợp B07/B06).

## 4. Kiểm kê thành phần đã triển khai (IMPLEMENTED; mức kiểm chứng ghi bên cạnh)
Tất cả nằm trong `frontend/src/offline/` (module riêng của B08; chưa module nào được import bởi ứng dụng, nên không đổi hành vi hiện có).
| Nhóm | Tệp | Kiểm chứng |
|---|---|---|
| WP08-A | `authority.js` (mô hình trạng thái D-B08-34, handover, `mayAdmit`, `provesNonUse`=false), `admission.js` (quyết định PROVISIONAL_ADMIT/DENY/NO_DECISION, biên nửa mở `[vf,vu)`, Rule S0 `eligibleForAdmissionEngine`) | VERIFIED bằng unit test Node |
| WP08-B | `queue.js` (IndexedDB gốc: enqueue nguyên tử có cấp seq, giữ chỗ entry theo vé, chống trùng key, recover, prune chỉ với ACKED có outcome) | VERIFIED trên Edge (PoC-02/04) |
| WP08-C | `trustBundle.js` (JWS RS256 với khóa ghim sẵn, không tự tin cậy khóa trong bundle, kid, verify-only, revoked, nhập khóa không extractable, loại bỏ trường private), `clockPolicy.js` (hiệu chuẩn, bất định, gián đoạn, hết lease, khởi động lại) | VERIFIED Node + Edge (một phần) |
| WP08-D | `tabGuard.js` (Web Locks PRIMARY/SECONDARY/DEGRADED) | VERIFIED trên Edge; vòng đời SW: xem PoC-12 (hạ tầng PWA hiện có là `checkinPwa.js` của B07, tôi không thay thế) |
| WP08-E | `syncCore.js` (trạng thái từng mục, ack theo mục, backoff, trùng, batch bị từ chối, recover, watermark không xóa) | VERIFIED phía client (Node + Edge); phía server BLOCKED |
| WP08-F | Chưa triển khai mã backend: xem 7 | NOT_EXECUTED / BLOCKED |

Kiểm thử: `frontend/tests/offline.test.mjs` (23 test, **23 pass**), cùng `checkinScanner.test.mjs` hiện có (4 test pass; tổng 27/27); `frontend/tests/poc-batch08/` (14 test Playwright: 13 đạt + 1 lỗi-dự-kiến G-0 xác nhận lỗi F8-21); `poc/batch-08/pg-gate/run_pg_poc.py` (12 kịch bản, 12 đạt, bao gồm nhóm đối chứng tái hiện race). ESLint sạch cho các tệp mới. Không chạy hồi quy toàn bộ.

## 5. Xác minh bất biến an ninh và tài chính (mức đã kiểm)
- PROVISIONAL_DENY/NO_DECISION không bao giờ vào lô admission (`selectBatch` chỉ nhận ADMISSION): VERIFIED client; phía server (Rule S0 thực thi) NOT_EXECUTED.
- `ackedThroughSeq`/watermark không xóa dữ liệu: VERIFIED client.
- Thu hồi/hết hạn/cessation/mất lưu trữ không chứng minh vé chưa dùng (`provesNonUse` = false): VERIFIED ở mô hình client; D-15 phía server không đổi (không sửa `TicketUsageAdapter`).
- Bundle không tự tin cậy khóa nhúng bên trong: VERIFIED. Từ chối kid lạ/thu hồi, alg `none`/HS256: VERIFIED.
- Không cache API/thông tin xác thực trong SW: VERIFIED trên bản sao scratch (không có đường `/api` trong cache; offline `/api` thất bại).
- Bất biến tài chính khi đua giữa designation và claim/transfer/void: VERIFIED ở mô hình PostgreSQL, **UNVERIFIED trên mã production**.
- Sau khởi động lại offline: hàng đợi giữ nguyên, đồng hồ UNCALIBRATED nên không cấp admission mới: VERIFIED ở mức module; chưa gắn vào luồng quét thật.

## 6. Yêu cầu tích hợp liên phiên
- **SESSION-B07:** (a) sửa `checkinPwa.js` (F8-21) hoặc cho phép B08 sửa; (b) đồng ý thêm G shared vào claim/transfer/void; (c) cổng mở cho `checkin_records` insert đường offline (peer: quét offline phải phát audit qua cùng đường insert); (d) thứ tự khóa L7 với designation; (e) F7-12 audit thu hồi bền vững (chặn đường audit quan sát).
- **SESSION-AUDIT:** đánh số migration sau V23 trước khi tạo bất kỳ tệp nào; thống nhất đổi tên trạng thái trong danh mục (`OFFLINE_AUTHORITY_TERMINATING` → REVOKED/EXPIRED theo D-B08-34); bổ sung nguồn gốc (source/offlineSeq/designationId) cho AE-OFF-007 mà không sửa `audit-contract`.
- **Hợp đồng chưa duyệt (chặn backend):** sync v2 (D-B08-04), endpoint lease/heartbeat (D-B08-35), D-B08-32 provenance qua cổng engine.

## 7. Chuẩn bị tích hợp backend (chưa áp dụng)
1. **Khóa**: cổng admission (namespace `0x0B03_0001`): designation + snapshot trong một giao dịch: G exclusive → L1 FOR UPDATE → kiểm tra chế độ cổng ≠ off (fail-closed) → dựng snapshot sau khi giữ G (loại vé có hold/void/không ISSUED) → ghi thiết bị/designation. Claim (voluntary), transfer, manual void: G shared → L1 FOR SHARE → L2 → L5 → L6 (thứ tự phân cấp hiện hành). Kiểm chứng ở mô hình (PoC-10).
2. **Migration đề xuất (chưa tạo):** bảng designation (state/resolution/epoch, chỉ mục duy nhất một designation chưa CLOSED cho mỗi sự kiện), chứng chỉ/bundle, snapshot, quan sát offline; số hiệu xin từ SESSION-AUDIT.
3. **Audit:** dùng AE-OFF-001..010 hiện có; quan sát offline là OBSERVED, actor DEVICE, không bao giờ ACCEPTED; cần cập nhật tên trạng thái và thêm trường nguồn gốc (đề xuất gửi SESSION-AUDIT, không sửa `audit-contract`).
4. **Hợp đồng sync v2:** theo `docs/qa/batch-08/sync-contract-proposal.json` (chưa duyệt).

## 8. Danh sách tệp thay đổi/tạo (của phiên này)
Mã mới: `frontend/src/offline/{clockPolicy,authority,admission,trustBundle,syncCore,queue,tabGuard}.js`; `frontend/tests/offline.test.mjs`, `frontend/tests/offlineFixtures.mjs`; `frontend/tests/poc-batch08/{poc-batch08.spec.mjs,server.mjs,lab/lab.html}`; `frontend/playwright.poc-batch08.config.mjs`; `poc/batch-08/pg-gate/{run_pg_poc.py,pg-poc-evidence.json}`.
Tài liệu/QA: `docs/design/batch-08/35-...md`, `36-...-vi.md`; `docs/qa/batch-08/{poc-plan.json,test-cases.json,test-execution-results.csv,decision-register.csv,findings.csv,requirement-traceability.csv,manifest.json,validation-report.json,progress.json}` (cập nhật).
Tệp tạm (git-ignore, có thể xóa): `frontend/tmp/poc-b08-dist/`, `frontend/tmp/poc-batch08-*`, `frontend/tmp/dbg.mjs`. Không sửa bất kỳ tệp nào của phiên khác; không sửa `package.json`/lockfile.

## 9. Công việc production còn lại
Sửa F8-21; thiết kế/duyệt hợp đồng sync v2, lease endpoint và provenance; migration + dịch vụ authority/designation/snapshot/endpoint sync; thay đổi khóa claim/transfer/void và test tích hợp thật (Testcontainers) cho hai thứ tự; nối các module offline vào trang quét; bundle/khóa ký riêng (D-B08-06); PoC trình duyệt Firefox/WebKit và thiết bị thật; đo drift/eps; backfill/di cư hàng đợi; UI tối thiểu; chạy lại validation toàn bộ khi tích hợp.
