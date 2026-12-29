#!/bin/sh
# Writes a throw-away env file (random secrets, demo seed, MOCK payment, e-mail capture) for the isolated perf stack.
# Usage: sh docker/perf/new-perf-env.sh /path/outside/the/repository/perf.env
set -eu
out="${1:?target file}"
[ -e "$out" ] && { echo "refusing to overwrite $out" >&2; exit 1; }
root="$(cd "$(dirname "$0")/../.." && pwd)"
secret() { openssl rand -hex 24; }
{
  grep -E '^[A-Z_]+=' "$root/.env.example" | grep -vE '(PASSWORD|SECRET|CREDENTIAL_[A-Z]+|TOKEN_KEY|ACCESS_KEY|ROOT_USER)=|^(MAIL_|CORS_|FRONTEND_|VITE_|IDENTITY_SERVICE_FLYWAY|TICKETING_REQUIRE|TICKETING_PAYMENT_ALLOW)'
  for name in $(grep -oE '^[A-Z_]+(PASSWORD|SECRET|CREDENTIAL_[A-Z]+|ACCESS_KEY|ROOT_USER)=' "$root/.env.example" | tr -d '=' | grep -vE '^(MAIL_|SEED_)'); do
    echo "$name=$(secret)"
  done
  echo "NOTIFICATION_TOKEN_KEY=$(openssl rand -base64 32)"
  echo "IDENTITY_SERVICE_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/dev-seed"
  echo "TICKETING_REQUIRE_VERIFIED_EMAIL=false"
  echo "TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME=true"
  echo "MAIL_MODE=CAPTURE"
  echo "MAIL_HOST=host.docker.internal"
  echo "MAIL_PORT=12525"
  echo "MAIL_SMTP_AUTH=false"
  echo "MAIL_STARTTLS=false"
  for name in CORS_ALLOWED_ORIGINS FRONTEND_BASE_URL VITE_USER_SERVICE_URL VITE_TICKETING_SERVICE_URL; do
    echo "$name=http://localhost:15173"
  done
} > "$out"
