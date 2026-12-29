# BA-21 — Baseline v2.0 review register

## Superseding baseline note

This file preserves the historical v2.0 review. BA v2.1 decisions and changes are recorded in [28-v21-Change-History](28-v21-Change-History.md); the v2.0 observations below are not silently rewritten. The v2.1 validator report is current for the revised baseline.

**Review type:** BA author self-review + automated structural validation, not independent stakeholder or code review. 09/12/2026. All 18 policies decided for course scope. No application test executed.

| ID | Finding from v1.2 / review | Resolution | State |
|---|---|---|---|
| RV-01 | 12 business policies pending and ambiguous approval | 18 policy records decided under delegated BA role, explicit authority | CLOSED_DOC |
| RV-02 | 6 documented capabilities omitted | integrated FR-EVT-06..09 and FR-RPT-04..05, AC and RTM | CLOSED_DOC |
| RV-03 | Cancellation only stopped sales, no fulfillment/entry disposition | PD-03, EVT-10, NTF-02, state/decision tables | CLOSED_DOC |
| RV-04 | Refund timing/eligibility/fee and manual status unclear | PD-12 full refund, cutoff, pending/confirmed distinction, no real-money claim | CLOSED_DOC |
| RV-05 | Global active hold cap and cross-type concurrency | PD-01 and RES-04 barrier oracle; offer cap also enforced | CLOSED_DOC |
| RV-06 | No voluntary cancel before payment | RES-05 with race and exact release oracle | CLOSED_DOC |
| RV-07 | Late capture and paid-not-issued not separate | PAY-10/TKT-08 and recovery acceptance | CLOSED_DOC |
| RV-08 | Replay authorization and offline window ambiguous | PD-04/05/13, CHK-09 and protocol outcomes | CLOSED_DOC |
| RV-09 | Page filtering and view count contracts drift | inspected EventController/EventAnalyticsController; explicit additive paging/viewId target; 27-Contract-Delta | CLOSED_DOC |
| RV-10 | Image relative URL mismatch | inspected EventImageController; generated relative URL accepted | CLOSED_DOC |
| RV-11 | No target NFR workload/restore/retention | 12 measurable scenarios, 14 critical protocols, PD-10/15 | CLOSED_DOC |
| RV-12 | Screen/data detail incomplete | 24 logical screens and field-level dictionary/errors | CLOSED_DOC |
| RV-13 | Old negative AC generic; trace not machine-readable per AC | 210 scenario records, 210 RTM rows; 70 stable FR; gap schema | CLOSED_DOC |
| RV-14 | Stale JWT and last admin protection unclear | PD-08 with current authority and last admin guard | CLOSED_DOC |
| RV-15 | BA Ready confused with Product Accepted | separate gates and audit handoff | CLOSED_DOC |
| RV-16 | Need actual code/DTO/test assertion/line review across all layers | Codex phase A read-only; candidate links not implementation verdicts | OPEN_AUDIT |
| RV-17 | External stakeholder and native/sandbox proof absent | discovery/UAT plan; no false pass; runtime blockers remain possible | OPEN_EVIDENCE |

## Lecture 03 requirement quality review (slide 16)
| Criterion | Review result | Residual limitation |
|---|---|---|
| Necessary | All FR mapped to BO; scope excluded features explicit; deliberate new changes justified | External outcome evidence not yet gathered |
| Unambiguous | Core time boundaries, counts, monetary states, ownership, replay/queue, error semantics decided | Contract implementation detail (route for new cancel, physical schema) intentionally assigned to design |
| Feasible | Existing system scope retained; targeted additions; mock/sandbox and modest reference workload | Feasibility of each target assessed in audit; external availability unknown |
| Verifiable | 210 AC families with concrete expected results, 12 NFR, 14 CT, 20 UAT | Some AC families contain multiple independently executed variants; no execution here |
| Traceable | Canonical IDs, CSV per AC, candidate source SHA, test candidates | Exact method/line/assertion and runtime evidence deferred to Codex |
| Atomic | 70 traceable feature requirements; related CRUD/list-detail grouped by shared business goal, separate AC and endpoint cases; 6 intentional behavior splits | Further split by CR only when distinct decision/ownership or independent acceptance requires it |

Structural checks: see `validation-report.json` and rerunnable `validate_baseline.py`. Structural validation does not prove semantic completeness or absence of defects. No BPMN 2.0 executable XML or pixel-level UI design included; process maps and logical screen specs fulfill BA behavior, not technical UI design. No changes to application repo, no new CI/test run. No actual stakeholder approval claimed.
