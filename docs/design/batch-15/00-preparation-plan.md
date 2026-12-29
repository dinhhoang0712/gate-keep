# BATCH-15 - Kế hoạch chuẩn bị (QA finalization, DevOps, readiness)

Trạng thái: **chuẩn bị** (Technical Advisor đã duyệt chuẩn bị song song, 2026-12-18). Chưa triển khai gì ngoài đọc/lập kế hoạch. Không mở rộng nghiệp vụ, không thêm hạ tầng/framework mới. Không commit, push, deploy Dev ngoài deployment control.

## 1. Đầu vào còn hiệu lực từ B00–B14
| Nguồn | Dùng lại cho |
|---|---|
| BATCH-14 `final-report-vi.md`, `security-findings.md`, `cve-inventory.md`, `evidence/` (MANIFEST) | Nghĩa vụ B14 còn lại, baseline hiệu năng/độ tin cậy |
| `docker/perf`, `scripts/perf` (seed, k6, run.sh, alert-drill, soak) | Hồi quy hiệu năng nhẹ, drill cảnh báo; chạy trên stack cô lập |
| `docker/monitoring` (Prometheus, alerts.yml, dashboard) | Monitoring/alerts, đã kiểm 2 cảnh báo firing/recover |
| `scripts/audit-cutover/backup-*.sh`, `docs/postgres-migration.md` | Nền cho backup/restore verification |
| `docs/operations/dev-deployment.md`, `docker/dev/README.md` | Runbook triển khai Dev (đã có), cần bổ sung rollback/restore |
| `.github/workflows/ci.yml` | CI hiện: unit/slice backend (không có profile `integration-tests`), frontend, compose smoke |
| `ViewRenderingSurfaceIT`, `GuestTicketOwnershipProofTest`, `scripts/perf/sec02-live.mjs` | Guard bảo mật có sẵn |
| Hồi quy B14 (một lần, baseline cuối): unit đều PASS; ticketing IT 624 (đã đóng test đỏ) | Không chạy lại trên cùng baseline |

## 2. Nghĩa vụ B14 chuyển sang B15 (có acceptance criteria)
| Mục | Risk assessment | Acceptance criteria |
|---|---|---|
| REL-01 relay outbox đa replica | Hiện 1 replica: relay giữ ≤ 1 kết nối, đã đo broker down, 0 mất vé. Rủi ro chỉ khi scale ≥ 2 replica (phát trùng/tranh dòng) | Thiết kế claim/lease bằng migration Flyway mới (không sửa migration đã áp); 2 replica: 0 event mất, trùng chỉ ở mức at-least-once đã có idempotency consumer; không giữ quá 1 kết nối pool/relay; IT + drill broker down; Advisor duyệt trước khi triển khai |
| httpcore5 / httpcore5-h2 (CVE-2026-54399/54428, qua AWS SDK) | High theo Trivy, áp dụng thấp (client S3 tới object storage nội bộ, không nhận tải từ ngoài) | Theo dõi bản AWS SDK kéo httpcore5 ≥ 5.4.3; nâng khi không đổi API; Trivy rescan; nếu không có bản: giữ NOT_AFFECTED có lý do và ngày xem lại |
| NOTIF-01 hạn mức mail chặn mail bảo mật | Mail xác minh/đặt lại mật khẩu xếp sau mail vé khi chạm 90/ngày | Mail bảo mật không bị chặn bởi hạn mức vé; test; không đổi hợp đồng API |
| `EventImageService`, `AdminPaymentController` (transaction boundary) | Chưa đo có tranh pool hay không; không thêm `@Transactional` chỉ vì thiếu annotation | Đánh giá theo đường gọi thực tế và đo; chỉ sửa nếu có lý do (pool/nhất quán); IT pool starvation cho offline sync |
| Frontend polish | Lighthouse TBT chưa chứng minh cải thiện; Admin Audit Overview CLS 0,121 và 722 KB; thiếu `robots.txt` | Backlog hoàn thiện frontend, đo lại có kiểm soát nhiễu; không tuyên bố tối ưu toàn diện |
| Kafka partition | Không có bằng chứng nghẽn (drain 7–11 s) | Chỉ đổi khi có số đo nghẽn kèm tiêu chí |
| SEC-23, SEC-32, email xác minh cho tài khoản đăng ký trước | Rủi ro thấp–trung bình, xem security-findings | Quyết định riêng từng mục |

## 3. Work package (đề xuất)
| WP | Nội dung | Phụ thuộc | Chạy được ngay? |
|---|---|---|---|
| WP15-01 | Kiểm kê trạng thái QA B09/B10/B11/B13 (chưa ACCEPTED theo B14 mục 1) và danh sách nghĩa vụ mở | Đọc tài liệu | Có |
| WP15-02 | CI/CD: thêm job chạy `-Pintegration-tests` (Testcontainers) và Trivy/SCA; chạy được trên GitHub runner | Cần chốt thời gian CI, trùng PR CI đã mở | Thiết kế có; sửa workflow chờ duyệt |
| WP15-03 | Docker Compose / môi trường: tính nhất quán `.env.example`, `API_BIND_ADDRESS`, `*_TRUSTED_PROXY_HOST`, pin image theo digest | Contract compose là hợp đồng chung | Rà soát có; đổi cần duyệt |
| WP15-04 | Backup/restore verification: chạy backup → restore vào DB rỗng cô lập → so khớp số dòng/checksum Flyway | `scripts/audit-cutover`, `docs/postgres-migration.md` | Có, trên stack cô lập |
| WP15-05 | Runbook vận hành: triển khai/rollback, sự cố outbox/Kafka down, khóa tài khoản, mất cổng offline | B14 evidence | Có (tài liệu) |
| WP15-06 | Monitoring/alerts: bổ sung kiểm các cảnh báo còn lại (DatabasePoolSaturated, KafkaConsumerLag, NotificationStuck) chuyển firing/recover | Stack cô lập + Prometheus | Có sau khi dựng lại stack (cần Owner cho phép dựng) |
| WP15-07 | Build reproducibility: pin base image, build 2 lần cùng commit so khớp SBOM/dependency tree | WP15-03 | Có (cục bộ) |
| WP15-08 | Demo dataset: tái dùng seed v7/v8 (SEC-32: bỏ mật khẩu hardcode) | Quyết định bundle/coupon của B09 | Chờ quyết định |
| WP15-09 | Xử lý các mục mục 2 (REL-01, NOTIF-01, ...) | Duyệt thiết kế | Thiết kế có |
| WP15-10 | Hồi quy tích hợp cuối trên baseline ổn định (một lần) + báo cáo | Sau WP15-02..09 | Không |
| WP15-11 | Development deployment readiness: checklist V30+, image mới, biến mới, backup trước nâng cấp, rollback | Deployment control | Chuẩn bị checklist; **không deploy** |

## 4. Gate và điều kiện
- Gate vào B15: Advisor xác nhận đóng chính thức B14 (CVE applicability + test IT đỏ đã đóng, chờ xác nhận).
- Không deploy Dev, không commit/push, không nâng major, không đổi contract API/DB/event ngoài migration mới được duyệt.
- Mọi thử nghiệm dùng stack cô lập, MOCK/FREE, email CAPTURE, dọn sạch tài nguyên sau mỗi lần chạy.
- Không chạy lại full regression trên cùng baseline chỉ để lặp evidence.

## 5. Việc làm tiếp theo ngay (không bị chặn)
WP15-01 (kiểm kê), WP15-05 (runbook), WP15-11 (checklist), thiết kế REL-01 và rà soát WP15-03/02 bằng đọc tài liệu. Phần cần dựng stack (WP15-04/06) chờ cho phép dựng stack.
