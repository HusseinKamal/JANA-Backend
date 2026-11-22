-- V16: Add PARENT role and parent_profiles table

-- (a) Alter the users.role CHECK constraint to include 'PARENT'
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check
    CHECK (role IN ('STUDENT', 'TEACHER', 'ADMIN', 'PARENT'));

-- (b) Create parent_profiles table
CREATE TABLE parent_profiles (
    id         UUID        NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    user_id    UUID        NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    full_name  VARCHAR(255),
    phone      VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_parent_profiles_user_id ON parent_profiles(user_id);
