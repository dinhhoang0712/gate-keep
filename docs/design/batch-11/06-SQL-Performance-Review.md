# 06 — SQL Performance Review

Bằng chứng: `docs/qa/batch-11/evidence/query-performance.md` (sinh bởi `Batch11QueryPlanIT`, PostgreSQL 16 cô lập; 56.000 vé, 28.000 payment, 40.000 lượt quét, 5.000 quan sát offline; sự kiện nóng 40.000 vé — gấp ~40 lần workload tham chiếu PD-10).

| Lời gọi | Median (ms) |
|---|---|
| `report` | ~270 |
| `analytics(30d, compare)` | ~200 |
| `checkin analytics` | ~210 |
| `payments.csv` 20.000 dòng | ~340 |

| Hạng mục | Kết luận |
|---|---|
| N+1 | Không: mỗi báo cáo là số truy vấn cố định (report 7, analytics 3 hoặc 6 khi compare, check-in 7), không truy vấn theo dòng |
| Nhân bản do join | Vé gộp theo `reservation_id` **trước** khi join `payment_requests` (UNIQUE reservation) → mỗi payment đúng 1 lần. Test: `payments[].count` tổng = số payment; tổng khớp truy vấn đối soát không join |
| Null | `COALESCE(SUM…,0)`; `attendanceRate` null khi mẫu số 0; percentile null khi không có quan sát; `client_checkin_at` NULL → dùng server |
| Chính xác | `BIGINT` số nguyên, cộng trong SQL/Java `long` (không float); `BigDecimal` cho tỷ lệ, 4 chữ số |
| Timezone | `AT TIME ZONE ?` với IANA hợp lệ (đã validate); cửa sổ tính bằng `ZonedDateTime` nên đúng ngày chuyển giờ |
| Rỗng | sự kiện không dữ liệu → toàn 0 / null có ý nghĩa (test) |
| Concurrent | báo cáo chỉ đọc, READ COMMITTED; mỗi response có as-of |
| **Phát hiện** | `count(*) FILTER (WHERE EXISTS (SELECT … FROM offline_observations o WHERE o.checkin_record_id = c.id))` — **3.100 ms** (SubPlan quét `offline_observations` cho từng dòng ACCEPTED, `checkin_record_id` không có index). Thay bằng truy vấn đi từ tập quan sát của sự kiện qua khóa chính `checkin_records`: **5,5 ms**. Giữ nguyên schema |
| Index mới | **Không.** Bằng chứng cho thấy không cần; `idx_checkin_records_event_outcome`, `idx_checkin_records_accepted_entry`, `idx_offline_observations_event`, `idx_tickets_event` đã đủ |
| Điểm theo dõi | `tickets` quét tuần tự theo `event_id` (idx_tickets_event bị bỏ qua vì sự kiện nóng chiếm ~70 % bảng); không vấn đề ở volume này. Nếu sau này có triệu vé/sự kiện, đo lại trước khi thêm index (event_id, source, reservation_id) |
