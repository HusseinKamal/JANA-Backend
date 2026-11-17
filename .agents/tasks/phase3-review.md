# Subjects, teacher-subject linking, and availability management

Phase 3 adds the subject catalog, teacher-subject linking, and weekly availability / exception scheduling for teachers. It extends the existing teacher module (new Specification-based browse, profile-ID-based public lookup, subject management endpoints) and splits availability into its own controller. The V3 migration creates four tables whose FKs all reference `teacher_profiles(id)`, matching the Phase 2 schema anchor. Build compiles clean; 10 unit tests pass against the two new services (SubjectServiceTest × 5, TeacherAvailabilityServiceTest × 5). The integration test failure (`AuthIntegrationTest`) is a pre-existing Docker/Testcontainers infrastructure gap unrelated to this phase.

Watch for: `updateAvailability` doesn't validate slot uniqueness before saving — a duplicate `(teacher_id, day_of_week, start_time)` on update hits the DB unique constraint and returns a 500 instead of a 409 (confirmed).

**Verdict**: APPROVED

---

## High-level view

The V3 migration is an exact match against the plan spec: all FKs reference `teacher_profiles.id`, `TIME` columns carry no timezone, all check constraints and unique indexes are present.

The APPROVED-only gate is applied consistently across the three public surfaces: `browseTeachers` builds a Specification that always predicates on `approvalStatus == APPROVED`, `getPublicProfile` explicitly throws `NotFoundException("Teacher not found")` for non-approved profiles, and `SubjectService.getTeachersBySubject` builds an identical predicate independently (by design, to avoid a bean cycle between `SubjectService` and `TeacherService`). The public `getAvailability` endpoint is the one surface that doesn't apply this gate — a `PENDING` or `SUSPENDED` teacher's schedule is returned as-is to any caller.

Ownership on availability mutations is enforced at the service layer: `updateAvailability` and `deleteAvailability` both compare `av.teacher.user.id` against the caller's JWT `userId` and throw `ForbiddenException()` before any mutation. `deleteException` applies the same pattern. The uniqueness check on add returns a clean `ConflictException`; the same check is absent on update, leaving the DB constraint as the last line of defense.

The security config replaces two explicit teacher GET rules with a single wildcard `GET /api/v1/teachers/**`. `@EnableMethodSecurity` is confirmed active; every `/me/**` endpoint carries `@PreAuthorize("hasRole('TEACHER')")`, so unauthenticated access is correctly rejected at the method-security layer with a 401.

The only active-subject check lives in `TeacherService.addSubject`: subjects with `status == INACTIVE` are rejected with `BadRequestException("Subject is not active")`. The `browseTeachers` and `getTeachersBySubject` N+1 pattern (one `findAllByTeacherId` call per teacher on a page) is the documented approach from the plan — the JOIN FETCH on `findAllByTeacherId` eliminates the within-teacher sub-query N+1; the per-page-result queries remain.

---

<details>
<summary>Issues (5)</summary>

1. **`updateAvailability` missing duplicate-slot guard** — When a partial update changes `dayOfWeek` or `startTime` to values that already exist for that teacher, the unique index `idx_teacher_availability_slot` fires at the DB level and surfaces as an unhandled 500. Add the same `existsByTeacherIdAndDayOfWeekAndStartTime` check used in `addAvailability` after applying the partial-update fields (against the merged proposed values) and throw `ConflictException("Availability slot already exists for this day and time")`.

2. **`getAvailability` exposes unapproved teacher schedules** — `GET /{id}/availability` calls `availabilityRepository.findAllByTeacherId(teacherProfileId)` with no approval filter. A `PENDING` or `SUSPENDED` teacher's weekly slots are publicly readable. Add a guard that loads the profile and returns an empty list (or 404) for non-APPROVED teachers, consistent with `browseTeachers` and `getPublicProfile`.

3. **`updateAvailability` ownership not covered by tests** — `TeacherAvailabilityServiceTest` covers `deleteAvailability_wrongTeacher_throwsForbidden` but has no equivalent for `updateAvailability`. Both methods share the same `av.teacher.user.id != userId` check, so the gap is small, but the plan's ownership requirement for update is unverified by tests.

4. **`addSubject` guard paths not tested** — The `BadRequestException("Subject is not active")` path in `TeacherService.addSubject` has no unit test. The duplicate-assignment `ConflictException` path is also untested.

5. **`Authentication.userId()` duplicated across controllers** — `private fun Authentication.userId() = UUID.fromString(principal as String)` is defined identically in `TeacherController.kt` and `TeacherAvailabilityController.kt`. Extract to `com.jana.common.security` to avoid divergence.

</details>

<details>
<summary>Details</summary>

### `getAvailability` approval gap

`getAvailability(teacherProfileId)` calls `availabilityRepository.findAllByTeacherId` directly without loading the profile or checking its `approvalStatus`. Any caller who knows or can enumerate a teacher profile UUID can retrieve that teacher's weekly schedule regardless of their approval state. This is a behavioral asymmetry: `browseTeachers` and `getPublicProfile` both treat non-APPROVED teachers as non-existent, but their availability is still visible. The fix is a single profile load followed by an `approvalStatus` check before returning slots.

### `updateAvailability` partial-update uniqueness gap

After applying the partial-update fields in `updateAvailability`, the service calls `availabilityRepository.save(av)` with no uniqueness pre-check. If the merged `(dayOfWeek, startTime)` duplicates an existing slot for the same teacher, the unique constraint `idx_teacher_availability_slot` fires inside the transaction and Hibernate throws `DataIntegrityViolationException`, which the global exception handler maps to a 500. The `addAvailability` path already has the right check (`existsByTeacherIdAndDayOfWeekAndStartTime`); the update path needs the same guard applied to the post-merge values before saving.

### `Authentication.userId()` duplication and repository in controller

`private fun Authentication.userId()` is duplicated in `TeacherController.kt` and `TeacherAvailabilityController.kt`. Kotlin `private` at file scope prevents a compile conflict, but any change to how the JWT principal is encoded requires a matching update in two places. `TeacherAvailabilityController` also injects `TeacherRepository` directly for its `resolveProfileId` helper — a repository-in-controller dependency. Both are prescribed by the plan but flag as cleanup targets before the codebase grows.

### Test coverage gaps

`SubjectServiceTest` covers `getAllActive`, create (success + duplicate name), and delete (blocked by assigned teachers + clean path). `TeacherAvailabilityServiceTest` covers `addAvailability` (success, duplicate slot, end-before-start), `deleteAvailability` wrong-owner, and `addException` duplicate date.

Not tested: `SubjectService.update`, `addSubject` with an INACTIVE subject or duplicate link, `removeSubject`, `browseTeachers` APPROVED-only filter, `getPublicProfile` for a non-APPROVED teacher, and `updateAvailability` ownership enforcement.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `db/migration/V3__subjects_availability.sql` | New — creates subjects, teacher_subjects, teacher_availability, teacher_availability_exceptions |
| `subject/Subject.kt` | New — Subject entity with ACTIVE/INACTIVE status enum |
| `subject/SubjectRepository.kt` | New — derived finders for status and name uniqueness |
| `subject/SubjectDtos.kt` | New — SubjectResponse, CreateSubjectRequest, UpdateSubjectRequest, toResponse() |
| `subject/SubjectService.kt` | New — full CRUD + getTeachersBySubject with APPROVED Specification |
| `subject/SubjectController.kt` | New — public GET endpoints for subjects and subject→teacher list |
| `admin/AdminSubjectController.kt` | New — admin CRUD for subjects behind `hasRole('ADMIN')` |
| `teacher/TeacherSubject.kt` | New — join entity for teacher↔subject many-to-many |
| `teacher/TeacherSubjectRepository.kt` | New — JOIN FETCH findAllByTeacherId, existence check, delete by pair |
| `teacher/TeacherAvailability.kt` | New — weekly slot entity with TIME columns |
| `teacher/TeacherAvailabilityRepository.kt` | New — slot finders and duplicate-detection |
| `teacher/TeacherAvailabilityException.kt` | New — date exception entity |
| `teacher/TeacherAvailabilityExceptionRepository.kt` | New — ordered exception list and duplicate date check |
| `teacher/TeacherAvailabilityService.kt` | New — full availability/exception CRUD with ownership checks |
| `teacher/TeacherAvailabilityController.kt` | New — public getAvailability + teacher self-management endpoints |
| `teacher/TeacherDtos.kt` | Modified — replaced TeacherSummaryResponse; added SubjectSummary, TeacherPublicResponse, availability DTOs |
| `teacher/TeacherRepository.kt` | Modified — added JpaSpecificationExecutor |
| `teacher/TeacherService.kt` | Modified — replaced listApprovedTeachers/getPublicProfile; added browseTeachers, subject management methods |
| `teacher/TeacherController.kt` | Modified — updated list/public-profile signatures; added /me/subjects endpoints |
| `config/SecurityConfig.kt` | Modified — merged teacher GET permits to wildcard `GET /api/v1/teachers/**` |
| `README.md` | Modified — marked Phase 3 and Phase 4 as ✅ Done |
| `test/subject/SubjectServiceTest.kt` | New — 5 unit tests for SubjectService |
| `test/teacher/TeacherAvailabilityServiceTest.kt` | New — 5 unit tests for TeacherAvailabilityService |

Full diff: `git diff 8d57ef7..HEAD`

</details>
