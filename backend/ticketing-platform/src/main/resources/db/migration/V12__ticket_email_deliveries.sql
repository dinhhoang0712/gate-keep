-- A successful delivery is recorded per Kafka event, including explicit requests to resend.
CREATE TABLE ticket_email_deliveries (
    event_id UUID PRIMARY KEY
);
