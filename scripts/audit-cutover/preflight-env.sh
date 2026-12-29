#!/usr/bin/env bash
# BATCH-12B AUTH-1 deployment-configuration snapshot (read-only). Usage: preflight-env.sh <container> [<container> ...]
# Reads docker metadata only. Environment values are printed ONLY for an allowlist of non-secret keys; every other key is listed by name
# with "<set>" so a credential can never reach the output. Nothing is started, stopped or changed. Every docker call is time-bounded.
set -uo pipefail
ALLOW='^(TZ|SPRING_PROFILES_ACTIVE|JAVA_TOOL_OPTIONS|SERVER_PORT|AUDIT_[A-Z_]*ENABLED|AUDIT_BACKFILL_[A-Z_]*|AUDIT_LEGACY_[A-Z_]*|AUDIT_RELAY_[A-Z_]*|TICKETING_PAYMENT_[A-Z_]*(PROVIDER|MODE|ENABLED)[A-Z_]*|PAYMENT_PROVIDER|VNPAY_ENABLED|KAFKA_BOOTSTRAP_SERVERS|SPRING_KAFKA_BOOTSTRAP_SERVERS|KAFKA_SECURITY_PROTOCOL|KAFKA_SASL_MECHANISM)$'
SECRETISH='(PASS|SECRET|TOKEN|KEY|CREDENTIAL|JAAS|AUTH|PRIVATE|CERT)'
t() { timeout 20 "$@"; }
echo "# preflight-env $(date -u +%FT%TZ)"
echo "== containers (name | image | status | ports)"
t docker ps -a --format '{{.Names}} | {{.Image}} | {{.Status}} | {{.Ports}}' | LC_ALL=C sort
for c in "$@"; do
  echo "== $c"
  t docker inspect "$c" --format 'image={{.Config.Image}} restart={{.HostConfig.RestartPolicy.Name}} health={{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}} started={{.State.StartedAt}}' || { echo "(not found)"; continue; }
  echo "-- mounts (type name destination)"
  t docker inspect "$c" --format '{{range .Mounts}}{{.Type}} {{.Name}} {{.Destination}}{{"\n"}}{{end}}' | sed '/^$/d'
  echo "-- environment keys (values only for allowlisted non-secret keys)"
  t docker inspect "$c" --format '{{range .Config.Env}}{{println .}}{{end}}' | sed '/^$/d' | while IFS= read -r line; do
    k=${line%%=*}; v=${line#*=}
    if [[ "$k" =~ $ALLOW ]] && ! [[ "$k" =~ $SECRETISH ]]; then echo "$k=$v"; else echo "$k=<set>"; fi
  done | LC_ALL=C sort
  echo "-- clock inside the container"
  t docker exec "$c" sh -c 'date +"%Z %z"' 2>/dev/null || echo "(exec unavailable)"
done
