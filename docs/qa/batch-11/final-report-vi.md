# BATCH-11 — Reporting & Analytics Backend: báo cáo cuối

**Trạng thái bàn giao: READY_FOR_INTEGRATED_BACKEND_ACCEPTANCE_REVIEW** — với các điều kiện ở mục 5. Chưa commit/stage/push/tag/deploy; Development không bị đụng tới.

## 1. Kết quả
BA chỉ có 5 yêu cầu báo cáo (FR-RPT-01..05). Hạ tầng đã có từ B05–B08; batch này **kiểm chứng, sửa lỗi số liệu và bổ sung phần còn thiếu**, không viết lại phần đúng, không thêm service/công nghệ/index.

**Lỗi số liệu đã sửa:** giảm giá coupon sai khi mua bundle; `noShow` trừ lẫn hai tập vé; `REFUND_REQUIRED` không hiện ra và không nằm trong tiền đã thu; analytics làm mất doanh thu lịch sử khi hoàn tiền và đếm vé FREE là vé trả tiền; lượt xem không khử trùng theo `viewId` và vẫn tăng cho sự kiện nháp/đã kết thúc; CSV formula lọt qua khoảng trắng đầu; timeline kẹp tham số thay vì trả 400.

**Bổ sung (đều cộng thêm vào API):** tách tiền thật / mô phỏng (D-05 b), gross–discount–collected–refunded–net có bất biến kiểm được; `payments[]` theo provider × môi trường × trạng thái; analytics có views/ngày, refunded/ngày, net, `asOf`, so sánh kỳ trước (`compare=true`); `GET /api/checkin/events/{id}/analytics` (lượt quét, vé duy nhất, online/offline xác nhận, duplicate/rejected, thiết bị, conflict & latency offline, tỷ lệ tham dự với mẫu số nêu rõ, `deviceBacklogObservable=false`). Migration mới duy nhất: **V29** `event_view_log`.

**Hiệu năng:** đo ở khối lượng ~40× workload tham chiếu: mỗi báo cáo ≤ ~340 ms. Phát hiện và loại bỏ một truy vấn 3,1 s (EXISTS theo từng dòng) → 5,5 ms. Không thêm index.

## 2. Bằng chứng
32 test mục tiêu PASS (`Batch11ReportingIT` 13 test với dataset kỳ vọng tính tay + truy vấn đối soát độc lập; `Batch11QueryPlanIT`; `CsvWriterTest`; hai lớp security test; `LifecycleIT#theOrganizerReport…` chạy riêng và PASS). Tài liệu: `docs/design/batch-11/` (7 tài liệu + README), `docs/qa/batch-11/` (findings, test results, evidence manifest, expected metrics, query-performance). API chung `docs/api/ticketing-platform.md` đã cập nhật, chỉ đụng các mục báo cáo/analytics/check-in analytics.

## 3. Chưa làm / không tuyên bố
- **Không chạy** regression đầy đủ, `Wp1205AuditIT`, frontend/mobile, `docker compose config`. Lệnh `verify` của AGENTS.md **chưa chạy xong**: `spring-boot:repackage` không đổi tên được file jar trong `target` (nguyên nhân chưa điều tra); test chạy bằng goal `test`. Cần chạy lại ở cổng tích hợp chung.
- Không thể kiểm thử refund VNPay thật (giữ tắt); dữ liệu hoàn tiền là dòng giả lập trong DB test cô lập.
- OPTIONAL chưa làm: drill-down JSON phân trang, dashboard admin liên sự kiện, khoảng ngày tuỳ ý, báo cáo riêng coupon/bundle/waitlist/guest/notification (BA không yêu cầu), **Dataset v10** (dataset kỳ vọng nằm trong test; script dữ liệu demo cho B13 là OPTIONAL).
- Frontend/mobile chưa gửi `viewId` (ngoài phạm vi; việc của BATCH-13) — hiện lượt xem của client cũ vẫn tính vào tổng nhưng chưa khử trùng được và chưa vào series ngày.

## 4. Cần Technical Lead
1. **Xác nhận D-05 (b)** (tiền mô phỏng tách riêng) — đã triển khai theo khuyến nghị, đảo lại dễ.
2. Biết 3 thay đổi hành vi: `/views` → 404 cho sự kiện không mở (frontend và mobile đều nuốt lỗi nên không ảnh hưởng UI); `timeline` ngoài 1..1440 → 400; `analytics.ticketsSold` chỉ còn vé trả tiền, `collected/net` gồm REFUND_REQUIRED.
3. V29 triển khai cùng đợt B09–B10–B11 (additive, không phá dữ liệu; V27/V28 của B10 không đổi).

## 5. Bước tiếp theo
Cổng full integrated regression chung B09+B10+B11 (gồm `verify` theo AGENTS.md, `Wp1205AuditIT`), rồi triển khai Development một đợt. Cho BATCH-13: dùng `report`, `analytics?compare=true`, `checkin/analytics`; hiển thị nhãn tiền mô phỏng, `asOf`, mẫu số tỷ lệ tham dự và ghi chú quan sát offline chưa đồng bộ không thể biết (xem `05-API-Specification.md`).
