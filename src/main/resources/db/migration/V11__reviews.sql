-- V11: Reviews — one review per student per completed lesson
CREATE TABLE reviews (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lesson_id   UUID        NOT NULL REFERENCES lessons(id) ON DELETE CASCADE,
    student_id  UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    teacher_id  UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    rating      SMALLINT    NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment     TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_review_lesson_student UNIQUE (lesson_id, student_id)
);

CREATE INDEX idx_reviews_teacher_id     ON reviews (teacher_id);
CREATE INDEX idx_reviews_student_id     ON reviews (student_id);
CREATE INDEX idx_reviews_lesson_id      ON reviews (lesson_id);
CREATE INDEX idx_reviews_teacher_rating ON reviews (teacher_id, rating);
