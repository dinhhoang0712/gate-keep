# 04 — Bản đồ hành trình người dùng

Mỗi hành trình gồm: (1) chuỗi bước *dựa trên API/nghiệp vụ có thật*, (2) bảng **9 trạng thái bắt buộc**: Happy · Lỗi · Trống · Đang tải · Từ chối quyền · Hết phiên · Offline · Xung đột — cộng ghi chú *"cấm hiển thị"* (điều giao diện không được nói).

Nguồn: BA (PD-01..18, BRule), `docs/api/ticketing-platform.md`, `docs/api/identily-service.md`, `[CODE-BE]` route, `[CODE-FE]`. Mọi hành trình là **giả thuyết thiết kế** về cách người dùng đi qua hệ thống; không phải quan sát thực.

Quy ước mã lỗi chung `[BA 12, PD-08]`: 401 thiếu/hết hạn/sai JWT · 403 thiếu role / email chưa xác minh / tài khoản khóa · 404 không tồn tại **hoặc không thuộc quyền** (UI không phân biệt được) · 409 xung đột nghiệp vụ · 423 đăng nhập bị khóa · 429 rate-limit hoặc trần giữ vé (`Retry-After`).

---

## J1. Khám phá và mua vé (Customer / Public)

**Bước:** Catalog (`GET /api/event?q&category&page`) → Chi tiết (`GET /api/event/{id}`, `…/ticket-types`) → chọn loại vé + số lượng (+ mã) → báo giá (`GET …/quote`) → *(đăng nhập nếu cần)* → giữ chỗ (`POST …/reservations`) → Checkout.

| Trạng thái | Hành vi cần thiết kế | Căn cứ |
|---|---|---|
| Happy | Thấy giá cuối từ server → giữ chỗ → sang checkout với đồng hồ | K-01 |
| Lỗi | Hết vé (409) → chuyển sang waitlist; sự kiện chưa mở/đã đóng/đã hủy (409 hoặc 404); mã giảm giá sai/hết hạn/hết lượt (400 kèm lý do); vượt trần 10 vé vật lý (429, *khác* rate-limit IP); email chưa xác minh (403); hệ thống bận (503) | API doc "Thứ tự kiểm tra"; `EventDetail` |
| Trống | Không có sự kiện phù hợp bộ lọc; sự kiện chưa có loại vé; tất cả loại vé hết/chưa bán | `Home`; `salesState` |
| Đang tải | Skeleton cho catalog/chi tiết; báo giá chỉ cho phép mua khi đã có; nút giữ chỗ khóa khi submit | `EventDetail` |
| Từ chối quyền | Chưa đăng nhập → đăng nhập rồi **quay lại đúng sự kiện + lựa chọn**; email chưa xác minh → giải thích và đưa tới xác minh (không chỉ dòng chữ đỏ) | `state.from` |
| Hết phiên | Khi bấm giữ chỗ gặp 401 → đăng nhập lại và giữ nguyên lựa chọn; không mất số lượng/mã | `EventDetail` (một phần) |
| Offline | Mất mạng khi báo giá/giữ chỗ → báo "chưa tạo đơn", cho thử lại; **không** coi là đã giữ chỗ | — |
| Xung đột | Tồn kho đổi giữa báo giá và giữ chỗ (409); cạnh tranh với ưu tiên waitlist (409 "ưu tiên danh sách chờ") | API doc |
| **Cấm hiển thị** | "Còn N vé" như cam kết (chỉ là `remaining` tại thời điểm tải); giá tự tính phía client; "đã giữ chỗ" trước khi có `reservationId` hợp lệ | PD-01/02 |

Khoảng trống: danh sách không trả giá/còn vé (F-10); `programDetails` không có (F-04); điều khoản hoàn tiền hardcode (F-05).

## J2. Thanh toán và nhận vé (Customer)

**Bước:** Checkout (`GET /api/reservations/{id}`, `GET /api/payment/capabilities`) → chọn phương thức → `POST /api/payment/requests` → *(MOCK/FREE: kết quả ngay)* hoặc *(VNPay: `paymentUrl` → chuyển hướng)* → `PaymentResult` (`POST /api/payment/vnpay/sync/{txnRef}`, poll) → vé `ISSUED` (bất đồng bộ, thường < 1–2 giây) → `MyTickets`.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | PAID + vé đã phát hành → hiển thị QR / link tới vé | K-04 |
| Lỗi | `FAILED` (thật sự thất bại) → cho đặt lại nếu còn hạn; lỗi mạng/503 khi tạo payment → **idempotent theo reservationId** nên thử lại an toàn; MOCK bị cấm (403); VNPay chưa bật (400) | PD-13, API doc |
| "Chưa rõ" (không phải lỗi) | `AWAITING_PAYMENT`, `UNDER_REVIEW` (đang xác minh), callback chậm → **không bao giờ hiện FAILED**; "đã thu tiền, chờ phát hành"; `REFUND_PENDING/PROCESSING/REFUNDED` | PD-17, BRule-009 |
| Trống | Mở `/payment-result` không có tham số → "Chưa có giao dịch để tra cứu" | `PaymentResult` |
| Đang tải | Đang kiểm tra giao dịch; poll tối đa 10 lần × 1,5s; sau đó dừng và hướng dẫn cách kiểm tra lại | `PaymentResult` |
| Từ chối quyền | Đơn của người khác → 404; chưa đăng nhập → đăng nhập lại và quay lại | API doc |
| Hết phiên | Quay về từ VNPay khi JWT hết hạn → đăng nhập lại **mà không mất `txnRef/reservationId`** | URL param |
| Offline | Mất mạng ở trang kết quả: giữ thông tin đã biết, nêu "không xác nhận được lúc này", cho thử lại | — |
| Xung đột | Hold hết hạn nhưng có payment PENDING → **không tự giải phóng** (PD-02); hủy giữ chỗ khi đã có payment bảo vệ → 409 | PD-02 |
| **Cấm hiển thị** | "Thanh toán thành công" chỉ vì redirect trở về (PD-17); "hết hạn = thất bại"; "đã hoàn tiền" khi mới `REFUND_REQUIRED`; tiền thật với MOCK | BA, K-04 |

Ghi chú API: `GET /api/payment/requests/by-reservation/{id}` được mô tả "chỉ khi bật VNPay, ngược lại 404" ⇒ với MOCK/FREE người mua có thể **không** tra lại được trạng thái sau khi rời trang `[CHƯA XÁC MINH — BA ghi đây là delta TO-BE "protected payment for FREE/MOCK reads independent of mode"]`.

## J3. Coupon, Bundle và Waitlist (Customer)

**Coupon** (`GET …/quote?coupon=`): áp dụng ở bước báo giá; lượt dùng tính theo reservation và hoàn khi reservation hủy. Lỗi 400 có lý do.
**Bundle** (`bundleSize`): `quantity` là số *đơn vị*; số vé vật lý = `quantity × bundleSize` (tối đa 10). UI phải hiển thị cả hai con số.
**Waitlist** (`POST …/waitlist`, `GET /api/my/waitlist`, `DELETE /api/waitlist/{id}`): một entry sống/loại vé, tối đa 5 WAITING/OFFERED; xếp hàng *first-fitting*; **offer = reservation thật TTL 10 phút**, đưa người dùng tới `/checkout/{reservationId}`.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Vào hàng chờ → nhận email offer → mở link → checkout trước `offerExpiresAt` | PD-07 |
| Lỗi | Đã có entry sống/vượt 5 entry/vé còn (hãy đặt thẳng) (409); `quantity × bundleSize > 10` (400); chưa xác minh email (403) | API doc |
| Trống | Chưa có entry; coupon chưa có | `MyTickets` |
| Đang tải | Danh sách ≤ 50 entry mới nhất | API doc |
| Từ chối quyền | Chưa xác minh → không vào hàng chờ; vẫn *rời/từ chối* được entry hiện có | PD-08 |
| Hết phiên | Mở link offer từ email khi chưa đăng nhập → đăng nhập → quay lại đúng `/checkout/:reservationId` | route hợp đồng |
| Offline | — (không có hành vi đặc biệt) | — |
| Xung đột | **Từ chối offer đang có payment PENDING/COMPLETED → 409, entry vẫn OFFERED** (không hủy âm thầm); tài khoản chạm trần giữ vé → **không bị loại**, thử lại ở chu kỳ sau | API doc, PD-07 |
| **Cấm hiển thị** | "Bạn là người thứ N" (backend không trả vị trí); "chắc chắn có vé"; offer vĩnh viễn | PD-07 |

Khoảng trống: không có API vị trí hàng chờ; hạn offer theo giờ server cần xác nhận hợp đồng B09 (`offerExpiresAt` mới thêm, chưa nghiệm thu).

## J4. Vé của tôi, chuyển nhượng, gửi lại (Customer)

**Bước:** `GET /api/my/tickets` (phân trang, mới nhất trước) → chi tiết vé (`GET /api/ticket/{id}`: `canDisplayQr`, `canTransfer`, `canResend`, `unavailableReasonCode`) → hiển thị QR / chuyển (`POST …/transfer`) / gửi lại (`POST …/resend`, 202, tối đa 5 lần).

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Mở QR nhanh trên điện thoại; chuyển cho email khác; vé cũ → `TRANSFERRED`, người nhận có vé **mới** | PD-06 |
| Lỗi | Không chuyển được: sau T−60 phút, đã dùng, đã chuyển ≥2 lần, sự kiện hủy, hoàn tiền đang xử lý (409 + `code`) — dùng `unavailableReasonCode` để *giải thích* thay vì ẩn nút | BA, API doc |
| Trống | Chưa có vé → đưa tới catalog; có hold đang chờ → tới checkout *(nhưng không có API liệt kê hold)* | J-08 |
| Đang tải | Có thể nhiều trang (FE gom hết, `size=200`) | `ticketService` |
| Từ chối quyền | Vé người khác → 404 | API doc |
| Hết phiên | 401 → đăng nhập lại giữ nguyên trang | — |
| Offline | **Cần quyết định thiết kế:** QR có hiển thị được khi mất mạng không? (vé đã tải trước) — chưa có chính sách hay bằng chứng `[CHƯA XÁC MINH]` | — |
| Xung đột | Chuyển nhượng đồng thời với check-in/void → kết quả nhất quán (BA); UI phải đọc lại trạng thái sau lỗi | PD-06 |
| **Cấm hiển thị** | QR của vé `VOID/REFUNDED/TRANSFERRED/EVENT_CANCELLED`; trạng thái "đã dùng" (hệ thống không có `USED` — chỉ `entryNo` ở check-in); QR của người khác | API doc |

## J5. Vé mời (Guest Ticket)

**Bước (Organizer):** `POST /api/manage/events/{id}/guests` (+ `Idempotency-Key`) → vé phát hành, email tới người nhận. **Người nhận** nhận email (`TICKET_ISSUED`), không cần tài khoản/xác minh email.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Organizer nhập danh sách → xác nhận → thấy kết quả từng người | GST-01 |
| Lỗi | Vượt quota loại vé (409); event hủy/không mở; key trùng nội dung khác (409); định dạng key sai (400) | API doc |
| Trống | Chưa có khách mời | — |
| Đang tải | Đang phát hành; khóa nút | — |
| Từ chối quyền | Organizer sự kiện khác → 404 | BA 12 |
| Hết phiên | 401 giữa lúc nhập danh sách dài → **không mất danh sách đã nhập** | — |
| Offline | Mất mạng giữa gửi → trạng thái chưa rõ ⇒ gửi lại **cùng Idempotency-Key** để không tốn quota (FE hiện chưa dùng — F-30) | API doc |
| Xung đột | Gửi lại cùng key + cùng nội dung → trả lại vé cũ, không ghi audit lần hai | API doc |
| **Cấm hiển thị** | "Đã gửi email" khi mới tạo vé (trạng thái email là bất đồng bộ: PENDING/SENT/FAILED/UNKNOWN/SKIPPED) | B10 |

## J6. Quản lý sự kiện (Organizer)

**Bước:** `/manage` → tạo (`POST /api/event`, DRAFT hoặc PUBLISHED) → ảnh bìa (`POST …/event-images`) → loại vé (`POST …/ticket-types`) → lịch bán (`PATCH` `salesStartAt/salesEndAt`) → xuất bản (`PATCH status=PUBLISHED`) → coupon, khách mời → vận hành → (tùy chọn) hủy (`PATCH status=CANCELLED + cancelReason`).

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Hoàn tất thiết lập tối thiểu (tên, thời gian, ≥1 loại vé) → xuất bản | EVT-01..03 |
| Lỗi | Validation (tên ≤160, venue ≤200, mô tả ≤4000, `endsAt > startsAt`, ảnh JPG/PNG ≤5 MiB ≤20 triệu px → 413); chuyển trạng thái không hợp lệ (409); đổi `startsAt/endsAt` sau khi đã có vé/giữ chỗ (bị chặn — PD-11) | PD-11, PD-14 |
| Trống | Chưa có sự kiện → hướng dẫn tạo; chưa có loại vé/coupon/khách | — |
| Đang tải | Danh sách phân trang theo server; sự kiện chi tiết cần `report` bảo vệ mới hiển thị | `EventManagement` |
| Từ chối quyền | Sự kiện của người khác → 404; USER → 403 | BA 12 |
| Hết phiên | Đang soạn form dài → giữ nội dung nháp cục bộ khi 401 | — |
| Offline | Soạn offline không hỗ trợ — báo rõ | — |
| Xung đột | Sửa đồng thời hai tab; **hủy sự kiện không đảo ngược**: hold không có payment bị hủy, payment PENDING được đối soát, nghĩa vụ hoàn tiền tạo hồ sơ — organizer cần thấy hệ quả *trước* khi bấm | PD-03 |
| **Cấm hiển thị** | Hứa "sẽ hoàn tiền tự động" khi hủy (PD-03: ADMIN xử lý, không tự gửi hàng loạt); cho sửa loại vé sau tạo (ngoài phạm vi) | PD-03, BA 17 |

## J7. Check-in online / offline (Check-in Application — thiết bị)

**Bước:** Organizer/Admin tạo thiết bị (`POST /api/checkin/devices` → `apiKey` hiện một lần) → nhân viên nhập khóa vào thiết bị (`X-Device-Key`) → quét (`POST /api/checkin`, mỗi lần quét một `idempotencyKey` UUID) → kết quả. **Offline:** *chuẩn bị khi còn online* (chỉ định authority, tải gói tin cậy/lease/bundle) → quét cục bộ → hàng đợi → đồng bộ (`POST /api/checkin/offline/sync`) → server quyết định cuối.

Kết quả máy chủ (`outcome`): `ACCEPTED`, `DUPLICATE`, `INVALID_SIGNATURE`, `WRONG_EVENT`, `EXPIRED_WINDOW`, `TICKET_VOIDED`, `DEVICE_NOT_FOUND`, `DEVICE_REVOKED`, `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE` (đủ 10 giá trị của enum `CheckinOutcome` `[CODE-BE]`; `docs/api` mới liệt kê 8). Quyết định cục bộ: `PROVISIONAL_ADMIT`, `PROVISIONAL_DENY`; trạng thái giao diện `UNRESOLVED`, `CONFLICT`.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | ACCEPTED, hiển thị `entryNo` (lượt thứ mấy) lớn, rõ | CHK-04 |
| Lỗi | Từng outcome → thông điệp + hành động cho nhân viên (xem `06` P-27): DUPLICATE (đã vào), WRONG_EVENT (sai cổng/sai sự kiện), EXPIRED_WINDOW (ngoài giờ), VOIDED (vé vô hiệu/chuyển/hoàn), key sai/thu hồi (200 có cấu trúc, **không** phải 401) | API doc |
| Trống | Chưa có lượt quét ("Lượt quét gần đây") | `Checkin` |
| Đang tải | Đang xác thực với server; chống quét lặp khi chờ | `Checkin` |
| Từ chối quyền | Khóa thiết bị sai/bị thu hồi → trạng thái *thiết bị*, hướng dẫn liên hệ organizer; **không** là "vé không hợp lệ" | `DEVICE_*` |
| Hết phiên | Thiết bị không có "phiên" kiểu JWT; lease/gói tin cậy có hạn → báo hết hạn chuẩn bị offline | B08 |
| **Offline** | Có authority + gói sẵn sàng: cho **quyết định tạm thời** (nhãn *chưa được máy chủ xác nhận*); không sẵn sàng: *từ chối dùng offline* và nêu lý do (thiếu khóa/gói, authority đã chấm dứt, sự kiện đã biết là hủy); hiển thị hàng đợi (chờ / đang gửi / đã xác nhận / bị chặn) | PD-04, `OfflinePanel` |
| Xung đột | Sau đồng bộ: provisional admit bị server từ chối → `CONFLICT` hiện cho staff, **không tự đổi timestamp/override**; `EXPIRED_WINDOW` nếu đồng bộ sau `validUntil`; hai thiết bị cùng offline **không** được phép (một authority/sự kiện) | PD-05, PD-13 |
| **Cấm hiển thị** | Màu xanh/"ĐƯỢC VÀO" cho quyết định tạm thời như thể là xác nhận; "vé đã dùng" như một trạng thái vé; QR thô/PII trong lịch sử | PD-04, B07 |

Khoảng trống: giao diện chỉ định authority (F-26) và luồng thiết lập khóa/vân tay dễ dùng (xem `06`).

## J8. Báo cáo và thống kê (Organizer / Admin)

**Bước:** `GET …/report`, `GET …/analytics?days=7|30|90&timezone&compare`, `GET /api/checkin/events/{id}/{stats|timeline|analytics|records}`, CSV `attendees.csv` / `payments.csv`.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Thấy tiến độ bán, doanh thu **tách mô phỏng/thật** (B11-D01 — chờ TL xác nhận), tỷ lệ tham dự **kèm mẫu số**, offline sync | B11 |
| Lỗi | `days` ngoài 7/30/90 hoặc timezone sai (400); `bucketMinutes` ngoài 1..1440 (400) | API doc |
| Trống | Sự kiện chưa có đơn/lượt quét; chưa tới ngày bán | — |
| Đang tải | Số liệu có `asOf` — hiển thị "tính đến …" | B11 |
| Từ chối quyền | Sự kiện của người khác → 403/404 | API doc |
| Hết phiên | Tải CSV mà hết phiên → thông báo, không tải file lỗi | — |
| Offline | **Số quét offline chưa đồng bộ là không biết** (`deviceBacklogObservable` luôn `false`) → nêu rõ "chỉ gồm lượt đã được máy chủ nhận", **không ước lượng** | B11-D06 |
| Xung đột | `acceptedEntries + duplicate + rejected = scanAttempts`; xung đột offline (conflicts) **không** tính là check-in | API doc |
| **Cấm hiển thị** | Doanh thu mô phỏng như thật; "tỷ lệ tham dự" không có mẫu số; ước lượng tồn đọng thiết bị | PD-12, B11 |

## J9. Thông báo (Notification)

Backend hiện **chỉ có email** (qua outbox → Kafka → `notification_deliveries` → worker → SMTP), loại: `TICKET_ISSUED`, `TICKET_RESEND`, `TICKET_VOIDED`, `WAITLIST_OFFERED`, `EVENT_CANCELLED` (+ email xác minh/đặt lại mật khẩu từ identity). Organizer xem trạng thái giao qua `GET …/notifications?status&type&page` (`PENDING|SENT|FAILED|UNKNOWN|SKIPPED`).

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Người dùng nhận email có link đúng route hợp đồng | B10 |
| Lỗi | Email `FAILED/UNKNOWN` → organizer thấy và biết hành động tiếp (gửi lại vé cho người nhận) | B10 |
| Trống | Chưa có thông báo | — |
| **Không có** | **Không có thông báo trong ứng dụng, không có chuông, không có push, không có API đánh dấu đã đọc.** Thiết kế **không được** tạo trung tâm thông báo giả. | `[CODE-BE]` |
| **Cấm hiển thị** | "Đã gửi" khi trạng thái là PENDING/UNKNOWN; badge đếm giả | B10 |

## J10. Audit Log (Admin)

**API (B12, `audit-service`):** `GET /api/admin/audit/events` (lọc `from/to`, `domain`, `action`, `outcome`, `actorId`, `resourceType/Id`…), `…/events/{id}` (chi tiết có before/after; **việc xem chi tiết tự nó được ghi audit** — "self-audited"), `…/resources/{type}/{id}/timeline`, `…/actors/{id}/timeline`, `…/correlations/{id}` (self-audited), `…/ingestion-failures`, `…/reconciliation/{status|runs|items}`, `POST …/replay` (≤1000 id; self-audited bắt buộc), `GET …/export` (đồng bộ, có giới hạn dòng/timeout; self-audited bắt buộc), `POST/GET …/reconciliation/items/{id}/reviews`. Phân trang **keyset** (`limit` mặc định 50, tối đa 200, `cursor` mờ đục); tìm kiếm không có bộ lọc tài nguyên/tương quan/actor phải nằm trong ≤ 31 ngày; mọi phản hồi có `asOf` theo nguồn (**nhất quán cuối cùng**). `[DOC centralized-audit/17]` — controller không có tham số `reason`: đừng thiết kế ô "lý do truy cập" nếu backend không nhận.

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Admin lọc → xem timeline tài nguyên → mở chi tiết (UI nên báo trước "việc xem này sẽ được ghi nhận") | B12 doc 17, 20 |
| Lỗi | 400 bộ lọc/cursor/khoảng sai; 422 replay vượt giới hạn; **503 → không dữ liệu một phần** (không hiển thị kết quả dở dang); dữ liệu chậm (`asOf`) không phải lỗi | doc 17 |
| Trống | Không có sự kiện phù hợp | — |
| Từ chối quyền | 403 không phải ADMIN — **authority được kiểm tra lại mỗi request, không cache, fail-closed** | doc 17 |
| Hết phiên | 401/403 → đăng nhập lại; không giữ dữ liệu nhạy cảm trong state | — |
| Xung đột | 409 replay đang chạy | doc 17 |
| **Cấm hiển thị** | Token, mật khẩu, khóa thiết bị thô, QR đầy đủ (PD-15); nút "xóa/sửa log" | PD-15 |

⚠ **Hiện không có giao diện**; hợp đồng thuộc B12 "chờ TL review", cutover Dev có cổng AUTH-1..6. Dev-server cần `VITE_AUDIT_SERVICE_URL` (doc 32). Không được thiết kế giao diện hi-fi trước khi hợp đồng ổn định.

## J11. Quản trị người dùng và thanh toán (Admin)

**Người dùng:** `GET /api/user/admin/users`, `…/{id}`, `PATCH …/status {ACTIVE|LOCKED}`, `PATCH …/roles`. Bảo vệ *last ADMIN*; đổi role có hiệu lực ở token **kế tiếp** (cần giải thích với admin).
**Thanh toán/tài chính:** `GET /api/admin/payments` (lọc), `…/{id}`, `…/provider-events`, `…/financial-cases` (+ `acknowledge`, `dispositions`), `POST …/refund {reason 1..500}` (ADMIN).

| Trạng thái | Hành vi | Căn cứ |
|---|---|---|
| Happy | Tra cứu → xác nhận hồ sơ (≤24h) → xử lý có bằng chứng/lý do (≤48h, mục tiêu vận hành) | PD-12 |
| Lỗi | Khóa/hạ quyền admin cuối cùng bị từ chối; hoàn tiền bị 409 khi không đủ điều kiện (D-15: không xác lập được việc đã sử dụng vé offline); role không hợp lệ (400) | API doc |
| Trống | Không có hồ sơ mở | — |
| Từ chối quyền | USER/ORGANIZER → 403; chưa đăng nhập → 401 | API doc |
| Xung đột | Hai admin cùng xử lý một hồ sơ; trạng thái sau PATCH phải đọc lại và so khớp (K-07) | — |
| **Cấm hiển thị** | "Đã hoàn tiền" khi chưa có xác nhận từ nhà cung cấp; tiền MOCK/FREE như tiền thật | PD-12 |

---

## Ma trận phủ trạng thái (tóm tắt)

| Hành trình | Hiện có trong FE | Thiếu so với bảng trên |
|---|---|---|
| J1 | Phần lớn | Quay lại đúng lựa chọn sau đăng nhập; giải thích TTL/trần trước khi giữ |
| J2 | Tốt (K-04) | Hướng dẫn sau khi hết poll; `by-reservation` với MOCK |
| J3 | Có (waitlist trong `MyTickets`) | Tách trang; xác nhận hợp đồng B09 |
| J4 | Có | Trang chi tiết vé; chính sách offline QR; N+1 |
| J5 | Có form | `Idempotency-Key`; trạng thái email |
| J6 | Có | Hệ quả hủy; chỉ định authority |
| J7 | Có, an toàn | Chỉ định authority; thiết lập offline dễ dùng |
| J8 | Có một phần | `analytics` check-in; tách doanh thu |
| J9 | — | Chỉ cần trạng thái email cho organizer |
| J10 | — | Toàn bộ |
| J11 | Có | Tóm tắt/ưu tiên theo SLA |
