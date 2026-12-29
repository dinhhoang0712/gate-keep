# Dev Upgrade Plan V27-V29 (WP-D1) - readiness, NOT an authorization

Date: 2026-12-17. Scope: investigation and plan only. Nothing was built, deployed, restarted or written to a database. No secret values appear here (only variable names). Deployment control owner: **UNKNOWN** (see section 6).

Evidence sources: `docker ps`/`docker images` (read-only), `git status`/`git diff`, `docker-compose.yml`, `.env.example`, `docker/dev/*`, `scripts/audit-cutover/*`, `docs/dev-deployment.md`, `docs/design/batch-08/41-*`, `42-*`, `docs/postgres-migration.md`, migration register.

## 1. Delta: Dev (running) vs working tree

| Component | Dev now | Working tree | Needs new image |
|---|---|---|---|
| ticketing-platform | `ticketing-platform:b08`, Flyway V26 | migrations to V29; BATCH-09..12 code (coupon/bundle/waitlist, notification worker, reporting, guest idempotency) | YES |
| identity-service | `identity-service:dev-rev2`, V8 | no new migration (still V8); sealing of verification/reset tokens (`TokenSealerPort`, `AesGcmTokenSealer`), changed `EmailVerificationRequestedEvent` / `PasswordResetRequestedEvent`, `UserApplicationService`; new properties `notification.token-encryption.key` / `key-id` | YES (fails to start without a valid 32-byte key) |
| audit-service | `audit-service:b08`, V4 | no source change; consumes `audit-contract` whose `payload-allowlist.json` gained `coupon_id` (two entries) | YES (rebuild; old image would not know `coupon_id`) |
| frontend | `reliable-event-ticketing-frontend:b08` | only `MyTickets.jsx` modified (3+/2-) | optional; decide with TL (WP-BE-02 `TicketResponse.event` is consumed by FE) |
| docker-compose.yml | base | +13 lines: `NOTIFICATION_TOKEN_KEY`(+`_ID`) on identity and ticketing; ticketing `MAIL_MODE`, `MAIL_REPLY_TO`, `MAIL_RECIPIENT_ALLOWLIST`, `MAIL_ALLOW_ANY_RECIPIENT`, `MAIL_STARTTLS_REQUIRED`, `NOTIFICATION_WORKER_ENABLED`, `NOTIFICATION_DAILY_LIMIT`, `NOTIFICATION_MONTHLY_LIMIT` | shared contract change |

New migrations (ticketing only, all additive, none edits an applied file):
- V27 `notification_deliveries` (durable mail queue, UNIQUE dedup_key, status CHECK, partial indexes).
- V28 `guest_invite_requests` (PK event_id + idempotency_key, FK events).
- V29 `event_view_log` (PK event_id + view_id, FK events, index on viewed_at). `event_views` untouched.
Grants: `provision-service-roles.sh` sets `ALTER DEFAULT PRIVILEGES FOR ROLE <owner> ... GRANT SELECT,INSERT,UPDATE,DELETE ON TABLES TO <runtime>`, so `ticketing_runtime` should receive DML on tables created by Flyway as `ticketing_app`. To be verified on a copy (gate G4), not assumed.

New env variables (`.env.example` diff; names only):
- REQUIRED, no default (compose `:?`): `NOTIFICATION_TOKEN_KEY` (same value in identity and ticketing, base64 of exactly 32 bytes). Dev `.env` already has the variable names present (grep count 2, values not read).
- Defaulted: `NOTIFICATION_TOKEN_KEY_ID` (k1), `MAIL_MODE` (CAPTURE), `MAIL_REPLY_TO`, `MAIL_RECIPIENT_ALLOWLIST`, `MAIL_ALLOW_ANY_RECIPIENT` (false), `MAIL_STARTTLS_REQUIRED` (false), `NOTIFICATION_WORKER_ENABLED` (true), `NOTIFICATION_DAILY_LIMIT` (90), `NOTIFICATION_MONTHLY_LIMIT` (2900). Application-only (not in compose): `NOTIFICATION_WORKER_POLL_MS`, `_BATCH_SIZE`, `_LEASE_SECONDS`.
- Behaviour changes: `spring.mail.host` default changed from the Mailtrap sandbox to `localhost`; mail body template for ticket-issued has new placeholders; legacy `TicketEmailDeliveryPort/Adapter` deleted (unstaged deletions) and replaced by the notification delivery worker.
- **Dev `.env` currently has `MAIL_MODE=SMTP`** (value read, it is not a secret). With SMTP the worker can send to real addresses once started; see risk R3.

Git state: ~120 dirty entries, mixed B09-B12 + WP-BE work, nothing committed, `CLAUDE.md` untracked, 3 files deleted unstaged.

## 2. Packaging findings

| # | Finding | Evidence | Severity |
|---|---|---|---|
| P1 | Dockerfiles are correct for a reactor build: context `./backend`, COPY of root `pom.xml`, all four module poms, `audit-contract/src` and own `src`; `mvn -pl <svc> -am -DskipTests package`. `audit-contract` is built in-reactor, not from `~/.m2`. | `backend/*/Dockerfile` lines 6-12; `backend/pom.xml` modules list | OK (no defect) |
| P2 | Jar glob `COPY ... target/*.jar app.jar` is safe only while one jar exists per module. Currently exactly one jar each (no `-plain`). Not a defect today; a future `classifier`/plain jar would break COPY (multiple sources to a file). | `ls backend/*/target/*.jar` shows 4 single jars | Low, watch |
| P3 | `audit-contract` change affects THREE images (identity, ticketing, audit). Rebuilding only ticketing leaves audit-service on the old allowlist, which risks rejecting envelopes with `coupon_id`. All three must be rebuilt from the same snapshot. | allowlist diff; identity/audit/ticketing all depend on audit-contract (B08 doc 41 says same for AE-OFF) | HIGH |
| P4 | Official build path is `scripts/audit-cutover/dev-build.sh <snapshot-dir> <tag>` from a FROZEN snapshot (not the live tree). The working tree is dirty and mixed; no acceptance snapshot for B09-B12 exists yet in the repo (B08 used `acceptance-b08`). The wrapper `dev-compose.sh` refuses `build`/`--build`. | `docs/dev-deployment.md` section 3; `dev-build.sh` header; README in `docker/dev` | HIGH (blocker) |
| P5 | `docker-compose.yml` base uses `image: *:local`; Dev pins tags through git-ignored `docker/dev/compose.local.yml` (ticketing `b08`, audit `b08`, frontend `b08`, identity `dev-rev2`). The new tags must be written there (machine-specific file, outside git) or `up` would recreate from `:local`. Also `compose.local.yml` mounts the B08 bundle signing key and keeps `TICKETING_CHECKIN_OFFLINE_*` env; these must be preserved. | `docker/dev/compose.local.yml`, `.gitignore:311` | HIGH |
| P6 | `identity-service/pom.xml` adds a surefire (and a second, failsafe-like) `environmentVariables` block with a TEST-ONLY literal base64 key. Not used at runtime, but a committed key-looking literal will trip secret scanners; confirm it is intentional. | `git diff backend/identity-service/pom.xml` | Low |
| P7 | `.dockerignore` excludes `**/.env*`, `**/*.pem`, `**/*.dump`, `**/target`: no secret/backup leakage into build context. | `backend/.dockerignore` | OK |
| P8 | CRLF: git warns LF->CRLF for several files (incl. both `application.properties`). Shell scripts mounted into containers are already run through `tr -d '\r'`; Java/properties unaffected. Confirm `.gitattributes` covers `*.sh`. | git warnings; compose `command: tr -d '\r'` | Low |
| P9 | Not verified here (no build allowed): that the working tree compiles and that `-DskipTests package` succeeds with the deleted `TicketEmailDelivery*` files. Needs gate G1. | - | Unknown |

## 3. Pre-flight checklist (run only when authorized)

- [ ] Written authorization from Owner/TL naming the deployment control owner (R1) and the scope (ticketing V27-V29, identity, audit, frontend yes/no).
- [ ] Acceptance snapshot of the exact tree to deploy (copy outside the live tree; manifest/hash recorded, like `ACCEPTANCE-SNAPSHOT-B08.txt`). Working-tree changes after snapshot are NOT deployed.
- [ ] `docker compose --env-file .env.example config --quiet` (static) and `scripts/audit-cutover/dev-compose.sh config --quiet` (real env, prints nothing secret).
- [ ] `.env`: confirm `NOTIFICATION_TOKEN_KEY` is a real 32-byte base64 value (not the `GENERATE_WITH_...` placeholder): `node backend/ticketing-platform/scripts/check-mail-env.mjs <file>` style check or a length test that prints only OK/FAIL. Decide `MAIL_MODE` (R3) and set `NOTIFICATION_WORKER_ENABLED=false` for first start if SMTP is kept.
- [ ] Record rollback targets (images already exist; do not delete): `ticketing-platform:b08` (7993c35bb7d1), `identity-service:dev-rev2` (b4730bd055f6), `audit-service:b08` (d8606e7de841), `reliable-event-ticketing-frontend:b08` (efcb683311b3). Add explicit tags that cannot be overwritten, e.g. `docker tag ticketing-platform:b08 ticketing-platform:rollback-pre-v27`, same for the other three. Back up `docker/dev/compose.local.yml` to `compose.local.yml.before-v27`.
- [ ] Backup (fresh, immediately before deploy; an earlier set exists in `D:/Dev/project-backups/b09-b10-b11-pre-deploy/` dated 2026-12-17 14:45 and must be treated as stale once any write happens). Preferred: `scripts/audit-cutover/backup-and-verify.sh` (3 DBs + globals, restore test, row counts, SHA-256). Manual template without credentials (password is read from the container's own environment, never typed or echoed):
  `docker exec postgres sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -U postgres -Fc ticketing_platform' > D:/Dev/project-backups/<set>/ticketing_platform-<UTC-ts>.dump` (repeat for `identity_service`, `audit_service`; `pg_dumpall --globals-only` for roles). Then `sha256sum` each file and record `SELECT count(*)` per table before/after.
- [ ] Record baseline: `flyway_schema_history` max version per DB (read-only SELECT), `docker ps` health, Kafka consumer lag, outbox/source-ledger pending counts.
- [ ] Confirm disk space for build cache and dumps; confirm no QA stack (`qa-b09/*` images/containers) is mistaken for Dev.

## 4. Upgrade steps (ordered) and rollback

Upgrade (all through `scripts/audit-cutover/dev-compose.sh`; never `down`, `-v`, prune, `--remove-orphans`):
1. Freeze snapshot; run gates G1-G6 on it.
2. `dev-build.sh <snapshot> <tag>` (e.g. `b13u`): builds identity, ticketing, audit, frontend with the new tag; `:local` never overwritten.
3. Backup + baseline (section 3).
4. Edit `docker/dev/compose.local.yml` to the new tags (keep volumes and B08 key mount).
5. `dev-compose.sh config --quiet`.
6. Deploy order (additive-first, `up -d --no-deps <svc>` one at a time, wait healthy):
   a. audit-service (accepts the new allowlist; no schema change).
   b. identity-service (needs key; still V8). Note: identity must seal tokens with the SAME key the ticketing worker uses to unseal, so a and b should not lag far behind c; in-flight unsealed events published by the old identity are a compatibility question for gate G5.
   c. ticketing-platform (Flyway applies V27, V28, V29 on start; expect "validated 29 migrations").
   d. frontend (only if included).
7. Verify: all healthy; `flyway_schema_history` shows 27-29 success on ticketing; row counts of existing tables unchanged; actuator health 200; `/internal/...` via NGINX 404; unauthenticated admin audit endpoint 401; one register/verify-email round trip in CAPTURE (no real mail); audit ledger -> relay -> central still flows; notification_deliveries receives a row; check runtime role DML on the 3 new tables.
8. Record evidence and update registers (done by Coordinator, not by this plan).

Rollback:
- App only (preferred; schema is additive): set `compose.local.yml` back to the rollback tags (`ticketing-platform:b08`, `identity-service:dev-rev2`, `audit-service:b08`, frontend `b08`) or restore `compose.local.yml.before-v27`, then `dev-compose.sh up -d --no-deps <svc>`. Old code ignores V27-V29 tables. Caveats: queued `notification_deliveries` rows stay unsent; identity events already published with sealed tokens cannot be consumed by the old ticketing mail path (users re-request links).
- Data: restore from the verified pre-deploy dumps only on explicit Owner decision (loses data written after backup); follow `docs/postgres-migration.md` restore pattern (`--single-transaction`), never delete volumes.
- If Flyway fails mid-way on V27-V29: each is a single DDL file in a transaction; fix forward with V30 (never edit V27-V29 after any attempt applied them). V30 is not allocated.
- Stop the notification worker without rollback: `NOTIFICATION_WORKER_ENABLED=false` and `up -d --no-deps ticketing-platform`.

## 5. Test gates before deploy (focused, per memory rule: no full regression)

- G1 Build: from `backend`, `.\mvnw.cmd -B -ntp -pl ticketing-platform -am verify`, same for `identity-service` and `audit-service` (reactor, includes audit-contract). Must run on the frozen snapshot. Not run in WP-D1.
- G2 Unit/focused: audit-contract `ReservationCouponIdContractTest`; identity `AesGcmTokenSealerTest`, `UserApplicationServiceTest`; ticketing `AesGcmTokenSealerTest`, `MailSafetyPolicyTest`, `MailFailureClassifierTest`, `CouponInvalidErrorCodeTest`, `TicketResponseTest`, `WaitlistControllerVerifiedEmailTest`.
- G3 Integration (Testcontainers/PostgreSQL, special tests only): `Batch09CouponBundleWaitlistIT`, `Batch09WaitlistApiIT`, `Batch10NotificationIT`, `Batch11QueryPlanIT`, `Batch11ReportingIT`, `TicketEmailKafkaIT`. WP-BE-02 PostgreSQL IT is still pending.
- G4 Migration on a COPY: restore the fresh dump into a throwaway DB (or isolated QA stack, `scripts/qa-b10-isolated.ps1` / `docker/qa/compose.b09.yml`), run Flyway V27-V29 as `ticketing_app`, check `ticketing_runtime` DML grants and that existing counts are unchanged. Not against Dev.
- G5 Cross-service compatibility: old identity event (unsealed) vs new ticketing listener, and new sealed event vs worker; behaviour must be defined (reject, skip, or handle) before choosing deploy order.
- G6 Config: `docker compose --env-file .env.example config --quiet`; `dev-compose.sh config --quiet`; startup refusal tests (CAPTURE with non-capture host, missing/invalid key).
- G7 Frontend (only if shipped): `npm ci`, `npm run lint`, `npm run test:unit`, `npm run build`.
- G8 Security/data-integrity review of the notification payload clearing and token sealing (TL).

## 6. Risks and decisions needed

| ID | Risk / question | Decision owner |
|---|---|---|
| R1 | Deployment control owner is UNKNOWN. B08 was deployed under explicit Owner authorization; no equivalent exists for V27-V29. | Owner/TL |
| R2 | No frozen acceptance snapshot for B09-B12 + WP-BE; working tree is mixed, uncommitted and unvalidated (P4, P9). Which scope is the release (B09-B12 all, or subset)? Commit/tag policy (no commit without Owner). | TL/Owner |
| R3 | Dev `.env` has `MAIL_MODE=SMTP`. Upgrade could start real mail sending from the worker (identity mails now flow through ticketing). Choose CAPTURE for Dev or confirm allowlist/quota; first start with worker disabled. Real sending needs Owner permission per `.env.example`. | Owner |
| R4 | Token key: generation, storage outside repo, rotation impact (unsent verification/reset mails become undeliverable). Same key in both services. | TL |
| R5 | Deploy order and in-flight events across identity/ticketing (G5); possible short window with unreadable tokens. | TL |
| R6 | Migration grants for the runtime role on V27-V29 not yet proven (G4). If missing, a V30 grant migration is required. | TL |
| R7 | Compose/.env.example changes are shared contracts; confirm they are approved. | TL |
| R8 | Frontend included or not; `MyTickets.jsx` change needs FE gate. | TL |
| R9 | Rollback accepts orphan `notification_deliveries` rows and lost audit-allowlist alignment if only partial images are rolled back; roll back all three backend images together. | TL |
| R10 | Deployment from a Windows host with bind-mounts/CRLF; earlier "recreate postgres on first full up" caveat in `docs/dev-deployment.md` section 4: use `--no-deps` per service, never a full `up`. | Deployment owner |

Not done in WP-D1: no build, no compose up/down/restart, no DB access, no edits to compose, `.env*`, source or registers.

---
## 7. Execution log (CLAUDE MASTER, 2026-12-17; DEC-M10)

| Gate | Kết quả | Bằng chứng |
|---|---|---|
| G1 build (`-DskipTests package`, 3 service qua reactor) | PASS | BUILD SUCCESS, log scratchpad `g1-build.log` |
| G2 test mục tiêu | PASS 48/48 | audit-contract 3, identity 23, ticketing 22 |
| G3 IT (Testcontainers, cô lập) | PASS | Batch06Closure 13, B09 CouponBundleWaitlist 6, B09 WaitlistApi 4, B10 Notification 27, B11 QueryPlan 1, B11 Reporting 13, TicketEmailKafkaIT 4 |
| G4 migration trên bản sao dữ liệu Dev (dump → DB tạm `g4_copy` → áp V27–V29 bằng role `ticketing_app`) | PASS | Bảng mới thuộc `ticketing_app`; `ticketing_runtime` có SELECT/INSERT/UPDATE/DELETE trên cả 3 (default ACL); số dòng bảng cũ không đổi; DB tạm đã xóa. **R6 đóng: không cần V30 cấp quyền** |
| G5 tương thích identity↔ticketing | PASS (mức mã) | `UserNotificationApplicationService` nhận cả `token` (cũ, tự seal) lẫn `tokenCiphertext`. Ticketing b08 KHÔNG đọc được token đã seal ⇒ **đổi thứ tự deploy: audit → ticketing → identity** (R5 đóng) |
| G6 config | PENDING | chạy `dev-compose.sh config --quiet` sau khi sửa compose.local.yml |
| G7 frontend | N/A — frontend KHÔNG nằm trong đợt này (R8: giữ `frontend:b08`; WP-DS1 đang sửa dở cây FE) | |
| G8 review bảo mật | MASTER review mức mã: key 32 byte hợp lệ trong `.env` (không in giá trị) | |

Quyết định phạm vi: backend 3 image (audit, ticketing, identity), tag `b13u`, build từ snapshot `D:/Dev/project/reliable-event-ticketing-acceptance-b13u` (853 file, manifest `MANIFEST-B13U.txt`, sha tóm tắt 265DC58B80442608). Snapshot lấy sau G1–G3; không có thay đổi backend nào giữa chừng (WP-DS1 chỉ sửa frontend).
Mail trên Dev: override trong `docker/dev/compose.local.yml` (git-ignored): `MAIL_MODE=CAPTURE`, `SPRING_MAIL_HOST=localhost`, `MAIL_ALLOW_ANY_RECIPIENT=false`, `NOTIFICATION_WORKER_ENABLED=false` (hàng đợi ghi nhưng không gửi). Hệ quả: người dùng mới trên Dev chưa nhận được email xác minh cho đến khi có hộp thư capture.

### 7.1 Deploy thực tế (2026-12-17 ~17:25–17:32 ICT, DEC-M10)
- Backup trước deploy: `D:/Dev/project-backups/b13u-pre-deploy/` (3 DB `-Fc` + globals + SHA256; `pg_restore -l` đọc được cả 3). Dump riêng G4: `D:/Dev/project-backups/g4-pre-v27/`.
- Rollback tag: `*:rollback-pre-v27` cho ticketing/identity/audit/frontend; `docker/dev/compose.local.yml.before-v27` và `D:/Dev/project-secrets/dev-auth3.env.before-v27`.
- Sửa `compose.local.yml` (tag b13u + override mail CAPTURE/worker off) và thêm `NOTIFICATION_TOKEN_KEY(+_ID)` vào `dev-auth3.env` (khóa sinh mới 32 byte, không in). `dev-compose.sh config --quiet` OK (G6).
- Thứ tự: audit → ticketing → identity (`up -d --no-deps` từng service). Cả 3 healthy, 0 ERROR trong log.
- Flyway: ticketing V26→**V29** ("Successfully applied 3 migrations"); identity V8; audit V4. Frontend giữ `b08`.
- Smoke qua NGINX: `/internal/*` 404; `/api/manage/.../analytics|report`, `/api/my/tickets`, `/api/admin/payments`, `/api/admin/audit/events`, `payment/capabilities` không token → 401 (analytics trước là 404 ở b08); `GET /api/event` 200; `jwks` 200; `POST views` 204.
- Vòng email: đăng ký tài khoản thử `b13u-smoke-*@example.com` → 201 → hàng `EMAIL_VERIFICATION` PENDING trong `notification_deliveries` (attempts 0, không gửi vì worker off), token trong payload dài 102 ký tự (dạng đã seal, không phải token thô; chưa giải mã để xác nhận). Tài khoản thử ghi ở `b13u-pre-deploy/smoke-accounts.txt`.
- Audit: `audit_delivery_state` 1342 PUBLISHED, 0 outbox chưa publish; 0 ERROR audit-service.
- **Chưa xác minh:** consumer lag Kafka (lệnh CLI timeout), gửi/nhận email end-to-end (worker tắt có chủ đích), kiểm tra hành vi `UNKNOWN` khi SMTP lỗi, đăng nhập bằng tài khoản thật có quyền (R4).
- **Trạng thái: DEPLOYED (backend 3 service) — chưa ACCEPTED.** Working tree sau snapshot có thể khác snapshot (WP-BE-A, WP-DS1 đang sửa): những thay đổi đó KHÔNG nằm trên Dev.

### 7.2 Deploy b13v (2026-12-17, WP-D2, DEC-M10)
- Phạm vi: ticketing-platform + identity-service `b13v`; audit-service giữ `b13u`; frontend giữ `b08`. Không có migration mới (ticketing V29, identity V8).
- Snapshot nguồn: `D:/Dev/project/reliable-event-ticketing-acceptance-b13v` (backend, không `target/`, `keys/`, `*.pem`, `.env*`; `MANIFEST-B13V.txt`, 855 file). Image build bằng `docker build` từ snapshot (test bỏ qua; đã PASS trên cùng mã nguồn).
- Backup: `D:/Dev/project-backups/b13v-pre-deploy/` (3 dump `-Fc` + globals + SHA256; `pg_restore -l` đọc được: 101/97/301 mục).
- Rollback: tag `ticketing-platform:rollback-pre-b13v`, `identity-service:rollback-pre-b13v` (= b13u); `rollback-pre-v27` giữ nguyên; file `docker/dev/compose.local.yml.before-b13v`.
- Deploy: `up -d --no-deps` ticketing rồi identity; cả hai healthy, 0 ERROR; Flyway "up to date, no migration necessary" (29 / 8).
- Smoke qua NGINX: `/api/event` 200 và có `minPriceCents` (64 lần); `/internal/*` 404; `my/tickets`, `admin/payments`, `admin/audit/events`, `user/admin/users`, `checkin/offline/designations` không token 401; token ADMIN (1 lần đăng nhập): `admin/users` với `q`, `role`, `status` -> 200 và lọc có tác dụng (status=LOCKED trả riêng user LOCKED); `offline/designations` 200.
- Chưa xác minh: so khớp số lượng chính xác của filter role/q (chỉ kiểm tra bằng mắt), consumer lag Kafka, email E2E (worker tắt), giao diện FE.
- Trạng thái: DEPLOYED (2 service); chưa ACCEPTED. Không rollback.
