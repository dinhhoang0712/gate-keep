# BATCH-14 — Kế hoạch load test

## Môi trường
- Stack cô lập, project `eh-b14` (`docker/perf/compose.perf.yml`): cổng, volume, network riêng; **không bao giờ** chạy tải trên Development.
- Dịch vụ chạy dài ghim CPU 0–3 (4 vCPU theo NFR-11), k6 ghim CPU 4–7. Máy: 16 luồng, 16 GB RAM, Docker cấp 7,6 GB; giới hạn RAM mỗi container như `docker-compose.yml` (PostgreSQL 768 MB).
- Rate limit được nới trong stack này (một máy sinh tải = một IP). Hành vi rate limit được kiểm bằng test riêng.
- MOCK payment; email CAPTURE (không có máy chủ nhận, nên không thư nào rời máy).

## Ngưỡng đạt
Lấy từ BA **NFR-11 / PD-10** (mục tiêu đồ án, không phải cam kết production): 60 tác vụ đồng thời; 10 sự kiện × 100 vé; p95 ≤ 2 s cho từng workload; 5xx ≤ 1 %; 0 vi phạm bất biến; 3 lần chạy sau warm-up 30 s.

## Dữ liệu
`scripts/perf/seed.mjs` (chỉ qua API công khai): 200 người mua, 200 sự kiện duyệt; mỗi vòng thêm 10 loại vé bán × 100, 1.000 vé đã phát để soát, 5 thiết bị và 1 thiết bị đã thu hồi. Dữ liệu tích lũy qua các vòng.

## Kịch bản
| Kịch bản | Script | Nội dung |
|---|---|---|
| S1 duyệt sự kiện | `k6/discovery.js` | 60 VU, 1 phút: danh sách, tìm/lọc, chi tiết, loại vé, vé của tôi |
| S2 tranh mua | `k6/reserve.js` | 1.600 lượt đặt cho 1.000 chỗ; MOCK thành công, ép lỗi ~10 %, hủy ~10 %, gửi lại payment |
| S3 soát vé | `k6/checkin.js` | 1.000 vé, mỗi vé quét bởi 2 cổng gần như cùng lúc; replay, chữ ký sai, thiết bị bị thu hồi |
| Bất biến | `verify.sql` | không bán vượt, bộ đếm khớp, không vào quá lượt, một payment/đơn, payment xong phải có vé, không trùng idempotency key |

## Chạy
```bash
sh docker/perf/new-perf-env.sh /ngoài/repo/perf.env
C="docker compose -p eh-b14 --env-file /ngoài/repo/perf.env -f docker-compose.yml -f docker/perf/compose.perf.yml"
$C up -d --build --wait
node scripts/perf/seed.mjs base /ngoài/repo/work/base.json
bash scripts/perf/run.sh /ngoài/repo/work <nhãn>
$C down -v   # chỉ xóa volume của eh-b14
```

## Chưa chạy
S4 đồng bộ offline tải lớn, S5 tải hỗn hợp, S6 stress/soak (xem báo cáo cuối).
