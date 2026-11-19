-- V13: Lesson materials — uploaded teaching resources attached to a lesson

CREATE TABLE lesson_materials (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    lesson_id   UUID         NOT NULL REFERENCES lessons(id)  ON DELETE RESTRICT,
    uploaded_by UUID         NOT NULL REFERENCES users(id)    ON DELETE RESTRICT,
    file_name   VARCHAR(255) NOT NULL,
    file_url    TEXT         NOT NULL,
    file_type   VARCHAR(50)  NOT NULL,
    file_size   BIGINT       NOT NULL,
    description TEXT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_lesson_materials_lesson   ON lesson_materials(lesson_id);
CREATE INDEX idx_lesson_materials_uploader ON lesson_materials(uploaded_by);
