# Trung tâm audit: thiết kế lại (WP-AUD-D1)

Phạm vi: tài liệu + prototype tĩnh, không đụng `frontend/src` hay backend. Ngôn ngữ hình ảnh "Giấy & Mực" của Phase 06 giữ nguyên (`../phase-06/prototypes/tokens.css`, `app.css`; prototype chỉ thêm `prototypes/audit.css`). Từ điển sự kiện: `event-catalog.md|json`. Prototype: `prototypes/{overview,log,trace,recon,export}.html`; ảnh: `prototypes/shots/*-final-{1280,360}.png` (vòng lặp r1..r5 của Tổng quan, Nhật ký, Chi tiết còn giữ làm bằng chứng).

> Cảnh báo dữ liệu: không đăng nhập được Dev (HTTP 401 với `SEED_ADMIN_PASSWORD` trong tệp bí mật). Mọi số liệu trong prototype là **mô phỏng bám hợp đồng**, xem `data/README.md`. Phân tích API/DTO dựa trên mã nguồn thật (`AuditQueryController`, `AuditQueryRepository`, `EventFilter`, `AuditExportController`, `AuditReplayController`, `AuditReviewController`, `audit-contract`).

## 1. Vì sao bản cũ khó hiểu (phát hiện từ mã, không chỉ từ ảnh)

| Lỗi của prototype cũ | Hệ quả | Cách mới |
|---|---|---|
| Dùng mã bịa `checkin.scan.duplicate`, `payment.mock.completed`; thật ra action là `ADMISSION_DUPLICATE`, `PAYMENT_CAPTURED_OR_CONFIRMED` (58 action trong catalog) | Thiết kế không khớp dữ liệu thật | Từ điển sinh thẳng từ `audit-event-catalog.csv`, kiểm tự động đủ 58/58 |
| Bảng 6 cột, mã kỹ thuật in đậm, cột "Correlation" | Admin phải tự dịch mã | Mỗi dòng là một **câu** ("Cổng B phát hiện một vé bị quét trùng"), mã gốc nhỏ và mờ |
| Chỉ có danh sách; không có tổng quan, truy vết, đối soát | Không trả lời được "hệ thống có mất bản ghi không" | 5 mục rõ nhiệm vụ |
| Chi tiết = 4 ô + JSON thô | Người không rành kỹ thuật bỏ cuộc | Câu tóm tắt, thông tin chính, "trước → sau" có nhãn tiếng Việt, JSON gập |
| Giả định dòng danh sách có payload | Sai: `GET /events` **không trả before/after/metadata** | Mỗi action có câu mức danh sách (chỉ actor/target/reason) và câu mức chi tiết |
| Tác nhân "minh.anh@…" | API chỉ trả `actor.type/id/roles`, không có tên | Chip tên cần API tra cứu (đề xuất #3), degrade thành "Người dùng …a1b2" |

## 2. Người dùng và câu hỏi

**Ai**: quản trị viên (ADMIN đang active, Identity xác nhận mỗi request). Không phải kỹ sư; biết vận hành sự kiện, không biết Kafka/outbox. Mở Trung tâm audit trong 3 hoàn cảnh: (a) có khiếu nại ("khách nói bị trừ tiền nhưng không có vé"), (b) kiểm tra định kỳ đầu ngày, (c) kiểm toán/điều tra bảo mật.

| Câu hỏi thật | Trả lời ở đâu | Cách |
|---|---|---|
| "Ai đã làm gì với vé này?" | Truy vết → Theo vé | Dòng thời gian của vé + các lượt quét |
| "Vì sao thanh toán lỗi?" | Truy vết → Theo yêu cầu (correlation) | Chuỗi đăng nhập → giữ chỗ → thanh toán lỗi → đơn hết hạn, có ô "Điểm lỗi / Sau đó" |
| "Hệ thống có mất bản ghi không?" | Đối soát & tiếp nhận | Bản ghi trung tâm / nguồn, mục lệch, lỗi tiếp nhận, hướng dẫn việc cần làm |
| "Hôm nay có gì bất thường?" | Tổng quan | 4 thẻ "Cần bạn xem" + biểu đồ |
| "Người này đã làm gì?" | Truy vết → Theo người | actor timeline |
| "Cho kiểm toán xin dữ liệu" | Xuất & phát lại | Xuất CSV/NDJSON có mã SHA-256 |

## 3. Kiến trúc thông tin

Thanh tab trong trang (cố định dưới tiêu đề): **Tổng quan / Nhật ký / Truy vết / Đối soát & tiếp nhận (huy hiệu = số mục cần chú ý) / Xuất & phát lại**. Sidebar admin chung chỉ có một mục "Trung tâm audit". Mọi khung lọc đều là tham số URL (chia sẻ được). Chip "Cần xem xét" ở Tổng quan nối thẳng vào Nhật ký với bộ lọc tương ứng; dòng bất kỳ mở Chi tiết; Chi tiết nối sang Truy vết.

Thanh tiêu đề luôn có **dấu "Dữ liệu tới HH:MM"** từ `asOf.queriedAt`; tooltip nói rõ đây là độ tươi, không phải cam kết đầy đủ (`completeness` luôn `NOT_ASSERTED`).

## 4. Màn hình

Quy ước: desktop 1280 = sidebar 240 + nội dung ~1040; mobile 360 = thanh đầu + tab cuộn ngang + một cột.

### 4.1 Tổng quan (`overview.html`)
- **Bố cục**: (1) 4 thẻ "Cần bạn xem hôm nay" (lỗi tiếp nhận chưa xử lý, mục lệch đối soát, vé quét trùng, thanh toán lỗi), mỗi thẻ: số + một câu giải thích + nút đi tới đúng bộ lọc; (2) 4 KPI (tổng, % thành công, bị từ chối, lỗi hệ thống); (3) cột chồng "Số bản ghi theo thời gian" (xanh=thành công, cam=lỗi hệ thống, đỏ=từ chối; chồng lỗi lên trên); (4) donut kết quả; (5) top 7 việc (nhãn Việt + mã gốc mờ, bấm vào lọc Nhật ký); (6) sức khỏe nguồn (khớp x/y, thời gian đối soát); (7) 5 việc đáng chú ý gần đây.
- **360**: thẻ và KPI xếp 1/2 cột, biểu đồ co theo viewBox, thanh phân đoạn 24 giờ/7 ngày/30 ngày giữ nguyên.
- **Nguồn dữ liệu**: biểu đồ/donut/top **cần API thống kê** (đề xuất #1); hiện chỉ có thể xấp xỉ bằng cách phân trang `GET /events` (tối đa 200/trang, bắt buộc có cửa sổ ≤31 ngày). Sức khỏe nguồn = `reconciliation/status` (`asOf.sources[]`: `newestEvent`, `checkpoint`, `latestRun`, `openItemsByKind`) + `openIngestionFailures`.
- **Trạng thái**: tải = khung xám (`skel`) cho từng thẻ; trống (chưa có dữ liệu trong khoảng) = "Chưa có bản ghi trong 24 giờ qua" + nút chuyển 7 ngày; lỗi = thẻ cảnh báo "Chưa tải được số liệu" + Thử lại (từng thẻ độc lập, không làm trắng trang).
- **Hover**: mỗi cột có tooltip "ngày: kết quả: số". Màu không phải thông tin duy nhất: legend chữ + số, donut có danh sách %.

### 4.2 Nhật ký (`log.html`)
- **Bộ lọc**: ô tìm + "Thêm bộ lọc" (miền, kết quả, nguồn, người thực hiện, đối tượng, mã truy vết, sự kiện phạm vi); chip **Thời gian** (Hôm nay/24 giờ/7 ngày/30 ngày/Chọn ngày, tối đa 31 ngày vì `RANGE_REQUIRED`); **Lọc nhanh** (Cần xem xét, Lỗi hệ thống, Bị từ chối, Vé quét trùng, Thanh toán lỗi, Tài khoản & quyền, Việc của quản trị, Ẩn việc thường ngày); **Đã lưu** (3 bộ ví dụ + "Lưu bộ lọc này"; lưu ở `localStorage` + URL, vì API không có "saved filter"); dòng "Đang lọc: … Xóa bộ lọc".
- **Dòng "câu chuyện"**: cột giờ (HH:mm + tương đối "45 phút trước"; ngày ở thanh tiêu đề nhóm "Hôm nay · 17/12"; tooltip giờ tuyệt đối đầy đủ + UTC) · dấu mức (hình tròn có biểu tượng action, thanh màu bên trái chỉ ở notice trở lên) · **câu** in đậm (tên người/đối tượng nổi bật) · hàng nhãn: huy hiệu gộp "Cảnh báo · Bị từ chối" (biểu tượng + chữ), chip lý do (bỏ nếu câu đã nêu), chip người thực hiện, chip đối tượng · mã gốc nhỏ mờ. Dòng bình thường (info + thành công) thu gọn thành câu + mã gốc để mắt nhảy tới dòng bất thường.
- **Mật độ**: Thoải mái / Gọn. **Phím tắt**: `j`/`k` đổi dòng, `Enter` mở chi tiết, `Esc` đóng, `/` tìm, (đề xuất) `g` rồi `o|l|t|r|e` chuyển mục.
- **Phân trang**: keyset, nút "Tải thêm bản ghi cũ hơn" (`nextCursor`); không đếm tổng (API không trả tổng); chip lọc nhanh không hiện số vì cùng lý do.
- **Trống**: biểu tượng + "Không có bản ghi nào khớp" + gợi ý mở rộng thời gian + nút xóa lọc. **Lỗi**: ánh xạ mã API sang câu Việt (`RANGE_REQUIRED` → "Cần chọn khoảng thời gian…", xem catalog §10); `INVALID_CURSOR` → tự tải lại từ đầu. **Tải**: 6 dòng skeleton.

### 4.3 Chi tiết (ngăn bên phải, 480px; 360 = tờ phủ kín dưới thanh đầu)
Thứ tự: huy hiệu mức + kết quả → **câu tóm tắt** (mức chi tiết, có số liệu) + giờ tuyệt đối + tương đối → giải thích action (từ điển) → ô "Lý do" (tiếng Việt + mã gốc) → **Thông tin chính** (người thực hiện + vai trò, đối tượng, các *fact chính* của action) → **Liên quan** (cả chuỗi cùng yêu cầu; lịch sử của vé/đối tượng; mọi việc của người này) → **Nội dung thay đổi** (bảng Trước → Sau với nhãn Việt, dòng đổi tô vàng nhạt; "Bổ sung" = metadata; ẩn khóa chỉ kỹ thuật như `legacy_*`) → **Dữ liệu kỹ thuật** gập (eventId, correlation, requestId, nguồn+seq, fingerprint, JSON có màu, nút Sao chép) → chân: "Chỉ đọc… việc mở chi tiết được ghi lại (`AUDIT_SENSITIVE_READ`); dữ liệu nhạy cảm đã che".
Hành vi: mở chi tiết = `GET /events/{id}` **ghi một sự kiện tự-audit trước khi trả dữ liệu** (503 `SELF_AUDIT_UNAVAILABLE` nếu không ghi được → hiện thông báo "không ghi được dấu vết nên hệ thống từ chối trả dữ liệu"). Vì vậy chi tiết chỉ tải khi bấm, không tải trước khi rê chuột. Giá trị `[REDACTED]` hiển thị "Đã che". Action lạ: khung thông tin "chưa có trong từ điển" + dữ liệu thô.

### 4.4 Truy vết (`trace.html`)
Ba chế độ: **Theo yêu cầu** (`/correlations/{id}`), **Theo vé/đối tượng** (`/resources/{type}/{id}/timeline`), **Theo người** (`/actors/{id}/timeline`). Đầu trang: ô nhập mã, tên chuỗi, 4 số (sự kiện, dịch vụ, kéo dài, mức cao nhất) và **hộp kể chuyện** ("Điểm lỗi: … Sau đó: …" / "Có hai lần quét cách nhau 19 phút"). Dòng thời gian dọc: cột mốc (+m:ss từ bước đầu cho chuỗi yêu cầu; giờ thật cho vé/người), nút tròn biểu tượng, thẻ có câu + nhãn dịch vụ (tài khoản / bán vé / audit, ba màu) + mức + mã; khoảng cách giữa hai bước >1 phút được ghi "1 phút 30 giây sau". Bước lỗi tô nền cảnh báo. Cột phải: dịch vụ tham gia, thông tin chuỗi, lời nhắc "mở chuỗi được ghi lại". 360: một cột, mốc thời gian nằm trên thẻ.
Giới hạn thật: API không trả `causationId` nên **không vẽ được cây nhân quả**, chỉ theo giờ; resource của lượt quét là `ADMISSION`, vé nằm ở `metadata.ticket_id` (không lọc được), nên "lịch sử vé" đầy đủ cần API đề xuất #4.

### 4.5 Đối soát & tiếp nhận (`recon.html`)
Ba thẻ đầu: từng dịch vụ nguồn (x/y bản ghi, thanh tiến, "Khớp"/"n mục lệch", lần đối soát cuối) + thẻ "Cách đọc" nói thẳng "khớp chỉ đúng tại lần chạy gần nhất". Ba tab:
1. **Mục lệch**: chip Đang mở/Đã đóng/loại/nguồn; mỗi mục là một thẻ: mức, **tên loại bằng tiếng Việt** (7 loại, catalog §7), trạng thái rà soát (Chưa ai xem / Đang điều tra / Đã xác nhận), giải thích một câu, nguồn, phát hiện khi nào, khung "Nên làm". Nút: **Phát lại** (chỉ `MISSING_IN_CENTRAL`, ô chọn nhiều mục bị khóa với loại khác), **Ghi chú rà soát** → hộp thoại (Đang điều tra / Đã xác nhận + lý do 10–1000 ký tự, bộ đếm, nhắc "không đóng mục"). 409 `ITEM_ALREADY_CLOSED` → thông báo "mục đã được đối soát đóng".
2. **Lỗi tiếp nhận**: banner giải thích (bản ghi bị từ chối, trung tâm không lưu nội dung); thẻ theo loại (7 loại, mức, số lần gặp, lần đầu/gần nhất, so dấu vân tay đã lưu và mới cho `INTEGRITY_CONFLICT`), đã xử lý có dấu tích. **Không có nút xử lý** vì API chỉ đọc (đề xuất #6).
3. **Các lần chạy**: bảng thời gian, nguồn, trạng thái (4), bản ghi nguồn / khớp / lệch, thời gian chạy. 360: hộp cuộn ngang.
Trống ("Không có mục lệch nào, tất cả khớp") dùng biểu tượng tích xanh.

### 4.6 Xuất & phát lại (`export.html`)
- **Xuất**: phạm vi lấy từ bộ lọc Nhật ký, chọn CSV/NDJSON, ghi chú "không gồm trước/sau/metadata" → hộp **xác nhận** (4 gạch đầu dòng: gồm gì, không gồm gì, được ghi lại trước khi tạo tệp, mỗi lần một lệnh, >10.000 dòng bị từ chối chứ không cắt) → **tiến trình** 4 bước (kiểm tra, ghi nhận, tạo tệp, tải về; thanh không xác định vì API đồng bộ một lần, không có phần trăm) → **kết quả** (tên tệp, số dòng `X-Audit-Export-Count`, SHA-256 `X-Audit-Export-Sha256` + nút chép) hoặc **lỗi** (`EXPORT_TOO_LARGE` 422 kèm gợi ý thu hẹp; `EXPORT_ALREADY_RUNNING` 409). Lịch sử xuất = các sự kiện `AUDIT_EXPORT_CREATED`.
- **Phát lại**: danh sách mục `MISSING_IN_CENTRAL` đang mở có ô chọn → xác nhận ("lấy lại đúng bản ghi gốc; **không** thu tiền/phát vé lại; không động vào mục khác; được ghi lại trước; mỗi lúc một lần") → tiến trình từng bản ghi → kết quả theo từng id (12 mã kết quả có nhãn Việt: INSERTED, ALREADY_PRESENT, UNRECOVERABLE…). 503 `REPLAY_UNAVAILABLE`, 409, 422 `REPLAY_TOO_LARGE` (>1000) có thông báo riêng.
- Hộp thoại: `role=alertdialog`, tiêu điểm vào nút an toàn (Hủy) trước, Esc hủy; thao tác ghi dữ liệu có nút chính 1 màu, không dùng đỏ vì không hủy hoại dữ liệu.

## 5. Quyền, riêng tư, an toàn
- Chỉ ADMIN (nginx `/api/admin/audit/` + `AdminAuthorityFilter`). Người không đủ quyền: 403 → trang "Chỉ quản trị viên được xem Trung tâm audit", không lộ cấu trúc.
- Chỉ đọc tuyệt đối (không nút sửa/xóa). Hai ngoại lệ đã ghi lại: ghi chú rà soát (thêm dòng mới, không đổi mục) và phát lại.
- Không bao giờ render giá trị payload bằng HTML thô (escape); CSV đã chống công thức (server). Email trong payload đã bị allowlist loại; tên hiển thị lấy qua API tra cứu cần chính sách PII (Owner quyết).
- Mọi giờ hiển thị theo múi giờ người xem (Asia/Ho_Chi_Minh), tooltip UTC.

## 6. Phím tắt
`/` tìm · `j`/`k` dòng kế/trước · `Enter` mở chi tiết · `Esc` đóng ngăn/hộp thoại · (đề xuất) `g o|l|t|r|e` chuyển mục · `?` mở bảng phím tắt. Nhãn phím luôn nhìn thấy ở thanh công cụ danh sách.

## 7. Ánh xạ trường API sang giao diện

| Trường API | Hiển thị |
|---|---|
| `occurredAt` | Giờ + tương đối; nhóm theo ngày |
| `action` + `outcome` | Nhãn Việt, biểu tượng, mức (catalog), câu; mã gốc mờ |
| `reasonCode` | Chip lý do tiếng Việt; mã lạ giữ nguyên |
| `actor.type/id/roles` | Chip người (loại, tên nếu tra được, vai trò); `UNAUTHENTICATED` = "Chưa đăng nhập" |
| `resource.type/id` | Chip đối tượng (tên loại tiếng Việt + tên/mã ngắn); liên kết timeline |
| `scopeEventId` | Bộ lọc "Sự kiện"; chip tên sự kiện (khi tra được) |
| `correlationId` | Nút "Cả chuỗi cùng yêu cầu" → Truy vết; ở dữ liệu kỹ thuật |
| `requestId`, `fingerprint`, `origin`, `schemaVersion`, `sourceSeq`, `ingestedAt` | Chỉ trong "Dữ liệu kỹ thuật"; `origin=IMPORTED` hiện nhãn "Nhập từ lịch sử" |
| `sourceService` | Nhãn dịch vụ (ba màu) trong Truy vết, bộ lọc "Nguồn" |
| `before/after/metadata` (chi tiết) | Fact chính, bảng Trước → Sau, Bổ sung, JSON gập |
| `asOf.queriedAt`, `.completeness`, `.sources[]` | Dấu "Dữ liệu tới…", thẻ sức khỏe |
| `nextCursor` | "Tải thêm" |
| failures: `kind, occurrences, firstSeenAt, lastSeenAt, resolvedAt/By, incoming/storedFingerprint, reasonCode` | Thẻ lỗi tiếp nhận |
| runs: `status, startedAt, finishedAt, sourceCount, matchedCount, discrepancyCount` | Bảng lần chạy, thẻ nguồn |
| items: `kind, detail, openedAt, closedAt, reviewState, runId, sourceService, eventId` | Thẻ mục lệch; `detail` là mã ngắn (vd `PUBLISHED_OLDER_THAN_INGEST_SLA`) → dùng làm chú thích kỹ thuật |
| reviews: `status, justification, reviewerUserId, reviewedAt` | Lịch sử rà soát trong thẻ mục (tên người rà cần tra cứu) |
| export headers `X-Audit-Export-*` | Hộp kết quả xuất |
| replay `results{id: code}` | Danh sách kết quả theo id |

## 8. Phát hiện từ API và dữ liệu thật

1. **Danh sách không có payload** (`SUMMARY_COLUMNS` không gồm before/after/metadata). Câu ở dòng chỉ dùng actor/target/reason; số liệu (số vé, số tiền, tên sự kiện) chỉ có sau khi mở chi tiết.
2. **Xem chi tiết/correlation tự ghi một sự kiện audit** (fail-closed). UI không được tải chi tiết hàng loạt hay prefetch; script lấy dữ liệu của tôi vì vậy cũng sẽ để lại vết.
3. **Hồ sơ phủ khoảng thời gian bắt buộc** (`RANGE_REQUIRED`, ≤31 ngày) trừ khi lọc theo actor/resource/correlation: cửa sổ mặc định phải luôn có.
4. **Lượt quét vé gắn `resource=ADMISSION`, vé nằm ở `metadata.ticket_id`**; metadata không có chỉ mục lọc → "ai đã làm gì với vé này" không trả lời đầy đủ qua API hiện tại.
5. **Không trả tên/email**: chỉ id UUID; "Quản trị viên …a1b2" nếu không có tra cứu.
6. **Không có `causationId`/`clientObservedAt` trong DTO** dù hợp đồng ghi (schema có), nên Truy vết chỉ theo giờ.
7. **Ma trận coverage Phase 05 ghi sai tham số của A6**: `/ingestion-failures` chỉ nhận `kind, resolved, limit, cursor`; gửi `sourceService/status/open` trả 400 `INVALID_FILTER` (`only(...)`). Tương tự `/reconciliation/runs` chỉ nhận `sourceService,status,limit,cursor`. `/reconciliation/items` nhận `sourceService,kind,open,runId,limit,cursor` (không có `status`).
8. **Failures: không có cách đánh dấu đã xử lý** và không có nội dung bản ghi; `resolvedBy` chỉ là chuỗi.
9. **Rà soát không đóng mục** (`itemChanged=false`): "Đã xác nhận" không làm mục biến mất khỏi "Đang mở" → UI phải nói rõ, nếu không admin tưởng đã xong.
10. **Mọi catalog action DESIGN ONLY (nhóm AE-OFF, B08) chưa phát**; 12 action OFFLINE vẫn có trong từ điển để UI không vỡ khi bật.
11. **Phát lại trả 200 với `results` từng id** (không phải lỗi cả lô), cần hiển thị theo id.
12. Rủi ro dữ liệu: `LOGIN`/`TOKEN_REFRESHED`/gửi email xác minh được **gộp theo cửa sổ** (`suppressed_count`), nên đếm sự kiện không bằng đếm lượt đăng nhập; UI ghi "gộp thêm n lần".

## 9. API đề xuất (cần Owner/TL duyệt, backend chưa có)

| # | API | Vì sao |
|---|---|---|
| 1 | `GET /api/admin/audit/stats?from&to&bucket=hour\|day` trả đếm theo bucket × outcome, theo action, domain, actor type, severity (hoặc top actor) | Biểu đồ Tổng quan, chip lọc có số; hiện phải phân trang hàng nghìn dòng |
| 2 | Thêm vào mỗi dòng danh sách một `summary` (≤6 fact đã allowlist) hoặc `headline` | Câu danh sách đầy đủ số liệu không cần mở chi tiết |
| 3 | `GET /api/admin/audit/directory?ids=` (id → tên hiển thị/vai trò, che email) | Tên người/thiết bị/sự kiện/vé trong chip; cần chính sách PII |
| 4 | Lọc theo `relatedResourceType/relatedResourceId` (hoặc chỉ mục `metadata.ticket_id`) | "Lịch sử của vé" đầy đủ |
| 5 | Thêm `causationId`, `clientObservedAt` vào chi tiết/correlation | Vẽ cây nhân quả, độ lệch đồng hồ thiết bị |
| 6 | `POST /ingestion-failures/{id}/resolve` (có ghi chú) | Đóng vòng xử lý lỗi tiếp nhận |
| 7 | `action` nhận nhiều giá trị / `excludeAction`, `outcome` nhiều giá trị, `q` tìm chữ | Chip "Ẩn việc thường ngày", "Cần xem xét" = DENIED+FAILURE trong một lời gọi |
| 8 | `GET /export/preview?...` trả số dòng ước tính | Cảnh báo `EXPORT_TOO_LARGE` trước khi bấm |
| 9 | `POST /reconciliation/runs` (chạy đối soát ngay) | Nút "Đối soát lại" sau khi sửa nguồn |
| 10 | `GET /catalog` trả danh sách action/outcome được phép | Đồng bộ từ điển, thay vì bản sao trong FE |

## 10. Vòng lặp thiết kế (tự phê bình "5 giây")
| Vòng | Màn | Phát hiện (nhìn ảnh) | Sửa |
|---|---|---|---|
| r1 | Tổng quan | Thẻ cần-xem 2 cột lãng phí; donut bị nén, chữ dính; thẻ sức khỏe hẹp; "Thanh toán thanh toán …75ed", "Đơn đơn giữ chỗ" | Breakpoint 64rem, donut xếp dọc, bỏ cột phải; bỏ danh từ lặp trong mẫu câu; thanh toán lỗi không lặp |
| r1 | Nhật ký | Tràn ngang 329 px ở 360; ngày lặp ở mỗi dòng; chip "Thông tin"+"Thành công" trên mọi dòng | `min-width:0`; chỉ giờ trong dòng; dòng bình thường thu gọn |
| r2 | Nhật ký | Người làm xuất hiện 3 lần (câu, chip, đối tượng); 4 hàng lọc quá cao | Bỏ chip ở dòng thường; gom bộ lọc 4 hàng gọn hơn, thêm "Ẩn việc thường ngày" |
| r3 | Nhật ký/Chi tiết | Hai huy hiệu "Cảnh báo" + "Bị từ chối" thừa; chip thiết bị kèm id lạ | Huy hiệu gộp "Cảnh báo · Bị từ chối"; id chỉ khi không tra được |
| r4 | Chi tiết | Đối tượng chỉ là "…f075" | Thêm loại: "lượt vào cổng …f075"; lịch sử xuất rỗng (dữ liệu) sửa |
| r5 | Mobile | Thẻ cần-xem vỡ (lưới 2 cột sai), Truy vết cột phải đứng cạnh | Bỏ quy tắc mobile sai, bỏ `style` inline đè media; kiểm tràn ngang = 0 mọi trang |

## 11. Chưa kiểm chứng
Không có dữ liệu Dev thật (401); độ chính xác của khối lượng, tên loại lỗi thực tế và `reasonCode` dịch vụ (ví dụ lý do thanh toán `PROVIDER_DECLINED` là giả định) chưa xác minh. Chưa chạy validator màu của kỹ năng dataviz (dùng màu trạng thái đã kiểm tương phản ở Phase 06; cột xanh/cam/đỏ có nhãn chữ và tooltip). Chưa kiểm bằng trình đọc màn hình; chưa kiểm phím tắt ngoài `j/k/Enter/Esc//`. Prototype là JS thuần đọc dữ liệu nhúng, không phải mã sản xuất; tên lớp CSS `a-*`, `srow`, `sheet` là gợi ý.
