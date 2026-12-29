-- Post-V18 structural and preservation checks (SELECT only).
\pset format unaligned
\pset tuples_only on
select 'flyway_max|'||max(version::int)||'|rows='||count(*) from flyway_schema_history where success;
select 'v17_checksum|'||checksum from flyway_schema_history where version='17';
select 'tickets_null_root|'||count(*) from tickets where root_ticket_id is null;
select 'tickets_root_ne_self_for_originals|'||count(*) from tickets where transferred_from is null and root_ticket_id<>ticket_id;
select 'lineage_constraints|'||string_agg(conname,',' order by conname) from pg_constraint where conrelid='tickets'::regclass and (conname like 'chk_tickets_lineage%' or conname like 'fk_tickets_%');
select 'lineage_indexes|'||string_agg(indexname,',' order by indexname) from pg_indexes where tablename='tickets' and (indexname like 'uq_tickets_%' or indexname='idx_tickets_root');
select 'trigger|'||tgname from pg_trigger where tgrelid='tickets'::regclass and not tgisinternal;
select 'tickets_md5_same_columns|'||md5(string_agg(concat_ws('~',ticket_id,status,owner_email,reservation_id,transfer_count,transferred_from,qr_payload is not null),'|' order by ticket_id)) from tickets;
select 'payments_md5|'||md5(string_agg(concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state),'|' order by payment_request_id)) from payment_requests;
select 'PROTECTED_PAYMENT|'||concat_ws('~',payment_request_id,reservation_id,amount_cents,status,provider,provider_environment,refund_state,reconciliation_state,(select string_agg(status,',') from tickets t where t.reservation_id=p.reservation_id)) from payment_requests p where payment_request_id='d6344a95-3f9e-476f-8191-be5268d0a915';
select 'tickets|'||count(*)||'|voided='||(select count(*) from voided_tickets)||'|checkin='||(select count(*) from checkin_records) from tickets;
