# 03 — Organizer Workspace (WorkspaceShell)

Shell: thanh trên (công tắc không gian, tài khoản) + **sidebar theo giai đoạn sự kiện** (Tổng quan · Chuẩn bị · Bán hàng · Ngày diễn ra · Sau sự kiện). Tối ưu desktop; mobile = drawer + bảng→thẻ; theo dõi (Trực tiếp, Báo cáo) dùng tốt trên mobile, tạo sự kiện **không** là mục tiêu tối ưu. Quy ước/S-xx: `00-README-conventions.md`.

Quyền: ORGANIZER chỉ sự kiện **của mình** (khớp email không phân biệt hoa thường); ADMIN xem tất cả. Sự kiện của người khác/không tồn tại đều trả `404` → S-404 (không lộ tồn tại). USER vào `/manage` → `403` (S-403 → về `/me`).

Khung chung (desktop)
```
┌ Gate-Keep · Tổ chức sự kiện ─────── [Không gian ▾]  ‹email› ▾ ┐
│ Sự kiện › ‹name› › Bán hàng › Mã giảm giá                     │
├───────────────┬──────────────────────────────────────────────┤
│ ‹name›        │                                              │
│ [✓ Đang mở bán]│        (nội dung trang)                     │
│ ( Đổi sự kiện)│                                              │
│ Tổng quan     │                                              │
│ ▸ Chuẩn bị    │                                              │
│    Thiết lập  │                                              │
│    Loại vé    │                                              │
│ ▸ Bán hàng    │   Mục không khả dụng: vô hiệu hóa kèm lý do  │
│    Mã giảm giá│   ("Sau khi xuất bản"), không biến mất       │
│    Khách mời  │                                              │
│    Danh sách vé                                               │
│    Trạng thái email 🟡                                        │
│ ▸ Ngày diễn ra│                                              │
│    Thiết bị   │                                              │
│    Trực tiếp 🟡│                                             │
│    Lịch sử soát vé                                            │
│ ▸ Sau sự kiện │                                              │
│    Báo cáo    │                                              │
└───────────────┴──────────────────────────────────────────────┘
Mobile: ☰ mở drawer sidebar; breadcrumb rút thành "‹ ‹name›"; nội dung 1 cột.
```
Trạng thái mục sidebar theo `status`: `DRAFT` → "Danh sách vé", "Trạng thái email", "Trực tiếp", "Lịch sử" vô hiệu ("Sau khi xuất bản"); `CANCELLED` → Chuẩn bị chỉ đọc. A11y sidebar: `nav aria-label="Sự kiện"`, nhóm là `details`/heading, mục hiện tại `aria-current="page"`, mục vô hiệu có `aria-disabled` + mô tả lý do (không chỉ màu xám).

## ORG-01 — Danh sách sự kiện `/manage` ✅ (REDESIGN)

**Mục đích:** thấy sự kiện của tôi theo giai đoạn; mở nhanh; tạo mới.
```
Sự kiện của tôi                                   [ + Tạo sự kiện ]
(Tất cả)(Nháp)(Đang bán)(Đã hủy)   [Tìm tên/địa điểm____] [Danh mục ▾]
┌────────────────────────────────────────────────────────────────────┐
│ Sự kiện        │ Thời gian        │ Trạng thái     │ Danh mục │ ⋯  │
│ ‹name›‹venue›  │ ‹startsAt›       │ ● Đang mở bán  │ ‹cat›    │ Mở │
└────────────────────────────────────────────────────────────────────┘
« Trước   ‹từ›–‹đến› / ‹total›   Sau »
```
Mobile: thẻ (`name`, `startsAt`, nhãn trạng thái, nút "Mở"); tab trạng thái cuộn ngang có chủ đích.

| Trạng thái | Hiển thị |
|---|---|
| Trống (chưa có sự kiện) | "Bạn chưa có sự kiện nào." + [ Tạo sự kiện đầu tiên ] |
| Trống do lọc | "Không có sự kiện khớp bộ lọc." ( Xóa bộ lọc ) |
| S-LOAD/S-ERR/S-401/S-403/S-OFF | chuẩn; 403 (USER) → S-403 |
| Sắp xếp | cố định server `startsAt DESC` (không cho đổi) |

API: `GET /api/manage/events?q&status&category&page&size` → `content[]`: `eventId,name,venue,bannerUrl,startsAt,endsAt,status,category,salesStartAt,salesEndAt,createdAt,cancelledAt`. **Không** có doanh thu/số vé trong danh sách → không hiển thị chỉ số (cần mở sự kiện; {Q-W12}: đề xuất bổ sung tóm tắt nếu Owner muốn). Tab "Đang bán" = `PUBLISHED` (lọc `status`), "Đã kết thúc" = `endsAt` < now tính phía client trên trang đã tải (ghi chú). A11y: bảng có `caption`; tab lọc `role=tablist`; liên kết "Mở" có tên truy cập "Mở ‹name›".

## ORG-02 — Tạo sự kiện `/manage/events/new` (TaskShell) ✅ (SPLIT)

Biểu mẫu nhiều phần trên **một trang** có thanh tiến độ phần (không wizard cứng): Thông tin · Thời gian · Ảnh bìa · Xuất bản.
```
Tạo sự kiện   ‹ Thoát (MOD-16 nếu đã nhập)
 1 Thông tin    Tên* [____________] (≤160)  Địa điểm [________] (≤200)
                Danh mục [Âm nhạc ▾]  Mô tả [______________] (≤4000, bộ đếm)
 2 Thời gian    Bắt đầu* [__] Kết thúc* [__]  (Giờ Việt Nam, UTC+7)
                Mở bán từ [__] Ngừng bán [__] (tuỳ chọn)
 3 Ảnh bìa      [ Tải ảnh ] PNG/JPEG ≤ 5 MiB   ▓ xem trước (alt do người dùng nhập — Q-W13)
 4 Xuất bản     (o) Lưu nháp   (o) Xuất bản ngay → MOD-05
 [ Tạo sự kiện ]
```
| Trường | API (`POST /api/event`) | Kiểm tra tại chỗ |
|---|---|---|
| `name` | bắt buộc ≤160 code point | bộ đếm |
| `venue` / `description` | ≤200 / ≤4000 | bộ đếm |
| `startsAt` / `endsAt` | instant, tương lai; `endsAt > startsAt` | lỗi trường "Giờ bắt đầu phải ở tương lai" / "Kết thúc phải sau bắt đầu" |
| `category` | MUSIC…OTHER | select nhãn VI |
| `status` | `DRAFT`/`PUBLISHED` (mặc định server `PUBLISHED`; **wireframe mặc định chọn "Lưu nháp"** để tránh xuất bản ngoài ý muốn — khác mặc định server, chỉ là mặc định UI) | |
| `salesStartAt/salesEndAt` | tuỳ chọn | `salesEnd > salesStart` |
| `bannerUrl` | từ `POST /api/manage/event-images` → `url` | 413 "Ảnh vượt 5 MiB"; không phải PNG/JPEG "Chỉ nhận PNG hoặc JPEG" |

Trạng thái: S-LOAD khi gửi (khóa nút), S-OFF vô hiệu hóa gửi (giữ dữ liệu), 400 lỗi theo trường (`message` nối nhiều lỗi → tách hiển thị cạnh trường nếu parse được, nếu không hiển thị khối tóm tắt đầu form), 403 (USER) S-403. Thành công → `/manage/events/:id/overview` với toast "Đã tạo sự kiện" (nháp: gợi ý bước tiếp theo "Thêm loại vé"). A11y: thứ tự tab theo phần; khối tóm tắt lỗi nhận focus và liên kết tới trường; ảnh xem trước có `alt` do người dùng nhập hoặc rỗng + chữ "Ảnh bìa".

## ORG-03 — Tổng quan & mức sẵn sàng `…/overview` ✅🟡 (IMPROVE)

**Mục đích:** biết sự kiện đã sẵn sàng bán/soát vé chưa; các việc kế tiếp.
```
‹name›  [✎ Nháp]     [ Xuất bản ]  ← MOD-05, vô hiệu nếu thiếu điều kiện (kèm lý do)
Mức sẵn sàng (tính từ dữ liệu hiện có — không có API "readiness")
 ✓ Thông tin cơ bản đầy đủ      (name, startsAt, endsAt có)
 ✕ Chưa có loại vé              → ( Thêm loại vé )      ← ticket-types.length = 0
 ! Chưa có thiết bị soát vé     → ( Cấp thiết bị )      ← devices(eventId).length = 0
 (i) Soát vé khi mất mạng: xem ORG-14
Số liệu (as-of ‹generatedAt›)
 Đã phát hành ‹totals.ticketsIssued›  Đã soát ‹totals.checkedIn›  Thu ‹totals.collectedCents› ₫
 Doanh thu thực / mô phỏng: ‹revenue.realNetCents› / ‹revenue.simulatedNetCents›  [Hợp đồng chưa chốt B11-D01]
```
| Trạng thái | Hiển thị |
|---|---|
| Nháp | không có số liệu bán; chỉ danh sách việc cần làm |
| Chưa có đơn | các số = 0 kèm "Chưa có dữ liệu bán" (không ẩn) |
| S-LOAD | skeleton thẻ; báo cáo lỗi → S-ERR cục bộ không chặn danh sách việc |
| `CANCELLED` | banner (!) "Sự kiện đã hủy lúc ‹cancelledAt›. Lý do: ‹cancelReason›." + hậu quả; số liệu tóm tắt hậu hủy **{GAP-05}** không có → không dựng |
| S-403/404 | chuẩn |

API: `GET /api/manage/events/{id}/report` (`generatedAt, currency, ticketTypes[], totals{ticketsIssued, guestTickets, refunded, voided, checkedIn, noShow, collectedCents, refundedCents, netRevenueCents, couponDiscountCents, eligibleNow, attendedEligible, grossSalesCents, refundRequiredCents, refundRequiredCount}, payments[], revenue{realNetCents, simulatedNetCents, unknownNetCents}`), `…/analytics` 🟡. Mọi số có nhãn "tính đến ‹generatedAt›". Mục "Tiền thật/Mô phỏng" mang nhãn điều kiện B11-D01/GAP-04; trong bản MOCK-only mặc định **"Thanh toán thử nghiệm"**, không gọi là doanh thu thật. A11y: danh sách sẵn sàng là `ul`, mỗi dòng có chữ "Hoàn tất/Chưa xong/Cần chú ý" song song biểu tượng.

## ORG-04 — Thiết lập sự kiện (+ hủy) `…/settings` ✅ (REDESIGN)

Form giống ORG-02, **điền sẵn**, một nút lưu cho mỗi phần; trường bị khóa hiển thị lý do ("Không thể đổi giờ diễn sau khi đã có đơn"). `CANCELLED` → chỉ đọc.
```
Thiết lập
 [phần Thông tin][phần Thời gian][phần Ảnh bìa]   ( Lưu thay đổi )
 ── Vùng nguy hiểm ──
 Hủy sự kiện   ( Hủy sự kiện… ) → MOD-06
```
MOD-06 Hủy sự kiện: tiêu đề "Hủy sự kiện ‹name›?"; hệ quả: không mở lại; dừng bán/lời mời/khách mời; giữ chỗ chưa thanh toán bị hủy; thanh toán đang xử lý được đối soát; **khoản đã thu cần quản trị viên xử lý hoàn tiền — không hứa tự động**; ô lý do bắt buộc `cancelReason` 1..500 có bộ đếm; nút [ Hủy sự kiện ] (nhãn hành động) / ( Giữ sự kiện ). API: `PATCH /api/event/{id}` (`status=CANCELLED` + `cancelReason`; hợp lệ: `DRAFT→PUBLISHED|CANCELLED`, `PUBLISHED→CANCELLED`, khác `409`). Lỗi 400 lý do rỗng/quá dài tại ô; 409 chuyển trạng thái không hợp lệ hiển thị `message`. Lưu: S-LOAD khóa nút; S-OFF vô hiệu hóa (giữ dữ liệu). A11y: modal nguy hiểm focus mặc định ở nút an toàn; nút xác nhận chỉ bật khi có lý do.

## ORG-05 — Loại vé `…/ticket-types` ✅ (IMPROVE)

```
Loại vé                                    [ + Thêm loại vé ]
Tên │ Giá │ Hạn mức │ Đã phát hành │ Còn │ Hiệu lực │ Lượt vào │ Gói
GA  │ 500.000 ₫ │ 100 │ ‹issuedCount› │ ‹remaining› │ ‹validFrom›–‹validUntil› │ ‹maxEntries› │ ‹bundleSize›
```
Form thêm (drawer): `name` (≤120), `priceCents` (bắt buộc; 0 = Miễn phí → provider FREE), `quota` ≥1, `validFrom`, `validUntil` (> validFrom), `maxEntries` 1..50 (mặc định 1), `bundleSize` 1..20 (mặc định 1; chú thích "Mỗi đơn vị tạo ‹n› vé"). Nhập số: không thập phân/âm; hiện định dạng ₫ bên cạnh. Trạng thái: Trống "Chưa có loại vé. Thêm loại vé để mở bán." ; sự kiện `CANCELLED` ẩn nút thêm (chỉ đọc); **không có API sửa/xóa loại vé** → không vẽ nút sửa/xóa ({W-GAP-04}: nếu BA cần sửa giá/hạn mức → API mới). 400 theo trường, S-LOAD/ERR/403/404. Mobile: thẻ. A11y: bảng/thẻ có tên cột; `remaining` hiển thị "Còn 5/100" dạng chữ.

## ORG-06 — Mã giảm giá `…/coupons` ✅ (IMPROVE)

Bảng `code, type (PERCENT/FIXED), value, ticketTypeId→tên loại vé, maxRedemptions, validFrom, validUntil, active` + công tắc bật/tắt. Form tạo: `code` (3–40 ký tự A–Z 0–9 _ -), `type`, `value` (PERCENT 1..100; FIXED = ₫ cho mỗi vé), `ticketTypeId?`, `maxRedemptions?`, `validFrom?`, `validUntil?`. API: `GET|POST …/coupons`, `PATCH …/coupons/{couponId}` `{active}`. Lỗi: 409 "Mã đã tồn tại trong sự kiện này." Tắt mã: hộp xác nhận nhẹ "Khách đang dùng mã sẽ nhận thông báo mã không hợp lệ". Lượt dùng tính **mỗi đơn giữ chỗ** — ghi chú dưới `maxRedemptions`. **Không có** trường "đã dùng bao nhiêu" trong mô tả API đã đọc → cột đó là {W-GAP-05} (chưa có/không xác minh) — không hiển thị. Trống: "Chưa có mã giảm giá." A11y: công tắc có nhãn "Mã ‹code›: đang bật/tắt" (trạng thái bằng chữ).

## ORG-07 — Khách mời `…/guests` 🟡 (IMPROVE)

```
Mời khách        (Nháp hoặc đang bán; không cho Đã hủy/Đã kết thúc)
Loại vé [GA ▾]   Danh sách khách (1–200):  Tên [____] Email [____]  (✕)  [+ Thêm dòng]
Dán CSV (tuỳ chọn): ...                                       [ Gửi vé mời ]
Kết quả: ✓ ‹n› vé đã phát hành (không hiển thị QR)  · ✕ ‹lỗi theo trường›
```
API: `POST …/guests` `{ticketTypeId, guests:[{name,email}]}` + header `Idempotency-Key` (UI sinh khi mở form, **giữ nguyên khi thử lại**; 1..64 ký tự). Tất cả-hoặc-không: 409 hết hạn mức → "Không đủ vé trong loại này. Chưa có vé nào được phát." (không phát một phần); 409 cùng key nội dung khác → "Yêu cầu trùng mã nhưng khác nội dung — tải lại trang." Thành công trả danh sách vé **không QR**; nhãn "Vé đã được gửi qua email — xem trạng thái ở ‘Trạng thái email’" (link ORG-09 nếu 🔵). Trạng thái: sự kiện hủy/kết thúc → form vô hiệu hóa kèm lý do; S-OFF; S-429. Bảo vệ khỏi gửi đôi: sau khi bấm, nút "Đang gửi…" khóa. PII: email khách chỉ ở form, không lưu log/URL. A11y: bảng nhập dùng `fieldset`; lỗi theo dòng có số thứ tự "Dòng 3: email không hợp lệ".

## ORG-08 — Danh sách vé sự kiện `…/tickets` ✅ (IMPROVE)

Bảng: `holderName, holderEmail*, ticketTypeId→tên, status, source, issuedAt, maxEntries, transferCount, priceCents` + hành động ( Vô hiệu hóa ). `qrPayload = null` (QR là của người giữ vé) — **không** hiển thị/không có nút "xem QR". Bộ lọc theo trạng thái/nguồn **chưa có tham số server** (`GET /api/event/{id}/tickets?page&size` chỉ phân trang) → lọc/tìm chỉ "trong trang hiện tại", ghi nhãn rõ {W-GAP-06}. \*Email người giữ: hiển thị đủ cho Organizer của sự kiện (đang có trong DTO) — **xác nhận chính sách PII** {Q-W14}; đề xuất che mặc định, "Hiện" có ghi nhận.

MOD-07 Vô hiệu hóa vé: "Vé ‹mã rút gọn› sẽ không còn dùng để vào cửa. **Việc này không tự hoàn tiền.**" + lý do 1..500 bắt buộc (đếm). API `PATCH /api/ticket/{id}/status` `{status:"VOID", reason}` (cờ `canVoid` do server; `409 code` hiển thị lý do). Trạng thái: Trống "Chưa có vé nào được phát hành."; Nháp: mục vô hiệu hóa ở sidebar. A11y: nhãn trạng thái chữ; nút hành động có tên "Vô hiệu hóa vé của ‹holderName›".

## ORG-09 — Trạng thái email `…/notifications` 🔵🟡 (NEW)

Nhãn **"Hợp đồng chưa chốt"** (B10; V27 chưa áp dụng trên Dev) — màn chỉ đọc.
```
Trạng thái email      Lọc: Trạng thái [Tất cả ▾]  Loại [Tất cả ▾]
Loại │ Người nhận (đã che) │ Trạng thái │ Số lần thử │ Lần thử kế │ Lỗi │ Tạo lúc │ Gửi lúc
‹type›│ n***@g***.com        │ ✓ Đã gửi   │ ‹attempts› │ ‹nextAttemptAt›│ ‹lastErrorCode›│ ‹createdAt›│ ‹sentAt›
(i) "Đã gửi" nghĩa là nhà cung cấp email đã nhận yêu cầu, chưa chắc đã vào hộp thư.
```
Dữ liệu (đúng DTO `Item`): `deliveryId, type (TICKET_ISSUED|TICKET_RESEND|TICKET_VOIDED|WAITLIST_OFFERED|EVENT_CANCELLED), recipient (đã che), status, attempts, nextAttemptAt (chỉ PENDING), lastErrorCode, ticketId, createdAt, sentAt`; trang `{items,page,size,total}`; lọc `status,type,page,size≤100`. **Không** có nút gửi lại/khắc phục cho Organizer ({GAP-23}). Không tìm theo email (đã che). Nhãn `type` → VI: "Vé đã phát hành / Gửi lại vé / Vé bị vô hiệu / Lời mời danh sách chờ / Sự kiện bị hủy". `lastErrorCode`: hiển thị mã thô trong ngoặc, không dịch (không có bảng mã). Trạng thái: Trống "Chưa có email nào cho sự kiện này."; **API chưa có trên Dev (404/lỗi)** → khối "Tính năng chưa khả dụng trên môi trường này" thay vì "lỗi"; S-403/404. A11y: chip trạng thái chữ+biểu tượng; `UNKNOWN` có chú giải "Không xác định kết quả sau khi hết lần thử".

## ORG-10 — Thiết bị check-in `…/devices` ✅ (IMPROVE)

```
Thiết bị soát vé              [ + Cấp thiết bị ]
Tên │ Phạm vi │ Trạng thái │ Tạo lúc │ Thấy lần cuối │ ⋯
Cổng A│ Sự kiện này │ ✓ Đang hoạt động │ … │ ‹lastSeenAt› │ ( Thu hồi )
┌ Soát vé khi mất mạng (ORG-14) ──────────────────────────────────────┐
│ (i) Việc chỉ định thiết bị soát vé ngoại tuyến do Quản trị viên thực  │
│     hiện. Kết quả ngoại tuyến luôn là TẠM THỜI cho đến khi đồng bộ.   │
└─────────────────────────────────────────────────────────────────────┘
```
Cấp thiết bị → modal `label` → thành công **MOD-08 khóa hiện một lần**: "Sao chép khóa ngay. Bạn sẽ không xem lại được." ô khóa chỉ đọc + nút "Sao chép" + checkbox "Tôi đã lưu khóa" bật nút Đóng; không ghi vào URL/log. ORGANIZER **bắt buộc** `eventId` của sự kiện này (không có lựa chọn "mọi sự kiện" — chỉ ADMIN; GAP-21). MOD-09 Thu hồi: "Thu hồi vĩnh viễn. Thiết bị sẽ nhận ‘đã bị thu hồi’. Lượt quét ngoại tuyến chưa gửi cần Quản trị viên khôi phục." API: `GET /api/checkin/devices?eventId`, `POST /api/checkin/devices {label, eventId}` (→ `deviceId,label,eventId,apiKey`), `PATCH …/{deviceId}/revoke`. Trạng thái: Trống "Chưa có thiết bị. Cấp thiết bị để soát vé."; 404 (sự kiện người khác); S-OFF vô hiệu hóa ghi. A11y: khóa hiển thị `font monospace`, có nút sao chép; thông báo "Đã sao chép" live.

## ORG-11 — Theo dõi trực tiếp `…/live` ✅/🔵🟡 (IMPROVE)

Mục đích: xem tình hình cổng theo thời gian thực gần đúng (poll, không nói "thời gian thực"). Mobile dùng tốt.
```
Trực tiếp  cập nhật ‹asOf› · ( Làm mới ) [Tự làm mới 30s ▾]
 Đã vào ‹acceptedEntries›  Trùng ‹duplicateAttempts›  Từ chối ‹rejectedAttempts›  Tỷ lệ có mặt ‹attendanceRate›
 ▁▃▆█▅▂ (timeline, bucket 15')  — kèm bảng dữ liệu có thể mở rộng
 Theo thiết bị: Tên│Trạng thái│Lần cuối│Vào│Offline│Trùng│Từ chối
 Đồng bộ offline: đã đồng bộ ‹observationsSynced›, vào tạm thời ‹admissionsProvisionallyAdmitted›, xung đột ‹conflicts›
 (i) Quan sát offline chưa đồng bộ thì máy chủ chưa biết (deviceBacklogObservable=false).
```
API: `GET /api/checkin/events/{id}/stats` ✅ (`totalIssued, acceptedCount, duplicateCount, deviceRejectedCount, invalidCount`), `…/timeline?bucketMinutes` ✅, `…/analytics` 🟡 (**404 trên Dev b08** → chỉ hiển thị khối stats/timeline, khối analytics = "Chưa khả dụng trên môi trường này"). Số liệu offline gọi "Vào tạm thời … đang chờ xác nhận"; `acceptedOffline` là quyết định **server** khi đồng bộ — nhãn "Đã xác nhận khi đồng bộ". Trạng thái: Trống "Chưa có lượt quét nào."; S-OFF giữ số cuối + "Cập nhật lúc"; lỗi poll liên tiếp → banner "Không cập nhật được từ ‹giờ›" (không tiếp tục hiển thị như mới). A11y: biểu đồ có bảng thay thế/`aria-label` tóm tắt; không chỉ dùng màu cho chuỗi dữ liệu (mẫu nét/nhãn); không `aria-live` cho mỗi lần poll (chỉ khi người dùng bấm làm mới).

## ORG-12 — Lịch sử soát vé `…/admissions` 🟡 (KEEP)

Bảng `serverReceivedAt, deviceLabel, outcome (nhãn VI + mã), entryNo, detail, ticketId rút gọn`; lọc `outcome, deviceId, from, to`; phân trang `{items,page,size,total}`. **Không** QR/PII; không tìm theo tên. `detail` là câu của server (có thể tiếng Anh, GAP-24/CK-1) → hiển thị trong cột phụ "Chi tiết kỹ thuật", không là nhãn chính. Outcome gồm `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED` (+ `EVENT_CANCELLED/EVENT_NOT_ACTIVE` theo mã, GAP-24 chưa rà). Trống: "Chưa có lượt quét nào khớp." A11y: nhãn outcome icon+chữ; bộ lọc ngày có nhãn múi giờ.

## ORG-13 — Báo cáo & xuất CSV `…/reports` ✅🟡 ⚠ (B11-D01)

```
Báo cáo   Khoảng [7|30|90 ngày ▾]  [x] So sánh kỳ trước   (as-of ‹asOf›)
 Doanh thu theo ngày (bảng + biểu đồ):  date│views│ticketsSold│freeTickets│revenueCents│refundedCents│netCents
 Tổng: views, ticketsSold, freeTickets, collectedCents, refundedCents, netCents
 Theo phương thức: provider│environment│revenueClass│status│count│amountCents
   (i) "Thanh toán thử nghiệm" — không phải doanh thu thật     [Điều kiện B11-D01/GAP-04]
 Theo loại vé: name│quota│issued│reserved│remaining│refunded│voided│guests│checkedIn│revenueCents
 ( Tải danh sách người tham dự (CSV) )   ( Tải danh sách thanh toán (CSV) )
```
API: `…/report`, `…/analytics?days&timezone=Asia/Ho_Chi_Minh&compare` (400 nếu `days` ngoài 7/30/90), `…/attendees.csv`, `…/payments.csv`. `revenueClass` ∈ `REAL|SIMULATED|NO_MONEY|UNKNOWN` → nhãn VI "Thật / Mô phỏng / Không có tiền / Chưa phân loại"; trong MOCK-only phần "Thật" luôn 0 và **ẩn** khi không có dữ liệu thật (tránh gợi ý có tiền thật). Xuất CSV: nút tải kèm cảnh báo PII "Tệp có thông tin cá nhân của người tham dự. Chỉ dùng cho tổ chức sự kiện." (nội dung chờ Q-W14); trạng thái tải (đang tạo…), lỗi 403/404. Trống: "Chưa có dữ liệu bán trong ‹n› ngày" (không ẩn trang). `views` chỉ có `viewId` từ V29 → ghi chú "Lượt xem có thể thấp hơn thực tế do chưa khử trùng đầy đủ" (**chỉ khi B11 chưa triển khai**; chờ xác nhận). Analytics 🟡 có thể 404 → khối "Chưa khả dụng". A11y: biểu đồ + bảng tương đương; so sánh kỳ dùng nhãn chữ "Kỳ trước"; số có định dạng ₫ và dấu âm "−" chữ, không chỉ màu đỏ.

## ORG-14 — Thông tin "soát vé khi mất mạng" (khối trong ORG-10) ⚠ GAP-20

Khối **chỉ thông tin, không trạng thái, không nút** (Organizer chưa có designation: backend chỉ ADMIN; WP-BE-03 PLANNED).
Nội dung đề xuất: "Soát vé khi mất mạng được Quản trị viên chỉ định cho một thiết bị. Mọi lượt quét ngoại tuyến là **tạm thời** cho đến khi đồng bộ với máy chủ. Liên hệ Quản trị viên nếu cần chuẩn bị." Không hiển thị "sẵn sàng/chưa" vì không có API cho Organizer. Nếu WP-BE-03 hoàn tất → thay bằng trạng thái đọc (ngoài phạm vi wireframe này).
