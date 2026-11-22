-- V27: Create course_purchases table

CREATE TABLE course_purchases (
    id           UUID          NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    student_id   UUID          NOT NULL REFERENCES student_profiles(id) ON DELETE CASCADE,
    course_id    UUID          NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
    amount       NUMERIC(10,2) NOT NULL,
    currency     VARCHAR(3)    NOT NULL,
    status       VARCHAR(30)   NOT NULL DEFAULT 'PENDING'
                               CHECK (status IN ('PENDING', 'COMPLETED', 'REFUNDED')),
    purchased_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE(student_id, course_id)
);

CREATE INDEX idx_course_purchases_student_id ON course_purchases(student_id);
CREATE INDEX idx_course_purchases_course_id  ON course_purchases(course_id);
