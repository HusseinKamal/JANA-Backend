-- V25: Create videos table

CREATE TABLE videos (
    id                   UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    recorded_lesson_id   UUID         NOT NULL UNIQUE REFERENCES recorded_lessons(id) ON DELETE CASCADE,
    storage_key          VARCHAR(1000) NOT NULL,
    original_filename    VARCHAR(500),
    content_type         VARCHAR(100),
    size_bytes           BIGINT,
    duration_seconds     INT,
    status               VARCHAR(30)  NOT NULL DEFAULT 'PROCESSING'
                                      CHECK (status IN ('PROCESSING', 'READY', 'FAILED')),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);
