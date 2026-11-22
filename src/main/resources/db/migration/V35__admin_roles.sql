-- V35: Admin fine-grained permissions
-- Provides permission codes and per-admin assignments for granular access control.

CREATE TABLE admin_permissions (
    id          UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    code        VARCHAR(100) NOT NULL UNIQUE,
    description TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Seed default permission codes
INSERT INTO admin_permissions (code, description) VALUES
  ('MANAGE_TEACHERS',  'Approve, suspend, and manage teacher accounts'),
  ('MANAGE_STUDENTS',  'View and manage student accounts'),
  ('MANAGE_PAYMENTS',  'Manage payouts and payment records'),
  ('MANAGE_CONTENT',   'Manage courses, lessons, and exams'),
  ('VIEW_REPORTS',     'Access analytics and reports'),
  ('MANAGE_GATEWAYS',  'Configure payment gateways')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE admin_role_assignments (
    id              UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    admin_user_id   UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission_code VARCHAR(100) NOT NULL REFERENCES admin_permissions(code) ON DELETE CASCADE,
    granted_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    granted_by      UUID        REFERENCES users(id),
    CONSTRAINT uq_admin_permission UNIQUE (admin_user_id, permission_code)
);

CREATE INDEX idx_admin_role_assignments_user ON admin_role_assignments(admin_user_id);
