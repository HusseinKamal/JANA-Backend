-- V29: Create exams table

CREATE TABLE exams (
    id               UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id       UUID         NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    title            VARCHAR(255) NOT NULL,
    description      TEXT,
    exam_type        VARCHAR(30)  NOT NULL CHECK (exam_type IN ('TIMED', 'OPEN')),
    duration_minutes INT,
    deadline_at      TIMESTAMPTZ,
    is_published     BOOLEAN      NOT NULL DEFAULT false,
    pass_score       NUMERIC(5,2),
    scope_type       VARCHAR(30)  CHECK (scope_type IN ('LESSON', 'UNIT', 'COURSE', 'STANDALONE')),
    scope_id         UUID,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_exams_teacher_id ON exams(teacher_id);
