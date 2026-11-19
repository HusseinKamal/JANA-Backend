-- Phase 9: Performance indexes
-- All candidates were checked against V1-V9 before creation.
--
-- SKIPPED: idx_notifications_unread — already exists in V9:
--   CREATE INDEX idx_notifications_unread ON notifications(user_id, is_read) WHERE is_read = FALSE

-- ── Lessons ───────────────────────────────────────────────────────────────────
-- V4 has idx_lessons_status (status) and idx_lessons_start_at (start_at) as separate
-- single-column indexes.  This composite partial index is a distinct object.
CREATE INDEX idx_lessons_status_start
    ON lessons (status, start_at)
    WHERE status = 'SCHEDULED';

-- ── Bookings ──────────────────────────────────────────────────────────────────
-- V4 has idx_bookings_student_id (student_id) only; no composite with status.
CREATE INDEX idx_bookings_student_status
    ON bookings (student_id, status);

-- ── Refresh tokens ────────────────────────────────────────────────────────────
-- V1 has a UNIQUE constraint on token_hash (creates a full non-partial index).
-- This partial index covering only active rows is a distinct object and coexists
-- without conflict.
CREATE INDEX idx_refresh_tokens_active
    ON refresh_tokens (token_hash)
    WHERE revoked = FALSE;

-- ── Student subscriptions ─────────────────────────────────────────────────────
-- V6 has idx_student_subs_student (student_id) and idx_student_subs_status (status, end_at).
-- V7 has uq_active_student_plan (student_id, plan_id) WHERE status='ACTIVE'.
-- None match (student_id, end_at) WHERE status='ACTIVE'.
CREATE INDEX idx_student_subs_active
    ON student_subscriptions (student_id, end_at)
    WHERE status = 'ACTIVE';

-- ── Teacher profiles ──────────────────────────────────────────────────────────
-- V2 has idx_teacher_profiles_user_id only; no approval/rating composite exists.
CREATE INDEX idx_teacher_profiles_approved_rating
    ON teacher_profiles (average_rating DESC)
    WHERE approval_status = 'APPROVED';

-- ── AI messages ───────────────────────────────────────────────────────────────
-- V8 has idx_ai_messages_student_date (conversation_id, created_at).
-- Adding role as the second column makes this a distinct index.
CREATE INDEX idx_ai_messages_role_created
    ON ai_messages (conversation_id, role, created_at);

-- ── Notifications ─────────────────────────────────────────────────────────────
-- V9 has idx_notifications_user_id and idx_notifications_unread (user_id, is_read).
-- Neither matches this four-column composite used by the deduplication query.
CREATE INDEX idx_notifications_user_type_action
    ON notifications (user_id, type, action_value, created_at);
