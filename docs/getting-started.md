# Hướng dẫn cài đặt và chạy từng bước

Dành cho người **chưa từng chạy dự án này**: thành viên mới, giảng viên, người đánh giá. Làm theo thứ tự từ trên xuống; mỗi bước có cách kiểm tra kết quả và cách xử lý khi sai. Chỉ cần **Git** và **Docker Desktop**; không cần cài Java hay Node để chạy hệ thống.

Cần sửa code hoặc chạy test: sau khi xong tài liệu này đọc [development.md](development.md). Biến môi trường và vận hành chi tiết: [setup.md](setup.md), [runbook](operations/runbook.md). Thử soát vé bằng điện thoại thật: [mobile-checkin-testing.md](mobile-checkin-testing.md).

## Mục lục

1. [Cần chuẩn bị](#1-cần-chuẩn-bị)
2. [Cài công cụ](#2-cài-công-cụ)
3. [Lấy mã nguồn](#3-lấy-mã-nguồn)
4. [Tạo file cấu hình](#4-tạo-file-cấu-hình-env)
5. [Khởi động](#5-khởi-động)
6. [Kiểm tra hệ thống đã chạy đúng](#6-kiểm-tra-hệ-thống-đã-chạy-đúng)
7. [Đăng nhập và đi thử một vòng](#7-đăng-nhập-và-đi-thử-một-vòng)
8. [Dừng, khởi động lại, cập nhật, gỡ](#8-dừng-khởi-động-lại-cập-nhật-gỡ)
9. [Lỗi thường gặp](#9-lỗi-thường-gặp)
10. [Hỏi nhanh](#10-hỏi-nhanh)

## 1. Cần chuẩn bị

| Hạng mục | Yêu cầu |
|---|---|
| Hệ điều hành | Windows 10/11, macOS hoặc Linux 64-bit |
| RAM | **tối thiểu 8 GB trống** cho Docker (khuyến nghị máy 16 GB) |
| Ổ đĩa | khoảng 10 GB trống (image, thư viện build, dữ liệu) |
| Mạng | cần Internet ở lần chạy đầu để tải image và thư viện |
| Cổng trống trên máy | 5173, 8025, 8086, 8087, 8091, 5436, 9000, 9001, 9092 |
| Phần mềm | **Git** và **Docker Desktop** (Compose v2.24 trở lên) |

Tài khoản cần có: không cần. Hệ thống chạy hoàn toàn trên máy bạn, thanh toán là **giả lập** và email chỉ vào hộp thư giả trên máy, **không gửi ra ngoài**.

## 2. Cài công cụ

### 2.1 Git

- Windows: tải từ <https://git-scm.com/download/win>, giữ tùy chọn mặc định (có kèm **Git Bash**, dùng cho các lệnh `bash` trong tài liệu).
- macOS: `xcode-select --install` hoặc `brew install git`.
- Linux: `sudo apt install git` (hoặc trình quản lý gói của bản phân phối).

Kiểm tra: `git --version` in ra phiên bản.

### 2.2 Docker Desktop

- Tải ở <https://www.docker.com/products/docker-desktop/>, cài, **mở ứng dụng** và đợi biểu tượng cá voi báo *Running*.
- Windows: bật **WSL 2** khi trình cài đặt hỏi (mặc định). Nếu máy báo thiếu ảo hóa, bật *Virtualization* trong BIOS.
- Cấp đủ RAM: Docker Desktop → *Settings → Resources* → Memory **≥ 6 GB** (Windows dùng WSL 2 có thể đặt trong `%UserProfile%\.wslconfig`: `[wsl2]` rồi `memory=8GB`, sau đó `wsl --shutdown`).
- Linux: cài Docker Engine và plugin Compose theo <https://docs.docker.com/engine/install/>; thêm user vào nhóm `docker`.

Kiểm tra:

```bash
docker --version
docker compose version        # phải là v2.24 trở lên
docker run --rm hello-world   # in ra "Hello from Docker!"
```

Lệnh nào báo lỗi thì dừng ở đây và xem mục [Lỗi thường gặp](#9-lỗi-thường-gặp).

## 3. Lấy mã nguồn

Mở **Git Bash** (Windows) hoặc terminal (macOS/Linux):

```bash
git clone https://github.com/SE2026-30-2/reliable-event-ticketing.git
cd reliable-event-ticketing
```

Mọi lệnh sau đây chạy trong thư mục `reliable-event-ticketing` này. Đặt thư mục ở đường dẫn **không có dấu cách hoặc ký tự đặc biệt** để tránh lỗi mount.

## 4. Tạo file cấu hình `.env`

```bash
bash scripts/init-env.sh              # macOS/Linux/Git Bash
```

PowerShell (Windows, không có Git Bash): `.\scripts\init-env.ps1`

Script làm hai việc và **không bao giờ ghi đè** `.env` có sẵn:

1. chép `.env.example` thành `.env`;
2. sinh `NOTIFICATION_TOKEN_KEY` (khóa ngẫu nhiên 32 byte, bắt buộc, không in ra màn hình).

Các giá trị mặc định đã chạy được ngay trên máy cá nhân. Chỉ cần mở `.env` chỉnh khi:

| Tình huống | Làm gì |
|---|---|
| Máy dùng chung hoặc cho người khác truy cập | đổi mọi giá trị `change-me…` thành mật khẩu riêng (Kafka và các khóa dịch vụ cần ≥ 16 ký tự) |
| Không muốn dữ liệu demo | đặt `DEMO_SEED_ENABLED=false` **trước** lần chạy đầu |
| Muốn mua vé mà không cần xác minh email | `TICKETING_REQUIRE_VERIFIED_EMAIL=false` (chỉ máy cá nhân) |
| Cổng bị chiếm | đổi cổng bên trái trong `docker-compose.yml` hoặc tắt chương trình đang dùng cổng đó |

> `.env` chứa mật khẩu: **không commit, không gửi qua chat.** Mật khẩu database và Kafka được ghi vào volume ở lần chạy đầu; đổi chúng sau đó mà không xóa volume sẽ làm dịch vụ không đăng nhập được.

## 5. Khởi động

```bash
docker compose up -d --build
```

Lần đầu mất khoảng **7 đến 10 phút** (tải image, build ba backend và web). Sau đó:

```bash
docker compose ps -a
```

Kết quả đúng sau vài phút:

| Nhóm | Trạng thái |
|---|---|
| `postgres`, `broker`, `zookeeper`, `object-storage`, `mailpit`, `identity-service`, `ticketing-platform`, `audit-service`, `frontend`, `kafka-ui` | `Up … (healthy)` (ứng dụng Java cần tới ~90 giây) |
| `postgres-provision`, `kafka-security-init`, `kafka-provision`, `object-storage-provision`, `offline-key-init` | `Exited (0)` (job khởi tạo chạy một lần, thoát mã 0 là đúng) |
| `demo-seed` | `Up` trong lúc nạp dữ liệu, rồi `Exited (0)` |

Hệ thống đã **tự khởi tạo**: vai trò và database PostgreSQL, migration Flyway, topic và quyền Kafka, bucket ảnh, khóa ký gói offline.

### Dữ liệu demo nạp mất khoảng 15 phút

Web dùng được ngay khi `frontend` healthy, nhưng dữ liệu đẹp (57 sự kiện có ảnh, vé, mã giảm giá, danh sách chờ, soát vé…) được job `demo-seed` nạp dần. Lý do chậm: đăng nhập và đăng ký bị giới hạn 5 lần mỗi phút mỗi IP và job **chờ chứ không nới giới hạn**. Xem tiến độ:

```bash
docker compose logs -f demo-seed
```

Xong khi thấy `"result": "PASS"` rồi container thoát. Chạy lại an toàn: không nạp trùng.

## 6. Kiểm tra hệ thống đã chạy đúng

| Việc | Cách | Kết quả đúng |
|---|---|---|
| Web | mở <http://localhost:5173> | thấy trang chủ EventHub |
| Sức khỏe web | `curl http://localhost:5173/healthz` | `ok` |
| API tài khoản | <http://localhost:8087/swagger-ui.html> | giao diện Swagger |
| API vé | <http://localhost:8091/swagger-ui.html> | giao diện Swagger |
| Hộp thư demo | <http://localhost:8025> | giao diện Mailpit (có thư sau khi nạp dữ liệu) |
| Kafka UI | <http://localhost:8086> | danh sách topic |
| Dữ liệu demo | `bash scripts/demo/seed.sh validate` | `"result": "PASS"` |

Có lệnh nào không đúng: xem [Lỗi thường gặp](#9-lỗi-thường-gặp).

## 7. Đăng nhập và đi thử một vòng

### Tài khoản demo (công khai, chỉ dùng trên máy cá nhân)

| Vai trò | Tài khoản | Mật khẩu |
|---|---|---|
| ADMIN | `admin@ticketing.local` | `Admin@12345` |
| ORGANIZER | `nam.vo@reliableticket.local` (và 14 tài khoản khác) | giá trị `SEED_ORGANIZER_PASSWORD` trong `.env` |
| USER (người mua) | `khach.hang01@example.test` … `khach.hang12@example.test` | giá trị `SEED_USER_PASSWORD` trong `.env` |

### Vòng thử nghiệm đề xuất (khoảng 10 phút)

1. **Mua vé (USER).** Đăng nhập `khach.hang07@example.test` → trang chủ → chọn một sự kiện → chọn vé → thanh toán giả lập. Vào **Vé của tôi** (`/me/tickets`) để xem mã QR. Vé phát hành bất đồng bộ, có thể mất 10 đến 15 giây.
2. **Xem thư.** Mở <http://localhost:8025>: thư xác nhận vé nằm ở đây.
3. **Quản lý sự kiện (ORGANIZER).** Đăng nhập `nam.vo@reliableticket.local` → **Quản lý** (`/manage`): xem sự kiện, loại vé, mã giảm giá `DEMO20`, danh sách chờ, báo cáo.
4. **Đăng ký thiết bị cổng.** Trong trang **Thiết bị cổng** (`/admin/devices`) tạo thiết bị cho một sự kiện; **khóa chỉ hiện một lần**, hãy chép lại.
5. **Soát vé.** Mở `/checkin` (tab ẩn danh khác), dán khóa, chọn cách nhập mã và dán nội dung QR của vé. Lần quét đầu **được chấp nhận**, lần hai báo **trùng**.
6. **Kiểm toán (ADMIN).** Đăng nhập `admin@ticketing.local` → `/admin/audit`: mọi bước trên đều có trong nhật ký tập trung.
7. **Tranh vé đồng thời.** Sự kiện "Demo - Đêm diễn giới hạn 5 chỗ" đã hết chỗ: hệ thống không bán vượt; người đến sau vào danh sách chờ.

Soát vé bằng **điện thoại thật** (camera, mất mạng, đồng bộ lại): làm theo [mobile-checkin-testing.md](mobile-checkin-testing.md).

## 8. Dừng, khởi động lại, cập nhật, gỡ

| Việc | Lệnh | Dữ liệu |
|---|---|---|
| Tạm dừng | `docker compose stop` | giữ |
| Chạy tiếp | `docker compose start` hoặc `docker compose up -d` | giữ |
| Gỡ container | `docker compose down` | **giữ** (volume còn) |
| Cập nhật code mới | `git pull` rồi `docker compose up -d --build` | giữ; so `.env` với `.env.example` để thêm biến mới |
| Xem log | `docker compose logs -f ticketing-platform` | |
| **Xóa sạch để làm lại từ đầu** | `docker compose down -v` | **xóa toàn bộ**: database, khóa ký vé, ảnh, trạng thái demo |

> `down -v` chỉ dùng trên máy cá nhân khi muốn dựng lại từ trống. Mất khóa ký vé nghĩa là mọi QR đã phát thành không hợp lệ. Sau khi xóa, chạy lại bước 4 nếu cần (`.env` vẫn còn) và bước 5.

Gỡ hẳn khỏi máy: `docker compose down -v`, rồi xóa thư mục dự án. Xóa image dự án: `docker image rm identity-service:local ticketing-platform:local audit-service:local reliable-event-ticketing-frontend:local demo-seed:local`.

## 9. Lỗi thường gặp

| Triệu chứng | Nguyên nhân và cách xử lý |
|---|---|
| `docker: command not found` hoặc `Cannot connect to the Docker daemon` | Docker Desktop chưa cài hoặc chưa mở; mở ứng dụng và đợi *Running* |
| `docker compose` báo `unknown shorthand flag` hoặc `!override` không hợp lệ | Compose quá cũ; cập nhật Docker Desktop (cần Compose v2.24+) |
| `set IDENTITY_DB_PASSWORD in .env` (hoặc biến khác) | chưa có `.env` hoặc thiếu biến; chạy lại bước 4, so với `.env.example` |
| `port is already allocated` hoặc `bind: address already in use` | cổng 5173, 8087, 8091, 5436, 9092, 8086, 8025 hoặc 9000 đang bị chương trình khác dùng; tắt nó, hoặc `docker ps` xem có stack cũ chưa dừng |
| `identity-service` hoặc `ticketing-platform` khởi động lại liên tục, log nhắc `NOTIFICATION_TOKEN_KEY` | khóa chưa sinh hoặc sai độ dài; chạy `bash scripts/init-env.sh` (nó chỉ sinh khi khóa còn là giá trị mẫu) |
| Build dừng khi tải thư viện | mạng chập chờn; chạy lại cùng lệnh `docker compose up -d --build` |
| Máy rất chậm, container bị tắt (`Exited (137)`) | thiếu RAM; tăng bộ nhớ cho Docker Desktop (mục 2.2), đóng ứng dụng nặng |
| Đăng nhập hoặc đăng ký trả `429` | giới hạn 5 lần mỗi phút mỗi IP; chờ một phút rồi thử lại |
| Đặt vé trả `403` | email chưa xác minh: mở thư xác minh ở <http://localhost:8025> và bấm liên kết |
| Đặt vé trả `409` | hết vé, hoặc đang có người trong danh sách chờ |
| Tải ảnh bìa trả `503` | `docker compose run --rm object-storage-provision` |
| Web trống, chưa có sự kiện | job `demo-seed` đang nạp; xem `docker compose logs -f demo-seed`. Dòng "already holds data" nghĩa là stack đã có dữ liệu khác (đặt `DEMO_SEED_ALLOW_EXISTING=true` nếu chủ ý) |
| `ticketing-platform` báo lỗi Flyway phiên bản 27 | database từ bản cũ: [setup.md](setup.md#nâng-cấp-từ-bản-cũ-lỗi-flyway-phiên-bản-27); không xóa volume |
| Windows: script `.sh` báo `\r: command not found` | file bị đổi sang CRLF (bản clone cũ trước khi `.gitattributes` ép LF cho `*.sh`); chạy `git add --renormalize .` hoặc clone lại, hoặc dùng PowerShell `init-env.ps1` |
| Điện thoại không bật được camera | camera chỉ chạy trên HTTPS: [mobile-checkin-testing.md](mobile-checkin-testing.md) |

Vẫn không rõ nguyên nhân: `docker compose logs --tail 100 <tên-dịch-vụ>` rồi đối chiếu [runbook](operations/runbook.md#4-sự-cố-thường-gặp).

## 10. Hỏi nhanh

**Có tốn tiền hay gửi email thật không?** Không. Thanh toán MOCK/FREE (VNPay tắt), email chỉ vào Mailpit trên máy.

**Mất bao lâu để có hệ thống đầy đủ?** Khoảng 10 phút để web chạy và thêm khoảng 15 phút để dữ liệu demo nạp xong, lần đầu. Các lần sau chỉ vài chục giây.

**Chạy lại có nạp trùng dữ liệu không?** Không. Job demo nhận ra đã nạp và chỉ kiểm tra.

**Có dùng được trên máy đang chạy hệ thống khác cùng cổng không?** Không; cổng mặc định phải trống. Muốn chạy song song, dùng tên project và lớp cấu hình riêng như mô tả trong [fresh-clone-verification.md](operations/fresh-clone-verification.md#cách-kiểm-tra-để-làm-lại).

**Dùng cho môi trường thật được không?** Không với cấu hình demo này: tài khoản demo công khai, thanh toán giả lập, chưa dự phòng. Hướng dẫn triển khai: [operations/dev-deployment.md](operations/dev-deployment.md).

**Gỡ lỗi sâu hơn, sửa code, chạy test?** [development.md](development.md) và [qa/testing.md](qa/testing.md).
