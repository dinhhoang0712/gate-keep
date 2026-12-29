#!/bin/sh
# BATCH-12 WP12-09 - Kafka principals (SASL/SCRAM-SHA-512). Runs BEFORE the broker starts, against ZooKeeper (the only place the broker
# reads SCRAM credentials from in ZooKeeper mode), so the broker's own super user exists when it boots and no listener ever has to be
# unauthenticated. Idempotent: re-running sets the password from the environment again (this is also the rotation procedure).
# Secrets come from the environment only and are never printed.
set -eu

require() {
  eval "v=\${$1:-}"
  if [ -z "$v" ]; then echo "ERROR: $1 is not set" >&2; exit 1; fi
  case "$v" in *[!A-Za-z0-9._-]*) echo "ERROR: $1 may contain only letters, digits, '.', '_' and '-'" >&2; exit 1 ;; esac
  if [ "${#v}" -lt 16 ]; then echo "ERROR: $1 must be at least 16 characters" >&2; exit 1; fi
}

set_user() {
  name="$1"; var="$2"
  eval "pw=\${$var}"
  kafka-configs --zookeeper zookeeper:2181 --alter --entity-type users --entity-name "$name" \
    --add-config "SCRAM-SHA-512=[password=$pw]" >/dev/null
  echo "principal $name: credential set"
}

for v in KAFKA_ADMIN_PASSWORD KAFKA_IDENTITY_PASSWORD KAFKA_TICKETING_PASSWORD KAFKA_AUDIT_PASSWORD KAFKA_UI_PASSWORD; do require "$v"; done

# One principal per service: a source can only ever authenticate as itself.
set_user broker-admin        KAFKA_ADMIN_PASSWORD      # super user: the broker (inter-broker) and the provisioning job ONLY - never an application
set_user identity-service    KAFKA_IDENTITY_PASSWORD
set_user ticketing-platform  KAFKA_TICKETING_PASSWORD
set_user audit-service       KAFKA_AUDIT_PASSWORD
set_user kafka-ui            KAFKA_UI_PASSWORD         # metadata only (no READ on any topic): the UI cannot show audit payloads
echo "kafka principals ready"
