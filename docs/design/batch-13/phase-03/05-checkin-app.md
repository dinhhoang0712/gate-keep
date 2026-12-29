# 05 — Check-in App (GateShell, `/checkin`) — mobile-first

Actor = **thiết bị** (header `X-Device-Key`), nhân viên cổng không có tài khoản. Một route `/checkin`; các chế độ là state nội bộ (không đổi URL). Tối ưu: điện thoại dọc 360px một tay; tablet ngang; máy quét HID. Không breadcrumb/footer. Quy ước/S-xx: `00-README-conventions.md` (S-401/S-403 không áp dụng — thay bằng trạng thái thiết bị GATE-06). Giữ nguyên key IndexedDB `gate-keep-checkin`, `eventhub-device-key`.

## 0. Hai lớp kết quả — bất biến thiết kế

| Lớp | Giá trị | Khung hiển thị bắt buộc |
|---|---|---|
| **Chính thức (máy chủ)** | `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED` (+ `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE` theo mã — GAP-24) | **Khung đặc, viền liền**, tiêu đề lớn + biểu tượng + chữ; dòng phụ "Máy chủ đã xác nhận"; `data-authoritative="true"`; `ACCEPTED` kèm "Lượt vào số ‹entryNo›" |
| **Tạm thời (thiết bị)** | `PROVISIONAL_ADMIT`, `PROVISIONAL_DENY` | **Khung viền đứt + hoa văn sọc chéo**, tiêu đề **"TẠM THỜI — chưa được máy chủ xác nhận"**; **không** dùng chữ "ĐÃ VÀO/Hợp lệ/ACCEPTED" hay biểu tượng ✓ của ACCEPTED; dùng biểu tượng ◔ (đồng hồ) + chữ "Tạm cho vào"/"Tạm từ chối"; `data-authoritative="false"` |
| **Chưa rõ** (UI) | `UNRESOLVED` | Khung cảnh báo (!) "Chưa biết kết quả" — **không** coi là vào hay không vào; ( Thử lại — cùng khóa ) / ( Dùng quyết định tạm thời ) nếu offline sẵn sàng |
| **Xung đột** (UI) | `CONFLICT` | Sau đồng bộ: liệt kê, chỉ đọc, không tự sửa |

Quy tắc: không bao giờ chỉ dùng màu; mỗi kết quả khác nhau về **hình dạng khung + biểu tượng + chữ**; tiêu đề kết quả `aria-live="assertive"` (chính thức) / `polite` (tạm thời); chữ ≥ 24px cho tiêu đề, ≥ 16px cho chi tiết; rung/âm thanh là **phụ** (bật/tắt, không thay thế hiển thị).

Nhãn outcome (VI) — hành động cho nhân viên:

| Outcome | Tiêu đề lớn | Hành động nhân viên |
|---|---|---|
| `ACCEPTED` | ✓ Cho vào — lượt ‹entryNo› | Cho vào |
| `DUPLICATE` | ✕ Vé đã dùng hết lượt vào | Không cho vào; gọi ban tổ chức nếu khách phản đối |
| `EXPIRED_WINDOW` | ✕ Ngoài thời gian hiệu lực của vé | Không cho vào |
| `WRONG_EVENT` | ✕ Vé của sự kiện khác | Hướng khách đến đúng cổng/sự kiện |
| `TICKET_VOIDED` | ✕ Vé không còn hiệu lực | Không cho vào; gặp ban tổ chức (không nêu lý do tài chính) |
| `INVALID_SIGNATURE` | ✕ Mã không hợp lệ | Quét lại; lặp lại nhiều lần ⇒ nghi vé giả |
| `DEVICE_NOT_FOUND` / `DEVICE_REVOKED` | (!) Lỗi thiết bị — không phải lỗi vé | Chuyển GATE-06 |
| `EVENT_CANCELLED` / `EVENT_NOT_ACTIVE` | ✕ Sự kiện đã hủy / chưa hoạt động | Dừng soát vé, báo ban tổ chức |

## GATE-01 — Kết nối thiết bị 🟡 (REDESIGN trình bày)

```
Mobile 360px                              Tablet ngang
┌─────────────────────────┐              (cùng nội dung, căn giữa thẻ 480px)
│ Gate-Keep Gate           │
│ Kết nối thiết bị        │
│ Dán khóa thiết bị       │
│ [••••••••••••••••••]    │  ← ô mật khẩu; nút "Hiện" có nhãn; KHÔNG hiển thị lại sau khi lưu
│ (i) Khóa do ban tổ chức │
│     cấp, chỉ hiện một lần│
│ [ Kết nối ]             │
│ (✕) Khóa thiết bị không hợp lệ hoặc đã bị thu hồi — liên hệ ban tổ chức. │
└─────────────────────────┘
Sau khi kết nối: "Thiết bị: ‹label›  ·  Phạm vi: ‹sự kiện›"  [ Bắt đầu quét ]  ( Đổi thiết bị )
```
| Trạng thái | Hiển thị |
|---|---|
| Kiểm tra | nút "Đang kiểm tra…" |
| 401 (khóa sai/thu hồi/không tồn tại) | lỗi *thiết bị* (không phải lỗi vé) như trên; xóa khóa vừa nhập khỏi ô |
| Offline + chưa có khóa | "Cần kết nối mạng để kết nối lần đầu." |
| Offline + đã kết nối | vào thẳng Quét/Offline (nếu sẵn sàng) |
| S-5XX | "Không kiểm tra được khóa. Thử lại." |
| Khóa legacy ở `localStorage` | xóa im lặng (đã có `purgeLegacyStoredKey`); không hiển thị |

API: `GET /api/checkin/device/session` (header `X-Device-Key`) → hiển thị tên thiết bị + phạm vi. **DTO session không có trong docs/api; cần xác định trường `label`, `eventId`, tên sự kiện** {W-GAP-08}; nếu thiếu tên sự kiện chỉ hiện "Sự kiện ‹eventId rút gọn›" hoặc "Mọi sự kiện" (khóa toàn cục). A11y: ô khóa `type=password` `autocomplete=off`, nhãn rõ; lỗi `role="alert"`; vùng chạm ≥ 44px.

## GATE-02 — Quét (camera / HID / nhập tay) + kết quả ✅ (REDESIGN giữ mô hình)

```
Mobile 360px dọc
┌─────────────────────────┐
│ ● Trực tuyến │ Cổng A · ‹sự kiện›│ ← thanh trạng thái cố định
│ Hàng đợi: 0 chờ         │
├─────────────────────────┤
│  ┌───────────────────┐  │
│  │   (khung camera)  │  │  ← hướng dẫn "Đưa mã QR vào khung"
│  │      ▒▒▒▒▒▒       │  │
│  └───────────────────┘  │
│ Nguồn: (Camera)(Máy quét)(Nhập tay)  │
├─────────────────────────┤
│ ┌ KẾT QUẢ (vùng lớn) ───┐│  ← aria-live
│ │ ✓ CHO VÀO — lượt 1    ││
│ │ Máy chủ đã xác nhận   ││
│ └───────────────────────┘│
│ ‹ticketId rút gọn› · ‹giờ›│
├─────────────────────────┤
│ [ Quét ]  Lịch sử  Ngoại tuyến │ ← thanh hành động dưới
└─────────────────────────┘
Tablet ngang: trái = camera + nguồn; phải = kết quả lớn + 5 lượt gần nhất.
```
Luồng: mỗi lần quét sinh `idempotencyKey` UUID **mới** + `clientCheckinAt` → `POST /api/checkin {qrPayload, idempotencyKey, clientCheckinAt}` → hiển thị kết quả → tự sẵn sàng cho lần quét kế (không điều hướng; khóa quét lặp khi đang xác thực). Quét lại cùng QR trong lúc chờ → máy chủ trả bản ghi cũ — UI **không** coi là lượt mới. "Nhập tay": ô dán mã + [ Kiểm tra ]. Máy quét HID: ô nhận focus tự động, Enter = gửi.

| Trạng thái | Hiển thị |
|---|---|
| Sẵn sàng (chưa quét) | "Sẵn sàng quét" |
| Đang xác thực | "Đang kiểm tra…" khóa quét lặp (không cuộn/nháy mạnh) |
| Kết quả chính thức | bảng outcome §0 |
| Mạng chập/5xx giữa chừng | `UNRESOLVED`: "Chưa biết kết quả. Đừng cho vào cho đến khi xác nhận." ( Thử lại — cùng khóa ) |
| 409 (khóa dùng cho nội dung khác) | "Lỗi hiếm. Quét lại để tạo lượt mới." |
| Camera bị từ chối/không có | "Không dùng được camera. Dùng máy quét hoặc nhập tay." (nút mở cài đặt không bắt buộc) |
| Offline | chuyển GATE-03 nếu sẵn sàng offline; không sẵn sàng → "Mất kết nối và thiết bị chưa sẵn sàng soát vé ngoại tuyến. Không thể xác nhận vé." + lý do (GATE-04) |
| Thiết bị bị thu hồi | GATE-06 |

Dữ liệu: phản hồi `{ticketId|null, outcome, detail, serverReceivedAt, entryNo}` — `detail` là câu của máy chủ (có thể tiếng Anh, CK-1) → **không** hiển thị cho nhân viên; chỉ trong chi tiết kỹ thuật thu gọn. `ticketId` rút gọn hiển thị 8 ký tự đầu; **không** hiển thị tên/email người giữ vé (API không trả; không dựng). A11y: kết quả = tiêu đề lớn + chữ phụ, đọc được bằng trình đọc màn hình; nút ≥ 44px, khoảng cách đủ để một tay; khung camera có thay thế bàn phím (nhập tay); tương phản chữ ≥ 7:1 cho vùng kết quả (đọc ngoài trời).

## GATE-03 — Kết quả tạm thời (offline) 🟡 (KEEP, nâng nhận biết)

```
┌─────────────────────────┐
│ ◌ NGOẠI TUYẾN — kết quả chỉ là TẠM THỜI │ ← banner cố định, khung đứt
├─────────────────────────┤
│ ╔╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╗│  ← viền đứt, nền sọc chéo
│ ╎ ◔ TẠM CHO VÀO        ╎│
│ ╎ TẠM THỜI — chưa được ╎│
│ ╎ máy chủ xác nhận     ╎│
│ ╚╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╌╝│
│ Đã lưu vào hàng đợi: #‹seq›  ·  Chờ gửi: ‹n›  │
└─────────────────────────┘
Biến thể từ chối: "◔ TẠM TỪ CHỐI — ‹lý do cục bộ›" cùng khung đứt.
```
Cơ chế: thiết bị xác minh chữ ký QR bằng JWKS đã ghim + dữ liệu snapshot (bundle) → `PROVISIONAL_ADMIT/DENY` + `localReason` → ghi hàng đợi bền (IndexedDB) với `seq`. **Không** có lượt `entryNo` (chỉ máy chủ cấp). Lý do `PROVISIONAL_DENY` (từ `localReason`) nêu bằng chữ VI nếu là mã chuẩn đã biết; mã không biết → "Không đạt kiểm tra cục bộ" (không bịa). Sau đồng bộ, dòng tương ứng cập nhật thành kết quả chính thức hoặc `CONFLICT` (GATE-04).

| Trạng thái | Hiển thị |
|---|---|
| Lưu hàng đợi thất bại (đầy/ lỗi IndexedDB) | (✕) "Không lưu được lượt quét này. Không cho vào khi chưa chắc chắn; báo ban tổ chức." — **không** hiển thị tạm cho vào |
| Lệch đồng hồ lớn (clock policy) | (!) "Đồng hồ thiết bị lệch quá nhiều. Không thể cho vào tạm thời." (không cấp admit) |
| Tab khác đang giữ hàng đợi (tab guard) | "Thiết bị đang mở ở một tab khác. Đóng tab đó để tiếp tục." |
| Không sẵn sàng offline | từ chối dùng offline + lý do GATE-04 |

A11y: nhận biết tạm thời bằng **hình dạng (viền đứt, sọc) + chữ** — kiểm thử bằng ảnh thang xám; trình đọc màn hình đọc "Kết quả tạm thời, chưa được máy chủ xác nhận" **trước** tiêu đề.

## GATE-04 — Bảng điều khiển offline 🟡 (REDESIGN)

Chế độ "Ngoại tuyến": chuẩn bị, hàng đợi, đồng bộ, xung đột.
```
Mobile 360px
┌─────────────────────────┐
│ Ngoại tuyến             │
│ ┌ Mức sẵn sàng ────────┐│
│ │ (i) Thiết bị này là authority offline: ‹có/không›     │
│ │ ✓ Authority (lease)   │
│ │ ✓ Gói dữ liệu (bundle) hết hạn ‹notAfter›│
│ │ ✓ Khóa xác minh đã ghim · vân tay khớp  │
│ │ ✕ Còn thiếu: ‹điều cần làm›              │
│ │ → Trạng thái: SẴN SÀNG | CHƯA SẴN SÀNG | HẾT HẠN | ĐÃ CHẤM DỨT │
│ │ ( Chuẩn bị / Làm mới ) ← chỉ khi online │
│ └───────────────────────┘│
│ ┌ Hàng đợi ────────────┐ │
│ │ Chờ ‹n› · Đang gửi ‹n› · Đã xác nhận ‹n› · Bị chặn ‹n›│
│ │ [ Đồng bộ ngay ]      │ │
│ │ #12 ◔ Tạm cho vào · chờ gửi                         │
│ │ #11 ✓ Đã xác nhận: Cho vào lượt 1                   │
│ │ #10 ✕ Bị chặn: ‹lý do›│ │
│ └───────────────────────┘ │
│ ┌ Xung đột (‹n›) ───────┐ │
│ │ ‹ticketId rút gọn› · Tạm: Cho vào · Máy chủ: ‹outcome› · ‹giờ›│
│ │ (i) Chỉ để báo cáo. Bạn không thể sửa kết quả này. │
│ └───────────────────────┘ │
│ ( Hướng dẫn chuẩn bị )    │
└─────────────────────────┘
```
Quy trình chuẩn bị (K3, **chỉ khi online**): (1) Quản trị viên chỉ định + kích hoạt (ngoài app) → (2) Quản trị viên đọc **khóa xác minh + vân tay SHA-256 qua kênh tách biệt** → (3) nhân viên: lấy `authority` → `lease` → `bundle` → **nhập/so khớp vân tay** → "Sẵn sàng". Bước vân tay **không** được bỏ/tự động; sai → từ chối kèm thông báo rõ.

| Trạng thái | Hiển thị |
|---|---|
| Chưa có designation | "Thiết bị này chưa được chỉ định soát vé ngoại tuyến. Liên hệ Quản trị viên." |
| Thiết bị không phải authority | "Thiết bị này chỉ soát vé khi có mạng." |
| Hết hạn bundle (`notAfter`) | "Gói dữ liệu đã hết hạn — cần mạng để làm mới." **không** hiện "sẵn sàng" |
| Đang chuẩn bị | từng bước có trạng thái (Chưa · Đang tải · Xong · Lỗi) |
| Chuẩn bị khi offline | vô hiệu hóa, "Cần kết nối mạng để chuẩn bị." |
| Authority bị chấm dứt giữa chừng (revoke/expire/close) | thông báo **bền** "Quyền soát vé ngoại tuyến đã bị chấm dứt. Các lượt chưa gửi được giữ lại để rà soát và **không** được tính là vào cửa." — không tự biến mất cho đến khi nhấn ( Tôi đã đọc ) |
| Đồng bộ lỗi batch | thử lại idempotent; từng mục có trạng thái; không mất |
| Hàng đợi sau tải lại/đóng tab | còn nguyên (IndexedDB) |
| Hàng đợi trống | "Đã đồng bộ. Không còn lượt chờ gửi." |

Dữ liệu: `GET /api/checkin/offline/authority|lease|bundle` (thiết bị) 🟡; `POST /api/checkin/offline/sync` body `{batchId, designationId, authorityEpoch, closing, items[≤500]}` với item `{idempotencyKey, seq, kind, localDecision, localReason, qrPayload, clientCheckinAt}`; kết quả mỗi item `{idempotencyKey, seq, status, outcome, error}`. **DTO `authority/lease/bundle` chưa liệt kê đủ (GAP-13/CK-3)** → các nhãn "notAfter", "lease" là khái niệm từ tài liệu luồng; tên trường chính xác chờ DTO — **không hiển thị trường chưa xác minh**. "Đã xác nhận" trong hàng đợi = `status`/`outcome` do server trả; ánh xạ `status` → nhãn VI chờ DTO. A11y: mỗi mục hàng đợi có trạng thái bằng chữ+biểu tượng; bảng mini cuộn dọc, không cuộn ngang; thông báo chấm dứt `role="alertdialog"` hoặc banner `role="alert"` cố định.

## GATE-05 — Lịch sử thiết bị 🟡 (KEEP/IMPROVE)

```
Lịch sử (‹n› lượt gần nhất)           ( Làm mới )
‹serverReceivedAt giờ› │ ✓ Cho vào · lượt 1 │ ‹ticketId rút gọn›
‹giờ› │ ✕ Vé đã dùng hết lượt vào │ ‹ticketId›
```
API: `GET /api/checkin/device/records?limit` (mặc định 20) — của **chính thiết bị**; không QR, không khóa, không PII. Mỗi dòng: nhãn VI + biểu tượng + mã `outcome` nhỏ, `entryNo` khi có, giờ, `ticketId` rút gọn. Hàng đợi offline chưa gửi tách "Chưa gửi" (nhãn ◔ tạm thời) khỏi bản ghi máy chủ. Trạng thái: Trống "Chưa có lượt quét."; S-ERR "Không tải được lịch sử." ( Thử lại ); offline → hiện hàng đợi cục bộ + "Lịch sử máy chủ cần kết nối". A11y: danh sách `ul`, mỗi dòng đọc đủ "kết quả, thời gian, mã vé rút gọn".

## GATE-06 — Thiết bị bị thu hồi / lỗi khóa ✅ (NEW màn riêng)

```
┌─────────────────────────┐
│ ⊘ THIẾT BỊ ĐÃ BỊ THU HỒI │  ← h1, toàn màn hình, khung đặc khác kết quả vé
│ Dừng quét vé trên thiết bị này.│
│ Liên hệ ban tổ chức để được cấp thiết bị mới. │
│ Lượt quét ngoại tuyến chưa gửi (‹n›) vẫn được giữ để xuất/rà soát. │
│ ( Xuất hàng đợi chưa gửi ) ( Đổi thiết bị )  │
└─────────────────────────┘
```
Kích hoạt khi outcome `DEVICE_REVOKED`/`DEVICE_NOT_FOUND` hoặc session 401. Nút quét **vô hiệu hóa hoàn toàn**; không cho nhập vé; "Xuất hàng đợi" tạo tệp từ IndexedDB cho Quản trị viên khôi phục (ADM-08 *Nhập khôi phục — để rà soát*, **không** tạo admission). Nội dung khóa **không** chứa lý do thu hồi (không có). A11y: `h1` nhận focus; phân biệt với kết quả vé bằng **hình dạng khung + chữ "thiết bị"**, không chỉ màu.

## Điều hướng và trạng thái toàn cục (GateShell)

Thanh trạng thái luôn thấy (mọi chế độ): `● Trực tuyến / ◌ Ngoại tuyến` · `Tên thiết bị · phạm vi sự kiện` · `Hàng đợi: chờ/đang gửi/đã xác nhận/bị chặn` · `Authority offline: sẵn sàng / chưa / đã chấm dứt`. Mobile: thanh hành động dưới **Quét · Lịch sử · Ngoại tuyến**; ngang: kết quả trái, lịch sử phải. Không `OfflineBanner` web riêng (đã có thanh trạng thái).

| Tình huống | Hành vi |
|---|---|
| Mất mạng đột ngột khi đang quét | giữ kết quả đang hiển thị; lượt kế → GATE-03 nếu sẵn sàng, ngược lại thông báo không xác nhận được |
| Có mạng trở lại | tự đồng bộ (idempotent), hiển thị tiến độ; không che kết quả đang hiển thị |
| Kết quả chính thức vs tạm thời cạnh nhau (lịch sử) | luôn có nhãn lớp; không trộn biểu tượng |
| Camera/HID/rung/âm thanh khác nhau theo trình duyệt (CK-4) | thiết kế không phụ thuộc; có phương án nhập tay |

Không có audit UI, không liên kết tới Admin/Organizer trong app cổng (thiết bị ≠ tài khoản).
