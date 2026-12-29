#!/usr/bin/env bash
# Runs the demo dataset job by hand against the compose project of the current directory (needs only Git Bash and Docker Desktop).
#   bash scripts/demo/seed.sh            seed (same as the automatic job; idempotent) and validate
#   bash scripts/demo/seed.sh validate   validate only
# Extra compose arguments (project name, files) go in COMPOSE_ARGS. DEMO_SEED_ALLOW_EXISTING=true in the shell adds the dataset to a stack that
# already holds other data. It never touches another compose project.
set -euo pipefail
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'   # Git Bash must not rewrite /demo/... into a Windows path
cd "$(dirname "$0")/../.."
what=${1:-auto}
extra=()
[ -n "${DEMO_SEED_ALLOW_EXISTING:-}" ] && extra+=(-e "DEMO_SEED_ALLOW_EXISTING=$DEMO_SEED_ALLOW_EXISTING")
# shellcheck disable=SC2086
docker compose ${COMPOSE_ARGS:-} run --rm -e DEMO_SEED_ENABLED=true "${extra[@]}" demo-seed node /demo/seed-demo.mjs "$what"
