# BA-11 — Requirements change management and risk register

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Decision governance
18 policy decisions are closed for this course baseline by delegated BA. CR-IDN-001 and CR-IDN-002 are approved for BA v2.1.1 under the user's controlled-change authorization; implementation, stakeholder acceptance and UAT remain unverified. Future changes use the CR process; do not reinterpret requirements to match defective implementation. New external obligations/production financial or legal policies remain out of scope and require the responsible person.

## Approved changes in BA v2.1.1

| CR | Affected policy/rules | Scope | Decision |
| --- | --- | --- | --- |
| CR-IDN-001 | PD-08, BRule-025; FR-IDN-02, FR-IDN-11, FR-IDN-12 | Failed-password lockout, final ACTIVE ADMIN availability, transaction serialization and security event semantics | USER/ORGANIZER lock after five consecutive failures; ADMIN locks only if another ACTIVE ADMIN remains; final ADMIN instead receives fixed 15-minute 429 Retry-After password throttle. No extension, new tokens, or attacker-triggered session revocation. Expiry/reset clear failure state deterministically. All ADMIN-count-reducing mutations share the same PostgreSQL guard. Retain request-source limiting and document residual targeted DoS risk. |
| CR-IDN-002 | PD-18, BRule-030; FR-IDN-01, FR-IDN-08 | Password/full-name/email validation and Web/Mobile parity | Password is 8..128 exact Unicode code points, without trim/case conversion/normalization. Trim fullName then count 1..120 code points. Preserve normalized email contract and max 254. Server is authoritative; invalid inputs cause no prohibited mutation. |

Ten stable AC/TC pairs were added; all existing FR and AC IDs remain unchanged.
See [BA v2.1.1 change history](28-v21-Change-History.md) and the canonical
requirements for exact cases.

## Web-first release scope change

**CR-SCOPE-001 — APPROVED — effective 10/12/2026 — scope change for BATCH-02 and subsequent batches.**

The current implementation and acceptance release is Web-first. React Web, Identity Service,
Ticketing Platform, PostgreSQL/Flyway, REST APIs, Docker infrastructure reuse, security,
backend/API/Web testing and system integration are IN_SCOPE. Native Android/iOS and Expo
implementation are DEFERRED. Shared Web/Mobile requirements continue through their Web
implementation; Mobile-only requirements remain deferred and are not marked PASS.

The Native mobile parity risk is changed to a deferred release risk. Android/iOS device
availability is no longer a blocker for Web-first implementation or acceptance. This CR does
not supersede or renumber BA v2.1.1 requirement IDs and does not change `requirements_sha256`.
Only Markdown file hashes change for the scope documentation; the canonical requirements hash
remains unchanged unless canonical `requirements.json` is amended under a separate CR.

## CR-BA-001

**Trạng thái: DECIDED_FOR_COURSE_SCOPE · 18/12/2026 · yêu cầu của Owner "làm lại phần BA cho chuyên nghiệp".**

| Mục | Nội dung |
| --- | --- |
| Vấn đề | Tính năng đã xây nhưng không có yêu cầu: kiểm toán tập trung, lịch sử lượt quét, trạng thái gửi thông báo. |
| Thay đổi | Thêm FR-AUD-01..05, FR-CHK-10, FR-NTF-03; BRule-031..033; UC-13; SCR-25..27; UAT-28..30. |
| Nguồn | Dựng lại từ mã (origin RECONSTRUCTED_FROM_AS_BUILT_CODE). Mô tả hành vi đang có, TL cần xác nhận đó là hành vi mong muốn. |
| Ảnh hưởng | Không đổi mã, API hay cơ sở dữ liệu. |

## CR-BA-002

**DECIDED_FOR_COURSE_SCOPE · 18/12/2026.** Tách 24 AC gộp nhiều trường hợp thành 57 AC có một kết quả mong đợi. AC gốc giữ ID và nhận trường hợp đầu; các trường hợp còn lại nhận ID nối tiếp. Cùng đợt: viết lại BRD, use case, stakeholder; tách sổ trạng thái triển khai; đổi 16-Stakeholders thành 16-Stakeholders.

## CR-SCOPE-002

**PROPOSED — chưa duyệt.** Bản phát hành chỉ dùng thanh toán MOCK/FREE. Nguồn: [decision register Batch-13](../design/batch-13/coordination/decision-register.md); Owner chọn hướng này, TL chưa quyết D-01..D-14.

| Nếu duyệt | Ảnh hưởng |
| --- | --- |
| FR-PAY-04, FR-PAY-05, FR-PAY-07 | Chuyển DEFERRED cho phát hành; giữ mã và yêu cầu |
| NFR-03, CT-09, CT-15, UAT-12 phần VNPay | Không tính vào cổng phát hành |
| Giao diện | Chỉ hiện phương thức theo capabilities |

Chưa duyệt thì các mục trên vẫn trong phạm vi và ghi BLOCKED nếu thiếu sandbox.

## Ảnh hưởng của CR-SCOPE-001 lên cổng phát hành
Cột lớp MOBILE trong catalog được giữ để truy vết nhưng không tính vào phát hành Web. UAT-18 và phần Android/iOS của NFR-06, CT-05 là DEFERRED, không ghi PASS.

## Change request template
CR-ID; date; requester; current requirement/version; problem/evidence; proposed change; affected policy/FR/AC/NFR; impact on DB/API/BE/Web/Mobile/test; alternatives; business risk and migration; BA decision + authority; implementation PR; verification evidence; new version. Maintain stable IDs, mark superseded rather than silently renumbering; regenerate projections and validate.

## Risk register (qualitative BA estimates, not measured probability)
| Risk | Likelihood 1–5 | Impact 1–5 | Score | Mitigation / verification |
| --- | --- | --- | --- | --- |
| Oversell/cap race | 4 | 5 | 20 | PD-01, CT-01/02 |
| Duplicate/lost payment | 3 | 5 | 15 | PD-02/12/13, CT-03/09 |
| Physical duplicate admission offline | 4 | 4 | 16 | PD-04/05, CT-05 |
| Cross-owner/stale role data leakage | 3 | 5 | 15 | PD-08/13/15, CT-06/12 |
| Paid but unissued | 3 | 5 | 15 | PD-17, CT-07 |
| Refund ambiguity/cancel obligations | 3 | 5 | 15 | PD-03/12, UAT-12/16 |
| Native mobile parity gap | 3 | 3 | 9 | Deferred risk: PD-09/UAT-18 remain outside current Web-first release; no native release blocker |
| SMTP failure | 3 | 2 | 6 | PD-17, CT-08 |
| Docs drift | 4 | 3 | 12 | Stable IDs, canonical records, validation, CR |

## Verification limits / open evidence (not open policy)
- Stakeholder needs: no real interviews; plan in stakeholder map. If future real validation changes policy, CR.
- Actual controller/DTO/DB implementation and test assertions: Codex read-only audit, no conclusion yet.
- Sandbox credentials are evidence gates only where an external provider flow is in scope. Physical Android/iOS devices are not blockers for the Web-first release and remain deferred.
- Workload/restore targets: BA has chosen targets; execution pending, revise through CR only if empirical constraints justify.
- Provider merchant/real money policy and legal deployment: explicitly outside course scope.
