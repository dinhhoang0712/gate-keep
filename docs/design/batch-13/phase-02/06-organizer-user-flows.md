# 06 — Luồng người dùng: Organizer Workspace

Cấu trúc và ký hiệu như `05`. Actor mặc định: `ORGANIZER` **trên sự kiện của mình** (khác → 404) hoặc `ADMIN` (mọi sự kiện). Mọi route nằm dưới `/manage` (WorkspaceShell; tạo sự kiện dùng TaskShell).

---

## O1. Tạo, xuất bản và chỉnh sửa sự kiện

| Mục | Nội dung |
|---|---|
| Entry | `/manage` → "Tạo sự kiện" → `/manage/events/new`; sau đó `/manage/events/:id/settings` |
| Precondition | Role O hoặc A (USER → 403). Không cần xác minh email theo BA 12 `[CHƯA XÁC MINH backend]` |
| Happy | Task layout nhiều bước: **(1) Thông tin** (tên ≤160, địa điểm ≤200, mô tả ≤4000, danh mục) → **(2) Thời gian** (`startsAt` tương lai, `endsAt>startsAt`, múi giờ hiển thị) → **(3) Ảnh bìa** (tải lên JPG/PNG ≤5 MiB ≤20 triệu px, hoặc URL HTTPS) → **(4) Lưu nháp** (`status: DRAFT` **gửi tường minh**; API mặc định `PUBLISHED`) → vào Tổng quan với **danh sách mức sẵn sàng** → thêm loại vé (O2) → đặt lịch bán (tùy chọn) → **Xuất bản** (modal nêu hệ quả) |
| Mức sẵn sàng (chỉ dữ liệu có thật) | ✔ có ≥1 loại vé · ✔ có ảnh bìa (khuyến nghị) · ✔ lịch bán hợp lệ (nếu đặt) · ✔ có thiết bị check-in (khuyến nghị, trước ngày diễn ra) — suy ra từ dữ liệu đã tải; **không** có điểm số/ phần trăm bịa |
| Alternative | Lưu & thoát; sửa nháp; sửa sự kiện đã xuất bản (chỉ trường được phép); xóa lịch bán (`clearSalesSchedule`); đổi ảnh |
| Error/Recovery | 400 validation (gắn lỗi vào trường); ảnh 413/không giải mã được; `endsAt≤startsAt`; **sửa `startsAt/endsAt` sau khi đã có reservation/vé bị chặn** (PD-11) → trường khóa + lý do ngay từ đầu; 409 chuyển trạng thái không hợp lệ; mạng chập khi lưu → **giữ nội dung form** (nháp cục bộ) và báo "chưa lưu" |
| Loading/Empty/Offline | Skeleton; danh sách trống → hướng dẫn tạo; offline → không cho "Xuất bản"; form giữ dữ liệu |
| API | `POST /api/event`, `PATCH /api/event/{id}`, `POST /api/manage/event-images`, `GET /api/manage/events`, `GET /api/event/{id}` ✅ |
| BR | FR-EVT-01,02,05..09; PD-11 (lịch bán: cùng có/cùng null; `salesStart<salesEnd≤endsAt`; chỉ ảnh hưởng reservation mới), PD-14 (ảnh/danh mục), BRule-005 |
| AC | **IA-AC-O1-1** mặc định lưu nháp, xuất bản là hành động riêng có xác nhận · **O1-2** trường bị khóa nêu lý do trước khi người dùng thử · **O1-3** lỗi validation gắn đúng trường và có thể phục hồi không mất dữ liệu · **O1-4** không còn dữ liệu minh họa trong luồng (preview) |

### Modal "Xuất bản sự kiện"
Nêu: hiển thị công khai ngay · người mua giữ chỗ được trong cửa sổ bán · **sau khi có đơn đầu tiên, giờ bắt đầu/kết thúc bị khóa** · không thể quay về nháp (`PUBLISHED→CANCELLED` là đường duy nhất). Nút: "Xuất bản" / "Để ở nháp".

## O2. Loại vé, lịch bán, coupon

| Mục | Nội dung |
|---|---|
| Entry | `…/ticket-types`, `…/coupons`, `…/settings` (lịch bán) |
| Happy | **Loại vé**: tên ≤120, giá (hiển thị VND, lưu 1/100 — dùng một hàm định dạng), số lượng, `validFrom/validUntil` (cửa sổ vào cổng), `maxEntries` 1..50, `bundleSize` 1..20 → tạo. **Coupon**: mã 3..40 `[A-Z0-9_-]`, `PERCENT 1..100` hoặc `FIXED`, phạm vi loại vé, tối đa lượt, hiệu lực → tạo; bật/tắt |
| Điều phải nói **trước khi bấm tạo** | **Loại vé không thể sửa/xóa sau khi tạo** (ngoài phạm vi); `bundleSize ≤ quota`; `validUntil>validFrom`; mã coupon trùng trong sự kiện (409) |
| Alternative | Xem `redeemedCount`; tắt coupon (`active=false`); sự kiện `CANCELLED` → chỉ đọc |
| Error | 400 (giá âm/thập phân/quota<1/…); 409 mã trùng; 404 sự kiện người khác |
| API | `POST/GET /api/event/{id}/ticket-types` ✅, `POST/GET/PATCH …/coupons` ✅ |
| BR | FR-TYP-01, FR-CPN-01,02; BA 17 (không sửa loại vé); PD-16 |
| AC | **IA-AC-O2-1** cảnh báo bất biến hiện trước nút tạo · **O2-2** không có nút "Sửa/Xóa" loại vé · **O2-3** coupon tắt hiển thị rõ và không xóa lịch sử lượt dùng |

## O3. Phát hành vé mời (Guest Ticket)

| Mục | Nội dung |
|---|---|
| Entry | `…/guests` |
| Precondition | Sự kiện `PUBLISHED` (không hủy/ kết thúc); còn quota |
| Happy | Chọn loại vé → nhập người nhận (tên 1..120, email) → xem lại → "Phát hành" → kết quả **từng người** (vé đã tạo; trạng thái email **chưa biết ngay** — xem O6) |
| **Idempotency** | Khi mở form sinh `Idempotency-Key` (1..64 ký tự `A-Za-z0-9_.:-`); gửi cùng key khi bấm lại/thử lại; chỉ tạo key mới khi *nội dung thay đổi* hoặc người dùng bắt đầu lượt mới |
| Alternative | Phát nhiều người: nhiều lượt có key riêng; xem danh sách vé nguồn `GUEST` ở `…/tickets` |
| Error/Recovery | 409 hết quota / sự kiện không nhận; key trùng + nội dung khác (409); 400 key sai; **kết quả mơ hồ** (mất mạng sau khi gửi) → hiển thị "Chưa xác nhận — gửi lại sẽ không tạo vé trùng nếu giữ cùng mã yêu cầu" và nút **Thử lại cùng key** |
| Loading/Empty/Offline | Khóa nút khi gửi; offline → không gửi |
| API | `POST /api/manage/events/{id}/guests` + header `Idempotency-Key` 🟡 (B10) |
| BR | FR-GST-01; PD (guest không yêu cầu xác minh email; không doanh thu FREE/GUEST) |
| AC | **IA-AC-O3-1** thử lại sau lỗi mạng dùng cùng key (không tạo trùng) · **O3-2** màn kết quả không nói "đã gửi email" |

## O4. Hủy sự kiện và hoàn tiền theo BA

Hủy là **không đảo ngược** và kéo theo nghĩa vụ tài chính. Organizer **không** thực hiện hoàn tiền; quản trị viên xử lý (PD-12).

| Mục | Nội dung |
|---|---|
| Entry | `…/settings` → "Hủy sự kiện" (chỉ khi `DRAFT` hoặc `PUBLISHED`) |
| Actor | Chủ sự kiện / ADMIN |
| Happy | Modal nêu hệ quả (bảng bên dưới) + **lý do bắt buộc 1..500** → `PATCH /api/event/{id}` `{status:CANCELLED, cancelReason}` → sự kiện `CANCELLED` (chỉ đọc), thông điệp "Đã hủy. Người đã mua sẽ được thông báo; việc hoàn tiền do quản trị viên xử lý." |
| Hệ quả hiển thị (nguồn PD-03) | Dừng ngay: giữ chỗ/offer/vé mời/thanh toán mới · hold **chưa** có thanh toán bảo vệ bị hủy · thanh toán đang chờ được đối soát · khoản **đã thu** tạo nghĩa vụ hoàn tiền (`REFUND_REQUIRED`) cần quản trị viên · **vé đã phát hành không tự thành "đã hoàn tiền"** · cổng soát vé online từ chối sự kiện hủy; thiết bị offline không được dùng nếu nhân viên biết đã hủy · người bị ảnh hưởng nhận email `EVENT_CANCELLED` (xem O6) |
| Alternative | Hủy lần hai là no-op (giữ lý do ban đầu); Admin tiếp tục ở `/admin/payments?view=cases` |
| Error | 400 thiếu/quá dài lý do; 409 chuyển trạng thái không hợp lệ; 404 |
| Sau hủy | Organizer thấy: trạng thái, lý do, thời điểm `cancelledAt`; **không có API số liệu hậu hủy** (GAP-05 `[CHƯA XÁC MINH]`) ⇒ **không** hiển thị "N đơn đã hoàn" hay "N người bị ảnh hưởng". Có thể dùng số liệu **đã có** (báo cáo, danh sách vé) kèm nhãn `asOf` |
| Hoàn tiền (nội dung hiển thị) | Chỉ nêu quy trình ("quản trị viên xem xét từng khoản; hoàn tiền toàn phần; chỉ cổng thật; MOCK/FREE không có tiền để hoàn") — theo `01` §6.2. **Không** nút hoàn tiền; **không** hứa thời hạn (SLA 24h/48h là mục tiêu vận hành nội bộ — PD-12, không phải cam kết với người mua) |
| API | `PATCH /api/event/{id}` ✅; phía Admin: `GET /api/admin/payments`, `…/financial-cases` ✅ |
| BR | FR-EVT-03, FR-EVT-10, FR-NTF-02, PD-03, PD-12, BRule-009, BRule-023, BRule-024 |
| AC | **IA-AC-O4-1** modal liệt kê đủ hệ quả trên và yêu cầu lý do · **O4-2** không có cụm từ hứa hoàn tiền tự động · **O4-3** sau hủy mọi mục chỉnh sửa khóa, giải thích · **O4-4** không có số liệu hậu hủy không có nguồn |

## O5. Thiết bị check-in và Offline Authority

Chia theo **ai làm được** (GAP-14): Organizer lo **thiết bị**; **Admin** lo **chỉ định authority**.

### O5a. Thiết bị (Organizer, theo sự kiện)
| Mục | Nội dung |
|---|---|
| Entry | `…/devices` |
| Happy | "Đăng ký thiết bị" (`label` 1..120; `eventId` tự gắn sự kiện hiện tại — Organizer **bắt buộc** có `eventId`) → **hộp thoại khóa hiện MỘT LẦN** (nút sao chép, cảnh báo "không thể xem lại"; xác nhận đã lưu mới đóng) → bàn giao cho nhân viên (QR/liên kết `/checkin`; **không** gửi khóa qua kênh không an toàn — hướng dẫn) → thiết bị xuất hiện `ACTIVE`, `lastSeenAt` |
| Alternative | Thu hồi (modal: vĩnh viễn; hàng đợi offline chưa gửi cần khôi phục); danh sách theo sự kiện |
| Error | 403 thiếu `eventId` (không xảy ra vì UI gắn); 404 sự kiện người khác; thu hồi thiết bị toàn cục (chỉ ADMIN) |
| API | `POST/GET /api/checkin/devices?eventId=`, `PATCH …/{id}/revoke` ✅ |
| BR | FR-CHK-01..03; BRule-010 (khóa một lần, hash khi lưu) |
| AC | **IA-AC-O5a-1** khóa không xuất hiện lại sau khi đóng hộp thoại · **O5a-2** thu hồi cần xác nhận nêu hệ quả · **O5a-3** Organizer không thấy thiết bị toàn cục |

### O5b. Offline Authority (phía Organizer — **chỉ thông tin và yêu cầu**)
| Mục | Nội dung |
|---|---|
| Thực tế backend | Organizer **không** có API chỉ định/đọc trạng thái authority (`ADMIN` only). Không có endpoint đọc cho Organizer `[CODE-BE]` |
| Thiết kế | Trong `…/devices`: khối thông tin "**Soát vé khi mất mạng**": giải thích (1 thiết bị/sự kiện; quyết định offline luôn **tạm thời**; cần chuẩn bị khi còn mạng) và hướng dẫn "Liên hệ quản trị viên để chỉ định thiết bị" — **không** hiển thị trạng thái "đã sẵn sàng/chưa" (không có dữ liệu). Có thể liên kết sang `…/live` (analytics `offlineSync`) sau khi sự kiện diễn ra |
| ⚠ | Nếu BA/TL quyết định mở quyền cho Organizer (đúng BA 12) thì cần thay đổi backend (ngoài BATCH-13; Coordinator xử lý) — IA hiện chỉ dựng phần Admin (`08`) |
| AC | **IA-AC-O5b-1** không có chỉ báo "authority sẵn sàng" ở Organizer · **O5b-2** hướng dẫn nêu đúng ai thực hiện |

## O6. Trạng thái giao email (Notification Delivery Status)

| Mục | Nội dung |
|---|---|
| Entry | `…/notifications` (nhóm "Bán hàng") |
| Actor | Chủ sự kiện / ADMIN |
| Happy | Bảng phân trang (mặc định 20, tối đa 100) cột: **Loại** (Vé đã phát hành / Gửi lại vé / Vé bị vô hiệu / Lời mời waitlist / Sự kiện bị hủy), **Người nhận (đã che: `n***@g***.com`)**, **Trạng thái** (Chờ gửi / Đã gửi / Thất bại / Chưa rõ / Bỏ qua), số lần thử, lần thử tiếp theo (chỉ PENDING), mã lỗi cuối, thời điểm tạo/gửi. Bộ lọc `status`, `type` |
| Ý nghĩa trạng thái (không nói quá) | `PENDING` đang xếp hàng/thử lại · `SENT` **đã giao cho nhà cung cấp SMTP** (không bảo đảm vào hộp thư) · `FAILED` đã hết lần thử · `UNKNOWN` không rõ kết quả (không coi là đã gửi) · `SKIPPED` bị bỏ qua theo quy tắc. **Không** dùng "đã nhận/đã đọc" |
| Alternative | Lọc theo trạng thái; làm mới thủ công (không tự động nhanh) |
| Error/Recovery | 400 tham số sai; 403/404; **hành động khắc phục**: API **không** có "gửi lại hàng loạt"; resend vé chỉ cho chủ vé/ADMIN ⇒ Organizer *không thể* khắc phục; UI nêu "Liên hệ người mua/quản trị viên" (GAP-19) |
| Loading/Empty/Offline | Trống → "Chưa có email nào cho sự kiện này"; tổng `total` hiển thị |
| API | `GET /api/manage/events/{id}/notifications?status&type&page&size` 🔵🟡 (B10) |
| BR | FR-NTF-01, FR-NTF-02; PD-17; PD-15 (không lộ dữ liệu cá nhân thừa — email đã che) |
| AC | **IA-AC-O6-1** không hiển thị email đầy đủ · **O6-2** nhãn `SENT` không nói "đã nhận" · **O6-3** `UNKNOWN` không bị gộp vào `SENT`/`FAILED` · **O6-4** không có nút gửi lại nếu không có API/quyền |

## O7. Theo dõi trực tiếp và báo cáo

### O7a. Ngày diễn ra (`…/live`, `…/admissions`)
| Mục | Nội dung |
|---|---|
| Happy | **Trực tiếp**: `stats` (đã phát hành hợp lệ, lượt vào chấp nhận, trùng, thiết bị từ chối, không hợp lệ), `timeline` (`bucketMinutes` 1..1440), **`analytics`** (B11 🟡): `scanAttempts`, `attemptsByOutcome`, `acceptedOnline/Offline`, `uniqueAcceptedTickets`, `eligibleTickets`, `attendedEligibleTickets`, **`attendanceRate` kèm mẫu số (`eligibleTickets`)**, bảng thiết bị (`label, status, lastSeenAt, scanAttempts, accepted, acceptedOffline, duplicate, rejected`), `offlineSync` (`observationsSynced, confirmedAccepted, conflicts, …, latency*`). **Lịch sử** (`…/admissions`): `records` lọc theo `outcome, deviceId, from, to` |
| Điều **phải** nêu | "Chỉ gồm lượt **máy chủ đã nhận**. Lượt quét offline chưa đồng bộ **không được biết** (`deviceBacklogObservable=false`)." — **không ước lượng** tồn đọng; `conflicts` (provisional admit bị từ chối) **không phải** check-in; hiển thị `asOf` |
| Error/Empty | Sự kiện chưa có lượt quét → trống trung thực; 403/404; `bucketMinutes` ngoài khoảng → không xảy ra (UI chọn từ danh sách) |
| API | `GET /api/checkin/events/{id}/stats|timeline` ✅; `…/analytics`, `…/records` 🟡 |
| AC | **IA-AC-O7a-1** `attendanceRate` luôn đi kèm mẫu số · **O7a-2** có dòng giải thích backlog không quan sát được · **O7a-3** `acceptedEntries+duplicateAttempts+rejectedAttempts=scanAttempts` hiển thị nhất quán |

### O7b. Báo cáo (`…/reports`)
| Mục | Nội dung |
|---|---|
| Happy | `report` (loại vé, tổng, `generatedAt`), `analytics` (`days` ∈ 7/30/90, `timezone` mặc định `Asia/Ho_Chi_Minh`, `compare` tùy chọn), **xuất CSV** `attendees.csv`, `payments.csv` (UTF-8; không QR/token) |
| Doanh thu | `netRevenueCents` = tổng mọi provider (giữ nghĩa cũ) + `revenue{real, simulated, unknown}` ⚠ (**B11-D01 chờ TL**) ⇒ thiết kế hiển thị **tách** *Tiền thật / Mô phỏng / Chưa xác định*; nhãn "chưa chốt" ở bản đặc tả; `FREE`/`GUEST` không tính doanh thu; `REFUND_REQUIRED` là *khoản phải hoàn*, không phải đã hoàn |
| Error | 400 `days`/`timezone` sai (UI chọn từ danh sách); CSV lỗi/hết phiên → thông báo, **không** tải tệp lỗi |
| API | `GET …/report`, `…/analytics`, `…/attendees.csv`, `…/payments.csv` ✅🟡 |
| BR | FR-RPT-01,02,03,04,05; AC-RPT-01-03/04, AC-RPT-04-02 (B11) |
| AC | **IA-AC-O7b-1** doanh thu mô phỏng luôn gắn nhãn · **O7b-2** `asOf` hiển thị · **O7b-3** CSV tải bằng thao tác có kiểm tra phiên |
| Lượt xem | Client ghi `POST /api/event/{id}/views` kèm `viewId` (B11-D07) — việc của FE khi triển khai |
