# 07 — Hợp đồng API, validate và lỗi

Giữ `ErrorResponse{status,error,message}` (D-10 hoãn). Không thêm route mới. Mọi mở rộng là **additive** và được ghi vào `docs/ba/27-Contract-Delta.md` khi triển khai.

## 1. Phân trang (D-01)
`GET /api/event` (công khai) và `GET /api/manage/events`:
- Không có `page` lẫn `size` → **mảng legacy** (công khai tối đa 100).
- Có một trong hai → `{content,page,size,totalElements,totalPages,first,last}`; `page` mặc định 0, `size` mặc định 20, tối đa 100 (kẹp). `page<0`, `size<=0`, giá trị không phải số → 400.
- Lọc, tìm kiếm, `category`, quyền sở hữu, sắp xếp chạy **trước** phân trang; truy vấn `count` dùng cùng predicate. Công khai `startsAt ASC, id ASC`; quản lý `startsAt DESC, id DESC`.
- `first`/`last` là bổ sung của TL (BA chỉ có 5 trường).

## 2. Bảng mã lỗi
| Mã | Khi nào |
|---|---|
| 400 | Input sai: JSON hỏng, enum/category sai, `page`/`size` sai, ngày/lịch bán sai, vượt giới hạn PD-18, thiếu `priceCents`, thiếu `reason` |
| 401 | Không token |
| 403 | Vai trò hiện hành không đủ (kể cả bị thu quyền, LOCKED), email chưa xác minh khi cần |
| 404 | Không tồn tại hoặc ngoài phạm vi (non-owner Organizer; DRAFT/CANCELLED cho khách) |
| 409 | Xung đột vòng đời/nghiệp vụ (event CANCELLED/hết hạn, đổi ngày sau cam kết, publish event đã hủy) |
| 413 | Upload quá lớn |
| 503 | Current Authority không khả dụng (đóng an toàn) |

Thêm `InvalidEventInputException` (400) cho các điểm ném validate của event/loại vé; **giữ** `InvalidEventChangeException` (409). `CouponApplicationService`/`InviteGuestsApplicationService` vẫn dùng 409 (F03-24 không đổi trong BATCH-03; TC-REG-07). Thêm handler cho `HttpMessageNotReadable` và `MethodArgumentTypeMismatch` (400).

## 3. Giới hạn và validate (PD-18, D-13)
`name` ≤160, `venue` ≤200, `description` ≤4000, `reason` 1..500 — đếm theo **code point**; chỉ áp cho giá trị thực sự đổi (dữ liệu cũ dài hơn vẫn đọc được). Loại vé: `name` ≤120 (code point, không rỗng sau trim), `priceCents` bắt buộc (`@NotNull`, kiểu `Long`; 0 hợp lệ, âm 400), `quota>=1`, `maxEntries` 1..50, `bundleSize` 1..20 và ≤ `quota`, `validUntil>validFrom`; bỏ `Math.max` clamp âm thầm. Lịch bán: cả hai mốc hoặc không mốc; `close>open`; `close<=endsAt`; `clearSalesSchedule=true` xóa lịch. `category` ∈ {MUSIC,SPORTS,SEMINAR,ARTS,COMMUNITY,OTHER}, mặc định OTHER, phân biệt hoa-thường (chữ thường → 400).

## 4. Hủy và response
Request hủy có `reason`; response bổ sung `cancelledAt`, `cancelReason`; **không** trả `cancelledBy`, `organizerId`, email.

## 5. Banner (D-09, U-08)
Chấp nhận: HTTPS hợp lệ; `/api/event-images/{uuid}`; `http://localhost`/loopback **chỉ khi** `ticketing.catalog.banner.allow-local-http=true` (mặc định `false`). Từ chối `data:`, `file:`, `ftp:`, `javascript:`, `//host`, chuỗi >500, HTTP khác. Không tải URL phía server. Banner cũ không an toàn: response trả `null`, DB giữ nguyên; Web render an toàn. Upload giữ nguyên bảo vệ hiện có (ImageIO, JPEG/PNG, ≤5 MiB, ≤20M px, `nosniff`).

## 6. Tiền (D-11)
`priceCents` = VND×100, số nguyên. Web nhập VND nguyên. Không bắt buộc chia hết cho 100 ở API. `Math.multiplyExact` cho mọi phép nhân; giới hạn kỹ thuật L1: `price×10 ≤ 2^53−1` (an toàn JS/JSON). Bất biến `price×quota` đã **rút**. Giới hạn VNPay → BATCH-05; F03-23 → BATCH-04. Hiển thị: Admin Payments `paymentUtils.js:3` chia 100, nhất quán.

## 7. Phân quyền
Giữ email-based ownership (U-09: Identity không có luồng đổi email). So khớp owner qua `lower(organizer_id)`. Route ghi đã được `CurrentAuthorityFilter` bao phủ; drift route kiểm bằng TC-AUTH-05.
