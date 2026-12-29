#!/usr/bin/env bash
# BATCH-15 backup/restore verification for the three Gate-Keep databases on an ISOLATED stack.
# Usage: restore-drill.sh <postgres-container> <output-dir> [writer-container ...]
# Writer containers (the three applications) are stopped for the drill and started again afterwards: a backup compared with a live, still-growing
# source cannot be judged (docs/postgres-migration.md: keep all writers stopped).
# For each database: pg_dump -Fc, SHA-256, restore (WITH owners, after replaying the cluster roles) into a throwaway server, then compare
#   schema (pg_dump --schema-only), exact row counts of every table, Flyway history (version+checksum+success), constraint/index/sequence/trigger counts.
# Writes only to <output-dir> and to the throwaway container, which is always removed. Never touches the source data.
# The dumps contain data: keep <output-dir> outside the repository; only the *.report files are evidence.
set -uo pipefail
src=${1:?postgres container}; out=${2:?output dir}; shift 2; writers=("$@")
mkdir -p "$out"
chk="restore-drill-$$"
cleanup() { docker rm -f "$chk" >/dev/null 2>&1 || true; [ ${#writers[@]} -gt 0 ] && docker start "${writers[@]}" >/dev/null 2>&1 || true; }
trap cleanup EXIT
[ ${#writers[@]} -gt 0 ] && { docker stop "${writers[@]}" >/dev/null; echo "writers stopped: ${writers[*]}"; sleep 3; }
img=$(docker inspect "$src" --format '{{.Config.Image}}')
docker exec "$src" pg_dumpall -U postgres --roles-only > "$out/roles.sql" || exit 1
sha256sum "$out/roles.sql" > "$out/roles.sql.sha256"
docker run -d --name "$chk" -e POSTGRES_HOST_AUTH_METHOD=trust "$img" >/dev/null || exit 1
for i in $(seq 1 60); do docker exec "$chk" pg_isready -U postgres >/dev/null 2>&1 && break; sleep 1; done
# the target already has the "postgres" role: replaying CREATE ROLE postgres is expected to fail, nothing else may
docker exec -i "$chk" psql -U postgres -q < "$out/roles.sql" > /dev/null 2> "$out/roles.restore.err"
if grep -i error "$out/roles.restore.err" | grep -vq 'role "postgres" already exists'; then echo "ROLE RESTORE ERRORS"; cat "$out/roles.restore.err"; exit 1; fi

# pg_dump 16.x writes a random \restrict token per dump, and PostgreSQL deparses a restored "x = ANY (ARRAY[...])" CHECK in a different but equivalent
# form: CHECK lines are compared with casts/parentheses removed; every other line (owners, privileges, defaults, indexes) is compared verbatim.
norm() { grep -v '^--' | grep -v '^$' | grep -v -E '^.(un)?restrict ' | sed -E '/CHECK|ARRAY\[/ { s/::[a-z ]+(\[\])?//g; s/[()]//g; s/ +//g }'; }

fail=0
for db in identity_service ticketing_platform audit_service; do
  rep="$out/$db.report"; : > "$rep"
  dump="$out/$db.dump"
  docker exec "$src" pg_dump -U postgres -Fc "$db" > "$dump"
  sha=$(sha256sum "$dump" | cut -d' ' -f1); echo "dump sha256 $sha size $(stat -c %s "$dump") bytes" >> "$rep"; echo "$sha  $db.dump" > "$dump.sha256"
  docker exec "$chk" psql -U postgres -qc "CREATE DATABASE $db"
  if ! docker exec -i "$chk" pg_restore -U postgres -d "$db" --exit-on-error < "$dump" 2>> "$rep"; then echo "pg_restore FAILED" >> "$rep"; fail=1; fi
  q() { docker exec "$1" psql -U postgres -d "$db" -At -c "$2"; }

  docker exec "$src" pg_dump -U postgres --schema-only "$db" | norm > "$out/$db.schema.src"
  docker exec "$chk" pg_dump -U postgres --schema-only "$db" | norm > "$out/$db.schema.restored"
  if diff -q "$out/$db.schema.src" "$out/$db.schema.restored" >/dev/null; then
    echo "schema (owners/privileges verbatim, CHECK deparse normalised): IDENTICAL ($(wc -l < "$out/$db.schema.src") lines)" >> "$rep"
  else echo "schema: DIFFERENT" >> "$rep"; fail=1; diff "$out/$db.schema.src" "$out/$db.schema.restored" | head -20 >> "$rep"; fi

  while IFS='|' read -r n s; do
    a=$(q "$src" "$s"); b=$(q "$chk" "$s")
    if [ "$a" = "$b" ]; then echo "$n: $a = $b OK" >> "$rep"; else echo "$n: $a != $b MISMATCH" >> "$rep"; fail=1; fi
  done <<'LIST'
constraints|SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid=c.connamespace WHERE n.nspname='public'
indexes|SELECT count(*) FROM pg_indexes WHERE schemaname='public'
sequences|SELECT count(*) FROM pg_sequences WHERE schemaname='public'
triggers|SELECT count(*) FROM pg_trigger WHERE NOT tgisinternal
LIST

  hist="SELECT version||' '||coalesce(checksum::text,'')||' '||success FROM flyway_schema_history ORDER BY installed_rank"
  if [ "$(q "$src" "$hist")" = "$(q "$chk" "$hist")" ]; then
    echo "flyway history (version, checksum, success): IDENTICAL ($(q "$src" "SELECT count(*) FROM flyway_schema_history") rows, latest $(q "$src" "SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1"))" >> "$rep"
  else echo "flyway history: DIFFERENT" >> "$rep"; fail=1; fi

  counts() { q "$1" "SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public' ORDER BY 1" | while read -r t; do echo "$t $(q "$1" "SELECT count(*) FROM public.$t")"; done; }
  counts "$src" > "$out/$db.counts.src"; counts "$chk" > "$out/$db.counts.restored"
  if diff -q "$out/$db.counts.src" "$out/$db.counts.restored" >/dev/null; then
    echo "row counts: IDENTICAL across $(wc -l < "$out/$db.counts.src") tables ($(awk '{s+=$2} END {print s}' "$out/$db.counts.src") rows)" >> "$rep"
  else echo "row counts: DIFFERENT" >> "$rep"; diff "$out/$db.counts.src" "$out/$db.counts.restored" >> "$rep"; fail=1; fi
  cat "$rep"
done
# business invariants on the RESTORED ticketing database (oversell, double payment, counter drift, check-in limits ...): every line must report 0
verify="$(dirname "$0")/../perf/verify.sql"
if [ -f "$verify" ]; then
  docker exec -i "$chk" psql -U postgres -d ticketing_platform -At -F ' | ' < "$verify" > "$out/restored-invariants.txt" 2>&1
  cat "$out/restored-invariants.txt"
  if grep -E '\| *[1-9][0-9]*$' "$out/restored-invariants.txt" | grep -vi 'ERROR log' >/dev/null; then echo "restored data violates a business invariant"; fail=1; fi
fi
echo "$out" > "$out/.last"
if [ "$fail" = 0 ]; then echo "RESTORE DRILL PASSED"; else echo "RESTORE DRILL FAILED"; exit 1; fi
