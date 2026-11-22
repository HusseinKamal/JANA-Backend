-- V26: Create lesson_files table

CREATE TABLE lesson_files (
    id                 UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    recorded_lesson_id UUID         NOT NULL REFERENCES recorded_lessons(id) ON DELETE CASCADE,
    storage_key        VARCHAR(1000) NOT NULL,
    original_filename  VARCHAR(500) NOT NULL,
    content_type       VARCHAR(100),
    size_bytes         BIGINT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_lesson_files_recorded_lesson_id ON lesson_files(recorded_lesson_id);
