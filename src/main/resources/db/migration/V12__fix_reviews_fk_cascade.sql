-- V12: Remove ON DELETE CASCADE from reviews.lesson_id and reviews.student_id
-- A DB-level lesson or user deletion bypasses JPA lifecycle callbacks, leaving the teacher's
-- stored averageRating permanently stale. Without CASCADE the FK violation surfaces at the
-- application level, where the caller can decide to delete reviews via adminDeleteReview first.
ALTER TABLE reviews
    DROP CONSTRAINT reviews_lesson_id_fkey,
    ADD CONSTRAINT reviews_lesson_id_fkey FOREIGN KEY (lesson_id) REFERENCES lessons(id);

ALTER TABLE reviews
    DROP CONSTRAINT reviews_student_id_fkey,
    ADD CONSTRAINT reviews_student_id_fkey FOREIGN KEY (student_id) REFERENCES users(id);
