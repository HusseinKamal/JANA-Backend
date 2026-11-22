-- V33: Create feedback table

CREATE TABLE feedback (
    id         UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    student_id UUID        NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    lesson_id  UUID        REFERENCES lessons(id) ON DELETE SET NULL,
    content    TEXT        NOT NULL,
    rating     SMALLINT    CHECK (rating BETWEEN 1 AND 5),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_feedback_teacher_id ON feedback(teacher_id);
CREATE INDEX idx_feedback_student_id ON feedback(student_id);
