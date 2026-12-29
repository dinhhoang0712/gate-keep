# Xác minh vai trò và quyền — BA v2.1.1

Mức độ: AS-IS repository + PostgreSQL hiện có; không seeding, không đổi dữ liệu. BA được lấy từ `docs/ba/requirements.json`, `docs/ba/permissions.json` và các tài liệu vai trò chính.

## Kết luận chính

1. **Vai trò tài khoản thực tế:** `USER`, `ORGANIZER`, `ADMIN`. Không có enum Java riêng; vai trò là `Set<String>` và DTO cập nhật vai trò chỉ cho phép regex `USER|ADMIN|ORGANIZER`.
   - Nguồn: `backend/identity-service/src/main/java/com/ticketing/identity/domain/model/User.java:31`, `.../UserEntity.java:54`, `.../UpdateRolesRequest.java:8`, `.../UserApplicationService.java:66,102`.

2. **Actor không có vai trò tài khoản:** Guest/Khách công khai; Buyer là vai trò nghiệp vụ, không phải JWT role; Staff là identity của thiết bị qua `X-Device-Key`; scheduled/system jobs; VNPay; email provider. Những actor này không đồng nhất với role tài khoản.
   - Nguồn: `docs/ba/12-Role-Permission.md:5`, `docs/ba/05-Use-Cases.md:53,65,89,115,151`, `.../CheckinController.java:18`, `docs/ba/02-Stakeholders.md:8-24`.

3. **Một account có nhiều role:** Có. `user_roles` có khóa (`user_id`, `role`), role set được thay thế hoặc grant/revoke là tập hợp độc lập.
   - Nguồn: `backend/identity-service/src/main/resources/db/migration/V1__init.sql:25-30`, `User.java:31-33`, `AdminUserApplicationService.java:70-72`, `UpdateUserRolesUseCase.java:7`.

4. **Role có phân cấp hay độc lập:** Thực tế độc lập; không có kế thừa trong code. Dev seed bootstrap tạo `ADMIN + USER`, nhưng admin không được phép kế thừa USER chỉ nhờ role hierarchy. Organizer/User cũng là các role riêng biệt.
   - Nguồn: `.../db/dev-seed/V2__seed_admin.sql:25-38`, `JwtAccessTokenIssuer.java:59`, `SecurityConfig.java:102-130`.

5. **ADMIN có mua vé?** Có, vì endpoint reservation/payment/waitlist chỉ yêu cầu JWT hợp lệ và các use-case kiểm tra owner. Có thêm gate email verification cho reserve/waitlist. ADMIN không bị loại khỏi purchase.
   - Nguồn: `backend/ticketing-platform/src/main/java/com/ticketing/shared/config/SecurityConfig.java:118-129`, `.../catalog/web/TicketController.java:59,70`, `.../catalog/web/WaitlistController.java:38,54`.

6. **ORGANIZER có mua vé?** Có. Không có role guard chặn organizer khỏi buyer endpoints; nếu account có role `ORGANIZER` hoặc `USER+ORGANIZER`, tài khoản vẫn hoạt động như buyer khi verified.
   - Nguồn: `TicketController.java:59-70`, `WaitlistController.java:38-54`, `SecurityConfig.java:118-129`.

7. **Ai tạo/quản lý sự kiện:** `ADMIN` hoặc `ORGANIZER` được phép create. Organizer chỉ manage event có `organizer_id` trùng email chủ tài khoản; Admin manage mọi event.
   - Nguồn: `SecurityConfig.java:105-110`, `EventController.java:40-64`, `EventAccessApplicationService.java:23-38`.

8. **Ai quản lý account/role:** Chỉ `ADMIN` qua `/api/user/admin/**`.
   - Nguồn: `identity/.../SecurityConfig.java:102`, `AdminUserController.java:51-58`.

9. **Ai vận hành check-in:** Scans chỉ xác thực bằng device credential `X-Device-Key`, không dùng JWT account. `ORGANIZER`/`ADMIN` tạo, list, revoke device và xem dashboard theo phạm vi.
   - Nguồn: `CheckinController.java:18-35`, `CheckinDeviceController.java:35-75`, `CheckinDashboardController.java:20-35`, `SecurityConfig.java:111-115`.

10. **Có cần employee role riêng không:** Không. BA xem Staff là `Staff device`, không có role `EMPLOYEE`/`STAFF` trong account role catalog. Vận hành kiểm soát thực thi qua admin/organizer management + active scoped/global device key.

11. **Web hỗ trợ:** PUBLIC; USER/verified buyer; ORGANIZER; ADMIN; device check-in page. Web route role guard là visibility guard, backend mới là authority enforcement.
   - Nguồn: `frontend/src/routes/AppRoutes.jsx:40-62`, `PrivateRoute.jsx:12-23`, `Header.jsx:13-34`, `permissions.js:1-6`.

12. **Mobile hỗ trợ:** PUBLIC/login/profile/tickets; manager tab cho `ADMIN|ORGANIZER`; admin screen chỉ `ADMIN`; check-in không phải JWT role, nhập device key và QR.
   - Nguồn: `mobile/src/app/(tabs)/_layout.tsx:7-8,43-70`, `manage.tsx:156-158`, `admin.tsx:47-49`, `checkin.tsx:27-34`, `ui-kit.tsx:411-438`.

## Mô hình trạng thái account

- `ACTIVE` cho phép protected operations khi role/ownership hợp lệ.
- `LOCKED` bị Identity filter và login reject.
- `emailVerified=true/false` là field riêng, không nằm trong account status.
- Password reset clears LOCKED/failed attempts; admin có thể ACTIVE/LOCKED account.
- Nguồn: `UserStatus.java:1-10`, `User.java:35-47`, `UserApplicationService.java:112-145,244-260`, `AdminUserApplicationService.java:52-64`.

## Email verification

- Đăng ký tạo `ACTIVE USER`, `emailVerified=false`.
- Cần email verified cho reserve, waitlist và policy BA yêu cầu payment tạo mới.
- `owner profile/refresh/logout/recovery` và đọc/resolve existing payment obligation không bị khóa bởi unverified.
- Chỗ khác biệt: ticketing payment controller/service hiện không gọi `requireVerifiedEmail`; nó chỉ kiểm tra ownership. Xem `PaymentController.java:38-42`, `CreatePaymentRequestApplicationService.java:55-70`.
- Nguồn BA: `PD-08` tại `docs/ba/20-Policy-Decisions.md:16`, `docs/ba/requirements.json:2410,2544`.

## Ownership

- Event: organizer ownership là `organizer_id=email chủ account`; Admin được mọi event.
- Reservation/ticket/waitlist: ownership là normalized JWT subject email trong `ownerEmail`.
- Ticket detail: owner hoặc Admin; wrong ownership 404.
- Device: organizer/device bound event; Admin global devices.
- Nguồn: `Event.java:26-27`, `Ticket.java:22-24`, `WaitlistEntry.java:21`, `TicketController.java:62-109`, `CheckinDeviceController.java:35-75`.

## Dữ liệu PostgreSQL hiện có

| Database | Accounts/ownership summary |
|---|---|
| `identity_service` | 1 account: ACTIVE, verified, role set `ADMIN+USER`. |
| `wp01_identity_20261210` | 8 accounts: 6 ACTIVE / 2 LOCKED; 1 verified / 7 unverified; role set 1 `ADMIN+USER`, 7 `USER`; không có account nào có role `ORGANIZER`. |
| `ticketing_platform` / `wp01_ticketing_20261210` | 0 event, 0 ticket, 0 owner, 0 check-in device. |

Schema role: `users.status`, `users.failed_login_attempts`, `users.email_verified`, `user_roles(user_id, role)`. `user_roles` không tham chiếu role enum/reference table và không có DB constraint giới hạn tên role.
Nguồn: `V1__init.sql:3-30`; phân phối được truy vấn aggregate read-only trên các container `postgres-identity-service` và `postgres-ticketing-platform` vào 10/12/2026.

## Chênh lệch BA/implementation

| Chủ đề | BA v2.1.1 | Thực tế | Mức |
|---|---|---|---|
| Role catalog | USER/ORGANIZER/ADMIN, Buyer/Staff là actor | Đúng 3 account roles; dev seed chỉ có ADMIN+USER | Đúng phần role |
| Multi-role | Có thể? Chưa explicit, nhưng role set + seed cho thấy role không exclusive | Set many-to-many hỗ trợ nhiều role | Tương thích |
| Role hierarchy | Không | Không có inheritance | Đúng |
| Final ADMIN protection | Throttle 15 phút; 429; không lock final ADMIN; admin guard role/status last admin | `AccountLockoutRecorder` locks mọi account tại attempt 5; admin update không kiểm tra last ADMIN | **MISMATCH** |
| Admin/organizer purchase | Verified own | Cả hai được authenticated; verified gate ở reserve/waitlist | Hầu hết đúng; payment mới chưa trực tiếp gate |
| New payment verification | Owner ACTIVE + email verified | Không có kiểm tra verified trong payment service/controller; ownership được kiểm tra | **MISMATCH** |
| Employee role | Không cần; Staff=device | Không có employee role | Đúng |
| Current authority | ACTIVE + role + emailVerified lấy từ DB | Identity authority filter re-fetches DB và replaces authentication | Đúng |
| Current database | Dataset chưa được xác nhận | WP01 có 8 account nhưng chưa có ORGANIZER, event, ticket, device | Cần bổ sung dataset theo mục đích |

## Đề xuất dataset BATCH-02 — chưa seed

1. Giữ 1 `ACTIVE/verified` account có `ADMIN+USER` làm admin chính.
2. Thêm ít nhất 1 account `ADMIN+USER` phụ để test multi-admin, nếu scope test cuối admin cho phép.
3. Thêm account `ORGANIZER+USER` verified và account `ORGANIZER+USER` unverified.
4. Thêm account `USER` verified và `USER` unverified.
5. Thêm `LOCKED` account để test 423; account LOCKED không cần ticket ban đầu.
6. Không tạo role `STAFF`/`EMPLOYEE`; device identities riêng, 1 device scoped event và 1 global nếu test admin.
7. Không seed trước khi đóng các mismatch BA/implementation hoặc nhận quyết định test về payment email verification/final-admin.
