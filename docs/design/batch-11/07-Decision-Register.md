# 07 — Decision Register

| ID | Quyết định / phân loại | Trạng thái | Lý do |
|---|---|---|---|
| B11-D01 | **D-05 (b)**: tách tiền thật / mô phỏng (`revenue{real,simulated,unknown}`), giữ `netRevenueCents` = tổng mọi provider | Triển khai theo khuyến nghị của consolidation; **Technical Lead cần xác nhận** | D-05 mở. Đây là thay đổi cộng thêm, đảo lại bằng cách bỏ field mới; không phá API |
| B11-D02 | `REFUND_REQUIRED` thuộc collected, hiển thị riêng `refundRequiredCents`, không tính refunded | Đã áp dụng | AC-RPT-01-03/04: không viết lại lịch sử thu, nghĩa vụ chưa xác nhận không phải hoàn |
| B11-D03 | Discount = gross − amount theo reservation (sửa lỗi bundle) | Đã áp dụng | giá loại vé bất biến → chính xác |
| B11-D04 | `noShow` chỉ dựa trên vé hiện `ISSUED`; `checkedIn` giữ nghĩa cũ | Đã áp dụng | tránh trừ lẫn tập |
| B11-D05 | Mẫu số tỷ lệ tham dự = vé hiện `ISSUED` (gồm GUEST); tử số = trong đó đã có ≥1 ACCEPTED | Đã áp dụng | BA nêu "totalIssued hiện hợp lệ"; BA không định nghĩa tỷ lệ — **OPTIONAL**, ghi rõ để dashboard hiển thị mẫu số |
| B11-D06 | Offline xác nhận = ACCEPTED được trỏ bởi quan sát; conflict = provisional admit bị server từ chối; không ước lượng tồn đọng thiết bị | Đã áp dụng | yêu cầu Technical Lead + XB-B08-08 |
| B11-D07 | `viewId` tuỳ chọn trong body; thiếu → đếm vào tổng, không khử trùng | Đã áp dụng (V29) | tương thích client hiện tại (`{}`); frontend/mobile chưa gửi viewId — **việc của BATCH-13/client**, không sửa trong B11 |
| B11-D08 | `/views` sự kiện không mở → **404** (trước: 204 im lặng) | Đã áp dụng, **cần TL biết** (đổi hành vi) | AC-RPT-04-02. Client hiện bỏ qua lỗi analytics (FR-RPT-04), không chặn UI |
| B11-D09 | `timeline` ngoài khoảng → 400 (trước: kẹp) | Đã áp dụng, thông báo TL | AC-RPT-03-02 |
| B11-D10 | `analytics.ticketsSold` = vé trả tiền; FREE sang `freeTickets`; collected gồm REFUND_REQUIRED/REFUNDED | Đã áp dụng, thông báo TL | FR-RPT-05 "sold paid tickets"; hoàn tiền không được làm biến mất doanh thu lịch sử |
| B11-D11 | Không thêm index, service, cache, materialized view | Đã áp dụng | bằng chứng 06 |
| B11-D12 | Period comparison (`compare=true`) | **OPTIONAL** (ngoài BA) đã làm vì rẻ, opt-in | yêu cầu TL; không đổi nghiệp vụ |
| B11-D13 | Drill-down JSON phân trang (payments / attendees / scans) | **OPTIONAL — chưa làm** | BA chỉ có CSV; CSV + `payments[]` theo nhóm + `devices[]` đã là drill-down một cấp. Làm khi BATCH-13 chứng minh cần |
| B11-D14 | Dashboard Admin liên sự kiện / tổng hợp tổ chức | **OPTIONAL — chưa làm** | BA không có; ADMIN dùng API theo sự kiện |
| B11-D15 | Khoảng ngày tuỳ ý (`from`/`to`) | **OPTIONAL — chưa làm** | BA cố định 7/30/90 ngày |
| B11-D16 | Báo cáo Coupon / Bundle / Waitlist / Guest / Notification riêng | **OPTIONAL / OUT_OF_SCOPE** | không có FR báo cáo; coupon `redeemedCount`, waitlist list, `GET …/notifications` (B10) đã có; gross/discount đã đúng với coupon + bundle |
| B11-D17 | Giới hạn số dòng CSV | Không thêm trần cứng | bị chặn bởi quota; stream; đo 20.000 dòng ≈ 340 ms |
| B11-D18 | Dataset v10 | **Không tạo** | `Batch11ReportingIT` có dataset kỳ vọng độc lập đủ kiểm chứng; script dry-run/apply/validate dữ liệu demo tiếng Việt cho B13 là OPTIONAL, mở ở danh sách việc còn lại |
| B11-D19 | `/stats` giữ nguyên (không gộp EVENT_* vào nhóm nào) | Giữ | tương thích; nhóm đầy đủ ở `/analytics` (rejected = mọi outcome còn lại) |

## Cần Technical Lead
1. Xác nhận D-05 (b) (B11-D01).
2. Biết các thay đổi hành vi B11-D08/D09/D10 (không có client trong repo phụ thuộc: frontend/mobile gọi `/views` và bỏ qua lỗi; chưa kiểm tra bản Development đang chạy).
3. Migration V29 đi cùng đợt triển khai B09–B10–B11 (không triển khai riêng; additive, không phá dữ liệu).
