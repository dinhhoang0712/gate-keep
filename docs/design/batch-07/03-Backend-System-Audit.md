# 03 - Backend System Audit (module `checkin`, 27 main files / ~1.4k lines, SOURCE)

Layers: `web` (CheckinController, CheckinDeviceController, CheckinDashboardController, CheckinResponseMapper) -> `application/service` (Submit, Register, Revoke, List, Stats, Timeline) -> ports -> `infrastructure/persistence` (JPA + JdbcTemplate) and `infrastructure/security` (TicketQrVerifier RS256, ApiKeyHasher SHA-256). Kafka consumer `VoidedTicketCacheListener` maintains `voided_tickets`; `TicketUsageAdapter` implements the shared `TicketUsagePort` for catalog/payment.

## Online scan path (actual boundaries)
```
Client --POST /api/checkin, X-Device-Key--> SecurityConfig (permitAll; no JWT)
  -> CheckinController.submitCheckin (bean validation: qrPayload NotBlank, idempotencyKey NotNull, clientCheckinAt NotNull)
  -> SubmitCheckinApplicationService.submitCheckin   [no @Transactional]
       1. findByIdempotencyKey  --hit--> return stored record            <-- BEFORE auth (F7-03)
       2. resolveDevice: SHA-256(key) lookup; lastSeen full-row save      <-- F7-01
       3. TicketQrVerifier.verify (RS256, in-process key)
       4. ordered rejections: device missing/revoked, bad sig, wrong event, window, voided cache
       5. CheckinRecordRepositoryAdapter.tryAccept (@Transactional):
            pg_advisory_xact_lock(ticket)  [L6]
            deny-list/event-cancelled/refunded query
            count ACCEPTED -> entry_no -> INSERT ... ON CONFLICT DO NOTHING (partial unique idx)
       6. persist(rejected outcomes) via JPA save (own tx)               <-- unique(idempotency_key) race (F7-04)
  -> CheckinResponseMapper (joins holder/event names when device still ACTIVE)
```
Nothing is asynchronous in the decision path; Kafka only feeds the voided-ticket deny cache, and `tryAccept` re-checks authoritative tables, so a delayed projection cannot authorise a voided ticket (WORKS, SOURCE). No outbox publish on scan. No external HTTP under a DB lock.

## What works (SOURCE, not executed)
RS256 verification with fixed algorithm (no `alg` header, no confusion); 256-bit random device key, only hash stored; raw key returned once; list DTO has no key/hash; scope checks mirror ManagementAccess with not-yours = 404; per-ticket advisory lock + DB partial unique index as defence in depth; deny-list under lock; append-only audit table; mapper discloses holder data only to the original ACTIVE device.

## Findings
See `findings.csv` (F7-01..F7-16): 1 P0 (pending runtime reproduction), 6 P1, 6 P2, 3 P3.

## Unit-test inventory (SOURCE)
SubmitCheckinApplicationServiceTest (12 tests; `returnsReplayWithoutReprocessing...` encodes the *current* replay-before-auth order and will need to change), DeviceApplicationServiceTest (3), CheckinRecordConcurrencyIT (3), Batch06LifecycleIT scans (cancelled event, transfer, void race), TicketQrSignerTest. No test covers controller scope rules for devices (grep), device revoke race, boundaries or 409.
