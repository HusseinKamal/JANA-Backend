-- Phase 6: Subscriptions, payments, webhook events.

CREATE TABLE subscription_plans (
    id              UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
    name            VARCHAR(100)    NOT NULL UNIQUE,
    description     TEXT,
    price           NUMERIC(10,2)   NOT NULL,
    currency        VARCHAR(10)     NOT NULL DEFAULT 'EGP',
    duration_days   INT             NOT NULL,
    lesson_credits  INT             NOT NULL,
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
                                    CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE TABLE student_subscriptions (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    student_id          UUID        NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    plan_id             UUID        NOT NULL REFERENCES subscription_plans(id) ON DELETE RESTRICT,
    start_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    end_at              TIMESTAMPTZ NOT NULL,
    status              VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                                    CHECK (status IN ('ACTIVE', 'EXPIRED', 'CANCELLED')),
    remaining_credits   INT         NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_credits_non_negative CHECK (remaining_credits >= 0)
);
CREATE INDEX idx_student_subs_student ON student_subscriptions(student_id);
CREATE INDEX idx_student_subs_status  ON student_subscriptions(status, end_at);

CREATE TABLE payments (
    id                      UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID            NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    subscription_id         UUID            REFERENCES student_subscriptions(id) ON DELETE RESTRICT,
    amount                  NUMERIC(10,2)   NOT NULL,
    currency                VARCHAR(10)     NOT NULL DEFAULT 'EGP',
    payment_provider        VARCHAR(50)     NOT NULL,
    provider_transaction_id VARCHAR(255)    UNIQUE,
    status                  VARCHAR(20)     NOT NULL DEFAULT 'PENDING'
                                            CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'REFUNDED')),
    metadata                JSONB,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT now()
);
CREATE INDEX idx_payments_user_id ON payments(user_id);
CREATE INDEX idx_payments_status  ON payments(status);

CREATE TABLE webhook_events (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    provider        VARCHAR(50) NOT NULL,
    event_id        VARCHAR(255) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    processed       BOOLEAN     NOT NULL DEFAULT false,
    processed_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_webhook_provider_event UNIQUE (provider, event_id)
);
CREATE INDEX idx_webhook_events_lookup ON webhook_events(provider, event_id);
