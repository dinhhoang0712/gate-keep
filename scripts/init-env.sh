#!/usr/bin/env bash
# Creates .env from .env.example and fills the one value that must be generated (NOTIFICATION_TOKEN_KEY, 32 random bytes, base64).
# Needs only Git Bash / a POSIX shell and Docker Desktop: if openssl is missing, a throw-away alpine container generates the key.
# Safe to re-run: an existing .env is never overwritten, and an already generated key is kept.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -e .env ]; then echo ".env already exists - left untouched"; else cp .env.example .env; echo "created .env from .env.example"; fi
if grep -q '^NOTIFICATION_TOKEN_KEY=GENERATE_WITH' .env; then
  if command -v openssl >/dev/null 2>&1; then key=$(openssl rand -base64 32); else key=$(MSYS_NO_PATHCONV=1 docker run --rm alpine:3 sh -c 'head -c 32 /dev/urandom | base64'); fi
  key=$(printf '%s' "$key" | tr -d '\r\n')
  sed -i.bak "s#^NOTIFICATION_TOKEN_KEY=GENERATE_WITH.*#NOTIFICATION_TOKEN_KEY=${key}#" .env && rm -f .env.bak
  echo "generated NOTIFICATION_TOKEN_KEY (not printed)"
else
  echo "NOTIFICATION_TOKEN_KEY already set"
fi
echo "Next: docker compose up -d --build   (then: the demo dataset loads automatically when DEMO_SEED_ENABLED=true)"
