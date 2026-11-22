-- V32: Create lesson_attendance table for tracking Zoom session attendance

CREATE TABLE lesson_attendance (
    id               UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    lesson_id        UUID        NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    student_id       UUID        NOT NULL REFERENCES student_profiles(id),
    join_time        TIMESTAMPTZ NOT NULL,
    leave_time       TIMESTAMPTZ,
    duration_seconds INT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(lesson_id, student_id)
);

CREATE INDEX idx_lesson_attendance_lesson_id ON lesson_attendance(lesson_id);
