#!/usr/bin/env bash
# NFR-11 measurement: 30 s warm-up, then RUNS rounds of discovery, reservation/payment and check-in, each followed by verify.sql.
# Usage: scripts/perf/run.sh <work-dir outside the repo, containing base.json> <label>     (perf stack must be up)
set -euo pipefail
TAG="${STACK_TAG:-b14}"
work="${1:?work dir}"; label="${2:?label}"; runs="${RUNS:-3}"
here="$(cd "$(dirname "$0")" && pwd)"
out="$work/$label"; mkdir -p "$out"
win() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
k6() { # script, summary name, extra env...
  local script="$1" name="$2"; shift 2
  local args=(); for e in "$@"; do args+=(-e "$e"); done
  MSYS_NO_PATHCONV=1 docker run --rm --name "${TAG}-k6" --network eh-${TAG}_default --cpuset-cpus "${K6_CPUS:-4-7}" \
    -v "$(win "$here/k6"):/scripts:ro" -v "$(win "$work"):/work:ro" -v "$(win "$out"):/out" --user 0 \
    -e BASE_FILE=/work/base.json "${args[@]}" grafana/k6:latest run --quiet --no-color --summary-export="/out/$name.json" "/scripts/$script" > "$out/$name.txt" 2>&1 \
    && echo "  $name: PASS" || echo "  $name: FAIL (exit $?)"
}
psql() { docker exec -i ${TAG}-postgres psql -U postgres -d ticketing_platform -At "$@"; }

psql -c "CREATE EXTENSION IF NOT EXISTS pg_stat_statements" >/dev/null
# Payment -> ticket issuance is asynchronous (outbox -> Kafka): wait for the outbox to empty before judging invariants.
drain() {
  local start=$SECONDS
  until [ "$(psql -c "SELECT count(*) FROM outbox_events WHERE published_at IS NULL")" = 0 ] || [ $((SECONDS - start)) -ge 300 ]; do sleep 2; done
  sleep 5
  {
    echo "seconds waited for the outbox to empty after the reservation load: $((SECONDS - start - 5))"
    psql -c "SELECT 'payment completed -> ticket issued, seconds p50/p95/max: ' || percentile_cont(0.5) WITHIN GROUP (ORDER BY d) || ' / ' || percentile_cont(0.95) WITHIN GROUP (ORDER BY d) || ' / ' || max(d)
      FROM (SELECT extract(epoch FROM t.issued_at - p.completed_at)::float8 AS d FROM payment_requests p JOIN tickets t USING (reservation_id)
            WHERE p.status = 'COMPLETED' AND p.completed_at > now() - interval '6 minutes') x"
  } | tee "$1"
}
echo "warm-up"; k6 discovery.js warmup DURATION=30s VUS=20
psql -c "SELECT pg_stat_statements_reset()" >/dev/null
for i in $(seq 1 "$runs"); do
  echo "run $i"
  node "$here/seed.mjs" round "$(win "$work/base.json")" "$(win "$work/round-$label-$i.json")"
  k6 discovery.js "discovery-$i" DURATION="${DISCOVERY_DURATION:-1m}"
  k6 reserve.js "reserve-$i" ROUND_FILE="/work/round-$label-$i.json"
  drain "$out/drain-$i.txt"
  k6 checkin.js "checkin-$i" ROUND_FILE="/work/round-$label-$i.json"
  psql -F ' | ' < "$here/verify.sql" | tee "$out/invariants-$i.txt"
  docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' | grep ${TAG}- > "$out/stats-$i.txt"
done
# The k6 summary export embeds setup() output, i.e. access tokens: strip it so the results can be kept as evidence.
node -e 'const fs=require("fs");for(const f of fs.readdirSync(process.argv[1]).filter(f=>f.endsWith(".json"))){const p=process.argv[1]+"/"+f,d=JSON.parse(fs.readFileSync(p));delete d.setup_data;fs.writeFileSync(p,JSON.stringify(d,null,1))}' "$(win "$out")"
psql -F '|' -c "SELECT calls, round(total_exec_time::numeric,1) AS total_ms, round(mean_exec_time::numeric,2) AS mean_ms, round(max_exec_time::numeric,1) AS max_ms, rows, left(regexp_replace(query,'\s+',' ','g'),220) FROM pg_stat_statements WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database()) ORDER BY total_exec_time DESC LIMIT 25" > "$out/top-queries.txt"
docker logs ${TAG}-ticketing-platform 2>&1 | grep -cE " ERROR " | sed 's/^/ticketing ERROR log lines: /' | tee "$out/errors.txt"
