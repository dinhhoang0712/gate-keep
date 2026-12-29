# BA-19 — Scope corrections and intentional TO-BE deltas

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

This is the BA review of v1.2, not Codex implementation audit. Existing API and docs are AS-IS evidence; target changes below must be compared against code, not automatically called missing.

| FR | Origin / decision | Why | Source or evidence |
| --- | --- | --- | --- |
| FR-EVT-06 | Former scope gap: edit event | Preserve ownership, patch semantics, date commitment | API reference, mobile parity |
| FR-EVT-07 | Former gap: sales schedule | Server boundary and hold preservation | mobile parity |
| FR-EVT-08 | Former gap: category/filter | Full-set paging and parity | mobile parity |
| FR-EVT-09 | Former gap: banner | Actual file validation and form error | mobile parity |
| FR-RPT-04 | Former gap: views | Dedup and no checkout dependency | mobile parity |
| FR-RPT-05 | Former gap: analytics | Timezone and metric definitions | mobile parity |
| FR-EVT-10 | New BA: cancellation obligations | No purchase/access after cancellation, no fictitious refund | PD-03/12 |
| FR-RES-05 | New BA: cancel hold voluntarily | Release unused quota safely | PD-02 |
| FR-PAY-10 | New BA: late collection | Separate obligation from fulfillment | PD-12 |
| FR-TKT-08 | New BA: recover paid-not-issued | Prevent lost entitlement | PR #34, PD-17 |
| FR-CHK-09 | New BA: authenticated replay | Prevent cross-device UUID disclosure | PD-13 |
| FR-NTF-02 | New BA: cancel notification | Inform impacted holders/owners without false promise | PD-03/17 |

Other explicit TO-BE deltas: cross-type cap enforcement, protected payment for FREE/MOCK reads independent of mode, 24h voluntary full refund, current account/role authority and last admin protection, sale paging/filter on server, exact QR window, cancellation/replay outcomes, field length validation, delivery retry schedule, retention and load/restore targets. These are selected improvements, not proven existing features. Review source docs and current tree for actual semantics. No new architecture prescribed.
