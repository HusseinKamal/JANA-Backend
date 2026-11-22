-- V21: Add teacher_id to student_subscriptions for per-teacher scoping

ALTER TABLE student_subscriptions ADD COLUMN teacher_id UUID REFERENCES teacher_profiles(id) ON DELETE SET NULL;

-- Partial unique index: only enforce uniqueness when teacher_id is NOT NULL
-- (existing rows with null teacher_id are legacy global subscriptions)
CREATE UNIQUE INDEX uq_student_subscriptions_teacher
    ON student_subscriptions(student_id, plan_id, teacher_id)
    WHERE teacher_id IS NOT NULL;
