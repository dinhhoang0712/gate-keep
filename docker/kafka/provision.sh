#!/bin/sh
# BATCH-12 WP12-09 - explicit Kafka topics and least-privilege ACLs. Runs once per `docker compose up` AFTER the broker is healthy, as the
# broker's super user (kafka-provision is the ONLY client that holds it). Idempotent: topics use --if-not-exists, ACL adds are no-ops when
# they already exist. Nothing here widens access with a wildcard principal, and ANONYMOUS has no ACL at all.
set -eu

: "${KAFKA_ADMIN_PASSWORD:?KAFKA_ADMIN_PASSWORD is not set}"
BOOT="${KAFKA_BOOTSTRAP:-broker:29092}"
CFG=/tmp/admin-client.properties
umask 077
cat > "$CFG" <<EOF
security.protocol=SASL_PLAINTEXT
sasl.mechanism=SCRAM-SHA-512
sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="broker-admin" password="${KAFKA_ADMIN_PASSWORD}";
EOF

topic() { # name partitions retention-ms
  kafka-topics --bootstrap-server "$BOOT" --command-config "$CFG" --create --if-not-exists --topic "$1" \
    --partitions "$2" --replication-factor 1 --config "retention.ms=$3" >/dev/null
  echo "topic $1 partitions=$2 retention.ms=$3"
}
acl() { kafka-acls --bootstrap-server "$BOOT" --command-config "$CFG" --add --force "$@" >/dev/null; }
topic_acl() { # principal operations topic
  p="$1"; ops="$2"; t="$3"; set --
  for o in $ops; do set -- "$@" --operation "$o"; done
  acl --allow-principal "User:$p" "$@" --topic "$t"
}

MONTH=2592000000   # 30 days
QUARTER=7776000000 # 90 days
WEEK=604800000     # 7 days (Kafka default for the business topics, unchanged)

# --- audit topics: explicit, source-specific, DLT partitions >= source partitions
topic audit.events.identity.v1   3 "$MONTH"
topic audit.events.ticketing.v1  3 "$MONTH"
topic audit.events.dlt.v1        3 "$QUARTER"

# --- existing business topics (formerly auto-created; names are a shared contract and are NOT changed) with their error topics
IDENTITY_OUT="email-verification-requested password-reset-requested"
TICKETING_OUT="ticket-reserved ticket-issued ticket-voided ticket-resend-requested payment-completed payment-failed payment-refunded waitlist-offered"
TICKETING_IN="$TICKETING_OUT $IDENTITY_OUT"
for t in $TICKETING_IN; do topic "$t" 1 "$WEEK"; topic "$t.DLT" 1 "$WEEK"; done

# --- identity-service: writes ONLY its audit topic and its own business topics
topic_acl identity-service "WRITE DESCRIBE" audit.events.identity.v1
for t in $IDENTITY_OUT; do topic_acl identity-service "WRITE DESCRIBE" "$t"; done

# --- ticketing-platform: writes ONLY its audit topic; reads/writes the business topics it already used; consumer groups ticketing-platform-*
topic_acl ticketing-platform "WRITE DESCRIBE" audit.events.ticketing.v1
for t in $TICKETING_IN; do topic_acl ticketing-platform "READ WRITE DESCRIBE" "$t"; topic_acl ticketing-platform "WRITE DESCRIBE" "$t.DLT"; done
acl --allow-principal User:ticketing-platform --operation READ --group ticketing-platform- --resource-pattern-type prefixed

# --- audit-service: READ the two source audit topics (never write them), WRITE only its DLT, one consumer group
topic_acl audit-service "READ DESCRIBE" audit.events.identity.v1
topic_acl audit-service "READ DESCRIBE" audit.events.ticketing.v1
topic_acl audit-service "WRITE DESCRIBE" audit.events.dlt.v1
acl --allow-principal User:audit-service --operation READ --group audit-service-ingest

# --- kafka-ui: metadata only. No READ on any topic: audit payloads cannot be browsed through the UI.
acl --allow-principal User:kafka-ui --operation DESCRIBE --topic '*'
acl --allow-principal User:kafka-ui --operation DESCRIBE --group '*'
acl --allow-principal User:kafka-ui --operation DESCRIBE --cluster

echo "kafka topics and ACLs provisioned"
kafka-acls --bootstrap-server "$BOOT" --command-config "$CFG" --list 2>/dev/null | grep -c "principal=User:" | sed 's/^/acl entries: /'
