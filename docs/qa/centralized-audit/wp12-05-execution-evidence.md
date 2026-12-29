# WP12-05 — Sanitized execution evidence (Ticketing Platform)

Environment: Windows, Maven wrapper offline, isolated Testcontainers (postgres:16-alpine, Kafka) with random ports/labels. No shared Development database or Kafka broker touched. No credentials in this file.

| Command | Result |
|---|---|
| `.\mvnw.cmd -o -B -ntp test -Dtest=Wp1205AuditIT` | 11 tests, 0 failures, 0 errors |
| `.\mvnw.cmd -o -B -ntp clean test -Dtest=MigrationV22AuditSourceLedgerIT` | 2 tests, 0 failures |
| `.\mvnw.cmd -o -B -ntp verify` (unit/slice) | 362 tests, 0 failures, 0 errors, BUILD SUCCESS |
| `.\mvnw.cmd -o -B -ntp verify -Pintegration-tests` (full regression incl. all *IT) | unit 362 + integration 511 tests, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS |

Notes
- Default `verify` does not run `*IT`; the integration profile is required for the full regression (pom.xml).
- Earlier Wp1205AuditIT failures were test-assertion defects (JSONB text spacing, null in-memory id, null QR payload), fixed in the test only; no production change.
- Not run: Kafka relay against a real broker (fake sender only; relay disabled by default); frontend/mobile (out of scope); load/latency measurement.
