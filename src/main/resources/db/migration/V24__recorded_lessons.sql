-- V24: Create recorded_lessons table

CREATE TABLE recorded_lessons (
    id               UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    unit_id          UUID         NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    title            VARCHAR(255) NOT NULL,
    description      TEXT,
    sort_order       INT          NOT NULL DEFAULT 0,
    duration_seconds INT,
    is_free_preview  BOOLEAN      NOT NULL DEFAULT false,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_recorded_lessons_unit_id ON recorded_lessons(unit_id);
