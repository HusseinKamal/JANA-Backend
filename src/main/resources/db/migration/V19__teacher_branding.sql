-- V19: Create teacher_branding table

CREATE TABLE teacher_branding (
    id               UUID         NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    teacher_id       UUID         NOT NULL UNIQUE REFERENCES teacher_profiles(id) ON DELETE CASCADE,
    display_name     VARCHAR(255),
    tagline          VARCHAR(500),
    logo_url         VARCHAR(1000),
    banner_url       VARCHAR(1000),
    primary_color    VARCHAR(7),
    secondary_color  VARCHAR(7),
    about_html       TEXT,
    social_links     JSONB,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
