-- V30: Create questions and answers tables

CREATE TABLE questions (
    id            UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    exam_id       UUID        NOT NULL REFERENCES exams(id) ON DELETE CASCADE,
    question_text TEXT        NOT NULL,
    question_type VARCHAR(30) NOT NULL CHECK (question_type IN ('MCQ', 'TRUE_FALSE', 'SHORT_ANSWER')),
    sort_order    INT         NOT NULL DEFAULT 0,
    points        NUMERIC(5,2) NOT NULL DEFAULT 1,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_questions_exam_id ON questions(exam_id);

CREATE TABLE answers (
    id          UUID    NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    question_id UUID    NOT NULL REFERENCES questions(id) ON DELETE CASCADE,
    answer_text TEXT    NOT NULL,
    is_correct  BOOLEAN NOT NULL DEFAULT false,
    sort_order  INT     NOT NULL DEFAULT 0
);

CREATE INDEX idx_answers_question_id ON answers(question_id);
