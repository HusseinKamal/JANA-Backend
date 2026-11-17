-- Phase 3: Subjects, teacher-subject linking, availability, and availability exceptions.

-- ── Subjects ──────────────────────────────────────────────────────────────────
CREATE TABLE subjects (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(100)  NOT NULL UNIQUE,
    description TEXT,
    image_url   TEXT,
    status      VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE'
                              CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_subjects_status ON subjects(status);

-- ── Teacher Subjects ───────────────────────────────────────────────────────────
CREATE TABLE teacher_subjects (
    id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id  UUID          NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    subject_id  UUID          NOT NULL REFERENCES subjects(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_teacher_subjects UNIQUE (teacher_id, subject_id)
);
CREATE INDEX idx_teacher_subjects_teacher_id ON teacher_subjects(teacher_id);
CREATE INDEX idx_teacher_subjects_subject_id ON teacher_subjects(subject_id);

-- ── Teacher Availability ──────────────────────────────────────────────────────
CREATE TABLE teacher_availability (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id   UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    day_of_week  INT         NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    start_time   TIME        NOT NULL,
    end_time     TIME        NOT NULL,
    timezone     VARCHAR(50) NOT NULL DEFAULT 'UTC',
    is_available BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_avail_end_after_start CHECK (end_time > start_time)
);
CREATE UNIQUE INDEX idx_teacher_availability_slot
    ON teacher_availability(teacher_id, day_of_week, start_time);
CREATE INDEX idx_teacher_availability_teacher_id ON teacher_availability(teacher_id);

-- ── Teacher Availability Exceptions ───────────────────────────────────────────
CREATE TABLE teacher_availability_exceptions (
    id             UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id     UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    exception_date DATE        NOT NULL,
    reason         TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_teacher_exception_date UNIQUE (teacher_id, exception_date)
);
CREATE INDEX idx_teacher_exceptions_teacher_id
    ON teacher_availability_exceptions(teacher_id);
