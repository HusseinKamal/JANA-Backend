-- V34: Create conversations and messages tables

CREATE TABLE conversations (
    id              UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id      UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    student_id      UUID        NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_message_at TIMESTAMPTZ,
    UNIQUE(teacher_id, student_id)
);

CREATE INDEX idx_conversations_teacher_id ON conversations(teacher_id);
CREATE INDEX idx_conversations_student_id ON conversations(student_id);

CREATE TABLE messages (
    id              UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    conversation_id UUID        NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    sender_id       UUID        NOT NULL REFERENCES users(id),
    content         TEXT        NOT NULL,
    is_read         BOOLEAN     NOT NULL DEFAULT false,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_messages_conversation_created ON messages(conversation_id, created_at DESC);
