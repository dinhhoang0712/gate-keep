#!/usr/bin/env bash
# Builds the Development images from a FROZEN snapshot directory (never from the live shared working tree) under an explicit tag.
# Usage: dev-build.sh <snapshot-dir> <tag>     e.g.  dev-build.sh D:/Dev/project/gate-keep-acceptance-b12 rev2
# Produces identity-service:<tag>, ticketing-platform:<tag>, audit-service:<tag>, gate-keep-frontend:<tag>. The ":local" tags are never overwritten.
set -euo pipefail
export MSYS_NO_PATHCONV=1
snap="${1:?snapshot dir}"; tag="${2:?tag}"
[ "$tag" != "local" ] || { echo "refused: ':local' is the rollback tag" >&2; exit 2; }
[ -f "$snap/backend/pom.xml" ] || { echo "not a repository snapshot: $snap" >&2; exit 2; }
docker build -f "$snap/backend/identity-service/Dockerfile"   -t "identity-service:$tag"   "$snap/backend"
docker build -f "$snap/backend/ticketing-platform/Dockerfile" -t "ticketing-platform:$tag" "$snap/backend"
docker build -f "$snap/backend/audit-service/Dockerfile"      -t "audit-service:$tag"      "$snap/backend"
docker build -t "gate-keep-frontend:$tag" --build-arg "VITE_USER_SERVICE_URL=${VITE_USER_SERVICE_URL:-http://localhost:5173}" --build-arg "VITE_TICKETING_SERVICE_URL=${VITE_TICKETING_SERVICE_URL:-http://localhost:5173}" "$snap/frontend"
