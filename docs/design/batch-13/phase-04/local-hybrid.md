# Local Hybrid environment (WP-L1)

Status: design + scripts delivered, **not yet executed** (no Docker/DB/Kafka change was made while writing). Decisions: DEC-M03 (local-first), DEC-M08 (Owner sees the new UI from Vite on localhost, MAIL_MODE=CAPTURE, no Dev change), DEC-M09 (no local ticketing-platform next to the container on the same consumer group; isolated DB and topic prefix).

## 1. What it is

The Owner sees the NEW React UI (Vite from `frontend/` source) against a backend that contains B09-B11 (identity-service and ticketing-platform built from the working tree), without touching the shared Dev stack.

```
browser -> Vite :58273 --/api/user--> identity-service  :58287 --> DB identity_service_lh   \
                       --/api------> ticketing-platform :58291 --> DB ticketing_platform_lh  } inside the EXISTING postgres container (5436)
                                         |  Kafka SASL localhost:9092 (EXISTING broker): topics lh.*, groups ticketing-platform-lh-*
                       mail sink 127.0.0.1:58625 (MAIL_MODE=CAPTURE, .eml files in .local/dev-mail)
Reused as-is: postgres container, broker container, RustFS object storage (Dev app key).  Not used: audit-service, nginx frontend, VNPay.
```

No container is created, started, stopped or removed. Host processes (identity, ticketing, mail sink, Vite) are recorded by PID in `%TEMP%\local-hybrid\state.json` and are the only things `stop.ps1` kills.

## 2. Files

| File | Purpose |
|---|---|
| `scripts/local-hybrid/lh.settings.ps1` | fixed names/ports; **the only place to fill in WP-BE-A's property names** |
| `scripts/local-hybrid/lh.common.ps1` | helpers and guards (dot-sourced) |
| `scripts/local-hybrid/start.ps1` | `-DryRun`, `-Build`, `-SkipWeb`: provision DB + topics, start processes, wait healthy |
| `scripts/local-hybrid/stop.ps1` | stop recorded processes; `-Teardown [-DryRun]` removes everything this setup created |
| `scripts/local-hybrid/seed.ps1`, `seed-demo.mjs` | `-Mode dry-run|apply|validate`: ADMIN/ORGANIZER/USER + 3 demo events |
| `scripts/local-hybrid/status.ps1` | read-only status |
| `scripts/local-hybrid/dev-server.mjs` | starts Vite (frontend's own `vite.config.js`) on 58273 with the proxy; no frontend file edited |

## 3. Steps

Prerequisites: Dev stack is up (containers `postgres` and `broker` running), repo `.env` exists (ignored), `npm ci` done in `frontend`, JDK 21 and Node on PATH.

1. `.\scripts\local-hybrid\start.ps1 -DryRun` - prints the plan; shows `BLOCKED` until section 5 is filled.
2. `.\scripts\local-hybrid\start.ps1 -Build` (first time; later runs reuse `target/*.jar`; `-Build` runs `mvnw -pl ticketing-platform,identity-service -am package -DskipTests`). Creates DBs/roles, topics/ACLs, starts mail sink, identity, ticketing, Vite.
3. `.\scripts\local-hybrid\seed.ps1 -Mode apply` then `-Mode validate`.
4. Open `http://localhost:58273`. Accounts: `admin@ticketing.local` (dev-seed admin of the isolated DB), `organizer.lh@example.test` (ORGANIZER), `user.lh@example.test` (USER). Passwords: `SEED_*_PASSWORD` from `.env` (ADMIN: the public dev-seed value unless `SEED_ADMIN_PASSWORD` is set). Verification / reset mails land as `.eml` in `.local/dev-mail`.
5. Daily: `stop.ps1` / `start.ps1` (data and topics persist). `status.ps1` any time.
6. Finished: `.\scripts\local-hybrid\stop.ps1 -Teardown -DryRun`, review, then `stop.ps1 -Teardown`.

## 4. Environment variables (names only; values never printed)

Read at runtime from the ignored `.env` (never copied, never logged): `KAFKA_ADMIN_PASSWORD` (provisioning only, passed into the broker container by name, 0600 temp file removed after each command), `KAFKA_IDENTITY_PASSWORD`, `KAFKA_TICKETING_PASSWORD`, `OBJECT_STORAGE_APP_ACCESS_KEY`, `OBJECT_STORAGE_APP_SECRET_KEY`, `SEED_ORGANIZER_PASSWORD`, `SEED_USER_PASSWORD`, optional `SEED_ADMIN_PASSWORD`. Random per-setup secrets (DB passwords, authority secret, `NOTIFICATION_TOKEN_KEY`) live in `%TEMP%\local-hybrid\secrets.json`.

Set by `start.ps1` on the child processes only:

| Variable | Service | Value / meaning |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | both | `localhost:5436/*_lh`, role `*_lh_app` (owner = runtime; see risks) |
| `SPRING_FLYWAY_LOCATIONS` | identity | `classpath:db/migration,classpath:db/dev-seed` (creates the demo admin in the isolated DB only) |
| `SERVER_PORT` | both | 58287 / 58291 |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `_SECURITY_PROTOCOL`, `_PROPERTIES_SASL_MECHANISM`, `_PROPERTIES_SASL_JAAS_CONFIG` | both | `localhost:9092`, SASL_PLAINTEXT, SCRAM-SHA-512, Dev principal of the service |
| `KAFKA_TOPIC_<NAME>` (10 topics: TICKET_RESERVED, TICKET_ISSUED, TICKET_VOIDED, TICKET_RESEND_REQUESTED, PAYMENT_COMPLETED, PAYMENT_FAILED, PAYMENT_REFUNDED, WAITLIST_OFFERED, EMAIL_VERIFICATION_REQUESTED, PASSWORD_RESET_REQUESTED) | ticketing; identity gets the last two | `lh.<topic>` (relaxed binding of `kafka.topic.*`) |
| group override variables (3: catalog, checkin, notification) | ticketing | **names = WP-BE-A, see section 5**; values `ticketing-platform-lh-{catalog,checkin,notification}` |
| `MAIL_MODE`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS`, `MAIL_STARTTLS_REQUIRED`, `MAIL_FROM`, `MAIL_ALLOW_ANY_RECIPIENT`, `MAIL_RECIPIENT_ALLOWLIST`, `NOTIFICATION_TOKEN_KEY`, `NOTIFICATION_TOKEN_KEY_ID` | both | CAPTURE, 127.0.0.1:58625, no auth/TLS, empty allowlist |
| `SECURITY_INTERNAL_AUTHORITY_SHARED_SECRET`, `SECURITY_JWT_JWK_SET_URI`, `SECURITY_CURRENT_AUTHORITY_BASE_URL`, `SECURITY_JWT_PRIVATE_KEY_PATH`, `TICKETING_QR_PRIVATE_KEY_PATH`, `TICKETING_QR_REQUIRE_EXISTING_KEY` | per service | local identity, keys under `%TEMP%\local-hybrid` (never the Dev keys) |
| `AUDIT_RELAY_ENABLED=false` | both | no audit publication (audit-service not part of this setup) |
| `TICKETING_PAYMENT_*`, `VNPAY_*` | ticketing | MOCK/FREE only, VNPay off, force-outcome on (local demo), rate limits raised |
| `CORS_ALLOWED_ORIGINS`, `FRONTEND_BASE_URL` | both | `http://localhost:58273` |
| `OBJECT_STORAGE_ENDPOINT` + app key pair | ticketing | existing RustFS `localhost:9000` |
| `VITE_USER_SERVICE_URL`, `VITE_TICKETING_SERVICE_URL` | Vite | `http://localhost:58273` (same-origin through the proxy, like nginx) |
| `LH_WEB_PORT`, `LH_IDENTITY_TARGET`, `LH_TICKETING_TARGET`, `LH_FRONTEND_DIR`, `LH_WEB` | dev-server / seed | helper inputs |

Schedulers: no on/off flag exists today. They stay ON because every one of them works only on the isolated DB and `lh.*` topics (needed for reservation expiry, waitlist offers, outbox relay, notification worker). If WP-BE-A adds a scheduler flag, fill `$LH.SchedulerEnv` (section 5).

## 5. Fill in after WP-BE-A (exact places)

`scripts/local-hybrid/lh.settings.ps1`, block "FILL IN AFTER WP-BE-A MERGES":

- `$LH.GroupEnv.catalog`, `.checkin`, `.notification`: the environment-variable form of the property WP-BE-A introduces for `ticketing-platform-catalog`, `-checkin`, `-notification` (property `a.b-c` becomes `A_B_C`). Today they are `<FILL:WP-BE-A ...>` and **`start.ps1` refuses to start** while any placeholder remains (otherwise the process would join the Dev groups: OBS-10).
- `$LH.SchedulerEnv`: optional hashtable for a scheduler flag.
- Group values are already distinct from Dev and inside the Dev principal's existing group ACL prefix `ticketing-platform-`; if WP-BE-A builds group ids as prefix + suffix, adjust `$LH.GroupValue`.

Also verify (read-only) once WP-BE-A lands that every `@KafkaListener` takes its `groupId` from a property and that DLT/error topics follow `<topic>.DLT` (the script pre-creates `lh.<topic>.DLT`).

## 6. Isolation and safety guarantees

- Databases/roles: `identity_service_lh`, `ticketing_platform_lh`, `identity_lh_app`, `ticketing_lh_app`; each carries `COMMENT 'local-hybrid:<instance>'`. Start refuses to reuse a same-named object without the marker; teardown drops only objects with this instance's marker. `CONNECT` revoked from PUBLIC. Datasource URL is checked to end in `_lh` before any process starts.
- Kafka: topics `lh.*` (1 partition, 1-day retention, with `.DLT`), prefixed ACLs only on `lh.` and group `ticketing-platform-lh-`; teardown deletes only names starting with `lh.`, groups starting with `ticketing-platform-lh-`, and removes only those ACLs.
- Ports are all >= 58000 and disjoint from Dev, qa-b05, qa-b08/b09/b10 ports; the Vite proxy accepts only 58xxx targets.
- Processes: only recorded PIDs, and only while the command line still matches.
- Mail: CAPTURE with local sink; no provider credential is ever passed.
- Seed: public APIs only; refuses web ports < 58000; the one SQL statement (mark the two seed e-mails verified) runs only against the marker-verified isolated identity DB.

## 7. Teardown (removes only what was created)

`stop.ps1 -Teardown`: stop PIDs; drop the two `_lh` databases and two roles; delete `lh.*` topics, `ticketing-platform-lh-*` groups and the prefixed ACLs; delete `%TEMP%\local-hybrid`. Not removed by design: `.eml` files in `.local/dev-mail` (git-ignored). Dev data, volumes and images are never touched; no `docker ... prune`.

## 8. Risks and open points

1. **Flyway as owner**: one role owns and runs the app (no `*_runtime` split), so the append-only grants of the Dev topology are not exercised locally. Acceptable for UI review; not a security test.
2. **Dev Kafka principals reused** (`identity-service`, `ticketing-platform` SASL users): the new prefixed ACLs stay on the Dev broker until teardown. Alternative needing TL approval: dedicated `lh-*` SCRAM users.
3. **Object storage is shared**: banners uploaded locally go to the Dev bucket `ticketing-public-media` under the app's key; teardown cannot delete them. The demo seed uploads none; avoid banner uploads or run them knowingly.
4. **Resources**: two JVMs (about 800 MB), the Dev stack and Vite on one host.
5. **Unverified**: scripts were written without execution; first run should start with `-DryRun`. Not yet confirmed: that `-Build` jars exist at `target/*-0.0.1-SNAPSHOT.jar`, event-create payload accepts the seed bodies (`category` not required), `PATCH /api/user/admin/users/{id}/roles` response id field, actuator health at the service port.
6. **Existing dataset scripts**: v3-v7 hard-code `docker exec` into Dev containers (`postgres-ticketing-platform`); v8/v9 require `--web` port >= 58000 and write a tracked journal in `docs/qa/batch-09/...` whose existing content points at another stack (apply would skip steps). Hence the dedicated `seed-demo.mjs`. To reuse v8/v9 later, the journal path needs an env override (a small change owned by the dataset's author, not done here).
7. Service Worker (offline scanner) runs on the 58273 origin only; clear it from DevTools if the scanner page looks stale.
8. Real-time B09-B11 behaviours that depend on audit-service (`/api/admin/audit/*`) are absent by design.
