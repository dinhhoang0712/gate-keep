#!/usr/bin/env bash
# BATCH-12B AUTH-1 read-only preflight. Usage:
#   scripts/audit-cutover/preflight.sh <postgres-container> <identity|ticketing> <db-name> <db-user> [output-file]
# The SQL runs in BEGIN READ ONLY ... ROLLBACK with statement/lock/idle timeouts and a 90 s wall-clock bound; it cannot change anything.
# No password is accepted or printed: psql authenticates inside the database container (local socket / trust, or the container's own PGPASSWORD).
# The output is passed through a redaction filter as a second line of defence.
set -euo pipefail
container=$1; kind=$2; db=$3; user=$4; out=${5:-/dev/stdout}
here=$(cd "$(dirname "$0")" && pwd)
case "$kind" in identity|ticketing) ;; *) echo "kind must be identity or ticketing" >&2; exit 2;; esac
{
  echo "# preflight $kind $(date -u +%FT%TZ) container=$container db=$db"
  timeout 90 docker exec -i "$container" psql -X -q -v ON_ERROR_STOP=1 -v VERBOSITY=terse -U "$user" -d "$db" < "$here/preflight-$kind.sql"
} 2>&1 | sed -E 's#(password|passwd|pwd|secret|token)=[^ ]+#\1=<redacted>#Ig; s#(postgres(ql)?://[^:/ ]+):[^@ ]+@#\1:<redacted>@#Ig' > "$out"
