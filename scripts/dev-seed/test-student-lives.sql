-- DEV ONLY. Never run against production and never move this into db/migration.
--
-- Seeds live lessons for the student test@jana.com:
--   3 previous (COMPLETED, attended), 1 live now, 1 next (+30 min), 4 upcoming (SCHEDULED),
--   1 lesson cancelled by the teacher (+3 days), 1 booking cancelled by the student (+5 days).
--
-- Run (no psql needed; reads DB_* from .env or the environment):
--   .\gradlew.bat seedTestStudentLives

DO $seed$
DECLARE
    v_student_user  UUID;
    v_student_prof  UUID;
    v_teacher       UUID;
    v_math          UUID;
    v_physics       UUID;
    v_now           TIMESTAMPTZ := now();
    r               RECORD;
BEGIN
    -- 1. Get or create student test@jana.com
    SELECT id INTO v_student_user FROM users WHERE email = 'test@jana.com';
    IF v_student_user IS NULL THEN
        INSERT INTO users (id, email, password_hash, full_name, role, status, email_verified, provider)
        VALUES ('44444444-4444-4444-4444-444444444444', 'test@jana.com', '$2a$10$dXJ3SW6G7P50lGmMkkmwe.20cQQubK3.85nJem9B68vL/Jt7zTWeC', 'Test Student', 'STUDENT', 'ACTIVE', TRUE, 'LOCAL')
        ON CONFLICT (email) DO UPDATE SET status = 'ACTIVE' RETURNING id INTO v_student_user;
    END IF;

    -- 2. Get or create student_profiles
    INSERT INTO student_profiles (user_id) VALUES (v_student_user) ON CONFLICT (user_id) DO NOTHING;
    SELECT id INTO v_student_prof FROM student_profiles WHERE user_id = v_student_user;

    -- 3. Get any approved teacher (prefer demo teacher 22222222-2222-2222-2222-222222222222 or QSBT)
    SELECT id INTO v_teacher FROM teacher_profiles WHERE id = '22222222-2222-2222-2222-222222222222';
    IF v_teacher IS NULL THEN
        SELECT id INTO v_teacher FROM teacher_profiles WHERE teacher_code = 'QSBT';
    END IF;
    IF v_teacher IS NULL THEN
        SELECT id INTO v_teacher FROM teacher_profiles LIMIT 1;
    END IF;
    IF v_teacher IS NULL THEN
        RAISE EXCEPTION 'No teacher profile found in database. Run V36 migration or seed a teacher first.';
    END IF;

    -- 4. Subjects
    SELECT id INTO v_math FROM subjects WHERE status = 'ACTIVE' AND name ILIKE 'math%' ORDER BY name LIMIT 1;
    IF v_math IS NULL THEN
        INSERT INTO subjects (name, description, status) VALUES ('Mathematics', 'Mathematics', 'ACTIVE')
        ON CONFLICT (name) DO UPDATE SET status = 'ACTIVE' RETURNING id INTO v_math;
    END IF;

    SELECT id INTO v_physics FROM subjects WHERE status = 'ACTIVE' AND name ILIKE 'physics%' ORDER BY name LIMIT 1;
    IF v_physics IS NULL THEN
        INSERT INTO subjects (name, description, status) VALUES ('Physics', 'Physics', 'ACTIVE')
        ON CONFLICT (name) DO UPDATE SET status = 'ACTIVE' RETURNING id INTO v_physics;
    END IF;

    INSERT INTO teacher_subjects (teacher_id, subject_id) VALUES (v_teacher, v_math) ON CONFLICT DO NOTHING;
    INSERT INTO teacher_subjects (teacher_id, subject_id) VALUES (v_teacher, v_physics) ON CONFLICT DO NOTHING;

    -- 5. Student-teacher link
    INSERT INTO teacher_students (teacher_id, student_id, status) VALUES (v_teacher, v_student_prof, 'ACTIVE')
    ON CONFLICT (teacher_id, student_id) DO UPDATE SET status = 'ACTIVE';

    -- 6. Cleanup previous test seed rows
    DELETE FROM lesson_attendance WHERE lesson_id::text LIKE 'aaaaaaaa-5eed-4000-8000-%';
    DELETE FROM bookings          WHERE lesson_id::text LIKE 'aaaaaaaa-5eed-4000-8000-%';
    DELETE FROM lessons           WHERE id::text        LIKE 'aaaaaaaa-5eed-4000-8000-%';

    -- 7. Insert test lessons & bookings
    FOR r IN
        SELECT * FROM (VALUES
            (1,  '[TEST] Algebra Review (previous)',          v_math,    interval '-1 day 1 hour',      interval '1 hour', 'ONE_TO_ONE', 1,  'COMPLETED', 'ATTENDED'),
            (2,  '[TEST] Newton''s Laws Workshop (previous)', v_physics, interval '-3 days 2 hours',    interval '1 hour', 'GROUP',      10, 'COMPLETED', 'ATTENDED'),
            (3,  '[TEST] Intro to Functions (previous)',      v_math,    interval '-7 days 90 minutes', interval '1 hour', 'GROUP',      10, 'COMPLETED', 'ATTENDED'),
            (4,  '[TEST] Calculus Live Now',                  v_math,    interval '-10 minutes',        interval '1 hour', 'GROUP',      10, 'LIVE',      'CONFIRMED'),
            (5,  '[TEST] Geometry Session (next)',            v_math,    interval '30 minutes',         interval '1 hour', 'ONE_TO_ONE', 1,  'SCHEDULED', 'CONFIRMED'),
            (6,  '[TEST] Kinematics Basics (upcoming)',       v_physics, interval '1 day',              interval '1 hour', 'GROUP',      10, 'SCHEDULED', 'CONFIRMED'),
            (7,  '[TEST] Trigonometry Practice (upcoming)',   v_math,    interval '2 days',             interval '1 hour', 'ONE_TO_ONE', 1,  'SCHEDULED', 'CONFIRMED'),
            (8,  '[TEST] Energy and Work (upcoming)',         v_physics, interval '4 days',             interval '1 hour', 'GROUP',      10, 'SCHEDULED', 'CONFIRMED'),
            (9,  '[TEST] Exam Prep Q&A (upcoming)',           v_math,    interval '6 days',             interval '1 hour', 'GROUP',      10, 'SCHEDULED', 'CONFIRMED'),
            (10, '[TEST] Statistics Basics (cancelled by teacher)', v_math, interval '3 days',          interval '1 hour', 'GROUP',      10, 'CANCELLED', 'CANCELLED'),
            (11, '[TEST] Optics Lab (booking cancelled by student)', v_physics, interval '5 days',      interval '1 hour', 'GROUP',      10, 'SCHEDULED', 'CANCELLED')
        ) AS t(n, title, subject_id, start_off, dur, ltype, cap, status, bstatus)
    LOOP
        INSERT INTO lessons (id, teacher_id, subject_id, title, description, start_at, end_at, timezone,
                             price, currency, capacity, enrolled_count, lesson_type, status)
        VALUES (('aaaaaaaa-5eed-4000-8000-' || lpad(r.n::text, 12, '0'))::uuid, v_teacher, r.subject_id,
                r.title, 'Seeded test lesson (scripts/dev-seed/test-student-lives.sql)',
                v_now + r.start_off, v_now + r.start_off + r.dur, 'UTC',
                0, 'EGP', r.cap,
                CASE WHEN r.bstatus = 'CANCELLED' THEN 0 ELSE 1 END,
                r.ltype, r.status);

        INSERT INTO bookings (id, lesson_id, student_id, status, payment_status, booked_at, cancelled_at)
        VALUES (('bbbbbbbb-5eed-4000-8000-' || lpad(r.n::text, 12, '0'))::uuid,
                ('aaaaaaaa-5eed-4000-8000-' || lpad(r.n::text, 12, '0'))::uuid,
                v_student_user,
                r.bstatus,
                'WAIVED',
                LEAST(v_now, v_now + r.start_off) - interval '2 days',
                CASE WHEN r.bstatus = 'CANCELLED' THEN v_now - interval '1 hour' END);

        IF r.status = 'COMPLETED' THEN
            INSERT INTO lesson_attendance (lesson_id, student_id, join_time, leave_time, duration_seconds)
            VALUES (('aaaaaaaa-5eed-4000-8000-' || lpad(r.n::text, 12, '0'))::uuid, v_student_prof,
                    v_now + r.start_off, v_now + r.start_off + r.dur, 3600);
        END IF;
    END LOOP;
END
$seed$;
