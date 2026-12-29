#!/usr/bin/env bash
# BATCH-12B AUTH-2 (requires Project Owner authorization before it is run against shared Development).
# Usage: backup-and-verify.sh <postgres-container> <db-name> <db-user> <output-dir>
# 1. pg_dump -Fc of the source database (a read-only, snapshot-consistent export; the source is not modified);
# 2. SHA-256 of the dump;
# 3. restore into a THROWAWAY container (never into the shared server) and compare the exact row count of every public table with the source;
# 4. remove the throwaway container. Exit 0 only if every table matches. The dump contains data: keep it outside the repository.
set -euo pipefail
src=$1; db=$2; user=$3; outdir=$4
mkdir -p "$outdir"
stamp=$(date -u +%Y%m%dT%H%M%SZ)
dump="$outdir/${db}-${stamp}.dump"
chk="audit-restore-check-$$"
cleanup() { docker rm -f "$chk" >/dev/null 2>&1 || true; }
trap cleanup EXIT
timeout 900 docker exec "$src" pg_dump -U "$user" -Fc "$db" > "$dump"
sha256sum "$dump" | tee "$dump.sha256"
img=$(docker inspect "$src" --format '{{.Config.Image}}')
docker run -d --name "$chk" -e POSTGRES_HOST_AUTH_METHOD=trust "$img" >/dev/null
for i in $(seq 1 60); do docker exec "$chk" pg_isready -U postgres >/dev/null 2>&1 && break; sleep 1; done
docker exec "$chk" psql -U postgres -qc "CREATE DATABASE restore_check"
# roles referenced by ownership may not exist in the throwaway server: restore without owners/privileges (data fidelity is what is verified)
docker exec -i "$chk" pg_restore -U postgres -d restore_check --no-owner --no-privileges < "$dump"
counts() { # $1 container, $2 db, $3 user
  docker exec "$1" psql -U "$3" -d "$2" -At -c "SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public' ORDER BY 1" | while read -r t; do
    echo "$t $(docker exec "$1" psql -U "$3" -d "$2" -At -c "SELECT count(*) FROM public.$t")"
  done
}
counts "$src" "$db" "$user" > "$dump.counts.src"
counts "$chk" restore_check postgres > "$dump.counts.restored"
if diff -u "$dump.counts.src" "$dump.counts.restored"; then echo "RESTORE VERIFIED: $(wc -l < "$dump.counts.src") tables, identical row counts"; else echo "RESTORE MISMATCH" >&2; exit 1; fi
