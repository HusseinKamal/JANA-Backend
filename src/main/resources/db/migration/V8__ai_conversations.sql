-- Phase 7 (AI): AI conversations and messages tables.

CREATE TABLE ai_conversations (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    student_id  UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    lesson_id   UUID         REFERENCES lessons(id) ON DELETE SET NULL,
    title       VARCHAR(255) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_ai_conversations_student ON ai_conversations(student_id);
CREATE INDEX idx_ai_conversations_lesson  ON ai_conversations(lesson_id);

CREATE TABLE ai_messages (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID        NOT NULL REFERENCES ai_conversations(id) ON DELETE CASCADE,
    role            VARCHAR(20) NOT NULL CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM')),
    content         TEXT        NOT NULL,
    token_usage     INT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_ai_messages_conversation  ON ai_messages(conversation_id);
CREATE INDEX idx_ai_messages_student_date  ON ai_messages(conversation_id, created_at);
