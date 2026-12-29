-- Preservation of the baseline rows after Dataset v5.0 (read-only). Same column set as baseline-fingerprint.sql, restricted to rows
-- that are NOT fixtures of the dataset (fixture events are named 'Dataset v5.0 - ...').
select 'tickets_md5_baseline_rows|'||md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,qr_payload is not null),'|' order by ticket_id)) from tickets where event_id not in (select event_id from events where name like 'Dataset v5.0 - %');
select 'payments_md5_baseline_rows|'||md5(string_agg(concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state),'|' order by payment_request_id)) from payment_requests where reservation_id not in (select reservation_id from tickets where event_id in (select event_id from events where name like 'Dataset v5.0 - %'));
select 'baseline_ticket_rows|'||count(*) from tickets where event_id not in (select event_id from events where name like 'Dataset v5.0 - %');
select 'baseline_event_rows|'||count(*) from events where name not like 'Dataset v5.0 - %';
