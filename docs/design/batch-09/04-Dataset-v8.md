# 04 — Dataset v8.0 (Coupon, Bundle, Waitlist)

Script: `backend/ticketing-platform/scripts/seed-coupon-bundle-waitlist-dataset-v8.mjs` (`dry-run | apply | validate`). Chỉ tạo dữ liệu qua API công khai của stack cô lập `qa-b09-live` (`scripts/qa-b09-live.ps1 -Action up`); từ chối mọi cổng Development và mọi web port < 58000. Không SQL, không email thật, không thanh toán thật (MOCK/FREE; không forceOutcome). Không đụng dataset v5/v6/v7.

Chạy lại an toàn: journal `docs/qa/batch-09/evidence/dataset/seed-journal-v8.json` ghi từng bước; bước xong bị bỏ qua, bước dở được làm tiếp; event/loại vé/coupon còn được tìm theo tên cố định trước khi tạo. Journal của target khác bị từ chối. Mua hàng MOCK bị từ chối ngẫu nhiên (90%) được thử lại bằng reservation mới (đây là kết quả "payment failed" thật).

Nội dung: 3 sự kiện (Đêm nhạc Trịnh Công Sơn – TP.HCM; Hội thảo Chuyển đổi số – Đà Nẵng; Lễ hội Ẩm thực Cố đô – Huế), 8 tài khoản người mua tên Việt (@example.test), 5 loại vé (thường, Gói Gia đình 4 vé còn hàng, Gói Nhóm bạn 6 vé đã hết, vé hội thảo 3 chỗ, vé lễ hội 1 chỗ), 7 coupon (còn hiệu lực, cố định theo loại vé, hết hạn, hết lượt, sai phạm vi, 100% → đơn FREE, vô hiệu hóa), waitlist đủ WAITING / OFFERED / CONVERTED / CANCELLED, và S9: offer để tự hết hạn sau 10 phút (validate chấp nhận OFFERED hoặc EXPIRED). Audit timeline là bản ghi thật do dịch vụ tạo.

Kết quả đã chạy: apply OK, validate PASS (hai lần, `info` giống nhau sau apply lặp). Chưa seed lên Development (TL chưa cho phép).
