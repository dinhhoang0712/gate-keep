#!/usr/bin/env bash
# AUTH-4/5 delta mechanism. `auth4-baseline.sh capture <file>` records key=value facts of the legacy sources, the live source ledgers and the central store
# (counts, max ids, ledger max seq, id-set fingerprints of the legacy rows). `auth4-baseline.sh delta <file>` re-reads them and prints what changed since the
# capture (new legacy rows, new live events, vanished/altered legacy rows). Read-only (BEGIN READ ONLY ... ROLLBACK); prints counts and hashes, no row content.
# Usage: auth4-baseline.sh capture|delta <baseline-file> [postgres-container]
set -euo pipefail
mode=$1; file=$2; pg=${3:-postgres}
q() { docker exec "$pg" psql -U postgres -d "$1" -X -At -c "BEGIN READ ONLY; $2; ROLLBACK;" | grep -v -E '^(BEGIN|ROLLBACK)$'; }
facts() {
  echo "identity.admin_user_audit.count=$(q identity_service "SELECT count(*) FROM admin_user_audit")"
  echo "identity.admin_user_audit.max_id=$(q identity_service "SELECT coalesce(max(id),0) FROM admin_user_audit")"
  echo "identity.admin_user_audit.fingerprint=$(q identity_service "SELECT md5(coalesce(string_agg(r::text,'|' ORDER BY id),'')) FROM admin_user_audit r")"
  echo "identity.security_event.count=$(q identity_service "SELECT count(*) FROM security_event")"
  echo "identity.security_event.max_id=$(q identity_service "SELECT coalesce(max(id),0) FROM security_event")"
  echo "identity.security_event.fingerprint=$(q identity_service "SELECT md5(coalesce(string_agg(r::text,'|' ORDER BY id),'')) FROM security_event r")"
  echo "identity.ledger.count=$(q identity_service "SELECT count(*) FROM audit_source_event")"
  echo "identity.ledger.max_seq=$(q identity_service "SELECT coalesce(max(source_seq),0) FROM audit_source_event")"
  echo "identity.ledger.historical_markers=$(q identity_service "SELECT count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'historical_import'")"
  for t in checkin_records checkin_devices payment_dispositions; do
    echo "ticketing.$t.count=$(q ticketing_platform "SELECT count(*) FROM $t")"
    echo "ticketing.$t.fingerprint=$(q ticketing_platform "SELECT md5(coalesce(string_agg(r::text,'|' ORDER BY r::text),'')) FROM $t r")"
  done
  echo "ticketing.checkin_records.max_id=$(q ticketing_platform "SELECT coalesce(max(id),0) FROM checkin_records")"
  echo "ticketing.checkin_devices.max_id=$(q ticketing_platform "SELECT coalesce(max(id),0) FROM checkin_devices")"
  echo "ticketing.ledger.count=$(q ticketing_platform "SELECT count(*) FROM audit_source_event")"
  echo "ticketing.ledger.max_seq=$(q ticketing_platform "SELECT coalesce(max(source_seq),0) FROM audit_source_event")"
  echo "ticketing.ledger.historical_markers=$(q ticketing_platform "SELECT count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'historical_import'")"
  echo "central.events.count=$(q audit_service "SELECT count(*) FROM audit_events")"
  echo "central.events.imported=$(q audit_service "SELECT count(*) FROM audit_events WHERE origin='IMPORTED'")"
  echo "central.ingestion_failures=$(q audit_service "SELECT count(*) FROM audit_ingestion_failures")"
}
case "$mode" in
  capture) facts > "$file"; echo "captured $(wc -l < "$file") facts into $file" ;;
  delta)
    facts > "$file.now"
    if diff -u "$file" "$file.now" > "$file.diff"; then echo "NO DELTA since the baseline"; else echo "DELTA since the baseline:"; grep -E '^[+-][a-z]' "$file.diff"; fi
    echo "legacy rows added since baseline: admin_user_audit=$(q identity_service "SELECT count(*) FROM admin_user_audit WHERE id > $(grep '^identity.admin_user_audit.max_id=' "$file" | cut -d= -f2)") security_event=$(q identity_service "SELECT count(*) FROM security_event WHERE id > $(grep '^identity.security_event.max_id=' "$file" | cut -d= -f2)") checkin_records=$(q ticketing_platform "SELECT count(*) FROM checkin_records WHERE id > $(grep '^ticketing.checkin_records.max_id=' "$file" | cut -d= -f2)") checkin_devices=$(q ticketing_platform "SELECT count(*) FROM checkin_devices WHERE id > $(grep '^ticketing.checkin_devices.max_id=' "$file" | cut -d= -f2)")" ;;
  *) echo "usage: $0 capture|delta <file>" >&2; exit 2 ;;
esac
