# Teacher code: short human-friendly IDs for students

Teachers get a unique 4-character code (for example `7K3Q`) that students can use anywhere they previously sent the teacher UUID. UUID primary and foreign keys, login and all existing paths and names are unchanged. Responses gain an additive `teacherCode` field.

Watch for: V37 and the Spring context were not run against Postgres (no Docker here), so the migration is reviewed by reading only (likely correct). Code creation checks existence and then saves, so two concurrent creations could collide and surface a 500 from the unique constraint (possible, about 1 in 920k per pair).

**Verdict**: APPROVED

## High-level view

A single `TeacherCodeGenerator` produces codes from the 31-character alphabet `ABCDEFGHJKMNPQRSTUVWXYZ23456789` using SecureRandom, retrying up to 50 times against `existsByTeacherCode`. All four `TeacherProfile` creation sites in main code (register, Google OAuth, `getMyProfile`, `updateMyProfile`) use it. V36 is the only SQL insert into `teacher_profiles` and V37 backfills that row.

A single `TeacherIdResolver` accepts a UUID (passthrough) or a trimmed, case-insensitive code, and throws `NotFoundException("Teacher not found")` otherwise. Every student/public input in the requirements is converted: register and Google login bodies, enroll body, DELETE enrollment, branding, `/teachers/{id}` plus availability, reviews, courses and exams, and the `teacherId` query on lessons and subscription plans. Blank query values still mean "absent". `/teachers/me` literal routes are untouched and Spring still prefers literals over `{id}`. Admin endpoints stay UUID-only, which matches the scope.

V37 adds a nullable column, backfills with the same alphabet and a uniqueness check, then sets NOT NULL and adds `uq_teacher_profiles_teacher_code`. The v37.md finding (NOT_APPLIED, latest V36) matches the file number. The backfilled demo teacher gets a random code, which the verification file explains how to query.

<details>
<summary>Issues (3)</summary>

1. **Migration unexecuted** (likely fine) — V37 and the context were never run on Postgres. Run it once against a Postgres instance (or Testcontainers) before release.
2. **Concurrent code collision** (possible) — `generate()` is check-then-save, so the unique constraint is the only backstop and a collision returns 500. Optionally retry on `DataIntegrityViolationException`. Not blocking at this volume.
3. **Resolver not covered end to end** (possible) — tests cover the resolver, generator and AuthService, but no controller or MockMvc test checks that `/teachers/me` still wins over `/teachers/{id}` or that a code works on a converted endpoint. Optional follow-up.

</details>

<details>
<summary>Details</summary>

## Lazy teacher read in branding

`BrandingDto` now reads `teacher.teacherCode`, a lazy association. `getByTeacherId` gained `@Transactional(readOnly = true)`, and the other two `toDto` callers already run inside `@Transactional`. Enrollment, summary and public DTO mappings add `teacherCode` the same way; the verification file records them. No lazy-loading gap found.

## Login and messages

`AuthService` resolves the code and then looks up by UUID, so the "not approved" check still applies. An unknown code now returns "Teacher not found". Error text for an unknown UUID is unchanged. Login is not touched.

## Evidence

verification.md exists: 178 tests, one failure in `AuthIntegrationTest` (Testcontainers cannot reach Docker, pre-existing), new tests pass: `TeacherIdResolverTest` (6), `TeacherCodeGeneratorTest` (3), three new `AuthServiceTest` cases.

</details>

<details>
<summary>File map</summary>

Full diff: `git diff` plus untracked files in `teacher/`, `V37__teacher_code.sql` and the two new tests. Controllers (auth, branding, course, enrollment, exam, lesson, review, subscription, teacher, availability) switch to String ids and the resolver. `TeacherProfile`, `TeacherRepository`, DTOs add the code. README gets a Teacher Codes section.

</details>
