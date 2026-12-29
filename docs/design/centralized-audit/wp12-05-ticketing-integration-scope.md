# WP12-05 — Phạm vi tích hợp Ticketing (chuẩn bị, chưa triển khai)

Mục đích: chốt phạm vi để checkpoint sau bắt đầu mà không tràn sang module khác. Không có thay đổi mã Ticketing nào thuộc tài liệu này. (Các thay đổi uid/V21 ở Ticketing là của Phase 03.)

## 1. Phạm vi sự kiện (44 sự kiện catalog `source_service=ticketing`)
| Nhóm domain | Số sự kiện | Mã catalog |
|---|---|---|
| CATALOG (event/reservation/ticket/category) | 11 + 7 | AE-EVT-*, AE-RSV-*, AE-TKT-*, AE-CAT-* |
| PAYMENT | 5 | AE-PAY-001..005 (MOCK/FREE only; không bật VNPay) |
| CHECKIN (thiết bị, quản trị) | 9 | AE-DEV-*, AE-ADM-* |
| OFFLINE | 11 | AE-OFF-* |
| REPORTING | 1 | AE-RPT-001 |

`payload-allowlist.json` của audit-service có đủ 57/57 hành động nhưng 51 hành động còn allowlist rỗng. **Không bật phát hành Ticketing với allowlist rỗng**; mỗi hành động cần hợp đồng payload thật trước (cùng nguyên tắc như Identity).

## 2. Tái sử dụng từ WP12-04 (không thiết kế lại)
- Sổ cái nguồn `audit_source_event` + `audit_delivery_state` (V-mới của Ticketing; kiểm tra đánh số từ repo, hiện V21 là cao nhất ở `db/migration` của ticketing-platform — chọn số kế tiếp tại thời điểm làm).
- Recorder hai đường: `recordInTransaction` (MANDATORY) và `recordDurably` (cấm chạy khi đang có giao dịch).
- Relay claim/send/ack theo token, lease, backoff, DB clock.
- Kế thừa lớp hợp đồng (CanonicalJson, EnvelopeVerifier…). Hiện đã **nhân bản** giữa audit-service và identity-service; nếu thêm bản thứ ba cho Ticketing thì nợ kỹ thuật tăng — đề xuất TL quyết định thư viện dùng chung (WP12-09) trước hoặc ngay khi bắt đầu WP12-05.

## 3. Điểm tích hợp theo module (modular monolith)
| Module | Điểm vào hiện có | Ghi chú |
|---|---|---|
| catalog | application service tạo/cập nhật/xuất bản/hủy event, reservation, ticket | SUCCESS trong giao dịch nghiệp vụ |
| payment | tạo/xác nhận/hết hạn/hoàn tiền (MOCK/FREE) | không đụng dữ liệu tài chính được bảo vệ |
| checkin | đăng ký/thu hồi thiết bị (V20/V21: `revoked_by_user_id`), admission, offline sync | actor thiết bị vs. người dùng; dùng `AuthenticatedUser.userId` |
| notification | không có sự kiện catalog trực tiếp | ngoài phạm vi |

Actor ổn định: `AuthenticatedUser.userId(jwt, authentication)` (uid claim → current-authority → không suy từ email) đã có từ Phase 03.

## 4. Rủi ro/kiểm soát thay đổi
- Chỉ thêm: một migration, gói `audit` trong ticketing-platform, và lời gọi recorder trong các service hiện có. Không đổi route, DTO, tên sự kiện Kafka, Docker Compose.
- Lệnh `@Transactional` hiện có của Ticketing phải được rà trước (đã có bài học OSIV/pool-starvation của BATCH-07): ghi DENIED/FAILURE chỉ sau khi giao dịch ngoài đã nhả kết nối.
- Hành động offline/đồng bộ khối lượng lớn: cần quyết định XA-22 (không lấy mẫu im lặng sự kiện bắt buộc).
- Ranh giới BATCH-12B giữ nguyên: bảng lịch sử cũ của Ticketing được giữ, importer dedupe qua `metadata.legacy_source/legacy_id`.

## 5. Kiểm chứng dự kiến
Test sổ cái/migration, nguyên tử SUCCESS, DENIED/FAILURE sau rollback, actor ổn định, relay đồng thời/lease/retry, test bao phủ allowlist (mỗi hành động có hợp đồng thật), hồi quy chỉ module bị ảnh hưởng (không chạy full regression nếu TL không yêu cầu).

## 6. Cần TL quyết định trước khi bắt đầu
1. Thư viện hợp đồng dùng chung hay tiếp tục sao chép (D-?): đề xuất làm trước WP12-05.
2. Danh sách hành động Ticketing ưu tiên trong checkpoint đầu (đề xuất: CHECKIN + PAYMENT mock trước).
3. Quy tắc XA-22 cho offline sync khối lượng lớn.
