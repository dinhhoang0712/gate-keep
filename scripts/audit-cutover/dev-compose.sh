#!/usr/bin/env bash
# THE supported entry point for the Development stack (compose project: COMPOSE_PROJECT_NAME, else "gate-keep").
#   scripts/audit-cutover/dev-compose.sh <docker compose args>     e.g.  config --quiet | up -d | ps | logs identity-service | restart <svc>
# Layers: docker-compose.yml (authoritative base) + docker/dev/compose.local.yml when it exists (machine specific, git-ignored).
# Guards: destructive subcommands/flags and image BUILDS are refused (images are built only from a frozen snapshot: scripts/audit-cutover/dev-build.sh).
# The secrets env file lives outside the repository (AUDIT_ENV_FILE) and is never printed. --selftest checks the guard without calling docker.
set -euo pipefail
export MSYS_NO_PATHCONV=1
refused() { for a in "$@"; do case "$a" in down|rm|kill|prune|build|-v|--volumes|--remove-orphans|--build) return 0;; esac; done; return 1; }
if [ "${1:-}" = "--selftest" ]; then
  fail=0
  for s in "down" "down -v" "up -d --remove-orphans" "rm -f x" "kill broker" "up -d --build" "build identity-service"; do refused $s || { echo "SELFTEST FAIL (not refused): $s"; fail=1; }; done
  for s in "config --quiet" "ps" "up -d --no-deps identity-service" "logs identity-service" "restart frontend"; do refused $s && { echo "SELFTEST FAIL (wrongly refused): $s"; fail=1; }; done
  [ $fail = 0 ] && echo "SELFTEST OK: destructive/build arguments refused, safe ones allowed (docker not called)"; exit $fail
fi
if refused "$@"; then echo "refused: destructive or build argument in: $*" >&2; exit 2; fi
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -W)"
ENV_FILE="${AUDIT_ENV_FILE:-D:/Dev/project-secrets/dev-auth3.env}"
files=(-f "$REPO/docker-compose.yml")
[ -f "$REPO/docker/dev/compose.local.yml" ] && files+=(-f "$REPO/docker/dev/compose.local.yml")
exec docker compose --env-file "$ENV_FILE" "${files[@]}" "$@"
