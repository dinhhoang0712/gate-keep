-- READ-ONLY. The 10 baseline check-in rows and 5 baseline devices must be byte-identical to the pre-BATCH-07 fingerprint.
select 'checkin_baseline_rows_md5|'||md5(string_agg(concat_ws('~',id,ticket_id,outcome,server_received_at),'|' order by id)) from checkin_records where id <= 10;
select 'devices_baseline_md5|'||md5(string_agg(concat_ws('~',device_id,status,event_id,revoked_at),'|' order by device_id)) from checkin_devices where label like 'QA-%' or label like 'Dataset v5.0%';
select 'tickets_baseline_md5|'||md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,qr_payload is not null),'|' order by ticket_id)) from tickets t where created_at < (select min(created_at) from events where name like 'LAB-B07-%' or name = 'dbg');
