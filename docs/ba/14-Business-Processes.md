# BA-14 — Business process maps

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

These are Mermaid swimlane-like flowcharts (BPMN-inspired), not executable BPMN 2.0 XML. Gateways express business decisions. For precise guards, see decision/state tables.

## BP-01 — Purchase and fulfillment
```mermaid
flowchart TD
 subgraph Buyer
 A[Select event and quote] --> B[Submit reservation]
 H[Pay / view pending] --> V[View issued ticket]
 end
 subgraph Platform
 B --> C{Eligible and quota?}
 C -->|No| D[Reject / waitlist]
 C -->|Yes| E[Hold and freeze price]
 E --> H
 H --> F{Verified result}
 F -->|Unknown| P[Keep pending / reconcile]
 P --> F
 F -->|Failure| X[Release eligible hold]
 F -->|Captured| G{Fulfillment eligible?}
 G -->|Yes| I[Issue once]
 G -->|No| R[Refund obligation]
 I --> V
 end
```

## BP-02 — Organizer setup
```mermaid
flowchart TD
 A[Create DRAFT] --> B[Configure ticket types]
 B --> C[Schedule / category / banner]
 C --> D{Publish?}
 D -->|Yes| E[PUBLISHED]
 D -->|No| A
 E --> F[Sales and event operations]
 A --> G[Cancel with reason]
 F --> G
 G --> H[Stop sales and admission]
 H --> I[Classify obligations and notify]
```

## BP-03 — Payment and refund
```mermaid
flowchart TD
 A[Owner payment request] --> B{Existing payment?}
 B -->|Yes| C[Return same]
 B -->|No| D{Eligible hold?}
 D -->|No| X[Reject]
 D -->|Yes| E[Create FREE / MOCK / VNPAY]
 E --> F{Verified collection?}
 F -->|Unknown| P[Reconcile pending]
 P --> F
 F -->|No confirmed collection| Q[Release eligible hold]
 F -->|Yes| G{Can fulfill?}
 G -->|Yes| H[Issue once]
 G -->|No| I[Refund required]
 H --> J{Admin eligible refund?}
 I --> J
 J -->|Yes| K[Persist request then call provider]
 K --> L{Confirmed full refund?}
 L -->|Unknown| M[Query status / protect rights]
 M --> L
 L -->|Yes| N[REFUNDED and invalidate rights]
```

## BP-04 — Online and offline check-in
```mermaid
flowchart TD
 A[Scan QR] --> B{Network?}
 B -->|Online| C[Server validates device and replay]
 B -->|Offline| D{Local cache and eligible?}
 D -->|No| E[Local reject / online required]
 D -->|Yes| F[Durably queue / PROVISIONAL]
 F --> G[Reconnect and batch same UUID]
 G --> C
 C --> H{Signature event window rights and entries valid?}
 H -->|Yes| I[ACCEPTED and entryNo]
 H -->|No| J[Structured reject outcome]
 I --> K[Audit and ACK]
 J --> K
```

## BP-05 — Waitlist, coupon and guest
```mermaid
flowchart TD
 A[Not enough quota] --> B[Join WAITING]
 B --> C[Quota released]
 C --> D{First fitting plus cap?}
 D -->|No| B
 D -->|Yes| E[Offer real reservation]
 E --> F{Payment or decline / expiry}
 F -->|Paid and issued| G[CONVERTED]
 F -->|Eligible release| C
 F -->|Pending| E
 H[Direct buyer / guest] --> I{Eligible waitlist claim?}
 I -->|Yes| J[Protect queue priority]
 I -->|No| K[Validate quota and coupon or guest batch]
 K --> L[Atomic reservation or guest issuance]
```

## BP-06 — Identity lifecycle
Register → ACTIVE unverified → login with `email_verified=false` → resend/verify → verified account. Unverified users can browse public events/profile and logout; new reserve, waitlist enrollment and payment creation require verification. Existing payment obligation recovery/resolution remains available subject to current status, role and ownership. Failed login 5→LOCKED; password reset is one-time and atomically updates credentials/token state; ADMIN lock/unlock/role updates are audited and last-active-admin protected. Current role/lock authority is checked at protected operations.

## BP-07 — Reporting
Authorized event scope → read inventory/financial/entry data → derive totals and calendar buckets → render dashboards → export safe CSV. Analytics failures independent from checkout/report. No raw QR/secret export; actual money confirmed only.

## BP-08 — Event cancellation
Stop selling/admission first → create durable obligations and notification requests → release unpaid hold only → reconcile pending → record late capture/fulfillment failure → admin refund confirmed full → revoke rights and update reporting → keep evidence. Do not automatically call external refund in bulk. Staff offline may have stale information, organizer must stop provisional admission when cancellation known.

## BP-09 — Unresolved payment follow-up
Reconcile eligible pending payments every 60 seconds → create durable alert at 5 minutes if unresolved → protect the hold while collection is uncertain → check late collection frequently for 30 minutes after expiry closure → perform bounded approximately hourly follow-up through 24 hours only where the verified provider interface supports it → move unresolved risk records into the ADMIN queue after 24 hours. Process verified callbacks at any time. ADMIN acknowledges alerts within 24 hours and takes an evidence-backed resolution action within 48 hours of identifying a refund obligation. Elapsed time never fabricates FAILED, REFUNDED or resolution.

## BP-10 — Offline authority preparation
Authorized Organizer/ADMIN designates one event device while online → provision identity/key/cache → use PROVISIONAL only on that device during network loss → sync by UUID → server adjudicates. A replacement stays online-only until the previous authority safely ends or documented controlled procedure establishes cessation.

## BP-11 — Điều tra kiểm toán
```mermaid
flowchart TD
 subgraph Admin
 A[Nhận khiếu nại] --> B[Tra cứu theo thời gian / đối tượng]
 F[Kết luận và xuất bằng chứng]
 end
 subgraph AuditService
 B --> C{Là ADMIN hiện hành?}
 C -->|Không| D[403 và ghi lần từ chối]
 C -->|Có| E[Trả danh sách / dòng thời gian]
 E --> G{Đối soát báo thiếu bản ghi?}
 G -->|Có| H[Ghi yêu cầu rồi phát lại]
 H --> E
 G -->|Xung đột| I[Ghi xem xét, không sửa dữ liệu]
 I --> F
 G -->|Không| F
 end
```
