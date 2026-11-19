-- Phase 6 fix: enforce DB-level uniqueness for the double-activation guard.
-- The application-level guard in SubscriptionService.activateSubscription() checks
-- whether an ACTIVE subscription for (student, plan) already exists, but the check
-- and the subsequent INSERT are not atomic.  This partial unique index makes the
-- constraint DB-enforced: a second concurrent activation for the same (student, plan)
-- while one is ACTIVE will fail with a unique-constraint violation.
--
-- Only ACTIVE rows are covered so that students may re-purchase a plan after
-- their previous subscription expires or is cancelled.

CREATE UNIQUE INDEX uq_active_student_plan
    ON student_subscriptions (student_id, plan_id)
    WHERE status = 'ACTIVE';
