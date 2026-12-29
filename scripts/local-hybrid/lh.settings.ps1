# Local Hybrid - fixed names and ports (no secrets here). Dot-sourced by lh.common.ps1.
# Everything this setup creates carries the marker "local-hybrid" (DB/role COMMENT, Kafka prefix "lh.", group prefix, state dir).

$LH = @{
    Marker            = "local-hybrid"
    # existing shared infrastructure that is REUSED (never created, never removed)
    PostgresContainer = "postgres"          # docker-compose.yml container_name of the single PostgreSQL
    BrokerContainer   = "broker"            # docker-compose.yml container_name of the Kafka broker
    BrokerInternal    = "broker:29092"      # SASL listener as seen from inside the broker container
    KafkaHost         = "localhost:9092"    # SASL listener as seen from the host
    # isolated objects created by this setup
    IdentityDb        = "identity_service_lh"
    TicketingDb       = "ticketing_platform_lh"
    IdentityDbRole    = "identity_lh_app"
    TicketingDbRole   = "ticketing_lh_app"
    TopicPrefix       = "lh."               # MUST start with "lh." - teardown only ever touches topics with this prefix
    GroupPrefix       = "ticketing-platform-lh-"   # inside the existing ACL prefix "ticketing-platform-" of the Dev principal
    # host processes (all >= 58000, none of them a Dev/QA-b05/b08/b10 port)
    Ports             = @{ web = 58273; identity = 58287; ticketing = 58291; mail = 58625 }
    # Dev principals reused for Kafka SASL (their passwords are read from the ignored .env at runtime)
    KafkaIdentityUser = "identity-service"
    KafkaTicketingUser = "ticketing-platform"
}

# Business topics (kafka.topic.* in application.properties). Override env name = KAFKA_TOPIC_<NAME with - as _, upper case> (Spring relaxed binding).
$LH.Topics = @("ticket-reserved", "ticket-issued", "ticket-voided", "ticket-resend-requested", "payment-completed", "payment-failed",
               "payment-refunded", "waitlist-offered", "email-verification-requested", "password-reset-requested")
$LH.IdentityTopics = @("email-verification-requested", "password-reset-requested")

# ======================= FILL IN AFTER WP-BE-A MERGES =======================
# The consumer groups are hard-coded today (ticketing-platform-catalog / -checkin / -notification). WP-BE-A makes them configurable under property names it
# chooses. Put the ENVIRONMENT-VARIABLE form of each property here (e.g. property a.b-c.d  ->  A_B_C_D). Until all three are filled, start.ps1 REFUSES to start
# ticketing-platform, because it would otherwise join the Dev consumer groups (OBS-10, DEC-M09).
#   <FILL:WP-BE-A> placeholders below are detected by the guard.
$LH.GroupEnv = [ordered]@{
    catalog      = "KAFKA_CONSUMER_GROUP_CATALOG"
    checkin      = "KAFKA_CONSUMER_GROUP_CHECKIN"
    notification = "KAFKA_CONSUMER_GROUP_NOTIFICATION"
}
# values given to those variables (distinct from Dev; the prefix is already covered by the Dev principal's group ACL)
$LH.GroupValue = @{ catalog = "ticketing-platform-lh-catalog"; checkin = "ticketing-platform-lh-checkin"; notification = "ticketing-platform-lh-notification" }
# Optional: if WP-BE-A also adds a scheduler on/off property, fill its env name and value; leave empty otherwise (schedulers run against the isolated DB/topics only).
$LH.SchedulerEnv = @{}      # e.g. @{ "TICKETING_SCHEDULING_ENABLED" = "true" }
# ===========================================================================
