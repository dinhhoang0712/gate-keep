# 07 — Luồng người dùng: Check-in Application

**Actor = thiết bị** (khóa `X-Device-Key`), vận hành bởi nhân viên không có tài khoản. **Không có role STAFF.** Shell: GateShell, **một route `/checkin`** (PWA scope `/checkin`, Service Worker chỉ phục vụ điều hướng tới đúng `/checkin`). Các "chế độ" là state nội bộ (`03` §2.5).

Giữ nguyên (TL): **phân biệt kết quả chính thức của server và quyết định tạm thời trên thiết bị**; `idempotencyKey` cho mỗi lần quét; kết quả offline **không bao giờ** thay thế quyết định của server.

## 0. Hai lớp kết quả (bất biến thiết kế)

| Lớp | Nguồn | Giá trị | Hình thức bắt buộc |
|---|---|---|---|
| **Chính thức (server)** | `POST /api/checkin` / `…/batch` / `…/offline/sync` | `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED, EVENT_CANCELLED, EVENT_NOT_ACTIVE` | Kết quả lớn, nhãn tiếng Việt, biểu tượng + chữ (không chỉ màu), `data-authoritative="true"`; `ACCEPTED` hiển thị **`entryNo`** |
| **Tạm thời (thiết bị)** | Quyết định cục bộ offline | `PROVISIONAL_ADMIT`, `PROVISIONAL_DENY` | **Khung/hoa văn khác hẳn**, chữ "TẠM THỜI — chưa được máy chủ xác nhận", `data-authoritative="false"`; **không** dùng màu/biểu tượng của `ACCEPTED` |
| **Chưa rõ** (UI) | Mạng/phản hồi mơ hồ | `UNRESOLVED` | Cảnh báo; không tự coi là vào/không vào; cho phép "Thử lại" (cùng `idempotencyKey`) hoặc "Dùng quyết định tạm thời" (nếu offline sẵn sàng) |
| **Xung đột** (UI) | Sau đồng bộ | `CONFLICT` | Cảnh báo cao; giải thích; **không** tự sửa timestamp/override |

Nguồn: `Checkin.jsx` (mô hình đã có), PD-04/05/13, BRule-012.

## K1. Thiết lập thiết bị (kết nối)

| Mục | Nội dung |
|---|---|
| Entry | Mở `/checkin` (URL hoặc biểu tượng PWA "Gate-Keep Gate") |
| Actor | Nhân viên cầm thiết bị; khóa do Organizer/Admin cấp (hiện **một lần**) |
| Precondition | Có khóa thiết bị ACTIVE; trình duyệt cho phép camera (nếu dùng) |
| Happy | Nhập/dán khóa (ô mật khẩu, không hiển thị lại) → `GET /api/checkin/device/session` → hiển thị **tên thiết bị + sự kiện/phạm vi** → chuyển chế độ Quét |
| Alternative | "Đổi thiết bị" (xóa khóa cục bộ); khóa toàn cục → chọn/ hiển thị "mọi sự kiện" |
| Error/Recovery | Session 401 (khóa sai/thu hồi/không tồn tại) → **"Khóa thiết bị không hợp lệ hoặc đã bị thu hồi — liên hệ ban tổ chức"** (trạng thái *thiết bị*, không phải lỗi vé); khóa legacy trong `localStorage` bị xóa (đã có `purgeLegacyStoredKey`) |
| Loading/Empty/Offline | Spinner ngắn; offline + chưa có khóa → "Cần mạng để kết nối lần đầu"; offline + đã kết nối → vào thẳng Quét/Offline (nếu sẵn sàng) |
| API | `GET /api/checkin/device/session` 🟡 |
| BR | BRule-010 (khóa một lần, hash khi lưu), PD-13 |
| Lưu ý bảo mật | Nơi giữ khóa thô trong FE hiện tại `[CHƯA XÁC MINH]` (IndexedDB `gate-keep-checkin`); Phase triển khai cần xác nhận không còn `localStorage` |
| AC | **IA-AC-K1-1** khóa không hiển thị lại sau khi nhập · **K1-2** lỗi khóa nêu là lỗi thiết bị · **K1-3** có thể dùng một tay trên 390px, vùng chạm ≥44px |

## K2. Quét trực tuyến

| Mục | Nội dung |
|---|---|
| Entry | Chế độ **Quét** |
| Happy | Chọn nguồn: **Camera/ảnh** · **Máy quét (HID, bàn phím)** · **Nhập tay** → quét → mỗi lần quét sinh **`idempotencyKey` UUID mới** + `clientCheckinAt` → `POST /api/checkin` → **kết quả lớn** → tự động sẵn sàng cho lần quét kế (không điều hướng) |
| Hành động theo outcome | Bảng ở `06-ux-problems` P-27 của Phase 01 áp dụng: `ACCEPTED` (cho vào + lượt N) · `DUPLICATE` (không vào) · `EXPIRED_WINDOW` (ngoài giờ) · `WRONG_EVENT` (sai sự kiện/cổng) · `TICKET_VOIDED` (không vào — gặp ban tổ chức; **không** nêu lý do tài chính) · `INVALID_SIGNATURE` (quét lại; lặp lại ⇒ vé giả) · `EVENT_CANCELLED`/`EVENT_NOT_ACTIVE` (dừng cổng) · `DEVICE_NOT_FOUND`/`DEVICE_REVOKED` (**ngừng quét; lỗi thiết bị**) |
| Alternative | Quét lại cùng QR khi chờ → server trả bản ghi cũ (cùng key) — UI không hiểu nhầm là lượt mới; chuyển chế độ nhập giữa chừng |
| Error/Recovery | Mạng chập: **không** tự coi vào/không vào → `UNRESOLVED` → "Thử lại" dùng **cùng key**; HTTP 5xx tương tự; 409 (khác thiết bị/nội dung với UUID đã dùng) → lỗi hiếm, hướng dẫn quét lại (UUID mới) |
| Loading/Empty/Offline | Đang xác thực → khóa quét lặp; chưa có lượt → "Sẵn sàng quét"; **offline** → xem K4 |
| API | `POST /api/checkin` ✅ (luôn 200 + `outcome`, `detail`, `serverReceivedAt`, `entryNo`, `ticketId|null`) |
| BR | FR-CHK-04,05,08; BRule-011 (`0≤accepted≤maxEntries`, `entryNo` duy nhất); PD-05 (cửa sổ `[validFrom, validUntil)` UTC theo giờ server; `clientCheckinAt` chỉ để timeline) |
| AC | **IA-AC-K2-1** mỗi outcome có nhãn+biểu tượng+hành động riêng · **K2-2** không dùng chỉ màu · **K2-3** chữ vùng kết quả ≥16px, `aria-live` · **K2-4** không có trạng thái "vé đã dùng" tự suy luận — chỉ `DUPLICATE`/`entryNo` · **K2-5** thử lại luôn cùng `idempotencyKey` |

## K3. Chuẩn bị offline (trước sự kiện, **khi còn mạng**)

Phân vai: **Admin** chỉ định (Admin Center, `08`); **thiết bị** chuẩn bị. Organizer chỉ cấp thiết bị (O5a) — GAP-14.

| Mục | Nội dung |
|---|---|
| Actor | Admin (chỉ định, online) · Nhân viên (thiết bị: ghim khóa, kiểm tra sẵn sàng) |
| Precondition | Thiết bị ACTIVE gắn **đúng sự kiện**; designation do Admin tạo & kích hoạt khi online; thiết bị online lúc chuẩn bị; **một** authority ACTIVE/sự kiện |
| Happy | (1) Admin `designate` (eventId+deviceId) → `activate` (cắt snapshot đầu, nhận `pinnedBundleKeys`) → (2) Admin đưa **khóa xác minh + vân tay (SHA-256)** cho nhân viên **qua kênh tách biệt** (ngoài kênh cấp khóa thiết bị) → (3) Thiết bị: `authority` → `lease` → `bundle` → ghim khóa, so khớp vân tay → trạng thái **"Sẵn sàng ngoại tuyến"** |
| Điều **không** bỏ | Bước xác minh vân tay "ngoài kênh" là biện pháp bảo mật có chủ đích (`OfflineAuthorityController` javadoc); IA chỉ cải thiện trình bày (hướng dẫn từng bước, kiểm tra khớp, thông báo rõ nếu sai) — **không** tự động bỏ |
| Alternative | Làm mới snapshot (`snapshot` → version mới); lease hết hạn → chuẩn bị lại khi online |
| Error/Recovery | Chưa có designation → "Thiết bị này chưa được chỉ định soát vé ngoại tuyến"; thiết bị không phải authority hiện tại → chỉ online; khóa/vân tay sai → từ chối; bundle hết hạn (`notAfter`) → không dùng offline; thiếu khóa/cache → yêu cầu online/ngoại lệ thủ công (BRD) |
| Loading/Empty/Offline | Mỗi bước hiển thị trạng thái (Chưa chuẩn bị · Đang tải · Sẵn sàng · Hết hạn · Bị chấm dứt); **chuẩn bị không thể hoàn tất khi offline** |
| API | `authority`, `lease`, `bundle` (thiết bị) 🟡; designations (Admin) 🔵🟡 |
| BR | PD-04, BRule-012, FR-CHK-06 |
| AC | **IA-AC-K3-1** trạng thái sẵn sàng luôn nêu điều còn thiếu · **K3-2** không bỏ bước vân tay · **K3-3** không hiển thị "sẵn sàng" nếu bundle quá hạn |

## K4. Quét ngoại tuyến (quyết định tạm thời)

| Mục | Nội dung |
|---|---|
| Entry | Thiết bị `navigator.onLine=false` hoặc server không phản hồi, và **đã sẵn sàng offline** |
| Happy | Quét → thiết bị xác minh chữ ký QR cục bộ (JWKS đã ghim) + dữ liệu snapshot → **`PROVISIONAL_ADMIT`/`PROVISIONAL_DENY`** (khung tạm thời) → ghi vào hàng đợi bền (IndexedDB) với seq → hàng đợi hiển thị "chờ N" |
| Alternative | Online trở lại → tự động đồng bộ (K5); nhiều tab → **tab guard** (một tab hoạt động) — UI hiển thị nếu tab khác đang giữ |
| Error/Recovery | **Không sẵn sàng offline** → *từ chối dùng offline* + lý do (thiếu khóa/gói; authority đã chấm dứt; sự kiện **đã biết** là hủy); lệch đồng hồ lớn (clock policy) → cảnh báo, không cấp admit; tab guard xung đột |
| Loading/Empty/Offline | Banner "Đang ngoại tuyến — kết quả chỉ là TẠM THỜI"; hàng đợi `chờ · đang gửi · đã xác nhận · bị chặn` |
| BR | PD-04 (local PROVISIONAL, server cuối cùng), PD-05 (đồng bộ sau `validUntil` ⇒ `EXPIRED_WINDOW` dù quét cục bộ trước đó), BRule-012 (**không** bảo đảm duy nhất toàn cục khi chia cắt) |
| AC | **IA-AC-K4-1** khung tạm thời khác hẳn khung chính thức (hình dạng+chữ, không chỉ màu) · **K4-2** không bao giờ hiển thị "ACCEPTED/ĐÃ VÀO" cho quyết định cục bộ · **K4-3** lý do từ chối dùng offline được nêu · **K4-4** hàng đợi không mất khi tải lại/đóng tab |

## K5. Đồng bộ, xung đột và chấm dứt authority

| Mục | Nội dung |
|---|---|
| Entry | Mạng trở lại; hoặc nhân viên bấm "Đồng bộ"; đóng ca (`closing`) |
| Happy | `POST /api/checkin/offline/sync` (`batchId, designationId, authorityEpoch, closing, items[≤500]` — mỗi item `idempotencyKey, seq, kind, localDecision, localReason, qrPayload, clientCheckinAt`) → server quyết định từng quan sát → mục chuyển **đã xác nhận** → "hàng đợi trống" |
| Xung đột | Mục mà `PROVISIONAL_ADMIT` bị server từ chối (vd. vé đã vào ở nơi khác, void/hủy, quá `validUntil`) → **`CONFLICT`** liệt kê: vé (mã ngắn), quyết định tạm thời, kết quả server, thời điểm; nhân viên **chỉ đọc & báo cáo**, không sửa; Organizer thấy `conflicts` ở analytics |
| Authority bị chấm dứt giữa chừng (revoke/expire/close) | Thiết bị hiển thị thông báo bền ("Quyền soát vé ngoại tuyến đã bị chấm dứt…") **các lượt chưa gửi được bảo toàn để rà soát**, không là admission |
| Error/Recovery | Batch lỗi → thử lại (idempotent); mục bị chặn (`blocked`) hiển thị lý do; mạng chập giữa batch → trạng thái từng mục, không mất |
| API | `POST /api/checkin/offline/sync` 🟡; Admin: `GET …/designations/{id}/review` 🔵🟡 |
| BR | PD-04, PD-05, PD-13 (batch 1..500; mỗi item độc lập), BRule-012 |
| AC | **IA-AC-K5-1** xung đột không bị che hay tự giải quyết · **K5-2** mỗi mục trong hàng đợi có trạng thái rõ · **K5-3** thông báo chấm dứt authority không tự biến mất cho tới khi xác nhận |

## K6. Thiết bị bị thu hồi và khôi phục hàng đợi

| Mục | Nội dung |
|---|---|
| Entry | Organizer/Admin thu hồi thiết bị (vĩnh viễn) khi thiết bị còn hàng đợi offline chưa gửi |
| Thiết bị | Quét tiếp → `DEVICE_REVOKED` → màn "Thiết bị đã bị thu hồi — ngừng quét"; hàng đợi chưa gửi **giữ lại** để xuất |
| Admin | `POST …/designations/{id}/recovery-import` (`items` 1..500, lấy từ thiết bị **REVOKED**) → lưu để **rà soát**, **không** phải admission, không tự đóng authority; xem `GET …/{id}/review`; đóng designation bằng **bằng chứng** (`CloseRequest{evidenceKind, evidenceRef≤200}`) |
| Cảnh báo UX | Tên và ngôn ngữ: "nhập để *rà soát*", **không** "nhập check-in" |
| BR | PD-04, PD-13 (replay không lộ bản ghi thiết bị hợp lệ), FR-CHK-09 |
| AC | **IA-AC-K6-1** thiết bị revoked không cho tiếp tục quét · **K6-2** recovery import không tạo `ACCEPTED` · **K6-3** đóng designation đòi bằng chứng |

## K7. Lịch sử lượt quét

| Mục | Nội dung |
|---|---|
| Thiết bị | Chế độ **Lịch sử**: `GET /api/checkin/device/records?limit` (lượt gần đây của *chính thiết bị*; không QR/PII) |
| Organizer/Admin | `…/admissions` (`records` theo sự kiện: `outcome, deviceId, from, to, page, size`) |
| Empty/Error | "Chưa có lượt quét"; lỗi → Thử lại |
| AC | **IA-AC-K7-1** không hiển thị QR/khóa; **K7-2** hàng cho thấy `outcome` bằng nhãn tiếng Việt + mã |

## Điểm cần xác minh trước Wireframe (Check-in)

| ID | Câu hỏi | Ai |
|---|---|---|
| CK-1 | Đủ 10 `CheckinOutcome` + trường `detail`: có giá trị chuẩn hóa để hiển thị không, hay là câu tiếng Anh? | Coordinator đọc mã |
| CK-2 | Nơi lưu khóa thiết bị thô hiện tại | Coordinator/FE |
| CK-3 | DTO `Designation`, `Lease`, `Result` (đã biết `SnapshotResponse`, `DesignateRequest`, `CloseRequest`, `RecoveryRequest`) | Coordinator |
| CK-4 | Camera/HID/vibrate/âm thanh trên các trình duyệt di động mục tiêu (kể cả iOS PWA) | Browser validation (chờ thiết bị) |
| CK-5 | Cách trao khóa + vân tay "ngoài kênh" trong thực tế vận hành | Owner/TL |
