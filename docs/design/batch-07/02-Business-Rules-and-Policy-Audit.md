# 02 - Business Rules and Policy Audit (SOURCE)

| Rule | Canonical | Current implementation | Verdict |
|---|---|---|---|
| Event eligibility | PUBLISHED only | only `status='CANCELLED'` rejected (`backend/ticketing-platform/src/main/java/com/ticketing/checkin/infrastructure/persistence/CheckinRecordRepositoryAdapter.java`:63-67) | PARTIAL (F7-06) |
| Ticket eligibility | issued, not void/refund/transfer | deny-list in tryAccept + voided_tickets cache (`backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java`:83) | WORKS; allow-list missing (F7-15) |
| Device authorisation | active key; event scope; global allowed | scope check `backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/SubmitCheckinApplicationService.java`:68-71; global = eventId null | WORKS (unserialised, F7-02) |
| Window | `[from, until)` UTC server time | `now < vf || now > vu`, seconds-floor | DEFECT (F7-05) |
| Clock / timezone | server UTC | `Instant.now()` in service (not injectable); QR claims epoch seconds | OK semantics; not testable at boundaries |
| Duplicate vs idempotent replay | distinct concepts | replay = same key; duplicate = all entries used | concepts present; replay unbound (F7-03) |
| Financial protection | PENDING provider ticket never admissible; refund claim blocks | tickets RESERVED have no QR; claim hold in voided_tickets; payment REFUNDED check | WORKS by design; evidence to re-run (OI-B07-04) |
| Accepted usage | no `USED` status | ACCEPTED row in checkin_records | WORKS |
| D-15 | revocation/expiry never prove offline scans synced | `usageEstablishable` conservative | PRESERVED, untouched |

Authoritative clock: JVM `Instant.now()` on the application server, received-at stored as `server_received_at`. Client `clientCheckinAt` is stored only (SOURCE `CheckinRecord` javadoc). Time boundaries must use Instant comparison, not epoch-second floor.
No new admission periods, statuses or USED state are proposed.
