# Reliable Event Ticketing - Luồng nghiệp vụ

Tài liệu mô tả từng luồng từ góc nhìn người dùng và quy tắc nghiệp vụ. Cơ chế kỹ thuật: [kiến trúc](overview.md); endpoint: [api/ticketing-platform.md](../api/ticketing-platform.md); quyền: [roles-permissions.md](roles-permissions.md).

## Mục lục

0. [Tài khoản và đăng nhập](#0-tài-khoản-và-đăng-nhập)
1. [Chuẩn bị sự kiện](#1-chuẩn-bị-sự-kiện-organizer-hoặc-admin)
2. [Mua vé](#2-mua-vé)
3. [Check-in](#3-check-in)
4. [Thu hồi thiết bị, void vé, chuyển nhượng](#4-thu-hồi-thiết-bị-void-vé-chuyển-nhượng)
5. [Dashboard và timeline](#5-dashboard-và-timeline)
6. [Danh sách chờ](#6-danh-sách-chờ)
7. [Khách mời](#7-khách-mời-vé-miễn-phí)
8. [Báo cáo cho nhà tổ chức](#8-báo-cáo-cho-nhà-tổ-chức)
9. [Hủy sự kiện và email](#9-hủy-sự-kiện-và-email)
10. [Quản trị và kiểm toán](#10-quản-trị-và-kiểm-toán)

## Actor

| Actor | Làm gì | Xác thực |
|---|---|---|
| Quản trị nền tảng (`ADMIN`) | mọi thao tác trên **mọi** sự kiện; cấp/thu role `ORGANIZER`; hoàn tiền VNPay | JWT từ `identity-service` |
| Nhà tổ chức (`ORGANIZER`) | tạo và quản lý **sự kiện của mình**: loại vé, coupon, khách mời, thiết bị, dashboard, báo cáo; không thấy dữ liệu của tổ chức khác | JWT (role `ORGANIZER`) |
| Người mua | xem/tìm sự kiện (công khai); đặt chỗ (cần email đã xác minh), thanh toán, xem/gửi lại/chuyển nhượng vé, vào danh sách chờ | tài khoản `identity-service` (JWT) |
| Nhân viên check-in | quét QR bằng thiết bị đã đăng ký | `X-Device-Key` |

## 0. Tài khoản và đăng nhập

### Đăng ký và xác minh email

```mermaid
sequenceDiagram
    actor U as Người dùng
    participant I as identity-service
    participant K as Kafka
    participant N as notification
    U->>I: Đăng ký (email, mật khẩu, họ tên)
    I->>I: Tạo tài khoản chưa xác minh, token chỉ lưu hash
    I->>K: email-verification-requested (token niêm phong)
    K->>N: Đưa vào hàng đợi email
    N-->>U: Email chứa liên kết, hạn 24 giờ
    U->>I: Xác minh bằng token
    I-->>U: Email đã xác minh, được phép đặt vé
```

### Đăng nhập và phiên

```mermaid
flowchart TD
    A[Đăng nhập] --> B{Đúng mật khẩu?}
    B -- Sai --> C[Tăng số lần sai]
    C --> D{Đủ 5 lần?}
    D -- Chưa --> E[Báo sai thông tin]
    D -- Rồi --> F{Admin hoạt động duy nhất?}
    F -- Không --> G[Khóa tài khoản, thu hồi mọi phiên]
    F -- Có --> H[Chặn đăng nhập 15 phút]
    B -- Đúng --> I[Access token 15 phút, refresh token 7 ngày]
    I --> J[Làm mới: thu hồi token cũ, cấp cặp mới]
```

Quên mật khẩu: yêu cầu qua email, liên kết hạn 1 giờ; đặt lại xong thì mọi phiên bị thu hồi và tài khoản đang khóa được mở.

## 1. Chuẩn bị sự kiện (ORGANIZER hoặc ADMIN)

### Vòng đời sự kiện

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    [*] --> PUBLISHED
    DRAFT --> PUBLISHED: xuất bản
    DRAFT --> CANCELLED: hủy, kèm lý do
    PUBLISHED --> CANCELLED: hủy, kèm lý do
    PUBLISHED --> COMPLETED: đã kết thúc
```

### Các bước

1. ADMIN cấp role: `PATCH /api/user/admin/users/{id}/roles` với `["USER","ORGANIZER"]` (hoặc trang **Users** trong frontend). Người đó đăng nhập lại (hoặc làm mới phiên) để JWT mang role mới.
2. `POST /api/event`. Người tạo trở thành **chủ sự kiện** (`organizer_id`). `startsAt` phải ở tương lai.
   - `status: "DRAFT"` giữ sự kiện ẩn: công chúng nhận 404, chỉ chủ và ADMIN thấy. Xuất bản bằng `PATCH /api/event/{id}` `{"status":"PUBLISHED"}`.
   - `PUBLISHED → CANCELLED` dừng bán; không quay lại `DRAFT`. Sự kiện `CANCELLED` hoặc đã kết thúc không đặt chỗ được. Hủy bắt buộc có `cancelReason`.
   - Có thể đặt khung mở bán `salesStartAt`/`salesEndAt` và phân loại `category`. Khi đã có vé thì giờ sự kiện bị khóa.
   - Hủy sự kiện **chỉ dừng bán**; vé đã phát hành và các khoản thanh toán vẫn xử lý riêng (void/hoàn tiền từng vé hoặc thanh toán).
3. `POST /api/event/{eventId}/ticket-types`: `quota ≥ 1`; `validFrom/validUntil` là khung check-in được ký vào QR. Tùy chọn `maxEntries` (vé nhiều lượt vào, ví dụ vé 2 ngày = 2) và `bundleSize` (gói nhiều vé một giá, ví dụ nhóm 4 người). Muốn bán theo khung giờ (sáng/chiều) thì tạo nhiều loại vé có khung hiệu lực khác nhau.
4. `POST /api/checkin/devices`: trả `apiKey` **một lần duy nhất**. Organizer bắt buộc gắn thiết bị với **một sự kiện của mình**; chỉ ADMIN được tạo thiết bị dùng cho mọi sự kiện.
5. Tùy chọn: coupon (`/api/manage/events/{id}/coupons`) và khách mời (`/guests`).

**Cô lập dữ liệu**: mọi endpoint quản lý đều hỏi "caller có quản lý sự kiện này không" (`EventAccessPort`). Sự kiện của người khác **trả 404 giống hệt "không tồn tại"**, nên không dò được id.

## 2. Mua vé

### Luồng tổng thể

```mermaid
flowchart TD
    A[Chọn loại vé và số lượng] --> B{Đăng nhập và đã xác minh email?}
    B -- Chưa --> X[401 hoặc 403]
    B -- Rồi --> C{Sự kiện đang mở bán?}
    C -- Không --> Y[409]
    C -- Có --> D{Còn đủ chỗ?}
    D -- Hết --> W[409, có thể vào danh sách chờ]
    D -- Còn --> E[Giữ chỗ 10 phút, chốt giá, vé RESERVED]
    E --> F{Tổng tiền bằng 0?}
    F -- Có --> P[Hoàn tất ngay, provider FREE]
    F -- Không --> G[Thanh toán]
    G -- Thành công --> P
    G -- Thất bại --> H[Hủy vé, trả quota và lượt coupon]
    E -- Quá hạn --> H
    P --> I[Ký QR, vé ISSUED, gửi email]
```

### Chi tiết

```text
Người mua (đã đăng nhập, email đã xác minh)
   ─ chọn loại vé, số lượng, người dùng vé, mã giảm giá ─► POST /reservations      (vé gắn với tài khoản)
   ◄─ reservationId, totalCents, vé RESERVED (chưa có QR), giữ chỗ ~10 phút
   ─ POST /api/payment/requests {reservationId} ─►                                  (server tự tính số tiền)
   ◄─ mock: COMPLETED | FAILED (đồng bộ)      vnpay: PENDING + paymentUrl
 (bất đồng bộ)
   payment-completed → catalog phát hành vé: ký QR, ISSUED, gửi email kèm ảnh QR
   payment-failed    → vé CANCELLED, trả quota và lượt dùng coupon
   không thanh toán  → hết hạn, ExpireReservationsJob hủy và trả quota
```

Quy tắc:

- **Email phải được xác minh** (claim `email_verified` trong JWT) mới đặt chỗ hoặc vào danh sách chờ được; chưa xác minh → `403`. Tắt bằng `TICKETING_REQUIRE_VERIFIED_EMAIL=false` (chỉ để demo khi chưa có SMTP).
- **Điều kiện mở bán**: sự kiện `PUBLISHED` và chưa kết thúc.
- **Báo giá**: `GET /api/ticket-types/{id}/quote?quantity&coupon` cho biết trước tổng tiền (cùng bộ tính giá với đặt chỗ nên số hiển thị đúng bằng số bị tính). Mã sai/hết hạn/hết lượt/không áp dụng → `400` kèm lý do.
- **Giá được chốt lúc đặt chỗ** (`tickets.price_cents`). Tổng phải trả = tổng giá các vé còn `RESERVED`; đổi giá hoặc coupon sau đó không ảnh hưởng đơn đang giữ.
- **Coupon**: giảm theo phần trăm hoặc số tiền cố định mỗi đơn vị vé, có thể giới hạn theo loại vé, số lượt, thời hạn. Mỗi reservation tiêu **một** lượt, trả lại nếu reservation bị hủy hoặc hết hạn.
- **Gói (bundle)**: một "đơn vị" = `bundleSize` vé bán chung một giá. Quota đếm theo vé; giá chia đều cho các vé của gói (phần dư dồn cho các vé đầu) nên tổng luôn khớp tới từng đồng.
- **Đơn 0 đồng** (coupon 100%): hoàn tất ngay không qua cổng thanh toán (`provider = FREE`), vẫn phát `payment-completed` để việc phát hành vé chỉ có một điểm kích hoạt.
- **Giới hạn**: tối đa 10 vé `RESERVED` cùng lúc mỗi tài khoản và 10 lần đặt chỗ/phút mỗi IP — vượt thì `429`.
- **Hết vé**: đặt chỗ vượt phần còn lại (`quota − issued − reserved`) trả `409`; khi đó người mua có thể vào [danh sách chờ](#6-danh-sách-chờ). Nếu đang có người chờ *vừa với* số vé trống, đặt chỗ thường cũng bị `409` (quota thuộc về hàng đợi).
- **Thanh toán lặp lại** cho cùng reservation không tính tiền lần hai — trả lại kết quả cũ. Chỉ chủ reservation thanh toán được; reservation hết hạn/đã xử lý → `409`.
- Trang `/checkout/:id` poll `GET /api/ticket/{id}` tối đa ~15 giây đến khi `ISSUED`, vì việc phát hành là bất đồng bộ qua Kafka.

### Thanh toán qua VNPay (`TICKETING_PAYMENT_VNPAY_ENABLED=true`)

Vé chỉ được phát hành khi **VNPay xác nhận có chữ ký**; trình duyệt không bao giờ là nguồn sự thật.

```text
POST /api/payment/requests ─► PENDING + paymentUrl (HMAC-SHA512, hết hạn cùng reservation) ─► frontend chuyển sang VNPay
Người mua trả tiền tại VNPay. Kết quả đến từ ba nguồn, ai đến trước thắng:
   ├─ IPN  GET /api/payment/vnpay/ipn          (VNPay → server, kiểm chữ ký và số tiền)
   ├─ Người mua quay về /payment/result → POST /api/payment/vnpay/sync/{txnRef}
   │       (server hỏi lại VNPay bằng querydr; không tin query string của trình duyệt)
   └─ PaymentReconciliationJob (60s) hỏi VNPay cho payment PENDING quá 90s hoặc quá hạn
        COMPLETED → payment-completed → vé ISSUED          FAILED → payment-failed → vé CANCELLED
```

- IPN gửi lặp không làm phát sinh thêm sự kiện. Nếu VNPay xác nhận đã thu tiền sau khi payment chuyển `FAILED`, hệ thống ghi `REFUND_REQUIRED` để hoàn tiền cho khách. Với giao dịch đóng vì hết hạn, job đối soát và trang kết quả có thể hỏi lại VNPay trong 30 phút đầu kể từ lúc đóng đơn.
- Job hết hạn giữ nguyên reservation đang có payment `PENDING` hoặc `COMPLETED`. Catalog kiểm tra lại trạng thái payment trước khi hủy hoặc phát hành vé.
- Thanh toán thành công khi reservation đã bị hủy cũng chuyển payment sang `REFUND_REQUIRED`. Job đối soát chỉ ghi `REFUNDED` khi VNPay xác nhận đã hoàn tiền toàn phần.
- Hệ thống lưu mã yêu cầu hoàn tiền trước khi gửi sang VNPay. Khi timeout hoặc kết quả chưa rõ, đối soát chỉ truy vấn xác nhận hoàn tiền và giữ nguyên trạng thái payment cho đến khi có kết quả.
- Khi có xác nhận hoàn tiền, payment, vé đã phát hành và danh sách vé bị vô hiệu tại cổng được cập nhật trong cùng giao dịch. Nếu vé còn `RESERVED`, catalog hủy giữ chỗ và trả quota chưa sử dụng. Các sự kiện Kafka vẫn được phát để phục vụ các tác vụ bất đồng bộ.
- **Đơn vị tiền**: giá lưu theo 1/100 đồng (`priceCents`), trùng `vnp_Amount` của VNPay — không quy đổi. Vé 50.000 ₫ = `5000000`.

### Thanh toán giả lập (MOCK)

```mermaid
sequenceDiagram
    actor B as Người mua
    participant P as payment
    participant K as Kafka
    participant C as catalog
    B->>P: Tạo thanh toán cho đơn giữ chỗ
    P->>P: Tự tính số tiền, mỗi đơn chỉ một thanh toán
    P-->>B: COMPLETED hoặc FAILED
    P->>K: payment-completed hoặc payment-failed
    K->>C: Phát vé hoặc hủy giữ chỗ
    Note over C: Job 60 giây phát bù đơn đã trả tiền mà chưa có vé
```

### Sơ đồ VNPay

```mermaid
sequenceDiagram
    actor B as Người mua
    participant P as payment
    participant V as VNPay
    B->>P: Tạo thanh toán
    P-->>B: PENDING và địa chỉ thanh toán đã ký
    B->>V: Trả tiền
    alt IPN
        V->>P: Thông báo kết quả, kèm chữ ký
    else Người mua quay về
        B->>P: Yêu cầu đồng bộ
        P->>V: Hỏi lại giao dịch
    else Job đối soát
        P->>V: Hỏi giao dịch treo quá 90 giây
    end
    P->>P: Kiểm chữ ký và số tiền
    alt Thành công, đơn còn hiệu lực
        P->>P: COMPLETED, phát vé
    else Thành công, đơn đã hủy
        P->>P: REFUND_REQUIRED, mở hồ sơ tài chính
    else Thất bại
        P->>P: FAILED, hủy giữ chỗ
    end
```

### Hoàn tiền (ADMIN, chỉ giao dịch VNPay)

```mermaid
flowchart TD
    A[ADMIN yêu cầu hoàn, kèm lý do] --> B[Ghi nhận yêu cầu, tạm chặn vé vào cổng]
    B --> C[Gửi sang VNPay]
    C --> D{Kết quả}
    D -- Xác nhận --> E[Payment REFUNDED, vé bị vô hiệu]
    D -- Từ chối --> F[REJECTED, mở hồ sơ tài chính]
    D -- Chưa rõ --> G[UNCONFIRMED, đối soát chỉ truy vấn]
    G --> D
```

## 3. Check-in

### Sơ đồ quyết định soát vé online

```mermaid
flowchart TD
    A[Quét QR] --> B{Thiết bị hợp lệ?}
    B -- Không --> B1[DEVICE_NOT_FOUND hoặc DEVICE_REVOKED]
    B -- Có --> C{Đã xử lý khóa chống lặp này?}
    C -- Cùng yêu cầu --> C1[Trả lại kết quả cũ]
    C -- Khác yêu cầu --> C2[409 xung đột]
    C -- Chưa --> D{Chữ ký QR đúng?}
    D -- Sai --> D1[INVALID_SIGNATURE]
    D -- Đúng --> E{Đúng sự kiện?}
    E -- Sai --> E1[WRONG_EVENT]
    E -- Đúng --> F{Sự kiện đang mở?}
    F -- Không --> F1[EVENT_CANCELLED hoặc EVENT_NOT_ACTIVE]
    F -- Có --> G{Trong khung giờ?}
    G -- Không --> G1[EXPIRED_WINDOW]
    G -- Có --> H{Vé còn hiệu lực?}
    H -- Không --> H1[TICKET_VOIDED]
    H -- Có --> I{Còn lượt vào?}
    I -- Hết --> I1[DUPLICATE]
    I -- Còn --> J[ACCEPTED, ghi lượt vào]
```

### Sơ đồ soát vé offline

```mermaid
sequenceDiagram
    actor A as ADMIN
    participant D as Thiết bị
    participant S as Máy chủ
    A->>S: Chỉ định thiết bị rồi kích hoạt
    S->>S: Chụp danh sách vé bị từ chối
    D->>S: Tải trust bundle và lấy lease
    loop Còn mạng
        D->>S: Gia hạn lease
    end
    Note over D: Mất mạng
    D->>D: Quyết định tạm, xếp hàng đợi
    Note over D: Có mạng
    D->>S: Đồng bộ lô (tối đa 500 mục)
    S->>S: Quyết định lại bằng giờ server
    S-->>D: Xác nhận từng mục
    A->>S: Thu hồi hoặc hết hạn, rồi đóng kèm bằng chứng
```

### Chi tiết

**Có mạng:** thiết bị quét QR → `POST /api/checkin` với `X-Device-Key` → máy chủ trả kết quả chính thức.

**Mất mạng trên web:** chỉ dùng được khi ADMIN đã **chỉ định** thiết bị cho sự kiện và thiết bị đã chuẩn bị lúc còn mạng:

1. ADMIN tạo designation rồi kích hoạt (trang *Quyền offline*).
2. Thiết bị tải trust bundle đã ký (khóa xác minh được ghim qua kênh ADMIN) và lấy lease có hạn.
3. Mất mạng: thiết bị tự kiểm tra chữ ký, sự kiện, khung giờ, danh sách vé bị từ chối và các lượt đã quét trên máy. Kết quả luôn là **tạm thời** (`PROVISIONAL_ADMIT`, `PROVISIONAL_DENY`, `NO_DECISION`) và được lưu vào hàng đợi.
4. Có mạng: `POST /api/checkin/offline/sync`. Máy chủ đối soát và đưa ra kết quả chính thức; kết quả này có thể khác kết quả tạm.
5. Lượt còn kẹt trên thiết bị hỏng được ADMIN nhập lại (`recovery-import`), sau đó đóng designation.

Lease hoặc bundle hết hạn thì thiết bị không đưa ra quyết định tạm nữa. Mất phản hồi giữa chừng không tạo lượt quét mới: cùng một lần quét giữ nguyên `idempotencyKey`.

App mobile dùng cơ chế riêng, đơn giản hơn: hàng đợi và `POST /api/checkin/batch` (xem `mobile/README.md`).

Hai thiết bị cùng offline quét một vé: khi đồng bộ, lượt commit trước là `ACCEPTED`, lượt sau là `DUPLICATE`.

| Outcome | Ý nghĩa | Hành động gợi ý cho nhân viên |
|---|---|---|
| `ACCEPTED` | lần quét hợp lệ (lượt `entryNo` của vé) | cho vào |
| `DUPLICATE` | vé đã dùng hết số lượt vào | từ chối, nghi vấn sao chép QR |
| `INVALID_SIGNATURE` | QR không do hệ thống ký / hỏng | từ chối |
| `WRONG_EVENT` | thiết bị này được gán cho sự kiện khác | chuyển sang cổng đúng sự kiện |
| `EXPIRED_WINDOW` | ngoài khung `validFrom..validUntil` | từ chối |
| `TICKET_VOIDED` | vé bị void/hoàn tiền/chuyển nhượng sau khi phát hành | từ chối |
| `EVENT_CANCELLED` / `EVENT_NOT_ACTIVE` | sự kiện đã hủy, hoặc chưa xuất bản / đã kết thúc | từ chối |
| `DEVICE_NOT_FOUND` / `DEVICE_REVOKED` | key thiết bị sai / bị thu hồi | báo quản trị |

Mọi outcome đều được ghi vào `checkin_records` — đó chính là audit log.

**Vé nhiều lượt vào** (`maxEntries > 1`, claim `me` ký trong QR): mỗi lần quét hợp lệ là một "lượt" đánh số 1..N (`checkin_records.entry_no`); lượt N+1 là `DUPLICATE` ("all N entries used"). Việc đếm và ghi là một bước nguyên tử theo từng vé nên 10 thiết bị quét đồng thời vẫn chỉ vào đúng N lượt. Thiết bị cũng đếm số lần quét ngay trên máy để cảnh báo sớm.

**Máy quét phần cứng** (USB/Bluetooth giả lập bàn phím) và camera đều dùng được ở trang `/checkin`.

## 4. Thu hồi thiết bị, void vé, chuyển nhượng

### Vòng đời thiết bị cổng

```mermaid
flowchart LR
    A[Đăng ký thiết bị] --> B[Nhận khóa một lần duy nhất]
    B --> C[ACTIVE, được quét]
    C -- Mất hoặc nghi lộ khóa --> D[REVOKED, không khôi phục]
```

### Sơ đồ chuyển nhượng

```mermaid
flowchart TD
    A[Chủ vé nhập email người nhận] --> B{Vé ISSUED, chưa quét, còn lượt chuyển, còn trước hạn?}
    B -- Không --> C[Từ chối]
    B -- Có --> D[Khóa theo vé]
    D --> E[Vé cũ thành TRANSFERRED, QR cũ chết]
    E --> F[Phát vé mới, QR mới cho người nhận]
    F --> G[Gửi email]
```

### Chi tiết

- **Mất thiết bị**: `PATCH /api/checkin/devices/{id}/revoke` (ADMIN, hoặc organizer của sự kiện đó). Mọi lần gửi từ key đó — kể cả hàng đợi offline còn tồn — bị `DEVICE_REVOKED` và được ghi lại. `GET /api/checkin/devices?eventId=` liệt kê thiết bị của sự kiện.
- **Vé gian lận/hoàn tiền**: `PATCH /api/ticket/{id}/status` với `VOID` hoặc `REFUNDED` (chỉ từ `ISSUED`; organizer chỉ với vé của sự kiện mình). Phát `ticket-voided` → `checkin` cập nhật cache → lần quét sau là `TICKET_VOIDED`; **người giữ vé nhận email** báo vé đã thay đổi.
- **Chuyển nhượng** `POST /api/ticket/{id}/transfer {toEmail, holderName?}` (chủ vé): vé cũ → `TRANSFERRED` (QR chết ngay tại cổng) và người nhận có **vé mới** (id mới, QR mới, được gửi email).
  - Vì sao không chỉ đổi chủ: QR không chứa chủ sở hữu, nên bản chụp màn hình của người cũ vẫn hợp lệ và sẽ tranh vào cùng người mới.
  - Điều kiện: vé `ISSUED`; tối đa `ticketing.transfer.max-per-ticket` lần (mặc định 2, `0` = tắt); đóng trước giờ bắt đầu `cutoff-minutes-before-start` phút (mặc định 60); người nhận khác người gửi.
  - **Không chuyển được nếu vé đã quét vào.** Kiểm tra dùng cùng khóa với check-in, nên nếu một lần quét và một lần chuyển diễn ra cùng lúc thì hoặc quét đến trước (chuyển bị từ chối) hoặc chuyển đến trước (lần quét bị `TICKET_VOIDED`) — không bao giờ cả hai cùng thành công.
  - Quota không đổi. Vé mới giữ `reservation_id` của vé gốc, nên hoàn tiền sau này vẫn vô hiệu đúng vé đang sống.

## 5. Dashboard và timeline

Phân tích bán vé theo ngày (7/30/90 ngày: lượt xem, vé bán, doanh thu, hoàn tiền) ở `GET /api/manage/events/{id}/analytics`.

- `GET /api/checkin/events/{eventId}/stats`: `totalIssued`, `acceptedCount`, `duplicateCount`, `deviceRejectedCount` (thiết bị không rõ/bị thu hồi), `invalidCount` (chữ ký/hết hạn/void/sai sự kiện).
- `GET …/timeline?bucketMinutes=15`: số lần vào/trùng/từ chối theo khung giờ, tính theo **lúc quét tại cổng** (`client_checkin_at`, bị chặn không vượt `server_received_at`), không phải lúc đồng bộ — thiết bị offline một giờ rồi đồng bộ không tạo ra một cột đột biến. Giờ của thiết bị chỉ ảnh hưởng biểu đồ, không bao giờ quyết định ai được vào.
- Tab **Check-in live** trong console tự làm mới mỗi 5 giây.

## 6. Danh sách chờ

```mermaid
sequenceDiagram
    actor B as Người chờ
    participant C as catalog
    participant N as notification
    B->>C: Vào hàng đợi khi hết vé
    Note over C: Quota được trả lại
    C->>C: Job 30 giây chọn người đầu tiên vừa đủ chỗ
    C->>C: Giữ chỗ thật, OFFERED
    C->>N: waitlist-offered
    N-->>B: Email kèm liên kết thanh toán
    alt Trả tiền kịp
        B->>C: Thanh toán, CONVERTED
    else Quá hạn hoặc từ chối
        C->>C: EXPIRED hoặc CANCELLED, mời người kế tiếp
    end
```

Khi loại vé hết (hoặc không đủ cho số lượng muốn mua), người mua `POST /api/ticket-types/{id}/waitlist`.

- Khi quota trống ra (hết hạn giữ chỗ, thanh toán thất bại, ai đó từ chối lời mời), `WaitlistPromotionJob` (30 giây/lần) duyệt hàng đợi theo thứ tự vào và **cấp một reservation thật** — giữ chỗ có thời hạn như mua bình thường — cho người đầu tiên *vừa với* số vé trống (người cần nhiều hơn số trống giữ nguyên vị trí), rồi gửi email kèm link thanh toán.
- Hết hạn mà không trả → quota nhả lại và người kế tiếp được mời. Trạng thái: `WAITING → OFFERED → CONVERTED` (đã trả) hoặc `EXPIRED` (lỡ); `CANCELLED` khi tự rời.
- **Chống chen ngang**: khi có người đang chờ *vừa với* số vé trống, người mua thường bị từ chối (`409`) — quota vừa nhả thuộc về người đã xếp hàng.
- Mỗi tài khoản một chỗ cho mỗi loại vé và tối đa 5 hàng đợi. Từ chối lời mời (`DELETE /api/waitlist/{id}`) nhả ngay vé đang giữ cho người kế tiếp.

## 7. Khách mời (vé miễn phí)

```mermaid
flowchart TD
    A[Ban tổ chức nhập tối đa 200 khách] --> B{Quota đủ cho cả danh sách?}
    B -- Không --> C[Không phát vé nào]
    B -- Đủ --> D[Phát vé ISSUED giá 0, ký QR]
    D --> E[Gửi email cho khách]
```

`POST /api/manage/events/{id}/guests {ticketTypeId, guests:[{name,email}]}` (tối đa 200): phát thẳng vé `ISSUED` miễn phí (`source = GUEST`, giá 0), trừ vào quota, ký QR và gửi email; vé thuộc tài khoản có email đó.

- **Tất cả hoặc không**: quota không đủ cho cả danh sách thì không phát vé nào.
- Cho phép cả sự kiện nháp; không cho sự kiện đã hủy hoặc đã kết thúc.
- Không tính vào doanh thu; thu hồi bằng `PATCH …/status` như vé thường.
- Danh sách do organizer nhập nên response **không trả QR** của khách.

## 8. Báo cáo cho nhà tổ chức

- `GET /api/manage/events/{id}/report`: theo từng loại vé (quota, đã phát, đang giữ, còn lại, hoàn, void, khách mời, đã vào, doanh thu) và tổng (doanh thu thuần, đã hoàn, tổng giảm giá từ coupon, vé hợp lệ, đã vào, chưa vào). Tiền lấy từ **số tiền các payment thực sự thu/hoàn**, không tính lại từ giá.
- `GET …/attendees.csv` (mỗi vé: loại, người dùng, trạng thái, nguồn, số lượt đã vào, lần vào đầu) và `GET …/payments.csv` (mỗi giao dịch). CSV theo RFC 4180, có BOM UTF-8 (Excel đọc đúng tiếng Việt) và **chống formula injection**: tên/email do người mua nhập, nên ô bắt đầu bằng `= + - @` được thêm dấu `'` để Excel/Sheets không thực thi thành công thức.

## 9. Hủy sự kiện và email

```mermaid
flowchart TD
    A[Hủy sự kiện, kèm lý do] --> B[Dừng bán]
    A --> C[Email cho người giữ vé]
    A --> D[Cổng từ chối: EVENT_CANCELLED]
    A --> E[Vé và thanh toán xử lý riêng: vô hiệu hoặc hoàn tiền]
```

### Hàng đợi email

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> SENT: nhà cung cấp đã nhận
    PENDING --> PENDING: lỗi, thử lại sau 1, 5, 15 phút
    PENDING --> FAILED: hết lần thử hoặc lỗi vĩnh viễn
    PENDING --> SKIPPED: hết hạn hoặc người nhận không được phép
    PENDING --> UNKNOWN: không xác định được đã gửi chưa
```

### Chi tiết

Hủy sự kiện dừng bán và gửi email `EVENT_CANCELLED` cho người giữ vé. Vé đã phát và khoản thanh toán vẫn xử lý riêng.

Mọi email đi qua một hàng đợi bền vững (`notification_deliveries`): chống gửi trùng, thử lại khi lỗi, có hạn mức ngày và tháng. Loại email: xác minh tài khoản, đặt lại mật khẩu, vé, gửi lại vé, vé bị vô hiệu, lời mời từ danh sách chờ, sự kiện bị hủy. Chế độ mặc định `CAPTURE` không gửi ra ngoài. Nhà tổ chức xem trạng thái gửi ở `GET /api/manage/events/{id}/notifications`.

## 10. Quản trị và kiểm toán

- **Người dùng:** ADMIN khóa/mở khóa và cấp role. Đăng nhập sai nhiều lần liên tiếp sẽ khóa tài khoản.
- **Thanh toán:** ADMIN tra cứu giao dịch, xử lý hồ sơ tài chính cần can thiệp (mọi bước chỉ ghi thêm), hoàn tiền bắt buộc có lý do.
- **Kiểm toán:** mọi hành động quan trọng được ghi lại và thu về một nơi; ADMIN tra cứu theo sự kiện, tài nguyên, người thực hiện, mã truy vết; đối soát và xuất dữ liệu. Xem [API kiểm toán](../api/audit-service.md).
