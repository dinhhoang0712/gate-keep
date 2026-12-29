-- BATCH-06 read-only baseline/preservation fingerprint (SELECT only).
\pset format unaligned
\pset tuples_only on
SET default_transaction_read_only=on;
select 'flyway_max|'||max(version::int)||'|rows='||count(*) from flyway_schema_history where success;
select 'events|'||count(*) from events;
select 'ticket_types|'||count(*) from ticket_types;
select 'tickets|'||count(*) from tickets;
select 'tickets_by_status|'||string_agg(status||'='||c, ',' order by status) from (select status, count(*) c from tickets group by 1) x;
select 'reservations|'||count(distinct reservation_id) from tickets;
select 'payments|'||count(*) from payment_requests;
select 'payments_by_group|'||string_agg(provider||'/'||status||'='||c, ',' order by provider,status) from (select provider,status,count(*) c from payment_requests group by 1,2) x;
select 'voided_tickets|'||count(*) from voided_tickets;
select 'checkin_records|'||count(*) from checkin_records;
select 'checkin_devices|'||count(*) from checkin_devices;
select 'financial_cases|'||count(*) from payment_financial_cases;
select 'tickets_md5|'||md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,qr_payload is not null),'|' order by ticket_id)) from tickets;
select 'payments_md5|'||md5(string_agg(concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state),'|' order by payment_request_id)) from payment_requests;
select 'voided_md5|'||md5(string_agg(concat_ws('~',ticket_id,reason,voided_at),'|' order by ticket_id)) from voided_tickets;
select 'checkin_md5|'||md5(string_agg(concat_ws('~',id,ticket_id,outcome,server_received_at),'|' order by id)) from checkin_records;
select 'PROTECTED_PAYMENT|'||concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state,(select string_agg(status,',') from tickets t where t.reservation_id=p.reservation_id)) from payment_requests p where payment_request_id='d6344a95-3f9e-476f-8191-be5268d0a915';
