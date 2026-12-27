-- V37: Short human-friendly teacher code (e.g. 7K3Q). Teacher UUID primary key and FKs are unchanged.
ALTER TABLE teacher_profiles ADD COLUMN teacher_code VARCHAR(8);

DO $$
DECLARE
    alphabet CONSTANT TEXT := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
    rec RECORD;
    candidate TEXT;
BEGIN
    FOR rec IN SELECT id FROM teacher_profiles WHERE teacher_code IS NULL LOOP
        LOOP
            candidate := '';
            FOR i IN 1..4 LOOP
                candidate := candidate || substr(alphabet, 1 + floor(random() * length(alphabet))::int, 1);
            END LOOP;
            EXIT WHEN NOT EXISTS (SELECT 1 FROM teacher_profiles WHERE teacher_code = candidate);
        END LOOP;
        UPDATE teacher_profiles SET teacher_code = candidate WHERE id = rec.id;
    END LOOP;
END $$;

ALTER TABLE teacher_profiles ALTER COLUMN teacher_code SET NOT NULL;
ALTER TABLE teacher_profiles ADD CONSTRAINT uq_teacher_profiles_teacher_code UNIQUE (teacher_code);
