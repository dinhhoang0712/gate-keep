# BA-10 — AI-assisted requirements engineering evidence

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Ground → Generate → Challenge → Verify → Baseline
Ground: Lecture 03 slides 9–24, especially slide16 quality, slide18 traceability, slide20 AI-assisted workflow, slide21 failure modes, slide24 handoff. Source commit cbb099ed650dd603fee5e03a798c63ebaff5377a; business flows, API docs, mobile parity, earlier BA v1.2 archive, previously inspected selected services. No external stakeholder interview claimed.

Actual user instruction excerpt: “bạn hãy đóng vai là Một người BA giỏi để đưa cái các quyết định nghiệp vụ luôn đi không cần tôi review ... bạn sẽ là người quyết định nghiệp vụ”. This delegates course product decisions to the BA role; not a claim of outside authority. Previous v1.2 treated 12 policies as pending and 6 candidates excluded. BA v2.0 had 18 decided policies and 70 FR. BA v2.1 records approved resolutions for 16 original BATCH-01 findings plus BAQ-018, preserving the original audit evidence and adding independent change history. Structural verification is recorded in the validator report. No application implementation or tests are claimed by the BA revision.

| Initial assumption / issue | Correction / decision | Evidence or future verification |
| --- | --- | --- |
| Code current behavior defines correct requirement | TO-BE normative; AS-IS only audit input | 00-Baseline-Control, PDs |
| All 58 FR enough | Added six documented scope gaps + six deliberate new target behaviors | 19-Scope-Gaps |
| Timeout implies payment failed/refund done | Protect pending, verify provider, full refund only after confirmation | PD-02/12, CT-03/09 |
| Offline QR prevents physical duplicate | Provisional, single designated gate, server adjudication | PD-04/05, CT-05 |
| Old UUID replay can return data to any device | Authenticate current active device, match fingerprint, conflict no disclosure | PD-13, CT-12 |
| Cancel event only stops sales and leaves no obligation | Stop new admission, classify capture/holds, explicit notification/refund workflow | PD-03/12/17 |
| CI/187 tests prove new requirements | Historical evidence only; every new AC NOT_RUN | 24-Quality-Acceptance |
| 45.826ms proves production | Fake local harness only; choose reference workload separately | NFR-11 |
| BA approvals need fictitious external signature | User delegated BA decision; no customer/instructor approval claimed | 00-Baseline-Control |

## Source evidence for actual AI-assisted implementation
[VT-048 AI-Usage-Log](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/output/evidence/vt-048/AI-Usage-Log.md) records prior coding-agent context and red/green/mutation/load evidence for that slice, not evidence of new BA interviews. Review new prompts, outputs, corrections, decisions in later audit and implementation PRs; do not substitute this BA log for actual test evidence.
