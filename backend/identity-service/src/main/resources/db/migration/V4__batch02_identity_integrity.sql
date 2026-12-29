ALTER TABLE users
    ADD COLUMN password_throttle_until TIMESTAMP;

CREATE TABLE admin_user_audit (
    id BIGSERIAL PRIMARY KEY,
    actor_email VARCHAR(255),
    target_user_id UUID NOT NULL,
    action VARCHAR(30) NOT NULL,
    before_role_set TEXT,
    after_role_set TEXT,
    before_status VARCHAR(20),
    after_status VARCHAR(20),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_admin_user_audit_target_created
    ON admin_user_audit (target_user_id, created_at);
