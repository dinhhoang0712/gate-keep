# Thiết kế chi tiết các cơ chế lõi

Trả lời câu hỏi "hệ thống bảo đảm đúng bằng cách nào". Bức tranh tổng thể: [overview.md](overview.md). Bảng và ràng buộc: [database.md](database.md). Bảo mật: [security.md](security.md).

## Mục lục

1. [Các bất biến](#1-các-bất-biến)
2. [Đặt chỗ và chống bán vượt](#2-đặt-chỗ-và-chống-bán-vượt)
3. [Thanh toán](#3-thanh-toán)
4. [Vé và mã QR](#4-vé-và-mã-qr)
5. [Soát vé online](#5-soát-vé-online)
6. [Soát vé offline](#6-soát-vé-offline)
7. [Sự kiện bất đồng bộ](#7-sự-kiện-bất-đồng-bộ)
8. [Email](#8-email)
9. [Kiểm toán](#9-kiểm-toán)
10. [Job nền](#10-job-nền)
11. [Khi có sự cố](#11-khi-có-sự-cố)
12. [Quyết định thiết kế](#12-quyết-định-thiết-kế)

## 1. Các bất biến

Đây là những điều phải luôn đúng. Phần lớn được database ép buộc, nên lỗi ở tầng ứng dụng không phá được.

| Bất biến | Được giữ bởi |
|---|---|
| Đã phát + đang giữ ≤ quota | `CHECK` trên `ticket_types`, khóa dòng khi đặt chỗ |
| Mỗi lượt vào của một vé chỉ được nhận một lần | unique `(ticket_id, entry_no)` với `outcome = ACCEPTED`, khóa theo vé |
| Một khóa chống lặp thuộc về đúng một yêu cầu | unique `idempotency_key` trên lượt quét đã xác thực |
| Mỗi đặt chỗ chỉ có một thanh toán | unique `payment_requests.reservation_id` |
| Một dòng chuyển nhượng chỉ có một vé còn hiệu lực | unique `root_ticket_id` với `status = ISSUED`, trigger dòng dõi vé |
| Mỗi sự kiện, mỗi thiết bị chỉ có một quyền offline chưa đóng | hai unique index có điều kiện trên `offline_designations` |
| Email không gửi trùng khi xử lý lại | unique `notification_deliveries.dedup_key` |
| Nhật ký kiểm toán không sửa, không xóa | trigger chặn `UPDATE`, `DELETE`, `TRUNCATE` |

## 2. Đặt chỗ và chống bán vượt

```mermaid
sequenceDiagram
    actor B as Người mua
    participant API
    participant DB as PostgreSQL
    B->>API: POST /reservations
    API->>API: kiểm JWT, email đã xác minh, giới hạn tần suất
    API->>DB: khóa tư vấn theo tài khoản (đếm vé đang giữ)
    API->>DB: SELECT ticket_type FOR UPDATE
    API->>DB: khóa coupon FOR UPDATE (nếu có)
    API->>DB: kiểm còn chỗ, chốt giá, tạo vé RESERVED, tăng reserved_count
    API->>DB: ghi audit và outbox trong cùng transaction
    API-->>B: 201 kèm hạn giữ chỗ
```

- **Khóa dòng chặn (blocking), không `SKIP LOCKED`:** người mua đến sau chờ người trước xong rồi mới đọc số còn lại, nên không ai thấy số cũ.
- **Khóa theo tài khoản:** hai yêu cầu song song của cùng một người không vượt được trần 10 vé đang giữ.
- **Giá chốt lúc đặt** (`tickets.price_cents`); đổi giá sau đó không ảnh hưởng đơn đang giữ.
- **Hết hạn:** job 60 giây quét theo trang khóa, mỗi đơn một transaction để một đơn lỗi không chặn đơn khác. Đơn đang có thanh toán `PENDING` hoặc `COMPLETED` được giữ lại.

## 3. Thanh toán

Ba provider: `MOCK` (giả lập), `FREE` (đơn 0 đồng), `VNPAY` (tắt mặc định). Số tiền **do server tính**, client không gửi số tiền.

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> COMPLETED
    PENDING --> FAILED
    COMPLETED --> REFUNDED: VNPay xác nhận hoàn
    COMPLETED --> REFUND_REQUIRED: đơn không còn phát vé được
    FAILED --> REFUND_REQUIRED: tiền đã thu sau đó
    REFUND_REQUIRED --> REFUNDED
```

- `payment-completed` → catalog phát vé; `payment-failed` → hủy giữ chỗ; `payment-refunded` → thu hồi vé. Cả ba thao tác xét trạng thái vé hiện tại nên nhận lặp không gây hại.
- **Lưới an toàn:** job `reconcileTicketState` (60 giây) phát vé cho đơn đã trả tiền mà chưa phát, và thu hồi vé cho đơn đã hoàn tiền, phòng khi sự kiện Kafka chậm hoặc mất.
- **Đối soát VNPay:** job 60 giây nhận việc bằng `SKIP LOCKED` kèm hạn nhận, hỏi VNPay ngoài transaction. Trình duyệt không bao giờ là nguồn sự thật.
- **Hoàn tiền** đi qua `refund_state`: `NONE → CLAIMED → SUBMITTING → CONFIRMED | REJECTED | UNCONFIRMED`. Mã yêu cầu được lưu trước khi gửi đi.
- **Hồ sơ tài chính** (`payment_financial_cases`) mở khi có điều bất thường (lệch số tiền, thu tiền của sự kiện đã hủy, hoàn bị từ chối…), xử lý bằng các bước chỉ ghi thêm (`payment_dispositions`).

## 4. Vé và mã QR

Chuỗi QR: `<kid>.<payload base64url>.<chữ ký base64url>`, ký `SHA256withRSA` bằng khóa riêng của ticketing (không phải khóa JWT).

| Claim | Ý nghĩa |
|---|---|
| `tid`, `eid`, `tt` | vé, sự kiện, loại vé |
| `vf`, `vu` | khung giờ được vào (epoch giây) |
| `iat` | thời điểm ký |
| `me` | số lượt vào, chỉ có khi lớn hơn 1 |

QR **không chứa thông tin cá nhân và không chứa chủ vé**. Vì vậy chuyển nhượng không đổi chủ trên vé cũ mà hủy vé cũ (`TRANSFERRED`) và phát vé mới; ảnh chụp QR cũ vô hiệu. Chữ ký chứng minh vé do hệ thống phát, còn vé có còn hiệu lực hay không phải hỏi database (hoặc danh sách từ chối khi offline).

## 5. Soát vé online

`POST /api/checkin` với `X-Device-Key` (server chỉ lưu SHA-256 của khóa). Thứ tự quyết định:

1. Xác định thiết bị. Không rõ hoặc bị thu hồi thì ghi nhận kết quả đó và **không bao giờ đọc kết quả cũ**.
2. Tra `idempotencyKey`: cùng thiết bị và cùng nội dung → trả lại kết quả đã lưu; khác → `409`.
3. Xác minh chữ ký QR.
4. Thiết bị gắn sự kiện khác → `WRONG_EVENT`.
5. Nhận vào, trong một transaction, khóa theo đúng thứ tự:

```text
cổng sự kiện (khóa tư vấn, dùng chung)
  → dòng sự kiện FOR SHARE
    → khóa tư vấn theo vé
      → dòng thiết bị FOR SHARE
```

Trong khóa, hệ thống kiểm lại: thiết bị còn `ACTIVE`, sự kiện `PUBLISHED` và chưa kết thúc, vé tồn tại và đúng sự kiện, đang trong `[validFrom, validUntil)` theo **giờ server**, trạng thái đúng `ISSUED` (danh sách cho phép, trạng thái lạ bị từ chối), không bị giữ vì hủy hay hoàn tiền, rồi đếm lượt đã dùng và ghi lượt `entry_no` kế tiếp.

Khóa theo vé làm cho nhiều cổng quét cùng một vé phải xếp hàng, còn các vé khác nhau vẫn chạy song song. Hủy vé, hoàn tiền và chuyển nhượng dùng cùng hai khóa đầu, nên không chen được vào giữa một lần quét.

Kết quả: `ACCEPTED`, `DUPLICATE`, `INVALID_SIGNATURE`, `WRONG_EVENT`, `EXPIRED_WINDOW`, `TICKET_VOIDED`, `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE`, `DEVICE_NOT_FOUND`, `DEVICE_REVOKED`. Mọi kết quả đều được ghi vào `checkin_records`.

## 6. Soát vé offline

Nguyên tắc: **thiết bị chỉ đoán, máy chủ mới quyết định**.

### Quyền offline (designation)

```mermaid
stateDiagram-v2
    [*] --> GRANTED
    GRANTED --> ACTIVE: kích hoạt
    GRANTED --> REVOKED
    GRANTED --> EXPIRED
    ACTIVE --> REVOKED: thu hồi
    ACTIVE --> EXPIRED: hết hiệu lực
    REVOKED --> CLOSED: kèm bằng chứng
    EXPIRED --> CLOSED: kèm bằng chứng
```

- Mỗi sự kiện chỉ có **một** thiết bị được offline tại một thời điểm, nên hai máy không thể cùng tự ý cho một vé vào khi mất mạng.
- Mỗi lần cấp tăng `authority_epoch`; dữ liệu của lần cấp cũ không lẫn vào lần mới.
- Đóng quyền cần bằng chứng: `E1` thiết bị đã đồng bộ đủ, không thiếu số thứ tự (`RECONCILED`); `E2` quản trị xác nhận thiết bị đã ngừng (`CESSATION`). Không loại nào chứng minh vé chưa dùng.

### Dữ liệu thiết bị mang theo

| Thứ | Nội dung | Thời hạn mặc định |
|---|---|---|
| Trust bundle (JWS RS256) | khóa kiểm QR, danh sách vé bị từ chối (snapshot có phiên bản) | 6 giờ |
| Lease | quyền được quyết định tạm | 15 phút, gia hạn khi còn mạng |

Bundle ký bằng **khóa riêng**, không phải khóa QR; thiết bị ghim khóa xác minh nhận qua kênh quản trị, không tin khóa nằm trong bundle. Chưa cấu hình khóa thì từ chối phát (`OFFLINE_BUNDLE_NOT_CONFIGURED`).

### Đồng bộ

- Mỗi lần quét có `idempotencyKey` và số thứ tự `seq`; lô 1–500 mục.
- Chỉ mục `PROVISIONAL_ADMIT` được đưa vào bộ nhận vé, và bị **quyết định lại từ đầu bằng giờ server**. Các quan sát khác chỉ lưu như lời khai.
- Mỗi mục commit riêng rồi mới báo nhận (`ACKED`); `RETRY` thì thiết bị giữ lại; mất phản hồi thì gửi lại an toàn.
- Mục phát sinh sau khi quyền đã hết không được nhận vé (`AFTER_AUTHORITY`).
- Đồng bộ không gia hạn lease, không đổi trạng thái quyền.
- Thiết bị bị thu hồi không đồng bộ được; quản trị nhập lại hàng đợi (`recovery-import`) để xem xét.

## 7. Sự kiện bất đồng bộ

```text
transaction nghiệp vụ ──┬─ thay đổi dữ liệu
                        └─ dòng outbox_events
relay 2s (FOR UPDATE SKIP LOCKED, lô 100, chờ ack 5s) ──► Kafka ──► consumer
                                                                     └─ lỗi: thử lại 1s→10s trong 30s → <topic>.DLT
```

- **Giao ít nhất một lần.** Consumer chống lặp bằng trạng thái (vé) hoặc khóa duy nhất (email).
- Không gửi được thì dòng outbox giữ nguyên, lần sau thử lại. Dòng đã gửi được dọn sau 7 ngày.
- `aggregate_id` làm khóa Kafka, giữ thứ tự theo đối tượng.

| Topic | Producer | Consumer |
|---|---|---|
| `ticket-reserved` | ticketing | chưa có |
| `ticket-issued`, `ticket-resend-requested`, `waitlist-offered` | ticketing | notification |
| `ticket-voided` | ticketing | notification, checkin |
| `payment-completed`, `payment-failed`, `payment-refunded` | ticketing | catalog |
| `email-verification-requested`, `password-reset-requested` | identity | notification |
| `audit.events.identity.v1`, `audit.events.ticketing.v1` (3 partition, 30 ngày) | hai service | audit-service |
| `audit.events.dlt.v1` (90 ngày) | audit-service | — |

## 8. Email

`notification_deliveries` là hàng đợi bền vững: `PENDING → SENT | FAILED | UNKNOWN | SKIPPED`.

- Worker 5 giây, lô 10, nhận việc có hạn 120 giây; **gọi SMTP khi không giữ transaction hay khóa dòng**.
- Thử lại sau 1, 5, 15 phút; tối đa 4 lần.
- Hạn mức 90 email mỗi ngày, 2900 mỗi 30 ngày, tính dưới khóa dùng chung cho mọi instance.
- `MAIL_MODE=CAPTURE` không gửi ra ngoài; chế độ `SMTP` còn có danh sách người nhận được phép.
- Token xác minh (24 giờ) và đặt lại mật khẩu (1 giờ) được niêm phong AES-GCM khi đi qua Kafka và hàng đợi.
- `SENT` nghĩa là nhà cung cấp đã nhận, không phải đã tới hộp thư. Trường hợp hiếm có thể gửi hai lần.

## 9. Kiểm toán

```mermaid
flowchart LR
    A[Hành động] -->|cùng transaction| S[("audit_source_event<br/>chỉ ghi thêm")]
    S -->|relay 1,5s| K[("Kafka audit.events.*")]
    K --> I[Kiểm định dạng và fingerprint]
    I --> C[("audit_events<br/>chỉ ghi thêm")]
    I -->|sai| F[("audit_ingestion_failures + DLT")]
    R[Đối soát 5 phút] -->|đọc /internal/audit-source| S
    R --> C
```

- Mỗi sự kiện mang `fingerprint` SHA-256. Nhận lại cùng nội dung là trùng lặp vô hại; cùng id khác nội dung là `INTEGRITY_CONFLICT`.
- Không gì bị bỏ lặng lẽ: hoặc được lưu, hoặc được cách ly kèm lý do, hoặc chưa xác nhận để Kafka giao lại.
- Đối soát so sổ nguồn với kho trung tâm và phân loại chênh lệch: chưa gửi, đã gửi chưa nhận, nằm ở DLT, thiếu, xung đột, không có nguồn.
- Relay lùi dần 1 đến 300 giây khi lỗi.

## 10. Job nền

| Job | Chu kỳ | Việc |
|---|---|---|
| Relay outbox (identity, ticketing) | 2 giây / 0,5 giây (tối đa 500 dòng) | đẩy sự kiện lên Kafka |
| Relay kiểm toán | 1,5 giây | đẩy sổ kiểm toán |
| Gửi email | 5 giây | xử lý hàng đợi |
| Mời danh sách chờ | 30 giây | cấp giữ chỗ cho người kế tiếp |
| Hết hạn giữ chỗ | 60 giây | trả quota |
| Đối chiếu vé và thanh toán | 60 giây | phát hoặc thu hồi vé còn sót |
| Đối soát VNPay | 60 giây | hỏi trạng thái giao dịch treo |
| Đối soát kiểm toán | 5 phút | so nguồn với trung tâm |
| Dọn ảnh | 10 phút | xóa ảnh mồ côi |
| Dọn outbox | 1 giờ | xóa dòng đã gửi quá 7 ngày |

## 11. Khi có sự cố

| Hỏng | Ảnh hưởng | Tự phục hồi |
|---|---|---|
| Kafka | vé đã trả tiền chậm phát, email chậm | sự kiện nằm trong outbox; job đối chiếu vé |
| identity-service | đăng nhập không được; thao tác quyền nhạy cảm bị từ chối (`503`) | khi service trở lại |
| audit-service | không tra cứu được nhật ký; nghiệp vụ vẫn chạy | relay gửi bù, đối soát phát hiện thiếu |
| SMTP | email chờ trong hàng đợi | thử lại theo lịch |
| Object storage | không tải được ảnh bìa | phần còn lại không phụ thuộc |
| Mạng ở cổng | cổng được chỉ định chuyển sang offline | đồng bộ khi có mạng |
| PostgreSQL | toàn hệ thống dừng | không có dự phòng ở cấu hình này |

## 12. Quyết định thiết kế

| Quyết định | Lý do | Cái giá |
|---|---|---|
| Modular monolith cho bán vé và soát vé | transaction chung cho quota, vé, thanh toán; vận hành gọn | phải giữ ranh giới module bằng kỷ luật |
| Identity và audit tách riêng | ranh giới bảo mật; nhật ký không nằm cùng nơi bị kiểm toán | thêm giao tiếp mạng |
| Khóa bằng PostgreSQL, không dùng Redis | một nguồn sự thật, không lệch giữa cache và database | tải tranh chấp dồn về database |
| Outbox thay vì gửi Kafka trực tiếp | không mất sự kiện | trễ vài giây |
| QR ký số | kiểm được khi offline | không tự biết vé bị hủy |
| Một thiết bị offline cho mỗi sự kiện | chặn hai máy cùng cho vào một vé khi mất mạng | cổng khác phải có mạng |
