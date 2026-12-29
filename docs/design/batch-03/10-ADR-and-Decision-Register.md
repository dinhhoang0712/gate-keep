# 10 — ADR và sổ quyết định (BATCH-03)

Nguồn: quyết định của Technical Lead (ChatGPT). Trạng thái "Mở" là việc còn cần TL.

## D-01..D-15 (đã duyệt)
| ID | Quyết định | Trạng thái |
|---|---|---|
| D-01 | Phân trang tương thích: mảng legacy khi không có `page`/`size`; trang `{content,page,size,totalElements,totalPages,first,last}` khi có; `count` cùng predicate | Duyệt |
| D-02 | Event là khóa tổng hợp; giao thức Event-first (04). NKU cho mutator, SHARE cho thao tác phụ thuộc | Duyệt có điều kiện (U-06) |
| D-03 | Cam kết lịch sử = `EXISTS(tickets)` mọi trạng thái, kể cả CANCELLED; không thêm marker | Duyệt |
| D-04 | `Clock` tiêm ở mọi biên thời gian; chuẩn hóa micro giây | Duyệt |
| D-05 | Hủy DRAFT hết hạn = 409 | Duyệt |
| D-06 | Hủy lặp = 200, giữ metadata gốc | Duyệt |
| D-07 | Sắp xếp công khai `startsAt ASC,id ASC`; quản lý `startsAt DESC,id DESC` | Duyệt |
| D-08 | Bỏ badge tab; không `statusCounts` | Duyệt |
| D-09 | Banner HTTPS, `/api/event-images/{uuid}`, loopback HTTP chỉ khi cấu hình dev | Duyệt |
| D-10 | Giữ `ErrorResponse{status,error,message}` | Hoãn |
| D-11 | `priceCents` = VND×100; không giá trần; giới hạn kỹ thuật suy ra; bất biến `price×quota` **rút** | Duyệt (sửa) |
| D-12 | Giữ ownership theo email | Duyệt |
| D-13 | Giới hạn mới chỉ áp cho giá trị thực sự đổi | Duyệt |
| D-14 | `@Future` chỉ ở POST | Duyệt |
| D-15 | `PriceCalculator` → BATCH-04 | Hoãn |

## U-01..U-13 (chốt)
| ID | Quyết định |
|---|---|
| U-01 | Migration guard-and-fail; không `NOT VALID` có thể chặn UPDATE tài chính; đối soát trước khi áp |
| U-02 | **Không** tạo `catalog_backfill_log`; dùng artifact sao lưu/bằng chứng migration ghi ID và giá trị gốc |
| U-03 | Giới hạn số tiền VNPay → BATCH-05 |
| U-04 | Không thêm giới hạn `startsAt` riêng khi PATCH |
| U-05 | DRAFT đã hết hạn: không sửa/publish/hủy/thêm loại vé; không "hồi sinh" nếu chưa có CR |
| U-06 | NKU + SHARE, có điều kiện: rà đồ thị đầy đủ (04) và kiểm chứng PostgreSQL thật (TC-CONC-12) |
| U-07 | Lịch sử vé mọi trạng thái; ADR bắt buộc khi thêm retention/archive |
| U-08 | `ticketing.catalog.banner.allow-local-http=false` mặc định |
| U-09 | Giữ email-ownership. **Đã kiểm:** Identity không có DTO/luồng đổi email (chỉ `RegisterRequest`, `LoginRequest`, `UpdateRolesRequest`, `UpdateStatusRequest`…; email chỉ được ghi ở đăng ký) |
| U-10 | **Đã đóng** (04): payment lấy L2 trước; L5 giữa L2 và L3 |
| U-11 | ADR + Contract-Delta; CR chỉ khi hành vi nghiệp vụ chuẩn đổi |
| U-12 | **Đã đóng** (04): `VoidTicket` L2→ticket, không L3; `TicketQuery` không khóa |
| U-13 | Một instance; quy trình dừng-migrate-chạy |

## Mục mới cần TL (Mở)
| ID | Nội dung |
|---|---|
| D-16 | Sửa category của 2 event hiện có qua API (xem `09-…`) |
| U-14 | Hành vi GET công khai DRAFT khi Identity lỗi (503 hay 404) cần BATCH-02/TL xác nhận bằng test (TC-AUTH-07) |
| RB-1 | Khe hở payment COMPLETED rồi hủy event (05): cần BATCH-05 hoặc quy trình vận hành |
| D-17 | Tên/vị trí artifact sao lưu migration (thay `catalog_backfill_log`) |
| D-18 | Cách xử lý khi tổng thanh toán của một reservation tràn (đề xuất 400 tại reserve, BATCH-04) |

## ADR chính
- **ADR-B03-01 Event-first locking** — xem 04.
- **ADR-B03-02 Lịch sử cam kết trong `tickets`, không marker** — nếu thêm xóa/archive vé phải thêm marker bền vững cùng migration backfill từ `tickets` trước đó.
- **ADR-B03-03 Hủy không cascade tài chính; bảo vệ tối thiểu + RB-1** — xem 05.
- **ADR-B03-04 Guard-and-fail thay NOT VALID** — xem 06.
- **ADR-B03-05 Dataset Standard v2.0: API trước, SQL cho lịch sử không thể tạo qua API** — xem 09.

- **ADR-B03-06 (Checkpoint #2) Event-first giữ làm quy tắc phòng thủ; không dựa vào hàng đợi khóa PG** — TC-CONC-12 quan sát `SHARE` mới không xếp hàng sau `NKU` đang chờ. Không tuyên bố tránh deadlock/công bằng tổng quát; ghi nhận rủi ro writer starvation lý thuyết, đã đo giới hạn bằng test tải bền vững. Xem 04 §6.
- **ADR-B03-07 (Checkpoint #2) Tích hợp: Failsafe qua profile `integration-tests`** — `verify` mặc định không chạy `*IT`; chạy đủ bằng `./mvnw -B -ntp verify -Pintegration-tests`.
- **ADR-B03-08 (Checkpoint #2) RB-1 ngữ nghĩa** — xem 05 (cập nhật mục "Ngữ nghĩa REFUND_REQUIRED / giải phóng tồn kho").

- **ADR-B03-09 (Stage A final) Event Admission Gate per-event bằng PG advisory xact lock** — Thay thế phần "chấp nhận rủi ro writer starvation" của ADR-B03-06: starvation hủy sự kiện được tái hiện (hủy >30 s dưới 8 buyer liên tục, pool không cạn). Chọn gate shared cho bán/guest/loại vé/thanh toán/waitlist join, exclusive cho mutator vòng đời; hủy 31–239 ms, throughput ổn định tương đương baseline (exclusive chỉ ~50%, bị loại). Lựa chọn thay thế (JVM fair lock) không cần vì không đa-instance an toàn. Quay lui: `ticketing.catalog.event-admission-gate=off`. Không FIFO. Chi tiết và số liệu: 04 §6a.

- **ADR-B03-10 (WP03-ST01) Object Storage: RustFS (S3-compatible) + `ObjectStoragePort`** — Project Owner / Technical Lead decision.
  - **Context:** application-managed binaries (event images) moved out of PostgreSQL BYTEA. MinIO Community was rejected (repository archived 2026-04-25, source-only distribution, no official image, several High advisories dated after its last release). MinIO AIStor Free was not selected (individual license acquisition, dev/test-only non-commercial grant, no published tag/digest policy, no advisory page found). SeaweedFS stays the fallback.
  - **Decision:** RustFS 1.0.7 (Apache-2.0, single node, development) pinned by digest `rustfs/rustfs@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c` (multi-arch index; amd64 manifest `sha256:d56a18b7…db8774`). Provenance attestation of the image names source `github.com/rustfs/rustfs`, version 1.0.7, revision `03c8a1733d57a6ffc3095f63f765d396f5d04a3a`, build-type release. No license key required (verified by running it). AWS SDK for Java v2 (BOM 2.60.3, `s3` + `apache-client`, netty client excluded) behind `shared.storage.ObjectStoragePort`; only `shared.storage.s3` imports SDK classes.
  - **Security evidence (not inferred from absence):** GitHub Security Advisories API lists 44 published RustFS advisories; every one has a patched version <= 1.0.2 (latest published 2026-12-08, GHSA-cg33-pxfp-qcj3, affects <= 1.0.1, patched 1.0.2). 1.0.7 is newer than every patched version, so no known advisory applies. The history (many authorization/IAM defects in 2026, mostly fixed by 1.0.0) is accepted as a maturity risk and mitigated by design: loopback-only ports, application-level authorization (browsers never talk to the store), least-privilege application user, no versioning/object-lock/FTP/SFTP/WebDAV features used, root credentials only inside the container and `.env`.
  - **Consequences:** upgrades are explicit digest bumps; if a blocking advisory appears for the pinned version the fallback is SeaweedFS behind the same port. Free of vendor license obligations. Single node without erasure coding: development only, not production.
