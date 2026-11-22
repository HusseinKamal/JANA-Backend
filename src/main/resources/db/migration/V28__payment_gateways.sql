-- V28: Create payment_gateways table

CREATE TABLE payment_gateways (
    id            UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    provider_code VARCHAR(50)  NOT NULL UNIQUE,
    display_name  VARCHAR(100) NOT NULL,
    is_active     BOOLEAN      NOT NULL DEFAULT false,
    -- TODO: encrypt sensitive config values before storing in production
    config        JSONB        NOT NULL DEFAULT '{}',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Seed the MOCK gateway as the default active provider
INSERT INTO payment_gateways (provider_code, display_name, is_active, config)
VALUES ('MOCK', 'Mock Payment', true, '{}')
ON CONFLICT (provider_code) DO NOTHING;
