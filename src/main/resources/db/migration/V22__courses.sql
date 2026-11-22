-- V22: Create courses table

CREATE TABLE courses (
    id              UUID          NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id      UUID          NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    title           VARCHAR(255)  NOT NULL,
    description     TEXT,
    thumbnail_url   VARCHAR(1000),
    price           NUMERIC(10,2) NOT NULL DEFAULT 0,
    currency        VARCHAR(3)    NOT NULL DEFAULT 'EGP',
    level           VARCHAR(30)   CHECK (level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    is_published    BOOLEAN       NOT NULL DEFAULT false,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_courses_teacher_id ON courses(teacher_id);
