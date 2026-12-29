# Kiểm tra bản clone sạch (Fresh Clone + Docker Compose + Demo Dataset)

Mục tiêu: người chỉ có Git và Docker Desktop lấy code, tạo `.env`, chạy `docker compose up -d --build` và có Gate-Keep đầy đủ, với dữ liệu demo, không phụ thuộc vào bản snapshot, image, volume, file bí mật hay đường dẫn tuyệt đối nào của máy khác.

Ngày kiểm tra: 2026-12-18, Docker Compose 5.0.2, Windows 11, Docker Desktop. Bằng chứng: [../qa/batch-15/evidence/fresh-clone/](../qa/batch-15/evidence/fresh-clone/).

## Cách kiểm tra (để làm lại)

1. Chép **đúng những file Git thấy** sang thư mục trống: `git ls-files -co --exclude-standard -z | tar --null -T - -cf - | tar -xf - -C <thư-mục>` (không có `.env`, không có `.git`, không có file bí mật hay thư mục build).
2. `bash scripts/init-env.sh` (hoặc `.\scripts\init-env.ps1`) trong thư mục đó.
3. Máy đã có stack khác (ví dụ Development) thì **không** được dùng tên container, tag image và cổng mặc định. Dùng một file overlay chỉ để kiểm tra, đặt tên project riêng (`-p eh-fc`), `container_name` mới, tag image `:fc`, cổng khác và `CORS_ALLOWED_ORIGINS`, `FRONTEND_BASE_URL`, `VITE_*` trỏ đúng cổng mới. Tag `:local` mặc định sẽ bị build ghi đè nếu không đổi.
4. `docker compose -p <tên> -f docker-compose.yml -f <overlay> up -d --build`.
5. Kiểm tra bên dưới; sau đó `down -v` **chỉ project kiểm tra**, xóa image `:fc` và thư mục tạm. Không `prune`.

## Kết quả

| Kiểm tra | Kết quả |
|---|---|
| `docker compose --env-file .env.example config --quiet` | PASS |
| Build từ nguồn sạch, không có image ứng dụng dựng sẵn | PASS: 6 phút 46 giây (bộ nhớ đệm lớp của Docker dùng chung trên máy, không dùng image/volume của stack khác) |
| Provisioning tự động: PostgreSQL (role, database), Kafka (topic, ACL), object storage (bucket, chính sách, tài khoản) | PASS: ba job `*-provision` và `kafka-security-init` ở `Exited (0)` |
| Flyway của ba service | PASS: các service `healthy`, không dòng log `ERROR` ở identity, ticketing, audit |
| Mọi dịch vụ `healthy` | PASS ([compose-ps.txt](../qa/batch-15/evidence/fresh-clone/compose-ps.txt)) |
| `demo-seed` lần đầu | **FAIL lần chạy đầu, đã sửa**: xem "Lỗi tìm thấy" |
| `demo-seed` sau sửa lỗi (nạp 15 tổ chức, 12 người mua, 57 sự kiện, 4 kịch bản) | PASS, khoảng 15 phút ([seed-run-log.txt](../qa/batch-15/evidence/fresh-clone/seed-run-log.txt)) |
| `validate` | PASS: bất biến bằng 0 (oversell, trùng thanh toán, thanh toán xong không có vé, tài khoản demo chưa xác minh); 60 sự kiện, 12 đã kết thúc, 6 hủy, 12 nháp, 1 mã giảm giá, 3 mục danh sách chờ, 2 bản ghi soát vé gồm 1 `DUPLICATE` |
| Đăng nhập ADMIN, ORGANIZER, USER | PASS |
| Trang `/`, `/events`, `/login`, `/policies/tickets`, `/healthz` | HTTP 200 |
| Ảnh bìa | PASS: `/api/event-images/...` trả `image/jpeg` |
| Vé và QR | PASS: người mua demo có vé `ISSUED` kèm `qrPayload`; soát vé trực tuyến `ACCEPTED`, quét lần hai `DUPLICATE` |
| Audit tập trung | PASS: `reconciliation/status` cho thấy sổ nguồn = kho trung tâm (identity 96=96, ticketing 422=422); các sự kiện đăng nhập, đặt chỗ, thanh toán, phát hành vé, chuyển nhượng, soát vé có trong `GET /api/admin/audit/events` |
| Thông báo | **Một phần**: hàng đợi và vòng đời ghi nhận đúng nhưng thư không giao được: xem "Giới hạn" |
| Khởi động lại (`restart` các service) rồi `up -d` | PASS: job demo chạy lại, báo `0 newly created`, `validate` PASS, số dòng không đổi |
| Tạo lại container (`up -d --force-recreate` bốn service) | PASS: số dòng không đổi (sự kiện 60, thanh toán 14, soát vé 2, mã giảm giá 1), vé và QR cũ vẫn hợp lệ (khóa ký nằm ở volume), ảnh vẫn trả 200 |
| `init-env.ps1` (PowerShell 5.1) | PASS: tạo `.env`, khóa 32 byte, chạy lần hai không ghi đè |
| Không đụng Development | PASS: không dùng tên, tag, cổng, volume hay network của Development |

Số vé tăng từ 23 lên 24 sau khi kiểm tra bắt đầu: là một vé `RESERVED` cho người trong danh sách chờ do tác vụ nền `WaitlistPromotionJob` cấp khi chỗ giữ của kịch bản S2 hết hạn, không phải do job nạp dữ liệu.

## Lỗi tìm thấy khi kiểm tra và đã sửa

1. **Job nạp bị chặn bởi giới hạn auth mặc định** (5 yêu cầu mỗi phút mỗi IP): thất bại ngay ở lần đăng ký đầu. Sửa: job chờ khi gặp `429` (tối đa 25 phút cho một yêu cầu) thay vì nới giới hạn bảo mật. Hệ quả: lần nạp đầu mất khoảng 15 phút.
2. **Lần chạy lỗi giữa chừng bị coi là "dữ liệu lạ"**: lần thử lại từ chối nạp vì đã có người dùng. Sửa: ghi manifest trước khi tạo tài khoản đầu tiên, nên lần chạy bị ngắt được tiếp tục.
3. **Kịch bản chuyển vé và soát vé chạy ngay sau thanh toán** gặp `409 NOT_ISSUED` vì vé phát hành bất đồng bộ (Kafka). Sửa: chờ vé `ISSUED` có QR; trạng thái ghi sau từng bước nên chạy lại không mua trùng.
4. **Chưa có bucket và tài khoản object storage trên stack mới**: tải ảnh trả 503. Sửa: dịch vụ `object-storage-provision` (idempotent), `ticketing-platform` chờ nó.
5. `scripts/demo/seed.sh` trên Git Bash bị đổi đường dẫn `/demo/...` thành đường dẫn Windows. Sửa: `MSYS_NO_PATHCONV=1`.

## Vòng 2: dữ liệu hoàn chỉnh và thử soát vé điện thoại (2026-12-18)

Sau yêu cầu bàn giao "chạy compose là dùng được hết, có hướng dẫn thử soát vé trên điện thoại", bổ sung và kiểm chứng lại trên một bản clone sạch khác (project `eh-fc`, bản sao `git ls-files -co`, mặc định `VITE_*=/` của SESSION-MOBILE, không ghi đè `VITE`/`CORS`). Bằng chứng: [evidence/fresh-clone-v2/](../qa/batch-15/evidence/fresh-clone-v2/).

| Thay đổi | Kiểm chứng |
|---|---|
| Dịch vụ `mailpit` (`axllent/mailpit:v1.21.8`, UI `127.0.0.1:8025`), `MAIL_HOST=mailpit` trong `.env.example`: thư không còn `FAILED (SMTP_AUTH)` | PASS: 55 thư vào hộp thư sau khi nạp dữ liệu; 27 xác minh + 61 vé `SENT`, 0 `FAILED` |
| Job `offline-key-init`: tự tạo khóa ký gói offline trong volume khóa (idempotent) và `.env.example` bật đường dẫn | PASS: `bundle-key.pem` được tạo; `/offline/lease` 200; `/offline/bundle` 200, JWS RS256, `kid=local-bundle-1` |
| Kịch bản S5 "Demo - Soát vé thử trên điện thoại (hôm nay)": 12 vé `ISSUED` cho `khach.hang01…06`; mua lại khi cổng MOCK từ chối (cổng này từ chối ngẫu nhiên ~10%), top-up idempotent | PASS: `validate` 12/12 `ISSUED`; phát hiện nhờ lần chạy đầu chỉ có 10/12 do thanh toán bị từ chối |
| `mobile-up.ps1`/`mobile-down.ps1`: thêm `-ComposeArgs`, `-FrontendContainer`... để dùng với stack đổi tên; kiểm tra tự động dùng `--resolve` khi không bật `-Lan` | PASS: cổng HTTPS (loopback) 26/26 kiểm tra |
| `mobile-prepare.mjs`: kiểm tra thư viện QR trước khi tạo dữ liệu | PASS: bản clone chưa `npm ci` dừng sớm, không tạo gì; sau `npm ci`: `apply`, `sheet`, `validate` 15/15 |
| "Điện thoại ảo" qua cổng HTTPS (khóa thiết bị thật của `mobile-prepare`) | PASS: `ACCEPTED` → `DUPLICATE`; `WRONG_EVENT`; `TICKET_VOIDED`; QR giả bị HTTP 400; authority `ACTIVE` |
| Tạo lại 5 container (`--force-recreate`) rồi `up -d` (job demo chạy lại) | PASS: số dòng giữ nguyên (63 sự kiện, 348 vé, 22 thanh toán, 16 soát vé, 365 thông báo) |
| `mobile-down.ps1` | PASS: cổng HTTPS đóng, `frontend` chỉ còn 5173 |

Phát hiện: `mobile-prepare apply` tạo 302 vé khách mời nên 302 thông báo; hạn mức mặc định 90 thư/ngày giữ phần lớn ở `PENDING` (271 dòng). Đã ghi trong hướng dẫn. Hộp thư Mailpit nằm trong bộ nhớ: tạo lại container `mailpit` làm mất nội dung hộp thư (bảng `notification_deliveries` vẫn giữ trạng thái).

**Chưa kiểm chứng trên phần cứng:** cài CA, camera, quét QR bằng điện thoại thật, soát vé offline thật (ngắt Wi-Fi và dữ liệu). Phần này chỉ có bằng chứng thật ở iPhone Safari (tab) của SESSION-MOBILE; xem [mobile-checkin-testing.md](../mobile-checkin-testing.md).

## Giới hạn

- **Thư chỉ vào hộp thư demo Mailpit.** Muốn gửi sang hộp thư khác, đổi `MAIL_HOST` (chế độ `CAPTURE` chỉ chấp nhận máy chủ thử); gửi thật cần `MAIL_MODE=SMTP` và được cho phép.
- **Mật khẩu ADMIN demo là cố định** `Admin@12345` (Flyway `db/dev-seed`); `SEED_ADMIN_PASSWORD` trong `.env` không đổi được nó. Không dùng ở môi trường dùng chung.
- Kịch bản **offline sync, đối soát, báo cáo** chưa nằm trong bộ nạp; offline sync đã được kiểm thử riêng trên stack cô lập ở BATCH-14 (`docs/qa/batch-14/evidence/offline-s4`).
- Phạm vi: chưa kiểm tra trên máy Docker Desktop khác; kiểm tra ở Windows 11 với Git Bash.
