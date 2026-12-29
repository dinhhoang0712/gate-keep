# BA-16 — Phân tích stakeholder và kế hoạch khơi gợi yêu cầu

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên.

## Stakeholder map
```mermaid
flowchart LR
 B[Buyer] --> R[Reliable Event Ticketing]
 O[Organizer] --> R
 S[Check-in Staff] --> R
 A[Platform Admin] --> R
 R <--> P[VNPay sandbox / mock]
 R --> E[Email provider]
 D[Dev and QA] -. verify .-> R
```

## Nhu cầu và xung đột
| Stakeholder | Need | Conflict | Decision | Planned question/evidence |
| --- | --- | --- | --- | --- |
| Buyer | Giá và trạng thái rõ | Giữ lâu vs quota | PD-01/02/16 | Quan sát checkout, hỏi hiểu TTL/pending không |
| Organizer | Kiểm soát nguồn cung | Doanh thu vs refund | PD-03/12 | Diễn tập hủy và refund, ghi khó khăn |
| Staff | Vào cổng nhanh | Offline vs trùng vật lý | PD-04/05/13 | Diễn tập 2 devices, quan sát conflict |
| Admin | Quyền quản trị | Quyền rộng vs privacy | PD-08/12/15 | Kiểm thử permission và audit |
| Provider VNPay | Kết quả xác thực | Callback chậm | PD-02/12/13 | Sandbox contract, không dùng tài khoản thật |
| Email provider | Delivery | Timeout vs resend | PD-17 | Fake SMTP failure, delivery state |
| VNPay/provider operations | Query/callback capability and late settlement evidence | Provider interface limits, transaction lookup, delayed callbacks | BA v2.1 / PAY-06,10 | Confirm documented sandbox capabilities; do not infer support from desired cadence |
| Dev/QA | Yêu cầu testable | Scope vs deadline | PD-09/10/18 | Review fixtures, dependency và acceptance |

## Quyền lực và mức quan tâm
Đánh giá của BA, chưa được stakeholder xác nhận.

| Stakeholder | Quyền lực | Quan tâm | Cách làm việc |
| --- | --- | --- | --- |
| Giảng viên | Cao | Trung bình | Giữ hài lòng: báo cáo theo mốc, demo |
| Team Leader / Owner | Cao | Cao | Quản lý sát: duyệt change request và cổng phát hành |
| Nhóm Dev và QA | Trung bình | Cao | Tham gia hằng ngày |
| Người mua | Thấp | Cao | Giữ thông tin: kiểm thử khả dụng |
| Nhà tổ chức | Thấp | Cao | Giữ thông tin: đóng vai UAT |
| Nhân viên cổng | Thấp | Cao | Giữ thông tin: diễn tập cổng, mất mạng |
| Quản trị nền tảng | Trung bình | Cao | Tham gia UAT quyền, hoàn tiền, kiểm toán |
| Nhà cung cấp thanh toán, email | Trung bình | Thấp | Theo dõi hợp đồng kỹ thuật |

## RACI
R thực hiện, A chịu trách nhiệm cuối, C được hỏi ý kiến, I được thông báo. Phân vai theo vai trò, chưa gán tên.

| Hoạt động | Team Leader | BA | Dev | QA | Giảng viên |
| --- | --- | --- | --- | --- | --- |
| Quyết định phạm vi và chính sách | A | R | C | C | I |
| Viết và cập nhật yêu cầu | A | R | C | C | I |
| Thiết kế kỹ thuật | A | C | R | C | I |
| Kiểm thử chấp nhận | A | C | C | R | I |
| Phát hành | A | I | R | C | I |
| Đánh giá đồ án | I | C | C | C | A/R |

## Discovery procedure
Recruit representative roles if available, record consent, date, questions, observations, evidence, conflicts and CR ID if change is necessary. These are planned interviews; no invented participation or approval. If no real users are available, use labelled role-play UAT with team members, not external stakeholder evidence.

## Câu hỏi phỏng vấn đề xuất
| Đối tượng | Câu hỏi | Giả thuyết được kiểm |
| --- | --- | --- |
| Nhà tổ chức | Lần gần nhất bán hoặc phát vé, điều gì sai? Đã xử lý thế nào? | BP-01, BP-05 |
| Nhân viên cổng | Khi mạng yếu đã cho khách vào bằng cách nào? Có mấy người soát? | BP-04, giả định một thiết bị offline |
| Người mua | Đã từng trả tiền mà chưa nhận vé chưa? Mong được báo gì? | BP-02 |
| Quản trị | Khi có khiếu nại, cần tra những gì và trong bao lâu? | BP-06 |

## Sổ ghi nhận
| Ngày | Người tham gia (vai) | Quan sát | Ảnh hưởng tới yêu cầu | CR |
| --- | --- | --- | --- | --- |
| Chưa thực hiện | — | — | — | — |
