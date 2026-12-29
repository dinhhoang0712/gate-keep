# BATCH-08 .gitignore exception proposal (not applied)

frontend/.gitignore ignores `/tests/*` (except `auth-login.spec.mjs`) and `/playwright*.config.*` (except `playwright.auth.config.mjs`).
Proposed narrow exceptions, to be applied by the owner after approval; nothing was staged or force-added:

```
!/tests/offline.test.mjs
!/tests/offlineFixtures.mjs
!/tests/offlineSession.test.mjs
!/tests/checkinPwa.test.mjs
!/tests/batch08-offline-scanner.spec.mjs
!/tests/poc-batch08/
!/playwright.batch08.config.mjs
!/playwright.poc-batch08.config.mjs
```
Keep ignored: `tmp/`, `test-results/`, `playwright-report/`, browser profiles and recordings (the PoC writes profiles under `tmp/`).
