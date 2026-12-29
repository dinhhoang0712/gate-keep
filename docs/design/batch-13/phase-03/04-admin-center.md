# 04 — Admin Center (AdminShell) — chỉ ADMIN

Shell: thanh trên + sidebar Admin (mật độ cao, tối ưu desktop). Mobile = drawer; bảng → thẻ hoặc cuộn ngang **có chủ đích** (khung bảng có `tabindex=0`, nhãn "Cuộn ngang"). Quy ước/S-xx: `00-README-conventions.md`.

Quyền: toàn bộ `/admin/*` yêu cầu `ROLE_ADMIN`; người khác → S-403 (không nêu endpoint tồn tại). **Audit (ADM-09..12) chỉ ADMIN**: không liên kết từ Organizer/Customer; Organizer **không** thấy "Xem nhật ký" (chỉ ADMIN thấy liên kết ngữ cảnh). Vai trò đổi hiệu lực ở token kế tiếp.

```
┌ Gate-Keep · Quản trị ───────────── [Không gian ▾]  ‹email› ▾ ┐
│ Quản trị › Thanh toán › ‹paymentRequestId›                    │
├────────────────┬─────────────────────────────────────────────┤
│ Tài khoản      │                                             │
│   Người dùng   │            (nội dung / bảng + drawer)       │
│ Tài chính      │                                             │
│   Thanh toán   │                                             │
│   Hồ sơ tài chính                                            │
│ Vận hành cổng  │                                             │
│   Thiết bị     │                                             │
│   Authority offline 🔵🟡                                      │
│ Giám sát       │                                             │
│   Nhật ký audit 🔵🟡                                          │
│ Sự kiện        │                                             │
│   Tất cả sự kiện                                             │
└────────────────┴─────────────────────────────────────────────┘
```
A11y shell: `nav aria-label="Quản trị"`, nhóm có heading, mục hiện tại `aria-current`; không điều hướng ẩn sau hover; bảng mật độ cao vẫn có chữ ≥14px và hàng cao ≥ 40px (không dựa vào màu hàng).

## ADM-01 — Trang chủ Admin `/admin` ⚠ (NEW)

Danh mục tác vụ (lối tắt), **không KPI liên sự kiện** (ADM-14 ⛔, GAP-02).
```
Quản trị
 [ Người dùng ]  [ Thanh toán ]  [ Hồ sơ tài chính ]  [ Thiết bị ]  [ Authority offline ]  [ Nhật ký audit ]
 Hồ sơ tài chính cần xử lý: ‹n›  (chỉ khi lọc GET …/financial-cases?state=OPEN&overdue=true trả về — [CHƯA XÁC MINH])
```
Trạng thái: nếu không đếm được → ẩn con số, không hiện "0". S-ERR cục bộ cho khối đếm không chặn lối tắt. Mục audit/authority gắn nhãn "Phụ thuộc cutover" khi chưa sẵn sàng.

## ADM-02 — Người dùng `/admin/users` ✅ (IMPROVE)

```
Người dùng   [Tìm email/tên___]*   Vai trò [Tất cả ▾] Trạng thái [Tất cả ▾]
Email │ Họ tên │ Vai trò (chip) │ Trạng thái │ Email xác minh │ Tạo lúc │
‹email›│‹fullName›│USER,ORGANIZER│ ✓ Hoạt động │ ✓ Đã xác minh │ ‹createdAt› │ Mở
« Trước ‹page› Sau »
```
\*Tìm kiếm **phía server chưa xác minh** → nếu chỉ phía client: nhãn "Tìm trong trang hiện tại". Phân trang `?page&size`. API: `GET /api/user/admin/users` → `AdminUserResponse`: `id, email, fullName, roles[], status, emailVerified, createdAt`. Không hiển thị `failedLoginAttempts` (không có trong DTO). Trạng thái: S-LOAD/EMPTY ("Không có người dùng khớp")/ERR/403. Mobile: thẻ (email, vai trò, trạng thái, nút Mở). A11y: vai trò/ trạng thái bằng chữ.

## ADM-03 — Chi tiết người dùng (drawer) `/admin/users/:id` ✅ (IMPROVE)

```
┌ ‹fullName› · ‹email› ──────────────────────┐
│ Trạng thái: ✓ Hoạt động   ( Khóa tài khoản )│
│ Email: ✓ Đã xác minh  · Tạo lúc ‹createdAt›  │
│ Vai trò: [x] USER (cố định) [ ] ORGANIZER [ ] ADMIN   ( Lưu vai trò ) │
│ ( Xem nhật ký audit → ADM-09 lọc actorId )   │
└─────────────────────────────────────────────┘
```
MOD-10 đổi vai trò / khóa: nêu "Có hiệu lực từ lần cấp token kế tiếp của người dùng (tối đa ~15 phút)"; "Không thể hạ/khóa ADMIN cuối cùng" (phản hồi server → hiển thị `message`); `roles` không rỗng; **không tự khóa/hạ quyền chính mình** (cảnh báo bổ sung ở UI nếu `id` = chính mình — {Q-W15} server có chặn không?). API: `GET /api/user/admin/users/{id}`, `PATCH …/status {status: ACTIVE|LOCKED}`, `PATCH …/roles {roles[]}`. Trạng thái: 404 "Không tìm thấy người dùng."; 400 vai trò không hợp lệ; S-OFF vô hiệu hóa ghi. A11y: modal xác nhận nêu hệ quả; nút xác nhận nhãn động từ ("Khóa tài khoản").

## ADM-04 — Thanh toán `/admin/payments` ✅ (KEEP/IMPROVE)

```
Thanh toán    Tab: (Thanh toán) (Hồ sơ tài chính)
Lọc: Trạng thái[▾] Provider[▾] Môi trường[▾] Đối soát[▾] Hoàn tiền[▾]  [q____]  Tra theo: [paymentRequestId / reservationId ____] ( Tra )
ID │ Reservation │ Provider │ Môi trường │ Trạng thái (statusDetail) │ Số tiền │ Tạo lúc │
```
Môi trường `MOCK_SIMULATED` → chip "Thanh toán thử nghiệm" (EnvironmentBadge); FREE = "Miễn phí". API: `GET /api/admin/payments` (`page`, `size ≤ 100`), `GET /api/admin/payments/{id}`, `GET /api/admin/payments/by-reservation/{reservationId}`. Trường (PaymentRequestResponse): `paymentRequestId, reservationId, amountCents, status, createdAt, completedAt, provider, txnRef, paymentUrl, failureReason` (+ `statusDetail`, trạng thái đối soát/hoàn tiền theo bộ lọc — tên trường chính xác lấy từ DTO admin, **chưa liệt kê đầy đủ trong docs/api** {W-GAP-07}). `paymentUrl` **không** hiển thị (nhạy cảm/không cần). Tra UUID sai → 400 "Mã không hợp lệ."; không thấy → 404 "Không tìm thấy thanh toán." Trạng thái: Trống "Không có thanh toán khớp bộ lọc."; 403 USER/ORGANIZER; S-LOAD/ERR.

## ADM-05 — Chi tiết thanh toán + hoàn tiền (drawer) ✅ (KEEP/IMPROVE)

```
┌ Thanh toán ‹paymentRequestId› ────────────────────────┐
│ Trạng thái: ✓ Đã thanh toán (PAID/COMPLETED)  [Thanh toán thử nghiệm]│
│ Số tiền ‹amountCents› ₫  Provider ‹provider›  Reservation ‹reservationId›│
│ Sự kiện nhà cung cấp (đã làm sạch)   [bảng provider-events]            │
│ Hồ sơ tài chính liên quan   [danh sách case → ADM-06]                  │
│ ( Hoàn tiền… ) ← chỉ khi đủ điều kiện (xem dưới)                       │
└───────────────────────────────────────────────────────────────────────┘
```
MOD-11 Hoàn tiền: "Hoàn **toàn bộ** đơn. Trạng thái ‘Đã hoàn tiền’ chỉ hiển thị khi nhà cung cấp xác nhận." + lý do 1..500 bắt buộc (đếm). Hành vi MOCK: backend chỉ hoàn tiền thật qua VNPay (`409` khi không xác lập được việc sử dụng vé D-15 hoặc payment không phải VNPay COMPLETED) → với `MOCK/FREE` nút **vô hiệu hóa kèm lý do** "Thanh toán thử nghiệm không có bước hoàn tiền" ({Q-W16}: xác nhận hành vi refund cho MOCK). Lỗi 409 hiển thị `message`. API: `GET …/{id}`, `…/provider-events`, `…/financial-cases`, `POST /api/payment/requests/{id}/refund {reason}`. A11y: modal nguy hiểm focus ở nút an toàn; không xác nhận bằng một lần nhấp Enter ngoài ý muốn.

## ADM-06 — Hồ sơ tài chính `/admin/payments?view=cases` ✅ (KEEP/IMPROVE)

```
Hồ sơ tài chính   Lọc: Trạng thái[▾] Loại[▾] Mức độ[▾] [x] Quá hạn
Mã │ Loại │ Mức độ │ Trạng thái │ Quá hạn? │ Payment │ Mở lúc │
→ drawer: case + lịch sử (chỉ ghi thêm) + payment; ( Xác nhận đã xem ) ( Xử lý… )
```
Hành động: `acknowledge {reason?}`; `dispositions {action, reason, evidenceType?, evidenceReference?}` với `action` ∈ **RECORD_ACTION · RECHECK_PROVIDER · NON_FINANCIAL_CLOSE · EXTERNAL_REFUND_RECORDED** (nhãn VI: Ghi nhận hành động · Kiểm tra lại nhà cung cấp · Đóng (không tài chính) · Ghi nhận hoàn tiền bên ngoài). MOD-12: nêu "`EXTERNAL_REFUND_RECORDED` cần bằng chứng và **không** đổi payment sang Đã hoàn tiền"; lịch sử không xóa/sửa. Tên trường hàng của case (`caseId, state, type, severity, overdue`…) lấy theo DTO — {W-GAP-07}. Trạng thái: Trống "Không có hồ sơ nào khớp"; S-ERR; 404/409 theo `message`. A11y: "Quá hạn" bằng chữ + biểu tượng; lịch sử là danh sách có thời gian + người xử lý.

## ADM-07 — Thiết bị toàn cục `/admin/devices` ✅ (THU HẸP)

Như ORG-10 nhưng **không** cố định sự kiện: bảng toàn bộ thiết bị (`GET /api/checkin/devices` không `eventId`), cột `Phạm vi` = tên sự kiện hoặc "Mọi sự kiện", tạo thiết bị với `eventId?` tuỳ chọn (ADMIN được chọn "mọi sự kiện" — chú thích "Thiết bị toàn cục không bị giới hạn sự kiện" ), MOD-08 khóa hiện một lần, MOD-09 thu hồi vĩnh viễn. Organizer **không** vào route này (GAP-21: Organizer chỉ dùng `…/devices` trong Workspace). Trạng thái như ORG-10; tên sự kiện từ `eventId` cần tra `GET /api/manage/events` (ADMIN thấy tất cả) — nếu không tra được hiển thị `eventId` rút gọn.

## ADM-08 — Authority offline `/admin/offline-authority` 🔵🟡 (NEW; ADMIN-only; GAP-20)

**Mục đích:** chỉ định **một** thiết bị làm authority soát vé offline cho **một** sự kiện; theo dõi vòng đời; rà soát khôi phục. Nhãn trên đầu: "DTO chưa đầy đủ (CK-3) — bản vẽ trạng thái, chưa hi-fi".
```
Authority offline                       [ + Chỉ định thiết bị ]
Sự kiện [▾ chọn]   Thiết bị [▾ chọn thiết bị ACTIVE của sự kiện]
Vòng đời:  ① Chỉ định ─▶ ② Kích hoạt (snapshot v1, khóa xác minh) ─▶ ③ Đang hoạt động
                                        ├▶ Làm mới snapshot   ├▶ Thu hồi   ├▶ Hết hạn  └▶ ④ Đóng (bằng chứng)
Bảng designation: Sự kiện │ Thiết bị │ Trạng thái │ Epoch │ Hiệu lực │ ⋯
Chi tiết (drawer):
  Khóa xác minh (bundle-keys) + vân tay SHA-256: [hiển thị để đọc cho nhân viên QUA KÊNH TÁCH BIỆT]
  Rà soát (GET …/review): quan sát đã đồng bộ, xung đột, lượt khôi phục chờ rà soát
  ( Nhập khôi phục… )  ( Đóng designation… )
```
| Hành động | Modal (MOD-13/14) — hệ quả |
|---|---|
| Chỉ định | "Chỉ một thiết bị cho mỗi sự kiện; thiết bị khác chỉ soát vé online. Kết quả offline luôn **tạm thời**." Lỗi 409 nếu đã có authority ACTIVE |
| Kích hoạt | "Cắt snapshot đầu tiên và phát hành khóa xác minh cần ghim." Hiển thị vân tay sau khi thành công |
| Thu hồi / Hết hạn | "Thiết bị ngừng quyền offline; lượt chưa gửi được giữ để rà soát, **không** là admission." |
| Nhập khôi phục (MOD-14) | từ thiết bị **REVOKED**, 1..500 mục; nhãn "Nhập để **rà soát**" (không "check-in"); kết quả không tạo `ACCEPTED`, không tự đóng authority |
| Đóng | bắt buộc `evidenceKind`, `evidenceRef` (≤200) — ô bằng chứng không được để trống |

Dữ liệu thật đã biết: `DesignateRequest` (eventId + deviceId), `CloseRequest{evidenceKind, evidenceRef≤200}`, `RecoveryRequest(items 1..500)`, `SnapshotResponse`; endpoints `POST /api/checkin/offline/designations`, `…/{id}/activate`, `GET …/bundle-keys`, `POST …/{id}/{snapshot,revoke,expire,close,recovery-import}`, `GET …/{id}/review`. **DTO `Designation`/`Lease`/`Result` chưa liệt kê (GAP-13/CK-3)** → cột bảng ở trên là *đề xuất*, không bịa tên trường; chờ DTO. Bước đưa vân tay **ngoài kênh** là chủ đích bảo mật, không tự động hóa (CK-5). Trạng thái: Trống "Chưa có designation nào."; S-403 (Organizer: nội dung thay bằng ORG-14); sự kiện hủy → vô hiệu hóa chỉ định mới; S-OFF vô hiệu hóa ghi. A11y: sơ đồ vòng đời có phiên bản dạng danh sách có số thứ tự; trạng thái hiện tại bằng chữ "Bước hiện tại"; vân tay hiển thị monospace, chia nhóm 4 ký tự, có nút sao chép.

## ADM-09 — Audit: tìm kiếm `/admin/audit` 🔵🟡 (NEW; ADMIN-only)

Nhãn: "Phụ thuộc cutover (B12 TL review + AUTH-1..6; cần cấu hình URL dịch vụ audit)". 503 = dịch vụ không trả dữ liệu một phần.
```
Nhật ký audit                                  Số liệu nguồn tính đến ‹asOf›  (completeness: NOT_ASSERTED — không khẳng định đầy đủ)
Lọc: Từ [__] Đến [__] (≤31 ngày, bắt buộc nếu không lọc đặc hiệu)
     Domain[▾] Action[▾] Outcome[▾] Actor id[__] Resource (loại/id)[__] Sự kiện(scopeEventId)[__] Correlation id[__] Nguồn[▾]
 ( Tìm )   ( Xuất… ) → MOD-15
Thời gian │ Nguồn │ Domain │ Action │ Outcome │ Tác nhân (loại/id/vai trò) │ Tài nguyên (loại/id) │ Correlation
‹occurredAt›│‹sourceService›│‹domain›│‹action›│ ✓/✕ ‹outcome› │ ‹actor.type›/‹actor.id›/‹actor.roles› │ ‹resource.type›/‹resource.id› │ ‹correlationId›
 [ Tải thêm ] (keyset, limit ≤ 200)
```
Dữ liệu đúng theo `AuditQueryRepository`: `eventId, occurredAt, occurredAtPrecise, sourceService, domain, action, outcome, actor{type,id,roles[]}, resource{type,id}, scopeEventId, correlationId` (+ `sourceSeq`); phản hồi `{items, nextCursor, asOf}`; bộ lọc `from,to,domain,action,outcome,actorId,resourceType,resourceId,scopeEventId,correlationId,sourceService,limit,cursor`. **Không hiển thị payload thô/PII**; chi tiết `GET …/events/{id}` (ADM-10) theo allowlist `payload-allowlist.json`. Mỗi lần ADMIN truy vấn/xuất/replay **được ghi audit** (SelfAuditRecorder): nêu trong chú thích "Việc xem nhật ký được ghi lại". Trạng thái: Chưa chọn khoảng thời gian → hướng dẫn "Chọn khoảng ≤ 31 ngày hoặc nhập một bộ lọc cụ thể" (400 từ server hiển thị `message`); Trống "Không có sự kiện audit khớp. Lưu ý: kết quả không khẳng định dữ liệu đầy đủ."; 503 "Dịch vụ nhật ký tạm thời không khả dụng. Không có dữ liệu một phần nào được hiển thị." + ( Thử lại ); 401/403; chưa cấu hình URL → "Nhật ký audit chưa được bật trên môi trường này." A11y: bảng mật độ cao có `caption`, cột có nhãn; Outcome = biểu tượng + chữ; bộ lọc nhóm `fieldset`; chuỗi dài (id) cắt giữa có `title` + nút sao chép; mobile = thẻ ghi đủ trường.

## ADM-10 — Audit: timeline / trace / chi tiết (drawer/trang) 🔵🟡

Ba chế độ: **Timeline tài nguyên** (`/resources/{type}/{id}/timeline`), **Timeline tác nhân** (`/actors/{id}/timeline`), **Trace correlation** (`/correlations/{cid}` — nhóm theo `sourceService`, có thời lượng/`sourceEventCount` nếu có), **Chi tiết sự kiện** (`/events/{id}`).
```
Timeline: ‹resourceType›/‹resourceId›          cập nhật ‹asOf›
 ●─ ‹occurredAt›  ‹sourceService› ‹domain›.‹action›  ‹outcome›  bởi ‹actor›
 ●─ …  (dọc, cũ→mới; mobile cùng dạng)
Chi tiết: các trường như ADM-09 + payload đã lọc theo allowlist (khóa: giá trị) + occurredAtPrecise
```
Trạng thái: 404 "Không tìm thấy sự kiện audit."; Trống timeline "Không có sự kiện cho đối tượng này"; 503 như ADM-09. A11y: timeline là `ol` có `time`; mã correlation sao chép được.

## ADM-11 — Audit: đối soát & lỗi nạp `/admin/audit/reconciliation` 🔵🟡

```
Đối soát audit        Nguồn: ‹sourceService› · lần chạy gần nhất ‹run› · lỗi nạp đang mở: ‹openIngestionFailures›
Tab: (Trạng thái) (Lần chạy) (Mục lệch) (Lỗi nạp)
Mục lệch: Mã │ Event id │ Loại (vd. MISSING_IN_CENTRAL) │ Nguồn │ Trạng thái │ Rà soát │ ⋯
→ drawer: lịch sử rà soát (GET …/items/{itemId}/reviews)  ( Ghi nhận rà soát ) ( Replay… )
```
API: `…/reconciliation/status|runs|items`, `…/ingestion-failures`, `POST|GET …/items/{itemId}/reviews`, `POST /api/admin/audit/replay {eventIds[]}`. Replay chỉ cho mục `MISSING_IN_CENTRAL` đã chứng minh; nguồn không có → kết quả `UNRECOVERABLE`, mục vẫn mở; bản ghi khác → xung đột. **Tên trường hàng đối soát** ngoài `itemId, eventId, kind, source` (từ `OpenItem`) chưa xác minh → không bịa cột khác ({W-GAP-07}). Trạng thái: Trống "Không có mục lệch." (kèm "tính đến ‹asOf›"); lỗi nạp mở > 0 hiển thị cảnh báo chữ (!). A11y: số lỗi nạp nêu bằng chữ "‹n› lỗi nạp đang mở", không chỉ chấm đỏ.

## ADM-12 — Audit: Export / Replay (modal MOD-15) 🔵🟡

```
┌ Xuất nhật ký audit ─────────────────────────────────┐
│ Phạm vi: bộ lọc hiện tại (‹tóm tắt bộ lọc›) · ≤ ‹giới hạn› dòng │
│ (i) Thao tác này được ghi vào nhật ký audit.          │
│ Định dạng: (o) CSV (o) JSON  [ Xuất ]  ( Hủy )         │
└────────────────────────────────────────────────────────┘
┌ Replay các sự kiện thiếu ───────────────────────────┐
│ ‹n› sự kiện đã được chứng minh MISSING_IN_CENTRAL.     │
│ Replay sao chép bản ghi từ nguồn vào kho trung tâm.    │
│ [ Replay ]  ( Hủy )                                    │
└────────────────────────────────────────────────────────┘
```
API: `GET /api/admin/audit/export` (tham số lọc + `format`), `POST /api/admin/audit/replay`. Tham số `format` hợp lệ do server (`KNOWN_PARAMS` gồm `format`; **giá trị chấp nhận chưa xác minh** → hiển thị theo `message` 400). Trạng thái: đang xuất (khóa nút), vượt giới hạn → server báo; 503. Đóng bằng `Esc` khi không đang gửi. Replay kết quả theo từng id: ✓ đã sao chép / ✕ không khôi phục được / ! xung đột (chữ + biểu tượng).

## ADM-13 — Tất cả sự kiện `/admin/events` ✅ (NEW, mỏng)

Danh sách như ORG-01 (`GET /api/manage/events` — ADMIN thấy tất cả mọi trạng thái) có thêm cột "Người tổ chức" **không có trong DTO** → không hiển thị ({W-GAP-03}); hành động "Mở" → Workspace của sự kiện (`/manage/events/:id`) với nhãn không gian "Đang xem với quyền Quản trị". Trạng thái và A11y như ORG-01.

## ADM-14 — KPI liên sự kiện ⛔ KHÔNG DỰNG {GAP-02}

Không có API tổng hợp; không vẽ biểu đồ/ô số tổng. ADM-01 chỉ là lối tắt.
