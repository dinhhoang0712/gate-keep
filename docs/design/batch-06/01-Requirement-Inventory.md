# 01 - Requirement Inventory

No canonical document assigns functional requirements to batches (BATCH-05 design 00 states the same caveat). Proposed scope - **DEC-B06-01**, needs Technical Lead approval.

| Role | FRs | AC |
|---|---|---|
| PRIMARY | FR-TKT-01 .. FR-TKT-08 | **25** (3+3+3+4+3+3+3+3), counted from `docs/ba/functional/TKT.md` and cross-checked against `machine-readable-ac.json` (25 distinct `AC-TKT-*`) |
| SHARED (BATCH-05 owned) | FR-PAY-07 | 3 (AC-PAY-07-01..03); BATCH-06 owns its lineage/transfer guard (XB-B06-01) |
| CONTEXT | FR-PAY-10, FR-CHK-04/05/06/07/09, FR-EVT-10 | not counted |

Counts are therefore: **8 FR / 25 AC primary**, plus 1 FR / 3 AC shared. Identifiers are canonical; the BA files were not modified.

| FR | Title | Actor / outcome | Priority / origin | Policy | AC |
|---|---|---|---|---|---|
| FR-TKT-01 | Phát hành vé mua | Hệ thống / BO-02 | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-03, PD-13, PD-17 | 3 |
| FR-TKT-02 | Hủy vé khi thanh toán thất bại | Hệ thống / BO-01 | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-02, PD-16 | 3 |
| FR-TKT-03 | Xem vé của mình | Buyer / BO-02 | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-08, PD-12 | 3 |
| FR-TKT-04 | Gửi lại vé | Buyer / BO-02 | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-13, PD-17 | 4 |
| FR-TKT-05 | Chuyển nhượng vé | Buyer / BO-03 | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-06, PD-12, PD-13 | 3 |
| FR-TKT-06 | Vô hiệu hóa vé | Organizer/Admin / BO-03 | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-12, PD-13 | 3 |
| FR-TKT-07 | Xem vé sự kiện | Organizer/Admin / BO-05 | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-08, PD-15 | 3 |
| FR-TKT-08 | Phục hồi phát hành vé bị gián đoạn | Hệ thống / BO-02 | Must / NEW_BA_DECISION | PD-03, PD-17 | 3 |
| FR-PAY-07 | Hoàn tiền VNPay | ADMIN / BO-02 | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES | PD-12, PD-13 | 3 |

Full AC text with static assessment: `docs/qa/batch-06/acceptance-criteria-matrix.csv`. Static assessment tally (source reading, **not executed**): see 17 and the CSV.

## Ambiguities and gaps in the BA (for decision)
1. **AC-TKT-03-01** says "A owns, holder B; B has no owner rights merely as holder". Code authorises by `ownerEmail` only; holder is display data. Consistent, but the term "holder" is not defined for QR display (who may see the QR: owner only).
2. **FR-TKT-06** does not say whether a ticket that has already been admitted may be VOIDed (DEC-B06-06).
3. **PD-06 "recipient receives rights by email"** vs *AC-TKT-05 "response without new QR"*: the response correctly omits the QR; recipient locked/inactive accounts unaddressed (DEC-B06-11).
4. **PAY-07 voluntary refund vs D-15**: D-15 says lineage/transfer blocks a voluntary refund; BA PAY-07 is silent; code allows (F6-07, DEC-B06-05).
5. **"Voluntary refund" actor**: PD-12/PAY-07 define an ADMIN workflow only; a buyer-initiated refund request does not exist in the BA. Stated here, not invented.
6. **TKT-08 "alert >5 min"** has no defined channel.
7. **AC-TKT-05-02 "now=startsAt-60min"** is an unambiguous equality case; PD-06 `now < startsAt-60min` agrees. (Refund: PAY-07-01 "start >= 24h" -> boundary *allowed*; code `isAfter(start-24h)` agrees.)
No conflicting requirements were found between TKT-05, PD-06 and AC.
