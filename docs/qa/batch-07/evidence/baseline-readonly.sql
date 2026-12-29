-- BATCH-07 read-only baseline (SELECT only).
\pset format unaligned
\pset tuples_only on
SET default_transaction_read_only=on;
select 'flyway_max|'||max(version::int)||'|rows='||count(*) from flyway_schema_history where success;
select 'events|'||count(*) from events;
select 'events_by_status|'||string_agg(status||'='||c, ',' order by status) from (select status, count(*) c from events group by 1) x;
select 'ticket_types|'||count(*) from ticket_types;
select 'tickets|'||count(*) from tickets;
select 'tickets_by_status|'||string_agg(status||'='||c, ',' order by status) from (select status, count(*) c from tickets group by 1) x;
select 'tickets_transferred_lineage|'||count(*) from tickets where transferred_from is not null or transfer_count>0;
select 'reservations|'||count(distinct reservation_id) from tickets;
select 'payments|'||count(*) from payment_requests;
select 'payments_by_group|'||string_agg(provider||'/'||status||'='||c, ',' order by provider,status) from (select provider,status,count(*) c from payment_requests group by 1,2) x;
select 'financial_cases|'||count(*) from payment_financial_cases;
select 'voided_tickets|'||count(*) from voided_tickets;
select 'voided_matching_ticket|'||count(*) from voided_tickets v where exists(select 1 from tickets t where t.ticket_id=v.ticket_id);
select 'voided_no_ticket|'||count(*) from voided_tickets v where not exists(select 1 from tickets t where t.ticket_id=v.ticket_id);
select 'checkin_devices|'||count(*) from checkin_devices;
select 'devices_by_status_scope|'||coalesce(string_agg(status||'/'||scope||'='||c, ',' order by status,scope),'none') from (select status, case when event_id is null then 'global' else 'event' end scope, count(*) c from checkin_devices group by 1,2) x;
select 'checkin_records|'||count(*) from checkin_records;
select 'checkin_by_outcome|'||coalesce(string_agg(outcome||'='||c, ',' order by outcome),'none') from (select outcome,count(*) c from checkin_records group by 1) x;
select 'checkin_orphans|'||count(*) from checkin_records c where c.ticket_id is not null and not exists(select 1 from tickets t where t.ticket_id=c.ticket_id);
select 'outbox_events|'||count(*) from outbox_events;
select 'tickets_md5|'||md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,qr_payload is not null),'|' order by ticket_id)) from tickets;
select 'payments_md5|'||md5(string_agg(concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state),'|' order by payment_request_id)) from payment_requests;
select 'voided_md5|'||md5(string_agg(concat_ws('~',ticket_id,reason,voided_at),'|' order by ticket_id)) from voided_tickets;
select 'checkin_md5|'||md5(string_agg(concat_ws('~',id,ticket_id,outcome,server_received_at),'|' order by id)) from checkin_records;
select 'devices_md5|'||coalesce(md5(string_agg(concat_ws('~',device_id,status,event_id,revoked_at),'|' order by device_id)),'none') from checkin_devices;
select 'PROTECTED_PAYMENT|'||concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state,(select string_agg(status,',') from tickets t where t.reservation_id=p.reservation_id)) from payment_requests p where payment_request_id='d6344a95-3f9e-476f-8191-be5268d0a915';
