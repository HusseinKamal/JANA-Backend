-- V23: Create units table

CREATE TABLE units (
    id          UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    course_id   UUID         NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    title       VARCHAR(255) NOT NULL,
    description TEXT,
    sort_order  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_units_course_id ON units(course_id);
