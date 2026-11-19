CREATE TABLE audit_logs (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id    UUID,
    actor_email VARCHAR(255),
    actor_role  VARCHAR(20),
    action      VARCHAR(100)  NOT NULL,
    entity_type VARCHAR(50),
    entity_id   VARCHAR(255),
    old_value   JSONB,
    new_value   JSONB,
    ip_address  VARCHAR(50),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_audit_logs_actor_id              ON audit_logs (actor_id);
CREATE INDEX idx_audit_logs_action                ON audit_logs (action);
CREATE INDEX idx_audit_logs_entity                ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created_at_desc       ON audit_logs (created_at DESC);
