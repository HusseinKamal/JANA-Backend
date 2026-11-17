-- Phase 2: User profile tables for students and teachers, plus device tokens.
-- student_profiles and teacher_profiles intentionally have no full_name column:
-- the canonical full_name lives on the users table (see V1 comment).

-- ── Student Profiles ─────────────────────────────────────────────────────────
CREATE TABLE student_profiles (
    id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID         NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    profile_image      TEXT,
    timezone           VARCHAR(50)  NOT NULL DEFAULT 'UTC',
    preferred_language VARCHAR(20)  NOT NULL DEFAULT 'en',
    bio                TEXT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_student_profiles_user_id ON student_profiles(user_id);

-- ── Teacher Profiles ─────────────────────────────────────────────────────────
CREATE TABLE teacher_profiles (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID          NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    bio              TEXT,
    profile_image    TEXT,
    qualifications   TEXT,
    experience_years INT,
    timezone         VARCHAR(50)   NOT NULL DEFAULT 'UTC',
    approval_status  VARCHAR(20)   NOT NULL DEFAULT 'PENDING'
                                   CHECK (approval_status IN ('PENDING','APPROVED','SUSPENDED')),
    average_rating   NUMERIC(3,2),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_teacher_profiles_user_id ON teacher_profiles(user_id);

-- ── Device Tokens (push notifications) ───────────────────────────────────────
CREATE TABLE device_tokens (
    id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token      VARCHAR(500) NOT NULL,
    is_active  BOOLEAN      NOT NULL DEFAULT TRUE,
    platform   VARCHAR(20)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_device_tokens_user_id ON device_tokens(user_id);
CREATE UNIQUE INDEX idx_device_tokens_token_active ON device_tokens(token) WHERE is_active = TRUE;
