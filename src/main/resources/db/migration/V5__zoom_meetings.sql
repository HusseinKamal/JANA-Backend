-- Phase 5 (Phase 7 in repo numbering): Zoom meeting storage.

CREATE TABLE zoom_meetings (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lesson_id           UUID        NOT NULL UNIQUE REFERENCES lessons(id) ON DELETE CASCADE,
    zoom_meeting_id     VARCHAR(50) NOT NULL UNIQUE,
    meeting_status      VARCHAR(20) NOT NULL DEFAULT 'WAITING'
                                    CHECK (meeting_status IN ('WAITING', 'STARTED', 'ENDED', 'CANCELLED')),
    start_url_encrypted TEXT        NOT NULL,
    join_url            TEXT        NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_zoom_meetings_lesson    ON zoom_meetings(lesson_id);
CREATE INDEX idx_zoom_meetings_zoom_id   ON zoom_meetings(zoom_meeting_id);
