# Thiết kế: điều chỉnh quota (bổ sung slot) cho loại vé

Trạng thái: **ĐÃ TRIỂN KHAI TRONG MÃ NGUỒN (2026-12-28), CHƯA TRIỂN KHAI LÊN DEV, CHƯA COMMIT.** Test tập trung backend/frontend đã chạy; cần dựng lại ticketing-platform, audit-service và frontend mới có hiệu lực. Đóng khoảng trống W-GAP-04 (batch-13/phase-03/06-gaps-and-open-questions.md). Thay đổi này thêm một route API mới, thuộc hợp đồng dùng chung, nên cần Owner/BA duyệt trước khi viết mã. Không cần migration.

## 1. Hiện trạng (đã đọc mã)
- `/api/event/{eventId}/ticket-types` chỉ có `GET` và `POST`. Giao diện ghi "Sửa hoặc xóa loại vé chưa được hỗ trợ (W-GAP-04)".
- Cơ sở dữ liệu đã có `CHECK (issued_count + reserved_count <= quota)` (V1). Tăng quota không cần đổi schema; giảm quota dưới số đã bán bị chặn cả ở ứng dụng lẫn cơ sở dữ liệu.
- Giữ chỗ khoá dòng loại vé bằng `SELECT ... FOR UPDATE` (`findByTicketTypeIdForUpdate`); lệnh tạo loại vé đi qua `ManagementAccess` và `AuditRefusals.around`.
- Danh sách chờ: job mỗi 30 giây (`ticketing.waitlist.interval-ms`) mời người chờ lâu nhất mà số lượng còn vừa (`WaitlistPromotionJob`, `WaitlistPromotionService`).

## 2. API đề xuất
`PATCH /api/event/{eventId}/ticket-types/{ticketTypeId}/quota`

Request: `{ "quota": 60, "expectedQuota": 40, "reason": "tùy chọn, tối đa 250 ký tự" }`. Response: `TicketTypeResponse` mới.

Quy tắc:
1. `quota >= issued_count + reserved_count` và `quota >= 1`; vi phạm trả 409 kèm mức tối thiểu hiện tại.
2. `expectedQuota` phải bằng quota hiện tại, sai trả 409 `QUOTA_CHANGED` (chống ghi đè do màn hình cũ).
3. Quyền như các lệnh quản lý khác: ORGANIZER sở hữu sự kiện hoặc ADMIN; người khác 403/404.
4. Sự kiện DRAFT hoặc PUBLISHED, chưa kết thúc. CANCELLED hoặc đã kết thúc trả 409.
5. Khoá dòng loại vé trong transaction (cùng thứ bậc khoá như giữ chỗ: A, G/L1, L3) để tăng quota xếp hàng cùng các lượt mua; áp dụng `applyLockTimeout` như D-11 (quá hạn trả 503).
6. Vé gói (`bundleSize > 1`): quota tính theo đơn vị bán, không phải số vé vật lý. Giao diện phải nói rõ.
7. Ghi audit `TICKET_TYPE_QUOTA_CHANGED` (trước, sau, lý do, người sửa). Cần kiểm tra `audit-contract` có phải đăng ký tên hành động không.

## 3. Điều gì xảy ra với người đang chờ
Mã hiện có đã xử lý sẵn, không cần thêm logic mới cho danh sách chờ:
- Chỗ trống mới do tăng quota được coi như chỗ trống từ bất kỳ nguồn nào. Job chạy tối đa 30 giây sau đó và **mời người chờ lâu nhất trước**, mỗi người một giữ chỗ 10 phút kèm email WAITLIST_OFFERED.
- Người chờ cần nhiều vé hơn số còn trống giữ nguyên vị trí; người phía sau vừa số lượng có thể được mời trước (giống hành vi hiện tại).
- Chống chen hàng: khi còn người chờ vừa với số chỗ trống, người mua thường **không** lấy được chỗ đó (`ReserveTicketApplicationService`: "quota vừa trống thuộc về người đang xếp hàng"). Do đó ngay sau khi tăng quota, người mới không thể vượt qua người chờ.
- Nếu người được mời không thanh toán trong 10 phút, giữ chỗ hết hạn, mục chuyển EXPIRED và chỗ được trả lại để mời người kế tiếp.
- Tăng nhiều hơn số người chờ: phần dư mở bán bình thường cho người mua mới.
- Giảm quota (nếu cho phép) không ảnh hưởng người đang giữ hoặc đã mua. Người chờ không được mời thêm vì không có chỗ mới.
- Tùy chọn (không bắt buộc): sau commit có thể kích job ngay để rút độ trễ 30 giây. Đề xuất không làm, để đơn giản.

## 4. Giao diện (`TicketTypesTab.jsx`)
Thêm cột thao tác "Thêm slot". Hộp thoại hiện: đã phát hành, đang giữ, còn lại, số người đang chờ; ô "Thêm bao nhiêu"; xem trước "Quota mới = X"; ô lý do tùy chọn; nút xác nhận. Lỗi 409 hiện đúng trường. Sự kiện CANCELLED ẩn nút. Cập nhật dòng chú thích W-GAP-04.

## 5. Kiểm thử cần có
- Đơn vị: các quy tắc 1-4, vé gói.
- Tích hợp: (a) tăng quota trong khi 60 người mua đồng thời, bất biến vẫn 0; (b) giảm dưới `issued+reserved` bị chặn; (c) tăng quota thì người chờ được mời, người mua mới không chen hàng; (d) `expectedQuota` sai trả 409; (e) RBAC (organizer khác, USER, ADMIN); (f) audit được ghi; (g) sự kiện CANCELLED.
- Giao diện: hộp thoại, tính quota mới, hiển thị lỗi 409.
- Cập nhật `docs/api`, đóng W-GAP-04, thêm vào ma trận kiểm thử BA.

## 6. Quyết định mở (đề xuất mặc định)
| # | Câu hỏi | Đề xuất |
|---|---|---|
| Q1 | Chỉ tăng hay cả giảm? | Cả hai, giảm tối thiểu bằng đã bán; giao diện nhấn mạnh "Thêm slot" |
| Q2 | Trần sức chứa địa điểm? | Chưa có trường sức chứa, chưa áp trần |
| Q3 | Bắt buộc lý do? | Không bắt buộc, có lưu |
| Q4 | Sửa khi sự kiện đang diễn ra? | Cho đến khi sự kiện kết thúc |

## 7. Triển khai và rủi ro
- Route mới nên cần backend rebuild và tạo lại `ticketing-platform` trên Dev; làm **sau kỳ thi 29/12**.
- Việc cần làm ngay không cần mã: tạo thêm một loại vé mới (ví dụ "Standard bổ sung").
- Rủi ro: tranh khoá khi tăng quota trong lúc cao điểm (giảm thiểu bằng khoá thứ bậc chung và lock timeout), nhầm đơn vị vé gói (giảm thiểu bằng nhãn rõ trong giao diện).
