# 17 - Implementation Work Packages (proposal, dependency ordered)

Order: WP06-01 -> WP06-02 -> WP06-03 -> WP06-04 -> (approval) WP06-05 -> WP06-06 -> WP06-07 -> WP06-08 -> WP06-10 -> WP06-09 (evidence throughout). One source-writing agent at a time, no concurrent writers.

| WP | Class | Objective | Affected files | Findings | Requirements | Acceptance |
|---|---|---|---|---|---|---|
| WP06-01 | Mandatory (read-only) | Baseline investigation: OI-B06-01..05, confirm tag state | none | - | - | Orphan sources explained; no data changed |
| WP06-02 | Mandatory remediation | Transfer rules: Clock boundary, cancelled-event check, neutral statusReason, 409 codes | TransferTicketApplicationService, its tests, TicketResponse/exception mapping | F6-01,F6-02 | FR-TKT-05 | TC-TKT-05-02-B*, TC-TKT-05-EC-01 PASS with evidence |
| WP06-03 | Mandatory remediation | Manual status endpoint: no unconfirmed REFUNDED; per-ticket lock; claim/used policy | VoidTicketApplicationService, TicketController, UsagePort | F6-03,F6-04 | FR-TKT-06 | TC-TKT-06-03, S1-S5 |
| WP06-04 | Mandatory remediation | Server-side QR/usability projection and resend rule | TicketResponse, TicketQueryApplicationService, ResendTicketApplicationService | F6-05,F6-11 | FR-TKT-03/04 | TC-TKT-03-03, S1-S4 |
| WP06-05 | Mandatory after approval | V18 lineage integrity migration + guard IT | db/migration V18, MigrationV18GuardIT | F6-06 | FR-TKT-05 | TC-DB-LIN-01..06; checksums V1-V17 unchanged |
| WP06-06 | Mandatory after DEC-B06-05 | Refund lineage clause in eligibleKind (+ tests) | PaymentRefundApplicationService, TicketUsageAdapter | F6-07 | FR-PAY-07 shared | TC-RF-TR-01..03, TC-D15-* |
| WP06-07 | Mandatory after DEC-B06-09 | Non-financial ticket disposition linked to NON_FINANCIAL_CLOSE | catalog+payment adapters, admin UI | F6-09 | FR-TKT-06 | TC-ND-01..06 |
| WP06-08 | Mandatory | Frontend: transfer UX, usability display, refund-in-progress banner, tests | MyTickets.jsx, TicketQr.jsx, ticketService.js, specs | F6-10 | FR-TKT-03/05 | TC-UIB-*, TC-UIA-* |
| WP06-09 | Evidence (already-correct behavior) | Execute and map issuance, recovery, refund, D-15, F-09 and concurrency TCs; resolve OI-B06-03..05 | tests only | - | TKT-01/02/08, PAY-07 | per-TC execution records |
| WP06-10 | Mandatory | Dataset v5.0 seeder (dry-run first) | scripts only | - | - | manifest validated; preservation check green |
| FUTURE | Future batch | B07 event-status gate (XB-B07-02); B08 sync watermark (XB-B08-01/02); B11/12/14 handoffs | - | F6-08 | - | - |
| DEFERRED | Deferred external | DWP-EXT-PAY, isolated live regression B15/16 | - | - | - | - |
| OPTIONAL | Optional | ticket_transfers history table (DEC-B06-07 C); stable 409 error codes everywhere | - | - | - | - |

Each package: requirement IDs and findings above; tests = the TC families named; migration dependency only WP06-05; cross-batch dependency per 12; risks: contract narrowing (WP06-03/04) breaks clients (mitigate with additive fields first), V18 preflight on other environments, UI string-matching of server errors. No module replacement is proposed.

Static assessment tally of the 25 primary AC: IMPLEMENTED_STATIC 12, PARTIAL 6, DEFECT 3, UNVERIFIED 1, INHERITED_NOT_REAUDITED 3. These are reading-based, not test outcomes.
