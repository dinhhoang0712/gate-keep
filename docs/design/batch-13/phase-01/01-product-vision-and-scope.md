# 01 — Tầm nhìn sản phẩm và phạm vi (BATCH-13 / Phase 01)

Trạng thái: **UX_RESEARCH — chờ đánh giá**. Tài liệu nghiên cứu, không thay đổi mã, schema, API hay Docker.

## 0. Nhãn bằng chứng dùng trong toàn bộ Phase 01

| Nhãn | Nghĩa |
|---|---|
| `[BA]` | Đọc từ BA baseline v2.1.1 (`docs/ba/`). BA ghi *Implementation = UNKNOWN, Acceptance = NOT_RUN* và là quyết định ủy quyền, **không phải** xác nhận của khách hàng/giảng viên. |
| `[CODE-FE]` | Đọc trực tiếp từ `frontend/src` ở HEAD `00d9bd7` trong phiên này. |
| `[CODE-BE]` | Đọc từ `@*Mapping` của controller backend trong phiên này (chỉ liệt kê route, chưa đọc từng DTO). |
| `[DOC]` | Đọc từ tài liệu thiết kế/QA của BATCH-02..12 hoặc `docs/api/`. Tài liệu có thể lệch code. |
| `[GIẢ THUYẾT]` | Suy luận thiết kế, **chưa kiểm chứng** bằng người dùng thật. |
| `[CHƯA XÁC MINH]` | Cần chạy ứng dụng hoặc đọc thêm mã để khẳng định. |

## 1. Ảnh chụp nguồn (source snapshot)

| Mục | Giá trị |
|---|---|
| Nhánh / HEAD | `main` @ `00d9bd7` ("docs(batch-08)…") |
| Working tree | Backend có nhiều file sửa chưa commit (B09–B11, identity, audit-contract). Frontend chỉ có `MyTickets.jsx` sửa nhẹ (3 dòng thêm/2 dòng xóa). `docs/design|qa/batch-09..11` chưa theo dõi. |
| Runtime | **Không chạy ứng dụng, không chụp màn hình, không chạy test** trong Phase 01. Mọi nhận xét về giao diện là suy ra từ mã nguồn (`[CODE-FE]`), chưa phải quan sát trên trình duyệt. |
| Nghiên cứu UX trước đó | `docs/design/ux-01/` (HEAD `01ad01f`, trước B07–B12). Dùng làm **đầu vào tham khảo**, không dùng làm sự thật: nhiều mục đã lỗi thời (scanner, thiết bị, offline, audit). Đối chiếu ở `03` và `06`. |
| Tài liệu "Backend Finalization" / "Frontend Handoff" | **Không tồn tại** trong repo (đã tìm theo từ khóa). Trạng thái backend phải suy ra từ README từng batch — xem mục 5. |

## 2. Mục tiêu sản phẩm

`[BA]` Bài toán gốc (BRD): người mua, nhà tổ chức và nhân viên cổng cần phân phối và kiểm soát quyền tham dự **chính xác** khi quota hữu hạn, giao dịch chưa rõ kết quả hoặc mạng gián đoạn. Sai sót làm mất quyền lợi, vượt sức chứa hoặc gây tranh chấp.

Từ đó, mục tiêu của **trải nghiệm** (khác với mục tiêu của backend):

1. **Người mua luôn biết "tôi đang ở đâu" trong chuỗi giữ chỗ → thanh toán → nhận vé**, kể cả khi kết quả chưa chắc chắn (PENDING, đang xác minh, hết hạn).
2. **Nhà tổ chức kiểm soát nguồn cung** (loại vé, lịch bán, coupon, khách mời, thiết bị cổng) mà không cần tài liệu hướng dẫn.
3. **Nhân viên cổng quyết định nhanh và đúng** — kể cả khi offline — và *luôn phân biệt* "đã được máy chủ xác nhận" với "tạm thời trên thiết bị".
4. **Quản trị viên xử lý ngoại lệ** (tài chính chưa kết luận, tài khoản, thiết bị, audit) với bằng chứng và lý do.
5. **Giao diện không bao giờ nói điều backend chưa xác nhận**: không "thành công" trước khi server xác nhận, không số liệu tự bịa, không dữ liệu mẫu che chỗ thiếu API.

> Các mục tiêu đo được (thời gian hoàn thành tác vụ, tỷ lệ lỗi…) **chưa có baseline**. BA nói rõ: "No real revenue/gain metric is invented". Phase 02+ chỉ đề xuất chỉ số kiểm thử khả dụng, không khẳng định số hiện tại.

## 3. Đặc trưng và giá trị khác biệt (từ nghiệp vụ, không từ marketing)

`[BA]` + `[DOC]` — những thứ sản phẩm này làm *khác* một trang bán vé thông thường, và vì vậy UX phải thể hiện được:

| # | Đặc trưng | Hệ quả UX bắt buộc |
|---|---|---|
| D1 | **Không oversell**: quota + giữ chỗ TTL 10 phút theo giờ server, tối đa 10 vé vật lý đang giữ/tài khoản (PD-01/02) | Đồng hồ giữ chỗ lấy từ `serverTime`, giải thích trần 10 vé, trạng thái "hết vé → waitlist" |
| D2 | **Thanh toán bất định là trạng thái hợp lệ**: PENDING / UNDER_REVIEW / REFUND_REQUIRED không bao giờ tự thành FAILED (PD-17, BRule-009) | Mô hình trạng thái thanh toán dành cho người mua (`statusDetail`) phải hiển thị trung thực |
| D3 | **Vé có vòng đời do server tính** (`canDisplayQr`, `canTransfer`, `unavailableReasonCode`…) | UI không tự suy luận quyền từ `status` |
| D4 | **Check-in nhiều lượt vào, chống trùng, offline có kiểm soát**: một thiết bị authority/sự kiện, kết quả offline luôn PROVISIONAL, server quyết định cuối (PD-04/05) | Hai lớp kết quả khác biệt rõ ràng ở cổng |
| D5 | **Tiền mô phỏng ≠ tiền thật** (MOCK/FREE/GUEST không phải doanh thu thật; PD-12, B11-D01) | Nhãn môi trường thanh toán, tách doanh thu |
| D6 | **Audit tập trung** (B12) và hồ sơ tài chính có bằng chứng | Không gian Admin cần "trung tâm kiểm toán" |
| D7 | **Phân quyền xác thực lại ở server mỗi lần** (stale JWT, last-admin guard) | Phải thiết kế trạng thái "phiên hết hạn / quyền đã đổi" |

## 4. Phạm vi của BATCH-13

### 4.1 Trong phạm vi (Web)

`[BA 17-Product-Scope, CR-SCOPE-001 APPROVED 10/12/2026]` Release hiện tại là **Web-first**: React Web responsive. **Native mobile (Expo) bị hoãn** — mã `mobile/` giữ nguyên, không phải bằng chứng nghiệm thu.

Vì vậy "Mobile-first" trong yêu cầu BATCH-13 được hiểu là **web responsive ưu tiên điện thoại cho mua vé và check-in**, không phải thiết kế lại app native. `[CHƯA XÁC MINH]` — cần Owner/TL xác nhận cách hiểu này (xem `08`, câu hỏi Q-01).

### 4.2 Ràng buộc phát hành (ảnh hưởng thiết kế)

| Ràng buộc | Nguồn | Hệ quả thiết kế |
|---|---|---|
| Chỉ thanh toán **MOCK / FREE** (và VNPay sandbox); không giao dịch thật | BRD, quyết định Owner 13/12/2026 (CR-SCOPE-002 **đang ở trạng thái đề xuất**, TL chưa quyết D-01..D-14) | Giao diện thanh toán phải *thật thà* về môi trường mô phỏng; không dùng ngôn ngữ như thể thu tiền thật. Không xóa luồng VNPay khỏi thiết kế — chỉ không coi là tiêu chí nghiệm thu |
| Ngoài phạm vi: chọn ghế/sơ đồ, chợ bán lại, giá động, đa tiền tệ, hoàn tiền một phần, đăng nhập mạng xã hội, sửa hồ sơ, universal link | BA 17 "Won't now" | **Không thiết kế** các màn này. Nút chưa hỗ trợ phải ẩn hoặc ghi rõ không khả dụng (PD-09) |
| Không đổi hợp đồng API/DTO/schema/migration/event name/Docker | `AGENTS.md` | Mọi đề xuất UX phải khớp API hiện có; nhu cầu thiếu API được **đăng ký** (xem `05`), không tự thêm |
| Không thêm framework/dependency mới nếu chưa duyệt | `AGENTS.md` | Thiết kế phải khả thi với React 19 + Vite + Tailwind 4 + react-router 7 hiện có |
| Không sửa/xóa mã ở Phase 01 | Yêu cầu BATCH-13 | Phase 01 chỉ sinh tài liệu |

### 4.3 Năm không gian trải nghiệm

| # | Không gian | Người dùng | Danh tính kỹ thuật | Thiết bị chính |
|---|---|---|---|---|
| 1 | Public Website | Khách chưa đăng nhập | Không có | Điện thoại, máy tính |
| 2 | Customer Experience | Người mua / người giữ vé | JWT, role `USER` (hoặc role khác khi đang đóng vai người mua) | Điện thoại |
| 3 | Organizer Workspace | Nhà tổ chức | JWT, role `ORGANIZER` | Máy tính |
| 4 | Check-in Application | Nhân viên cổng | **Khóa thiết bị `X-Device-Key`**, không phải tài khoản | Điện thoại / máy tính bảng / máy quét HID |
| 5 | Admin Center | Quản trị nền tảng | JWT, role `ADMIN` | Máy tính |

Phân biệt ba khái niệm (`[BA 12-Role-Permission]`, `[CODE-FE]`):

- **Role tài khoản** (JWT `roles`): `USER`, `ORGANIZER`, `ADMIN`. Là *tập hợp*, không phân cấp, không kế thừa (`ADMIN+USER` có trong seed; `ORGANIZER+USER` hợp lệ).
- **Business actor**: *Buyer / Ticket holder / Guest recipient / Staff* — vai trò nghiệp vụ, **không phải role JWT**. Buyer là một actor mà bất kỳ tài khoản đã xác minh email nào cũng có thể đóng (kể cả ORGANIZER/ADMIN).
- **Device credential**: `X-Device-Key` cấp cho một thiết bị (gắn sự kiện hoặc toàn cục). **Không có role STAFF** trong backend; không tồn tại tài khoản nhân viên. Khóa thiết bị chỉ hiện **một lần** khi tạo.

Hệ quả: *Check-in Application là một không gian có danh tính riêng*, không nằm trong "workspace switcher" của tài khoản; và một tài khoản ORGANIZER cần chuyển được giữa "đi mua vé" (Customer) và "quản lý" (Organizer) mà không bị mất ngữ cảnh.

## 5. Mức sẵn sàng của backend (không giả định production-ready)

Trạng thái đọc từ README từng batch — **không** có tài liệu "finalization" thống nhất:

| Batch | Phạm vi | Trạng thái ghi trong tài liệu | Ảnh hưởng UX |
|---|---|---|---|
| B07 | Check-in, thiết bị | Mã scanner/thiết bị có trong cây (`CheckinController`, `CheckinHistoryController`, `Checkin.jsx`); **không tìm thấy bản ghi nghiệm thu B07 trong phiên này** | Scanner/thiết bị dùng được về mặt mã, chưa có bằng chứng đã chấp nhận `[CHƯA XÁC MINH]` |
| B08 | Offline authority, sync, trust bundle (V24–V26) | Đã commit, có báo cáo triển khai Dev | Offline scanner tồn tại; UX cấp khóa/vân tay còn thủ công (xem `06`) |
| B09 | Coupon, bundle, waitlist | **READY_FOR_INTEGRATED_BACKEND_VERIFICATION** — chưa nghiệm thu; chưa commit | Hợp đồng thêm trường (`eventName`, `offerExpiresAt`) có thể còn đổi |
| B10 | Guest ticket, email/notification | README thiết kế dừng ở "Phase 01 checkpoint, chờ quyết định"; thư mục `docs/qa/batch-10/` có findings, test cases và báo cáo cuối (chưa đọc nội dung) | Trạng thái giao email chỉ có API cho organizer; **không có thông báo trong ứng dụng** |
| B11 | Báo cáo, analytics | **READY_FOR_INTEGRATED_BACKEND_ACCEPTANCE_REVIEW**; migration V29 đi cùng đợt B09–B11; TL cần xác nhận D-05(b) | Tách doanh thu thật/mô phỏng là **thay đổi cộng thêm chưa được TL xác nhận** |
| B12 | Audit tập trung | "closed pending TL review"; AUTH-1..6 là cổng cutover Dev | API `/api/admin/audit/**` tồn tại; **chưa có giao diện** |

Kết luận cho thiết kế: các màn dựa trên B09–B12 phải được thiết kế dưới dạng *"phụ thuộc hợp đồng chưa chốt"*; không viết đặc tả hi-fi cho những phần đó trước khi TL xác nhận (xem `05` cột "Độ ổn định").

## 6. Những gì Phase 01 **không** làm

- Không viết/xóa mã React, không sửa CSS, không build Docker, không đụng DB/backend.
- Không tạo persona dựa trên phỏng vấn/khảo sát (chưa có).
- Không chọn bảng màu, phông, hay vẽ wireframe — việc của Phase Information Architecture / Visual Design sau cổng duyệt.
