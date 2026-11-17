-- Phase 4: Lessons and bookings.

CREATE TABLE lessons (
    id              UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id      UUID           NOT NULL REFERENCES teacher_profiles(id) ON DELETE RESTRICT,
    subject_id      UUID           NOT NULL REFERENCES subjects(id) ON DELETE RESTRICT,
    title           VARCHAR(255)   NOT NULL,
    description     TEXT,
    start_at        TIMESTAMPTZ    NOT NULL,
    end_at          TIMESTAMPTZ    NOT NULL,
    timezone        VARCHAR(100)   NOT NULL DEFAULT 'UTC',
    price           NUMERIC(10,2)  NOT NULL DEFAULT 0,
    currency        VARCHAR(10)    NOT NULL DEFAULT 'EGP',
    capacity        INT            NOT NULL DEFAULT 1,
    enrolled_count  INT            NOT NULL DEFAULT 0,
    lesson_type     VARCHAR(20)    NOT NULL DEFAULT 'ONE_TO_ONE'
                                   CHECK (lesson_type IN ('ONE_TO_ONE', 'GROUP')),
    status          VARCHAR(20)    NOT NULL DEFAULT 'DRAFT'
                                   CHECK (status IN ('DRAFT', 'SCHEDULED', 'LIVE', 'COMPLETED', 'CANCELLED')),
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT chk_lesson_end_after_start CHECK (end_at > start_at),
    CONSTRAINT chk_lesson_capacity_positive CHECK (capacity >= 1),
    CONSTRAINT chk_lesson_enrolled_valid CHECK (enrolled_count >= 0 AND enrolled_count <= capacity)
);
CREATE INDEX idx_lessons_teacher_id ON lessons(teacher_id);
CREATE INDEX idx_lessons_subject_id ON lessons(subject_id);
CREATE INDEX idx_lessons_start_at ON lessons(start_at);
CREATE INDEX idx_lessons_status ON lessons(status);

CREATE TABLE bookings (
    id              UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    lesson_id       UUID           NOT NULL REFERENCES lessons(id) ON DELETE RESTRICT,
    student_id      UUID           NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    status          VARCHAR(20)    NOT NULL DEFAULT 'CONFIRMED'
                                   CHECK (status IN ('CONFIRMED', 'CANCELLED', 'ATTENDED')),
    payment_status  VARCHAR(20)    NOT NULL DEFAULT 'PENDING'
                                   CHECK (payment_status IN ('PENDING', 'PAID', 'REFUNDED', 'WAIVED')),
    booked_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    cancelled_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX idx_bookings_lesson_id ON bookings(lesson_id);
CREATE INDEX idx_bookings_student_id ON bookings(student_id);
CREATE UNIQUE INDEX uq_active_booking ON bookings(lesson_id, student_id) WHERE status != 'CANCELLED';
