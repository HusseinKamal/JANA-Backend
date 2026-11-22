-- V31: Create exam_attempts and student_answers tables

CREATE TABLE exam_attempts (
    id           UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    exam_id      UUID         NOT NULL REFERENCES exams(id) ON DELETE CASCADE,
    student_id   UUID         NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    started_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    submitted_at TIMESTAMPTZ,
    score        NUMERIC(5,2),
    passed       BOOLEAN,
    status       VARCHAR(30)  NOT NULL DEFAULT 'IN_PROGRESS'
                              CHECK (status IN ('IN_PROGRESS', 'SUBMITTED', 'GRADED', 'TIMED_OUT')),
    UNIQUE(exam_id, student_id)
);

CREATE TABLE student_answers (
    id                 UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    attempt_id         UUID         NOT NULL REFERENCES exam_attempts(id) ON DELETE CASCADE,
    question_id        UUID         NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
    selected_answer_id UUID         REFERENCES answers(id) ON DELETE SET NULL,
    text_answer        TEXT,
    is_correct         BOOLEAN,
    points_awarded     NUMERIC(5,2),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE(attempt_id, question_id)
);

CREATE INDEX idx_student_answers_attempt_id ON student_answers(attempt_id);
