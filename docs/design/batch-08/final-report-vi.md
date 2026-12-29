# BATCH-08 — Báo cáo cuối Phase 01 (song song): kiểm toán, thiết kế kỹ thuật và kế hoạch QA cho Offline Check-in

Trạng thái: **PHASE_01_HOÀN_TẤT — CHỜ TECHNICAL LEAD DUYỆT THIẾT KẾ.** Giai đoạn chỉ có tài liệu. Không sửa mã production, migration, cơ sở dữ liệu, Docker, cấu hình runtime, test hiện có, script dataset hay artifact BATCH-07; không chạy test, không khởi động dịch vụ, không đụng database/Kafka dùng chung; không tạo branch, không stage/commit/push. Mọi nội dung là **đề xuất**, chưa tự phê duyệt. Việc triển khai BATCH-08 vẫn bị chặn đến khi BATCH-07 được chấp nhận và hoàn tất kiểm toán delta.

Nhãn bằng chứng: **SOURCE** (đọc mã/tài liệu), **RETAINED** (bằng chứng lịch sử, không đo lại), **PROPOSAL** (thiết kế), **RUNTIME** (không có trong giai đoạn này).

## 1. Baseline kho mã
- Nhánh `main`, HEAD `01ad01fff18f9706ccfa13cce5d891aa7fbad530` (docs batch-06; tag `batch-06-v1.0` trỏ tới HEAD). Local trước origin/main **8 commit**, sau 0.
- Working tree đang thay đổi liên tục do BATCH-07: 49 → 51 → 54 → 63 đường dẫn khi đọc (con số cuối gồm 2 thư mục tài liệu BATCH-08 do giai đoạn này tạo; còn có script LAN-HTTPS `scripts/scanner-lan-*.ps1` và `tools/` mới của B07). Đã tính SHA-256 (chuẩn hóa CRLF→LF) cho 56 file liên quan: **32 file giống HEAD (BATCH-06 đã chấp nhận)**, **24 file là BATCH-07 đang làm dở, KHÔNG phải phụ thuộc đã chấp nhận** (`docs/qa/batch-08/implementation-evidence.csv`, cột `acceptance_class`).
- Không quan sát runtime; không khẳng định tái hiện lỗi nào.

## 2. Danh mục FR/AC chuẩn (đã đối chiếu BA)
Đúng **14 AC**: FR-CHK-06 (AC-CHK-06-01..07), FR-CHK-07 (AC-CHK-07-01..05), AC-CHK-01-06, AC-CHK-01-07. Phụ thuộc dùng chung: FR-CHK-01/03/04/05/08/09, NFR-06, NFR-09, PD-04, PD-05, PD-13, BRule-012 và **các bảo vệ tài chính** (hoàn tiền tự nguyện, chuyển nhượng, VOID, D-15). Không viết lại yêu cầu chuẩn; **không thêm mã kết quả chuẩn mới** (PROVISIONAL chỉ là trạng thái cục bộ phía client).

## 3. Hiện trạng offline
Chưa có: khái niệm designation, chứng thư, snapshot, endpoint đồng bộ có watermark, bằng chứng đóng (closure), cột phân biệt lượt quét offline. Có: QR RS256 (`kid.payload.sig`), JWKS công khai một khóa, endpoint `/api/checkin/batch` (≤500, kết quả theo từng mục), idempotency theo thiết bị + fingerprint (WIP), L6/L7 (WIP), D-15 trong `TicketUsageAdapter`. Ở HEAD, client web **tự cho vào offline với nhãn ACCEPTED cho mọi trình duyệt có khóa** (không an toàn); WIP BATCH-07 gỡ bỏ nhưng chưa được chấp nhận. PWA hiện có: `checkinPwa.js` + `checkin-sw.js`, nhưng scope mặc định `/`, precache toàn bộ bundle, không có cập nhật an toàn; frontend chạy HTTP nên điện thoại trong LAN không dùng được Service Worker/WebCrypto/camera.

## 4. Phát hiện theo mức độ (20; chi tiết `findings.csv`)
- **P0 (1):** F8-01 đường offline tự động nhãn ACCEPTED ở HEAD.
- **P1 (5):** F8-02 thiếu mô hình designation; F8-03 thiếu chứng thư/snapshot/provisioning; F8-04 D-15 quá thận trọng và không có lối thoát bằng chứng; F8-05 server không phân biệt/không ép được lượt quét offline, không có seq/watermark; F8-06 hàng đợi của thiết bị bị thu hồi không thể adjudicate/đóng.
- **P2 (9):** F8-07 biên cửa sổ client bao gồm `vu` (server nửa mở); F8-08 kho IndexedDB cũ; F8-09 Service Worker; F8-10 thiếu HTTPS; F8-11 tài liệu cũ mô tả offline tự động; F8-13 batch trả mảng trần, client cũ ánh xạ theo vị trí; F8-14 rate limit chưa phủ đường mới; F8-17 tin vào đồng hồ thiết bị; F8-18 mất Web Locks ở WIP.
- **P3 (5):** F8-12, F8-15 (server bỏ qua `kid`, không xoay khóa), F8-16 (QR không có version), F8-19, F8-20.

## 5. Kiến trúc offline đề xuất
Thiết bị được **designate** (Organizer/Admin, online) → tải **chứng thư offline + snapshot** (online, trước khi mất mạng) → quét cục bộ, mọi kết quả **PROVISIONAL** ghi bền vào IndexedDB trước khi hiển thị → khi có mạng **đồng bộ** theo thứ tự `seq`, server adjudicate bằng đường `submitCheckin` hiện có (thời gian/khóa/commit-order của server là cuối cùng) → **closure** chỉ bằng bằng chứng. Server không bao giờ nhận khóa riêng; client không bao giờ giữ khóa riêng. Mọi quyết định cục bộ đều không phải ACCEPTED có thẩm quyền.

## 6. Vòng đời ủy quyền thiết bị (doc 04)
Trạng thái: `ACTIVE → TERMINATING → CLOSED_SYNCED | CLOSED_CESSATION`. Chỉ một designation mở (ACTIVE/TERMINATING) mỗi sự kiện, bảo đảm bằng **unique index một phần** (AC-CHK-01-06: 409 `OFFLINE_AUTHORITY_EXISTS`; AC-CHK-06-06: 409 `OFFLINE_AUTHORITY_NOT_CLOSED`, thiết bị thay thế chỉ online). Thu hồi/hết hạn chứng thư/kết thúc sự kiện/thời gian trôi qua **không bao giờ** là bằng chứng đóng. Không khẳng định thiết bị mất kết nối nhận được thông tin thu hồi; rủi ro dư được nêu rõ và giới hạn bằng `notAfter` ngắn.

## 7. Thiết kế chứng thư (doc 05–06)
JWS RS256 ký bằng **khóa riêng biệt** (đề xuất D-B08-06) với `typ`, `ver`, `cid`, `did/eid/dsg`, `nbf/exp`, `st`, `qk`, `snap`, `cnf` (dự trữ). Kèm **snapshot** deny-list (vé không còn hợp lệ tại thời điểm chụp, trạng thái sự kiện, `eventEndsAt`). Lý do dùng deny-list: vé chuyển nhượng/cấp mới có ID mới. Xác minh QR cục bộ theo thứ tự cố định 13 bước (đúng định dạng ký của `TicketQrSigner`), cửa sổ **nửa mở** `[vf, vu)`, kiểm tra đồng hồ, không dùng `kid` lạ, không lộ khóa riêng. QR đã xác minh cục bộ không phải admission có thẩm quyền.

## 8. Thiết kế PWA (doc 07)
Dùng API nền tảng, không thêm dependency. SW đăng ký với `scope: '/checkin'`; không bao giờ cache `/api/*`; điều hướng network-first có timeout 3 s; không `skipWaiting` tự động (banner "Có bản cập nhật" chỉ áp dụng khi hàng đợi đã lưu); cache có phiên bản; yêu cầu secure context (HTTPS) — cần quyết định hạ tầng D-B08-11. Khóa thiết bị vẫn **chỉ trong bộ nhớ**; lưu bền chứng thư/snapshot/hàng đợi cần Technical Lead duyệt (D-B08-05).

## 9. Mô hình IndexedDB (doc 08)
DB mới `gate-keep-gate-v2`: `meta`, `authority`, `snapshot`, `jwks`, `scans` (khóa `scanId`=idempotencyKey; chỉ mục `bySeq` duy nhất, `byState`, `byTicket`, `byFingerprint`), `outbox_batches`, `audit_local`. Bản ghi có `seq`, chuỗi băm `prevHash/hash`, `qrFp`, `clientCheckinAt` (chuỗi ISO nguyên văn để fingerprint không đổi), trạng thái đồng bộ, kết quả máy chủ. `qrPayload` chỉ giữ khi chưa ACK. Lưu giữ: không xóa bản ghi chưa ACK.

## 10. Hàng đợi offline (doc 09)
Ghi bền trước khi hiển thị PROVISIONAL; trùng cục bộ bị từ chối; sống sót sau reload/restart; `SENDING` về `RETRY` khi khởi động; backoff không giới hạn số lần nhưng không bao giờ bỏ; hết dung lượng ⇒ không cấp PROVISIONAL; ngắt kết nối/đăng xuất/thu hồi **không xóa** hàng đợi; Web Locks theo thiết bị; thiếu Web Locks ⇒ tắt offline.

## 11. Giao thức đồng bộ (doc 10)
Giữ nguyên danh tính yêu cầu BATCH-07 (key + thiết bị + fingerprint). Đề xuất endpoint mới cộng thêm `POST /api/checkin/offline/sync` có phong bì (`batchId`, `fromSeq/toSeq`, `closing`, `chainHead`), 1..500 mục (giới hạn chuẩn PD-13), ánh xạ theo `idempotencyKey`, lỗi từng mục (`CHECKIN_REQUEST_CONFLICT`, `TEMPORARY_FAILURE`, `OFFLINE_SEQ_CONFLICT`), watermark tính từ bản ghi đã commit. Quyết định D-B08-04 (A/B/C).

## 12. Giải quyết xung đột (doc 11)
15 kịch bản (cùng vé hai thiết bị, offline vs online, đồng bộ lặp, cùng khóa khác payload, chuyển nhượng/VOID/hoàn tiền/hủy sự kiện/thu hồi trước đồng bộ, hết cửa sổ, đồng hồ bị chỉnh…). Nguyên tắc: thứ tự commit và đồng hồ máy chủ là cuối cùng; xung đột được lưu và hiển thị, **không** chuyển thành ACCEPTED mâu thuẫn. Rủi ro dư R-03 (snapshot cũ trước khi cửa sổ mở) được nêu và đề xuất D-B08-15.

## 13. An toàn tài chính D-15 (doc 12)
Hiện tại `usageEstablishable` chặn mọi thiết bị gắn sự kiện, không có lối ra. Thiết kế bằng chứng đóng: **E1** đồng bộ đóng (seq liền mạch + chain head + khai báo hàng đợi rỗng) và **E2** thủ tục chấm dứt có kiểm soát (chỉ ADMIN, có lý do, tham chiếu bằng chứng, xác nhận rủi ro dư). Không phải bằng chứng: thu hồi, hết hạn, vắng ACCEPTED, im lặng, đăng xuất. **Giữ nguyên D-15 hiện tại cho đến khi D-B08-02 được duyệt.** Không làm yếu bất kỳ guard hoàn tiền/chuyển nhượng/VOID nào; không động tới khoản VNPay PENDING được bảo vệ; không tích hợp thanh toán ngoài.

## 14. Thay đổi cơ sở dữ liệu đề xuất (doc 14)
Chỉ forward-only, **chưa tạo file, chưa giả định số migration** (V19 của B07 còn untracked): bảng `checkin_offline_designations` (unique index một phần + FK ghép thiết bị–sự kiện), `checkin_offline_certificates`, `checkin_offline_closures`, `checkin_sync_batches`; cột bổ sung nullable trên `checkin_records` (`source`, `offline_seq`, `designation_id`, `certificate_id`, `sync_batch_id`; dữ liệu cũ giữ NULL = không rõ); cờ `checkin_devices.legacy_offline_unresolved` (mặc định TRUE cho bản ghi hiện có). Mỗi thay đổi có lý do, tương thích, ràng buộc, chỉ mục, xử lý lịch sử, truy vấn preflight, kế hoạch sao lưu/khôi phục (không xóa volume), kế hoạch test migration.

## 15. Thiết kế UX Frontend (doc 16)
Mở rộng Scanner Portal theo UX-01: thanh trạng thái (trực tuyến/ngoại tuyến/ủy quyền/chờ đồng bộ/đồng bộ lần cuối), thẻ kết quả **"CHO VÀO TẠM THỜI — Chưa được máy chủ xác nhận"** màu hổ phách (không bao giờ xanh), thông báo tiếng Việt cho mọi lý do từ chối cục bộ và mọi kết quả đồng bộ (xung đột đỏ), bảng hàng đợi, tiến trình, thử lại, thiết bị bị thu hồi, chứng thư hết hạn, lỗi lưu trữ, **ngắt kết nối an toàn** (không có lựa chọn xóa hàng đợi); phía quản trị: chỉ định/kết thúc/chấm dứt có kiểm soát.

## 16. Kiểm kê QA (doc 17; `docs/qa/batch-08/`)
**67 TC** (14 chuẩn bắt buộc + 53 bổ sung), **202 assertion**, 20 finding, 13 rủi ro đồng thời, tất cả `NOT_EXECUTED`/`PLANNED`; chuỗi FR→AC→Assertion→TC→Phương pháp→Bằng chứng→Disposition. Bao phủ: unit, PostgreSQL IT, **Kafka thật (cô lập)** cho hủy sự kiện/VOID, trình duyệt offline, IndexedDB, Service Worker, mất mạng, ủy quyền thiết bị, chứng thư, đồng bộ, đồng thời (N≥25), an toàn tài chính, Playwright, kế hoạch điện thoại thật (Android/iOS, cần HTTPS). Không có PASS nào được ghi.

## 17. Kế hoạch Dataset v7.0 (doc 18)
Chỉ kế hoạch: fixture xác định (UUIDv5, mốc thời gian cố định, tiền tố `B8-`), cộng thêm trên v6.0 (chưa tồn tại — phụ thuộc BATCH-07), giữ nguyên v5.0/v6.0 và khoản thanh toán VNPay được bảo vệ. Phủ đủ 13 kịch bản yêu cầu; mỗi sự kiện chỉ một designation mở nên dùng nhiều sự kiện.

## 18. Phụ thuộc BATCH-07 (doc 19)
21 dòng (xác thực thiết bị, vòng đời thiết bị, L7, V19, fingerprint, xác thực trước replay, chống trùng online, hợp đồng kết quả, hủy sự kiện, bảo vệ tài chính, Scanner Portal, hành vi mất mạng, lưu trữ cục bộ, cô lập môi trường test, rate limit, lịch sử, Dataset v6.0, guard chuyển nhượng/VOID/hoàn tiền, khóa QR, UX-01). Hiện: 3 hạng mục ACCEPTED_B06 hoàn toàn (guard tài chính D-15, cổng `TicketUsagePort`, khóa QR/JWKS), 3 hạng mục hỗn hợp, 1 chưa bắt đầu (Dataset v6.0), 1 thiết kế UX chưa duyệt, còn lại 13 hạng mục là WIP BATCH-07 chưa chấp nhận (gồm DEP-21 script HTTPS LAN). Quan sát đáng chú ý: `tryAccept` WIP lấy G→L1 trước L6 nên tuần tự hóa quét với hủy sự kiện (liên quan OI-B07-01) — chờ B07 xác nhận.

## 19. Quyết định cần Technical Lead (doc 21; 21 quyết định, tất cả PROPOSED)
Chặn triển khai: D-B08-01 (phạm vi), 02 (tinh chỉnh D-15), 03 (PROVISIONAL cục bộ), 04 (endpoint đồng bộ), 05 (lưu bền chứng thư/hàng đợi), 06 (khóa ký chứng thư riêng), 11 (HTTPS), 15 (guard snapshot cũ), 16 (thủ tục chấm dứt), 17 (hàng đợi thiết bị bị thu hồi), 18 (tuần tự hóa cấp chứng thư vs hoàn tiền), 19 (cho phép môi trường test). Khuyến nghị nằm trong từng dòng.

## 20. Gói công việc triển khai (doc 22)
WP-0 kiểm toán delta → WP-1 migration → WP-2 designation → WP-3 chứng thư/snapshot/JWKS → WP-4 đồng bộ/watermark/closure → WP-5 D-15 và guard tài chính → WP-6 khóa/đồng thời → WP-7 module offline frontend → WP-8 PWA → WP-9 UX → WP-10 dataset → WP-11 tài liệu → WP-12 thực thi/bằng chứng → WP-13 điện thoại thật. Chỉ chạy test tập trung theo từng WP, không chạy hồi quy toàn bộ trừ khi được yêu cầu.

## 21. Kiểm tra artifact
`docs/qa/batch-08/validation-report.json` (chỉ kiểm tra **cấu trúc**, không phải nghiệm thu chức năng) và `manifest.json` (SHA-256 mọi artifact). Kiểm tra tự động: CSV/JSON hợp lệ; mỗi assertion→TC tồn tại; mỗi TC→AC hoặc SUPPLEMENTARY; ID duy nhất; đủ 14 AC, mỗi AC có TC và assertion bắt buộc; không có PASS/đã thực thi; mức độ finding hợp lệ; không có bí mật trong artifact; chỉ ghi vào hai thư mục được phép.

## 22. Kế hoạch kiểm toán delta sau BATCH-07 (doc 19)
Kích hoạt khi BATCH-07 được chấp nhận: ghi commit, tính lại SHA-256, đọc lại hợp đồng theo thứ tự (V19/fingerprint → L7/G-L1-L6/D-B07-05 → revoke → outcome/envelope → guard tài chính → scanner/history → rate limit → Dataset v6.0), tái suy dẫn số migration và vị trí L8, cập nhật finding/dependency/test mapping/manifest, báo cáo delta; sau đó mới mở khóa triển khai.

**Dừng tại cổng duyệt thiết kế.** Không mã production nào bị sửa; không test nào được chạy.

---

# PHASE 02 - Báo cáo kỹ thuật cho Technical Lead (handoff B07 → B08, nghiên cứu kiến trúc offline)

**Trạng thái: PHASE_02_RESEARCH_COMPLETE_AWAITING_TL_REVIEW. Không tự phê duyệt. Không triển khai.** Mọi test = `NOT_EXECUTED`; không PoC nào được chạy; BATCH-07 chưa được TL chấp nhận.

1. **B07 components đã kiểm tra:** `SubmitCheckinApplicationService`, `CheckinRecordRepositoryAdapter.tryAccept`, `TicketUsageAdapter`, `TicketQrVerifier/Signer`, `RsaKeyProvider`, `JwksController`, Register/Revoke device, V8/V19, `nginx.conf`, `checkinStore/Crypto/Pwa`, `checkin-sw.js` (doc 23). Chưa đọc lại: History/RateLimit/DeviceController, test B07, Centralized Audit 15/27/31/32, Checkin.jsx.
2. **Hiện trạng đã xác minh:** thứ tự kiểm tra, fingerprint v1, khóa G→L1→L6→L7, cửa sổ `[validFrom,validUntil)` theo giờ server, unique `(ticket_id,entry_no)` (V8), index idempotency V19, verifier bỏ qua `kid`, JWKS một khóa, D-15 bảo thủ.
3. **Tái sử dụng được:** engine, batch per-item, fingerprint, V19/V8, outcome set, guard D-15, outbox (ma trận 23 dòng: `component-reuse-matrix.csv`).
4. **Blocker B07:** acceptance của TL; F7-12 audit thu hồi bền vững (CLOSURE-05); A7-0056; A7-0090/94 (hoãn phần cứng); xoay credential DB; Dataset v6.0. Không được đẩy audit nguồn sang BATCH-12.
5. **Phạm vi BA:** FR-CHK-06/07, AC-CHK-06-01..07, AC-CHK-07-01..05, BRule-012, PD-04/05, NFR-06/09 (đã đối chiếu nguyên văn). Chưa xác minh lại AC-CHK-01-06/07.
6. **Kiến trúc offline:** quyết định server là cuối cùng; local chỉ PROVISIONAL; quan sát offline = bản ghi bất biến + provenance; không thêm outcome mới (doc 24).
7. **Công nghệ:** ADOPT native IndexedDB, Web Crypto, Web Locks (fail-closed), StorageManager; RETAIN native SW; BroadcastChannel chỉ hỗ trợ; DEFER Workbox/vite-plugin-pwa; CONDITIONAL Dexie; REJECT Background Sync (doc 26). Nghiên cứu web chỉ một phần - phần lớn khẳng định về trình duyệt/license là `UNVERIFIED-PRIOR`.
8. **Giới hạn nhất quán:** KHÔNG cam kết exactly-once vật lý toàn cục; thu hồi/hủy không vô hiệu hóa trình duyệt đang offline; lưu trữ trình duyệt có thể mất.
9. **Vòng đời authority:** GRANTED→ACTIVE→TERMINATING→CLOSED_SYNCED/CLOSED_CESSATION; unique một-authority; handover chỉ sau closure (doc 25).
10. **Clock-skew (APP-07):** neo giờ server + monotonic + high-water mark; ±30 s bình thường, 30 s-5 phút dải bảo vệ, >5 phút (hoặc >1 giờ theo TL) tắt offline; rollback/forward fail-closed (doc 25).
11. **Hàng đợi:** `gate-keep-gate-v2`, commit-before-display, state machine QUEUED→…→ACKED_TERMINAL, Web Locks đa tab (doc 27).
12. **Sync protocol:** endpoint bổ sung, `ackedThroughSeq` liên tục, replay theo digest, gap chặn closing, 200 không phải ACK (doc 28).
13. **Xung đột:** bảng quyết định offline-vs-online, hai thiết bị, transfer/VOID/cancel/refund/revoke/multi-entry (doc 24 §4).
14. **An toàn tài chính:** D-15 giữ nguyên; A7-0056 coi là chưa xong; lỗ hổng CP-B08-01 (người đã vào nhưng `EXPIRED_WINDOW` → vé vẫn hoàn được) cần TL quyết.
15. **Centralized Audit:** B08 chỉ sinh source row bền vững cục bộ; không biểu diễn quan sát offline thành ACCEPTED; tương thích với thiết kế audit cần chủ thiết kế xác nhận (chưa đọc).
16. **API/DB:** thêm `/api/checkin/offline/sync`; bảng M8-1..6 đối chiếu; **chưa gán số migration**, không tạo file migration; `revoked_by` thuộc B07 (doc 28).
17. **PoC cần cấp phép:** PoC-01..08 (doc 29), chỉ môi trường cô lập.
18. **Phạm vi QA:** 67 TC Phase 01 + 29 kịch bản lỗi mới (`failure-scenario-matrix.csv`), tất cả NOT_EXECUTED; Dataset v7.0 và Offline Scanner Lab chỉ ở dạng thiết kế.
19. **Work package sửa đổi:** WP-0..WP-12 (doc 30), thêm PoC trước khi đóng thiết kế.
20. **Quyết định cần TL:** D-B08-01..21 (Phase 01) + D-B08-22..31 (doc 30), đặc biệt D-B08-22 (observed-entry marker), 23 (clock), 24 (maxOfflineWindow), 25 (batch của thiết bị bị thu hồi), 28/29 (phụ thuộc).

Dừng tại cổng review kiến trúc BATCH-08.
