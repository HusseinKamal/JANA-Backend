-- V14: Teacher payouts — revenue share configuration and manual payout records

ALTER TABLE teacher_profiles
    ADD COLUMN revenue_share_pct INT NOT NULL DEFAULT 92
        CHECK (revenue_share_pct BETWEEN 1 AND 100);

CREATE TABLE teacher_payouts (
    id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id   UUID         NOT NULL REFERENCES teacher_profiles(id) ON DELETE RESTRICT,
    amount       NUMERIC(10,2) NOT NULL,
    currency     VARCHAR(10)  NOT NULL DEFAULT 'EGP',
    channel      VARCHAR(50)  NOT NULL DEFAULT 'BANK_TRANSFER',
    status       VARCHAR(20)  NOT NULL DEFAULT 'PENDING'
                     CHECK (status IN ('PENDING','PROCESSING','PAID','FAILED')),
    period_start TIMESTAMPTZ,
    period_end   TIMESTAMPTZ,
    notes        TEXT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_teacher_payouts_teacher ON teacher_payouts (teacher_id);
CREATE INDEX idx_teacher_payouts_status  ON teacher_payouts (status);
