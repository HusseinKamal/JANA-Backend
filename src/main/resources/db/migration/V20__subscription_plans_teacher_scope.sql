-- V20: Add teacher_id to subscription_plans for per-teacher scoping

ALTER TABLE subscription_plans ADD COLUMN teacher_id UUID REFERENCES teacher_profiles(id) ON DELETE CASCADE;

CREATE INDEX idx_subscription_plans_teacher_id ON subscription_plans(teacher_id);
