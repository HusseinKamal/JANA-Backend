-- V17: Create parent_students junction table

CREATE TABLE parent_students (
    id         UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    parent_id  UUID        NOT NULL REFERENCES parent_profiles(id) ON DELETE CASCADE,
    student_id UUID        NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    verified   BOOLEAN     NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(parent_id, student_id)
);

CREATE INDEX idx_parent_students_student_id ON parent_students(student_id);
