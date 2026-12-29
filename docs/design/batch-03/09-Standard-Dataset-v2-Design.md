# 09 — Standard Dataset v2.0 (Ticketing): thiết kế và đặc tả roster

Trạng thái: **chỉ là đặc tả**. Chưa seed, chưa áp migration, chưa chạm DB chính. Mở rộng Standard Dataset BATCH-02 (120 tài khoản managed giữ nguyên: không đặt lại mật khẩu, không đổi vai trò). Đây là dữ liệu phát triển/trình diễn, không phải lịch sử giao dịch thương mại.

## 1. Chính sách cơ sở dữ liệu
DB chính `identity_service` và `ticketing_platform` là DB chạy ứng dụng. Truy vấn preflight chỉ-đọc chạy trực tiếp trên DB chính trong `BEGIN READ ONLY`. DB cô lập chỉ dùng cho: diễn tập migration, dữ liệu cũ không hợp lệ, chèn lỗi, kiểm thử rollback/đồng thời phá hủy, vi phạm ràng buộc. Lưu ý quá trình: trước khi chỉ thị này đến, WP03-00 đã tạo hai bản sao (`bt03_preflight_20261210`, `bt03_guard_20261210`) để diễn tập migration và guard-and-fail; **cả hai đã được xóa** và không còn bản sao nào. Bản sao mới chỉ được tạo lại khi cần diễn tập migration thật hoặc kiểm thử phá hủy.

## 2. Hiện trạng DB chính (đọc chỉ-đọc)
- Identity: 120 người dùng (108 ACTIVE, 12 LOCKED); 21 tài khoản có vai ORGANIZER (trong đó 3 ADMIN+ORGANIZER; 1 LOCKED; 3 chưa xác minh email).
- Ticketing: 3 event PUBLISHED (đều bắt đầu tháng 01/2027, còn hiệu lực), 6 loại vé (giá 500.000/1.200.000 VND, quota 100), 29 vé (12 ISSUED, 17 CANCELLED), 10 payment MOCK (8 COMPLETED, 2 FAILED), 0 ảnh, 0 coupon, 0 waitlist.
- Dữ liệu hiện có **hợp lệ về lược đồ** nhưng **lệch ngữ nghĩa**: sự kiện "Techconnect Summit 2027" gắn category SPORTS; "Giải chạy Peak Sports 2027" gắn SEMINAR; cả ba do `nga.do@hanoilive.local` sở hữu. Không có banner.

## 3. Bảo toàn và quyết định cần TL
| Bản ghi | Đề xuất | Ghi chú |
|---|---|---|
| 3 event, 6 loại vé, 29 vé, 10 payment | **Giữ nguyên**, không xóa, không đổi giá/quota/ngày | Ngày bị khóa vì đã có vé |
| Category của 2 event lệch | Đề xuất sửa `category` qua API PATCH (SPORTS→SEMINAR cho "Techconnect Summit 2027"; SEMINAR→SPORTS cho "Giải chạy Peak Sports 2027"); **chờ TL duyệt** (D-16). Nếu không duyệt, phân bố category thực tế lệch 1 ở SPORTS/SEMINAR | Không đổi tên/ngày/chủ sở hữu |
| 1 loại vé bổ sung cho mỗi event hiện có | Thêm bằng API (additive) | để đạt ~180 |

## 4. Mục tiêu và phân bổ (đã kiểm bằng validator)
60 event = 3 hiện có + **57 mới**; ≈180 loại vé = 6 hiện có + 3 bổ sung + **171 mới** (3 loại/event mới).

| Lifecycle \ Category | MUSIC | SPORTS | SEMINAR | ARTS | COMMUNITY | OTHER | Tổng |
|---|---|---|---|---|---|---|---|
| PUBLISHED còn hiệu lực | 8 | 5 | 6 | 4 | 5 | 2 | 30 |
| DRAFT | 3 | 2 | 3 | 2 | 2 | 0 | 12 |
| Đã kết thúc | 3 | 2 | 2 | 1 | 3 | 1 | 12 |
| CANCELLED | 1 | 1 | 1 | 1 | 0 | 2 | 6 |
| **Tổng** | 15 | 10 | 12 | 8 | 10 | 5 | **60** |

(PUBLISHED còn hiệu lực đã gồm 3 event hiện có: MUSIC 1, SEMINAR 1, SPORTS 1 sau điều chỉnh category.)

Chủ sở hữu: 15 tài khoản ORGANIZER **ACTIVE và đã xác minh** thuộc 6 tổ chức fictional (Hà Nội Live, TechConnect, Peak Sports, Sài Gòn Arts, Green Stage, Central Culture); 2 event do `nam.vo@reliableticket.local` (ADMIN+ORGANIZER) sở hữu để kiểm TC-OWN-02. Tài khoản LOCKED/chưa xác minh **không** làm chủ event (dành cho kịch bản âm tính).

## 5. Đặc tả roster
`docs/design/batch-03/standard-dataset-v2/ticketing-roster.json`. Mỗi event: `seedKey` (SD2-EVT-001..057), tên và mô tả tiếng Việt cụ thể, địa điểm hư cấu theo thành phố thật, `organizerEmail`, `startsAt/endsAt` (+07:00), lịch bán (`NONE/OPEN/CLOSING_SOON/UPCOMING/PLANNED/CLOSED`), `bannerAsset`, `createMode` (`API` hoặc `SQL_HISTORICAL`), `cancelReason` (event CANCELLED) và 3 loại vé (`priceVnd`, `priceCents` = VND×100, `quota`, `maxEntries`, `bundleSize`, cửa sổ hiệu lực bằng cửa sổ event). Giá từ 0 (cộng đồng) đến vài triệu VND; quota từ vài chục đến hàng nghìn; có combo 2/4/5 và vé nhiều ngày (`maxEntries=3`). Ngày neo cố định `2026-12-10` (anchor); sự kiện đã kết thúc nằm trong 06–11/2026, còn hiệu lực từ 01–08/2027; làm mới neo là một phiên bản seed mới, không phải sửa bản này.

## 6. Cách tạo dữ liệu (sau khi được ủy quyền và migration đã duyệt)
| Loại | Cách |
|---|---|
| Event DRAFT/PUBLISHED còn hiệu lực, loại vé, banner | **Qua API ứng dụng** bằng tài khoản chủ sở hữu (mật khẩu từ `SEED_<GROUP>_PASSWORD` trong môi trường/.env, không ghi ra), `POST /api/event`, `POST …/ticket-types`, `POST /api/manage/event-images`, `PATCH` publish |
| Event CANCELLED | Tạo qua API rồi hủy qua `PATCH` với `cancelReason` (cần WP03-03) — metadata thật |
| Event đã kết thúc | **Seed có kiểm soát (SQL)** vì API từ chối `startsAt` quá khứ (AC-EVT-01-02); chỉ insert `events` + `ticket_types`, counters = 0, **không** tạo vé/payment |
| Vé, payment, hoàn tiền, coupon, waitlist, check-in | **Không seed ở BATCH-03.** Không tạo payment COMPLETED/REFUNDED để có thống kê đẹp; các batch tương ứng mở rộng cùng dataset |

Ranh giới: event "đã kết thúc" là PUBLISHED có `endsAt<=now` (không dùng COMPLETED vì không có luồng sinh ra nó).

## 7. Idempotency, chế độ, bằng chứng
Script dự kiến `backend/ticketing-platform/scripts/seed-standard-ticketing-dataset.ps1` (theo mẫu `seed-standard-dataset.ps1` của BATCH-02) với `-Mode dry-run | validate | apply`:
- **dry-run**: chỉ đọc roster, kiểm tra hợp lệ (validator), không truy cập DB/API.
- **validate**: truy vấn chỉ-đọc so DB với roster, xuất manifest sạch (`output/standard-dataset/ticketing-manifest.json`: seedKey → eventId, đếm theo category/lifecycle, bất biến), không lộ mật khẩu/token.
- **apply**: chỉ tạo bản ghi **thiếu**. Khóa tự nhiên = (`organizerEmail`, tên event); loại vé = (event, tên). Chạy lại không tạo trùng, không sửa bản ghi hiện có (ngoại trừ category của 2 event nếu được duyệt D-16), không đụng bản ghi giữ nguyên. Dừng nếu phát hiện lệch (ví dụ tên trùng khác chủ).
Bất biến kiểm khi validate: `issued+reserved<=quota`, `ends>starts`, cửa sổ bán hợp lệ, owner tồn tại và ACTIVE trong Identity, mọi banner là `/api/event-images/{uuid}` hợp lệ, 0 vé/payment mới do seed.

Ảnh: 12 PNG (2 mỗi category, 1200×630, <200 KiB) sinh xác định bằng script cục bộ, không tải từ ngoài; tải lên qua API bởi chủ sở hữu. Tài sản gốc lưu cùng script seed.

## 8. Nghiệm thu dataset (sau triển khai)
Kiểm 60/≈180 và phân bố; quan sát Web (Home phân trang theo category, Manage theo chủ, detail 404 cho DRAFT/CANCELLED/ended); không đổi bản ghi giữ nguyên (so checksum trước/sau); báo cáo bằng chứng sạch.
