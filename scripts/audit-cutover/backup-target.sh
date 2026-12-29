#!/usr/bin/env bash
# Periodic backup of the target PostgreSQL instance (container `postgres`, three databases + roles). Wraps backup-and-verify.sh (pg_dump -Fc, SHA-256, restore into a
# throwaway container, exact row-count comparison). Output directory must be OUTSIDE the repository and ACL-protected. Never deletes anything: retention is a manual,
# reviewed step (keep 7 daily + 4 weekly + the pre-cutover set). Exit non-zero if any database fails verification.
# Usage: backup-target.sh <output-dir> [postgres-container]
set -euo pipefail
out=$1; pg=${2:-postgres}; here=$(cd "$(dirname "$0")" && pwd); rc=0
for db in identity_service ticketing_platform audit_service; do bash "$here/backup-and-verify.sh" "$pg" "$db" postgres "$out" || rc=1; done
docker exec "$pg" pg_dumpall -U postgres --globals-only > "$out/globals-$(date -u +%Y%m%dT%H%M%SZ).sql"
exit $rc
