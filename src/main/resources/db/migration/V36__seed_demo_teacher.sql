-- V36: Seed default approved demo teacher profile for platform testing

INSERT INTO users (id, email, password_hash, full_name, avatar_url, role, status, email_verified, provider, created_at, updated_at)
VALUES (
    '11111111-1111-1111-1111-111111111111',
    'teacher.demo@jana.com',
    '$2a$10$dXJ3SW6G7P50lGmMkkmwe.20cQQubK3.85nJem9B68vL/Jt7zTWeC',
    'Prof. Sarah Johnson',
    'https://images.unsplash.com/photo-1573496359142-b8d87734a5a2?w=400',
    'TEACHER',
    'ACTIVE',
    TRUE,
    'LOCAL',
    NOW(),
    NOW()
) ON CONFLICT (email) DO NOTHING;

INSERT INTO teacher_profiles (id, user_id, bio, profile_image, qualifications, experience_years, timezone, approval_status, average_rating, created_at, updated_at)
VALUES (
    '22222222-2222-2222-2222-222222222222',
    '11111111-1111-1111-1111-111111111111',
    'Senior Mathematics & Physics Educator with 10+ years of interactive live teaching experience.',
    'https://images.unsplash.com/photo-1573496359142-b8d87734a5a2?w=400',
    'Ph.D. in Applied Mathematics - Cairo University',
    10,
    'Africa/Cairo',
    'APPROVED',
    4.90,
    NOW(),
    NOW()
) ON CONFLICT (user_id) DO NOTHING;

INSERT INTO teacher_branding (id, teacher_id, display_name, tagline, logo_url, primary_color, secondary_color, about_html, created_at, updated_at)
VALUES (
    '33333333-3333-3333-3333-333333333333',
    '22222222-2222-2222-2222-222222222222',
    'Dr. Sarah Johnson Academy',
    'Master Mathematics and Physics with Interactive Live Sessions',
    'https://images.unsplash.com/photo-1573496359142-b8d87734a5a2?w=100',
    '#6200EE',
    '#03DAC6',
    '<p>Welcome to Dr. Sarah Johnson Academy! We offer comprehensive live courses in Calculus, Algebra, and Physics.</p>',
    NOW(),
    NOW()
) ON CONFLICT (teacher_id) DO NOTHING;
