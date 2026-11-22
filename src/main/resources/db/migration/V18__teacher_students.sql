-- V18: Create teacher_students enrollment table

CREATE TABLE teacher_students (
    id          UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id  UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    student_id  UUID        NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    enrolled_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    status      VARCHAR(30) NOT NULL DEFAULT 'ACTIVE'
                            CHECK (status IN ('ACTIVE', 'WITHDRAWN')),
    UNIQUE(teacher_id, student_id)
);

CREATE INDEX idx_teacher_students_teacher_id ON teacher_students(teacher_id);
CREATE INDEX idx_teacher_students_student_id ON teacher_students(student_id);
