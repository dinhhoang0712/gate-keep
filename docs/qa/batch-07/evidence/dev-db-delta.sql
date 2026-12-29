-- READ-ONLY. Attribution of every Development-DB row added during BATCH-07 phase 02 (by fixture name prefix).
select 'events_total|'||count(*) from events;
select 'events_lab_b07|'||count(*) from events where name like 'LAB-B07-%';
select 'events_live_b07|'||count(*) from events where name like 'LIVE-B07-%';
select 'events_ds6|'||count(*) from events where name like '[DS6 %';
select 'events_other_added|'||count(*) from events where name not like 'LAB-B07-%' and name not like 'LIVE-B07-%' and name not like '[DS6 %';
select 'tickets_total|'||count(*) from tickets;
select 'tickets_in_b07_events|'||count(*) from tickets t join events e on e.event_id=t.event_id where e.name like 'LAB-B07-%' or e.name like 'LIVE-B07-%' or e.name like '[DS6 %';
select 'tickets_outside_b07_events|'||count(*) from tickets t join events e on e.event_id=t.event_id where not (e.name like 'LAB-B07-%' or e.name like 'LIVE-B07-%' or e.name like '[DS6 %');
select 'devices_total|'||count(*) from checkin_devices;
select 'devices_b07_labels|'||count(*) from checkin_devices where label like 'LAB-B07-%' or label like 'LIVE-B07-%' or label like '[DS6 %';
select 'records_total|'||count(*) from checkin_records;
select 'records_in_b07_events|'||count(*) from checkin_records r join events e on e.event_id=r.event_id where e.name like 'LAB-B07-%' or e.name like 'LIVE-B07-%' or e.name like '[DS6 %';
select 'records_unattributed_event|'||count(*) from checkin_records where event_id is null;
select 'records_baseline_ids_unchanged_md5|'||md5(string_agg(concat_ws('~',id,ticket_id,device_id,idempotency_key,outcome,entry_no),'|' order by id)) from checkin_records where id <= 10;
