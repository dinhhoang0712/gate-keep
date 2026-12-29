CREATE TABLE security_event (
    id BIGSERIAL PRIMARY KEY,
    event_type VARCHAR(50) NOT NULL,
    subject_email VARCHAR(255),
    actor_user_id UUID,
    source_ip VARCHAR(64),
    detail TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_security_event_type_created
    ON security_event (event_type, created_at);
