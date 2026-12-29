# BATCH-14 — Kiến trúc giám sát

```mermaid
flowchart LR
  I[identity-service :9087] --> P[Prometheus 127.0.0.1:9095]
  T[ticketing-platform :9091] --> P
  A[audit-service :8093] --> P
  P --> G[Grafana 127.0.0.1:3000]
  P --> R[Luật cảnh báo alerts.yml]
```

- Lớp tùy chọn: `docker/monitoring/compose.monitoring.yml`, profile `monitoring`. Không đổi stack mặc định.
- Scrape qua mạng nội bộ compose; cổng management của service vẫn không publish. Hai giao diện chỉ mở trên 127.0.0.1; Grafana bắt buộc `GRAFANA_ADMIN_PASSWORD`.
- Cảnh báo dừng ở trạng thái trong Prometheus (`/alerts`); chưa có Alertmanager hay kênh gửi ra ngoài.
- Ngưỡng trong `alerts.yml` là đề xuất kỹ thuật, chưa được Owner/TL duyệt (D-A14 còn mở).

## Danh mục metric
| Nhóm | Metric | Nguồn | Label |
|---|---|---|---|
| Sức khỏe | `up` | Prometheus | service |
| HTTP | `http_server_requests_seconds_{count,sum,max}` | Micrometer | method, uri (mẫu route), status, outcome |
| JVM | `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`, `jvm_threads_live_threads`, `process_cpu_usage` | Micrometer | area, id |
| DB pool | `hikaricp_connections_active`, `_pending` | Micrometer | pool |
| Kafka | `kafka_consumer_fetch_manager_records_lag_max` | client Kafka | client_id |
| Outbox nghiệp vụ (mới) | `outbox_pending`, `outbox_pending_oldest_age_seconds` | identity, ticketing | — |
| Sổ audit | `audit_ledger_pending`, `_oldest_pending_seconds`, `_expired_leases`, `_high_attempts` | identity, ticketing | — |
| Đối soát audit | `audit_reconciliation_open_items`, `_last_complete_age_seconds`, `_last_run_failed` | audit-service | source_service, kind |
| Thông báo | `notification_deliveries`, `notification_pending_oldest_age_seconds`, `notification_delivery_*_total` | ticketing | status |

Cardinality: không label nào chứa email, token, ticketId hay dữ liệu cá nhân; `uri` là mẫu route của Spring.

**Chưa có:** bộ đếm nghiệp vụ check-in theo outcome và thất bại đặt chỗ/thanh toán (hiện chỉ suy được qua status HTTP); exporter cho PostgreSQL và Kafka broker.

## Chạy
```bash
GRAFANA_ADMIN_PASSWORD=... docker compose -f docker-compose.yml -f docker/monitoring/compose.monitoring.yml --profile monitoring up -d
```
