# WP12-09 deployment evidence (sanitized; no secrets)

- `deploy-evidence.log` — full isolated-deployment run (D0..D12) from the real images. 104 PASS, 1 FAIL (D10 relay backlog gauge returned NaN; product defect, fixed afterwards).
- `d10-gauge-fix-rerun.log` — rebuilt identity/ticketing images; gauges numeric at rest, backlog 5/9 during broker outage, drained to 0 after the broker returned.
- `existing-volume-provisioning.log` — legacy (init.sql-only) volume + three provisioning runs: 24 PASS, 0 FAIL.
- `*.txt` — the harness sources (credentials are read from an untracked env file, never embedded).
