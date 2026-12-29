#!/usr/bin/env bash
# Samples the isolated perf stack every INTERVAL seconds into a CSV until the file STOP exists next to it.
# Usage: scripts/perf/soak-sampler.sh <out.csv> [interval=30]
set -u
TAG="${STACK_TAG:-b14}"
out="${1:?csv}"; interval="${2:-30}"; stop="${out%.csv}.stop"
echo "t,ticketing_cpu,ticketing_mem_mib,identity_mem_mib,broker_mem_mib,postgres_mem_mib,tp_heap_mib,tp_hikari_active,tp_hikari_pending,tp_threads,tp_gc_pause_s,outbox_pending,id_heap_mib,id_hikari_active,pg_connections,ticketing_restarts" > "$out"
metric() { docker exec "$1" curl -s localhost:"$2"/actuator/prometheus 2>/dev/null; }
num() { awk -v re="$1" '$0 ~ re {s+=$NF} END {printf "%.1f", s/1048576}' ; }
while [ ! -e "$stop" ]; do
  tp="$(metric ${TAG}-ticketing-platform 9091)"; id="$(metric ${TAG}-identity-service 9087)"
  st="$(docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' | grep ${TAG}- )"
  mem() { echo "$st" | awk -v n="$1" '$1==n {v=$3; if (v ~ /GiB/) {sub(/GiB/,"",v); v*=1024} else {sub(/MiB/,"",v)}; print v}'; }
  cpu() { echo "$st" | awk -v n="$1" '$1==n {gsub("%","",$2); print $2}'; }
  heap() { echo "$1" | awk '/^jvm_memory_used_bytes\{.*area="heap"/ {s+=$NF} END {printf "%.1f", s/1048576}'; }
  g() { echo "$1" | awk -v m="$2" '$0 ~ "^"m"\\{" {print $NF; exit}'; }
  pending="$(docker exec ${TAG}-postgres psql -U postgres -d ticketing_platform -At -c "SELECT count(*) FROM outbox_events WHERE published_at IS NULL" 2>/dev/null)"
  pgc="$(docker exec ${TAG}-postgres psql -U postgres -At -c "SELECT count(*) FROM pg_stat_activity" 2>/dev/null)"
  gcs="$(echo "$tp" | awk '/^jvm_gc_pause_seconds_sum/ {s+=$NF} END {printf "%.2f", s}')"
  echo "$(date +%H:%M:%S),$(cpu ${TAG}-ticketing-platform),$(mem ${TAG}-ticketing-platform),$(mem ${TAG}-identity-service),$(mem ${TAG}-broker),$(mem ${TAG}-postgres),$(heap "$tp"),$(g "$tp" hikaricp_connections_active),$(g "$tp" hikaricp_connections_pending),$(g "$tp" jvm_threads_live_threads),$gcs,$pending,$(heap "$id"),$(g "$id" hikaricp_connections_active),$pgc,$(docker inspect -f '{{.RestartCount}}' ${TAG}-ticketing-platform)" >> "$out"
  sleep "$interval"
done
