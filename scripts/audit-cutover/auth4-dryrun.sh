#!/usr/bin/env bash
# One-shot historical audit import task in its OWN container (never replaces a running service): image <svc>:auth4-backfill, SPRING_PROFILES_ACTIVE=backfill
# (no web server, no Kafka consumers, no relay, no Flyway; scheduling is not registered while audit.backfill.mode is set) and a dry-run is a READ ONLY transaction.
# Usage: auth4-dryrun.sh <identity-service|ticketing-platform> <dry-run|verify|execute> <label> [extra "-e NAME=value" arguments, no secrets]
# Manifest + log go to $AUDIT_BACKFILL_OUT (default D:/Dev/project-backups/audit-auth4). `execute` is AUTH-5 and needs its own authorization.
svc=$1; mode=$2; label=$3; shift 3
export MSYS_NO_PATHCONV=1
out=${AUDIT_BACKFILL_OUT:-D:/Dev/project-backups/audit-auth4}
cd "${AUDIT_ACCEPTANCE_DIR:-/d/Dev/project/gate-keep-acceptance-b12}"
repo=${AUDIT_REPO_DIR:-D:/Dev/project/gate-keep}
docker compose --env-file "${AUDIT_ENV_FILE:-D:/Dev/project-secrets/dev-auth3.env}" -f $repo/docker-compose.yml -f $repo/docker/dev/compose.local.yml -f $repo/docker/dev/compose.dev-importer.yml \
  run --rm --no-deps --name auth4-$svc-$label -v $out:/out \
  -e SPRING_PROFILES_ACTIVE=backfill -e AUDIT_BACKFILL_MODE=$mode -e AUDIT_RELAY_ENABLED=false -e AUDIT_BACKFILL_MANIFEST_PATH=/out/$svc-$label.json "$@" $svc > $out/$svc-$label.log 2>&1
echo "rc=$?"
