# 06 — Vấn đề UX và cơ hội thiết kế

Tổng hợp từ `03` (kiểm toán, mã F-xx / K-xx), `04` (hành trình) và `05` (gap backend, GAP-xx). Mỗi mục là **giả thuyết cải tiến**, chưa có kiểm chứng người dùng.

**Thang ưu tiên**
- **P0** — ảnh hưởng *sự thật/an toàn* (thông tin sai, hiểu nhầm tiền/quyền vào cửa) hoặc chặn luồng chính. Phải giải quyết trong thiết kế.
- **P1** — ảnh hưởng mạnh tới khả dụng/nhất quán.
- **P2** — cải thiện chất lượng.

**Cột "Phụ thuộc"**: `Không` = làm được với backend hiện có · `TL` = cần quyết định Technical Lead · `API` = cần API chưa có (đăng ký, không tự làm) · `BA` = cần làm rõ nghiệp vụ.

---

## A. Niềm tin và tính trung thực của nội dung

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội thiết kế | Phụ thuộc |
|---|---|---|---|---|---|
| P-01 | Trang giới thiệu hiển thị số liệu uy tín **không có thật** (10,000+ / 500+ / 99.9% / <0.3s) | F-01 | **P0** | Loại bỏ; thay bằng mô tả năng lực có thật (QR có chữ ký, chống trùng, offline có kiểm soát) và, nếu muốn số liệu, chỉ khi có API thật | Không (số liệu thật: API) |
| P-02 | Mockup quét QR giả với sự kiện hư cấu và tên "EventPass" | F-02 | P1 | Thay bằng minh họa đúng thương hiệu, gắn nhãn "minh họa"; không mô phỏng kết quả thành công mà không có dữ liệu | Không |
| P-03 | Nút hành động chính không dẫn đi đâu | F-03 | P1 | Mọi CTA phải là liên kết thật tới catalog | Không |
| P-04 | Điều khoản "không hoàn tiền/hủy" cố định, có thể mâu thuẫn chính sách (24h, hủy sự kiện) | F-05, GAP-08 | **P0** | Trang chính sách lấy nội dung từ BA đã xác nhận; nếu chưa rõ, ghi "đang cập nhật" thay vì khẳng định sai | **BA** |
| P-05 | Tab "Nội dung chương trình" luôn rỗng vì backend không có trường | F-04, GAP-10 | P1 | Dùng `description` (có sẵn) hoặc bỏ tab; không thêm trường giả | Không |
| P-06 | Ảnh dự phòng hotlink Unsplash khi thiếu banner → tưởng là ảnh của sự kiện | F-06 | P1 | Dùng hình/khung mặc định trung tính **nội bộ**, nhãn rõ "chưa có ảnh bìa". Có sẵn kho ảnh dữ liệu demo (xem đoạn "Kho tài sản demo" ngay dưới bảng) nhưng chỉ cho môi trường demo | Không |
| P-07 | Mã mô phỏng (`preview*`) nằm trong cùng tệp với trang thật | F-07 | P2 | Tách preview thành công cụ thiết kế/Storybook-thay-thế *hoặc* loại hẳn khỏi bundle sản phẩm; không để người dùng cuối chạm tới | Không |

**Kho tài sản demo.** `docs/design/batch-03/standard-dataset-v2/assets/banners/` có 60 ảnh JPG banner (đặt tên `PRE-EVT-*`, `SD2-EVT-*`) cùng `banner-map.tsv`, `ticketing-content.json`; dataset v5–v8 do các batch seeder tạo. Đây là *dữ liệu demo tổng hợp* — dùng được để minh họa thiết kế, **không** được trộn vào giao diện sản phẩm như thể là nội dung thật. Chưa kiểm tra bản quyền/nguồn từng ảnh `[CHƯA XÁC MINH]`.

## B. Kiến trúc thông tin và điều hướng

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-08 | Một thanh điều hướng cho cả 5 không gian; mục khác nhau theo role nhưng cùng khung | F-11 | **P1** | Mỗi không gian có shell và điều hướng riêng; người có nhiều role chuyển không gian bằng một công tắc rõ ràng | Không |
| P-09 | "Soát vé" hiện với mọi người; thực chất là cổng của *thiết bị* | F-13 | P1 | Đưa vào không gian riêng (Scanner), truy cập bằng URL/khóa thiết bị; không đặt trong điều hướng tài khoản | Không |
| P-10 | `/my-tickets` không bảo vệ, luồng đăng nhập-quay-lại không nhất quán | F-12 | P1 | Một cơ chế `RequireAuth` duy nhất, luôn bảo toàn đích đến + trạng thái (lựa chọn vé, đơn) | Không |
| P-11 | Organizer thấy khung "Quản trị hệ thống" tại `/admin/devices` | F-14 | P1 | Quản lý thiết bị thuộc **không gian Organizer** (theo sự kiện); Admin có trang toàn cục riêng; cùng component, khác shell | Không (cần xác nhận chạy thật) |
| P-12 | Alias route trùng (`/event`, `/events`, `/payment-result`, `/payment/result`); route hợp đồng không được đổi | F-15 | P2 | Chọn route chuẩn mới, **giữ alias** cho email/VNPay; ghi lại trong bảng hợp đồng | TL xác nhận mẫu email |
| P-13 | Không có breadcrumb/"quay lại" nhất quán; Admin 1 kiểu, Checkout 1 kiểu | F-16 | P2 | Mẫu breadcrumb thống nhất theo không gian | Không |
| P-14 | Tìm kiếm trên Header là no-op ngoài `/manage` | F-08 | P1 | Hoặc tìm thật ở mọi nơi (chuyển tới catalog với `q`), hoặc bỏ | Không |

## C. Trải nghiệm mua vé của khách hàng

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-15 | Thẻ sự kiện không có giá/còn vé; phải mở từng trang | F-10, GAP-06 | P1 | Dùng thông tin có thật: trạng thái bán (sắp mở/đang bán/đã đóng) theo lịch; giá ở chi tiết. **Không** tạo "từ X đ" nếu API không trả | API (nếu muốn giá) |
| P-16 | Chưa nói rõ **trước khi giữ**: TTL 10 phút, trần 10 vé, cần email đã xác minh | `EventDetail.jsx` (không có đoạn giải thích TTL/trần trước nút giữ) `[CHƯA XÁC MINH trên runtime]` | **P1** | Tóm tắt "Bạn sẽ có 10 phút để thanh toán" trước nút giữ; hiện số vé vật lý khi có bundle; cảnh báo xác minh email *trước* (không đợi 403) | Không |
| P-17 | Form tên/email người nhận nằm lẫn với chọn vé | `EventDetail` | P1 | Chia bước: chọn vé → thông tin người nhận (điền sẵn từ hồ sơ) → xác nhận | Không |
| P-18 | Hủy giữ chỗ/rời waitlist/từ chối offer dùng `window.confirm` | F-22 | P1 | Hộp thoại xác nhận có nêu hệ quả ("vé sẽ trả lại cho người khác"); với offer nêu "từ chối khi đang thanh toán sẽ bị chặn (409)" | Không |
| P-19 | Trạng thái kỹ thuật lộ ra (`RESERVED`) | F-33 | P2 | Bảng ánh xạ trạng thái → nhãn người dùng + tông màu (một nguồn duy nhất) | Không |
| P-20 | Hết thời gian poll thanh toán (10 lần) mà vẫn chưa rõ | `PaymentResult` | P1 | Màn "Chúng tôi đang xác nhận — bạn không cần trả lại; kiểm tra tại Vé của tôi" + cách liên hệ; không đẩy người dùng trả tiền lần 2 | Không |
| P-21 | `MyTickets` gộp vé + waitlist, N+1 tải sự kiện, không có trang chi tiết vé | `MyTickets.jsx` 741 dòng; GAP-03 | **P1** | Tách: **Vé** (mở QR nhanh, trang chi tiết riêng), **Danh sách chờ**, (**Đơn đang giữ** chỉ khi có API); tối ưu hiển thị khi thiếu thông tin sự kiện | API (đơn đang giữ, tên sự kiện) |
| P-22 | Người mua không tìm lại được đơn đang giữ chưa thanh toán | F-31, GAP-01 | P1 | Dùng đường dẫn từ email/checkout; nhắc "lưu liên kết"; sau khi có API thì thêm danh sách | **API** |
| P-23 | QR ở cổng: chưa có chính sách xem vé khi mất mạng | J4 | P1 | Khảo sát thực tế khả năng tải trước; **nếu** làm, phải nói rõ giới hạn (vé có thể bị vô hiệu sau khi tải) | TL |
| P-24 | Người nhận vé mời/chuyển nhượng chưa có tài khoản: nội dung email quyết định tất cả | J5, A-05 | P1 | Rà soát nội dung email (B10) cùng thiết kế; liên kết hợp đồng; không tạo trang vé công khai nếu không có API | BA/TL |

## D. Không gian Organizer

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-25 | Tạo/xuất bản sự kiện không có hướng dẫn trình tự (loại vé, lịch bán, ảnh) và API mặc định **PUBLISHED** | C2 | P1 | Luồng tạo từng bước với **danh sách kiểm tra mức sẵn sàng**; mặc định lưu nháp; nhận biết khóa sau khi có đơn (PD-11) | Không |
| P-26 | Quy tắc bất biến (không sửa loại vé; không đổi giờ sau có đơn) chỉ lộ sau khi lỗi | BA 17, PD-11 | P1 | Nêu trước khi bấm tạo; trường khóa hiển thị lý do | Không |
| P-27 | **Thông điệp kết quả check-in** chưa được thiết kế theo từng `outcome` — nhân viên cần *vì sao* và *làm gì* | J7 | **P0** | Bảng kết quả (xem dưới) — mỗi outcome có nhãn, tông, biểu tượng *không chỉ màu*, hành động tiếp theo; tách "thiết bị/khóa" khỏi "vé" | Không |
| P-28 | Hủy sự kiện: hệ quả (hold hủy, payment đối soát, hồ sơ hoàn tiền) không được nêu trước | J6, GAP-05 | **P1** | Hộp thoại hủy liệt kê hệ quả theo PD-03; lý do bắt buộc; không hứa hoàn tiền tự động | API (số liệu hậu hủy) |
| P-29 | 8 tab ngang; khó dùng trên màn hẹp; thiếu mục cần thiết (authority offline, trạng thái email, check-in analytics) | F-24, F-26..F-28 | P1 | Điều hướng dọc theo giai đoạn (Chuẩn bị → Bán → Ngày diễn ra → Sau sự kiện); tab hiện *phù hợp trạng thái sự kiện* | Một phần API/DTO |
| P-30 | Phát vé mời có thể phát trùng khi bấm đúp/mạng chập | F-30 | P1 | Đặt `Idempotency-Key` khi mở form; hiển thị kết quả từng người; nếu thất bại mơ hồ, thử lại cùng key | Không (backend hỗ trợ) |
| P-31 | Chuẩn bị check-in offline là luồng quan trọng nhưng **không có UI chỉ định authority** | F-26 | **P0 (cho mục tiêu offline)** | Luồng "Chuẩn bị cổng": tạo thiết bị → chỉ định authority (online) → kiểm tra sẵn sàng; ghi rõ "một thiết bị/sự kiện" | **TL/DTO** (cần đọc B08 API) |
| P-32 | Doanh thu: tiền mô phỏng cần phân biệt (B11-D01) | GAP-04 | P1 | Nhãn môi trường rõ ràng; doanh thu mô phỏng không trình bày như tiền thật | **TL** |

**Bảng thông điệp check-in (đề xuất cho Phase thiết kế, gắn P-27).** Các outcome là của backend (`CheckinOutcome`); nhãn/hành động là *đề xuất*:

| Outcome | Ý nghĩa | Tông | Hành động nhân viên |
|---|---|---|---|
| `ACCEPTED` | Vào hợp lệ, lượt `entryNo` | Thành công | Cho vào; hiển thị "lượt N/ tối đa" nếu có |
| `DUPLICATE` | Đã dùng hết số lượt | Cảnh báo | Không cho vào; có thể xem giờ lần trước (từ lịch sử) |
| `EXPIRED_WINDOW` | Ngoài `[validFrom, validUntil)` | Cảnh báo | Hướng dẫn: chưa tới giờ / hết hạn |
| `WRONG_EVENT` | Thiết bị gắn sự kiện khác | Cảnh báo | Kiểm tra sự kiện/ cổng |
| `TICKET_VOIDED` | Vô hiệu/chuyển/hoàn tiền | Từ chối | Không vào; hướng dẫn gặp ban tổ chức (không nêu lý do tài chính chi tiết) |
| `INVALID_SIGNATURE` | QR không hợp lệ | Từ chối | Quét lại; nếu lặp lại coi như vé giả |
| `EVENT_CANCELLED` / `EVENT_NOT_ACTIVE` | Sự kiện không còn hoạt động | Từ chối (hệ thống) | Dừng cổng, báo ban tổ chức |
| `DEVICE_NOT_FOUND` / `DEVICE_REVOKED` | Khóa thiết bị sai/bị thu hồi | **Lỗi thiết bị** (không phải lỗi vé) | Ngừng quét; liên hệ organizer |
| *Cục bộ* `PROVISIONAL_ADMIT/DENY` | Quyết định tạm thời offline | **Khác biệt rõ với ACCEPTED** | Cho vào/từ chối theo quy trình; chờ xác nhận |
| *Giao diện* `UNRESOLVED` / `CONFLICT` | Chưa rõ / mâu thuẫn sau đồng bộ | Cảnh báo cao | Xử lý theo quy trình, không tự sửa |

Không dùng chỉ màu: kèm biểu tượng và chữ lớn; phản hồi rung/âm thanh là *tùy chọn* (phải kiểm tra khả dụng trên trình duyệt `[CHƯA XÁC MINH]`).

## E. Check-in Application

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-33 | Thiết lập offline đòi dán JWK và nhập vân tay SHA-256 thủ công | `Checkin.jsx` OfflinePanel | **P1** | Quy trình một lần do organizer thực hiện sẵn (quét mã cấu hình/ gói cấu hình đã ghim) — **cần xác nhận khả thi với B08 trước khi đề xuất** (không đổi mô hình bảo mật) | TL (liên quan an ninh) |
| P-34 | Màn hình cổng dùng chung Header với điều hướng tài khoản | F-13 | P1 | Shell toàn màn hình tối giản, mục tiêu vùng chạm lớn, hiện trạng kết nối/offline/hàng đợi cố định | Không |
| P-35 | Hai lớp kết quả đã đúng (K-05) nhưng chưa rõ về mặt thị giác khi người dùng mệt/ồn | `Checkin.jsx` | P1 | Giữ mô hình; tăng khác biệt (hình dạng, chữ "TẠM THỜI", viền kẻ sọc) — kiểm thử độ phân biệt không chỉ bằng màu | Không |
| P-36 | Lịch sử quét: chỉ lượt thiết bị gần đây | `Checkin.jsx` | P2 | Giữ nguyên, thêm tìm theo mã ngắn (không lộ QR) | API? |

## F. Admin Center

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-37 | **Chưa có màn hình Audit** dù có API và quyền | F-29, E7 | **P1** | Màn lọc/timeline/chi tiết/đối soát chỉ đọc; export/replay là thao tác nhạy cảm cần xác nhận | **TL (hợp đồng B12)** |
| P-38 | Admin không có "tổng quan" thật (không có API tổng hợp) | F-17, GAP-02 | P1 | Trang chủ Admin = *hàng đợi việc cần xử lý* từ dữ liệu có sẵn (hồ sơ tài chính quá hạn SLA, tài khoản khóa…) — **chỉ** nếu API trả được; nếu không, danh sách điều hướng đơn giản | API |
| P-39 | Hồ sơ tài chính: thuật ngữ nội bộ, chưa ưu tiên theo hạn (24h/48h) | `AdminPayments` | P1 | Sắp xếp/đánh dấu theo `overdue`, nhãn thân thiện nhưng giữ mã kỹ thuật ở chi tiết | Không |
| P-40 | Đổi role/khóa: admin chưa được nhắc "có hiệu lực ở token kế tiếp" | API doc | P2 | Dòng giải thích trong hộp thoại | Không |

## G. Nền tảng thiết kế, trợ năng, responsive

| ID | Vấn đề | Bằng chứng | Mức | Cơ hội | Phụ thuộc |
|---|---|---|---|---|---|
| P-41 | `lang="en"` cho nội dung tiếng Việt | F-18 | **P1** | Sửa ở Phase thực thi; kiểm thử trình đọc màn hình | Không |
| P-42 | Không có token thiết kế; ba hệ style; thương hiệu 3 tên | `03` §1 (ba hệ style, ba tên: Gate-Keep / EventPass / gate-keep-fe) | **P1** | Một hệ token (màu ngữ nghĩa, kích thước, bo góc, bóng, động); một tên thương hiệu — **quyết định của Owner** | Owner (tên) |
| P-43 | Chữ 9–11px (49 chỗ), `outline-none` (18 chỗ), emoji làm icon | F-19, F-20, F-23 | P1 | Tối thiểu 12px (14px cho nội dung chính); focus ring nhìn thấy; bộ icon thống nhất | Không |
| P-44 | Cấu trúc ARIA không đồng đều: Admin Payments tốt, Auth/Landing/Gateway gần như không | F-21 | P1 | Quy tắc: form có `label`/`aria-describedby`, `role=alert/status` cho kết quả, điều hướng có tên | Không |
| P-45 | Responsive chưa đo; tab ngang + thanh cuộn ngang trên mobile | F-24, F-25 | P1 | Bố cục mobile-first cho Customer & Check-in; Organizer/Admin tối ưu desktop nhưng không vỡ trên tablet | Không |
| P-46 | Mẫu "phiên hết hạn" rải rác | F-32 | P1 | Một mẫu: giữ tiến độ → đăng nhập lại → quay lại đúng chỗ; phân biệt 401 / 403 / 404 / 423 / 429 trong ngôn ngữ | Không |
| P-47 | Trạng thái tải/lỗi/trống không thống nhất (chuỗi trần "Đang tải…") | `Home`, `Checkout`, `MyTickets` dùng chuỗi trần "Đang tải…" | P2 | Bộ trạng thái tiêu chuẩn: Skeleton, Empty, Error+Retry, Forbidden, Offline | Không |

## H. Điều kiện tiên quyết kỹ thuật (không thuộc UX nhưng chặn triển khai)

| ID | Vấn đề | Mức | Ghi chú |
|---|---|---|---|
| P-48 | 54 test + 21 cấu hình Playwright gắn DOM/route hiện tại; redesign phá vỡ chúng | P1 | Cần kế hoạch cập nhật test; **không** tuyên bố pass nếu chưa chạy |
| P-49 | Component dùng chung nằm trong `pages/EventManagementPage/` | P2 | Chuyển thành thư viện UI dùng chung ở Phase triển khai |
| P-50 | Bốn tài liệu API/handoff không thống nhất (README API sai; không có Frontend Handoff) | P1 | Cần một nguồn hợp đồng duy nhất cho UX/FE (xem `08` Q-04) |

## I. Những thứ làm tốt cần bảo toàn (không được "thiết kế đẹp" làm mất)

K-01..K-10 ở `03` mục 5.5. Đặc biệt: báo giá do server quyết định; đồng hồ giữ chỗ theo `serverTime`; không coi redirect là thành công; hai lớp kết quả check-in; khóa thiết bị hiện một lần; lý do bắt buộc khi hoàn tiền.

## J. Tóm tắt phân bổ

| Mức | Số mục | Ghi chú |
|---|---|---|
| P0 | 4 (P-01, P-04, P-27, P-31) | Nội dung sai/bịa, chính sách hoàn tiền, thông điệp cổng, chuẩn bị offline |
| P1 | nhiều (đa số) | Điều hướng, mua vé, hủy sự kiện, audit, nền tảng |
| P2 | ít | Chất lượng/tổ chức mã |
| Cần API | P-15, P-21, P-22, P-28, P-38 | Đăng ký ở `05` §F — không sửa backend ở BATCH-13 |
| Cần TL/BA | P-04, P-23, P-31, P-32, P-33, P-37 | Xem câu hỏi ở `08` |
