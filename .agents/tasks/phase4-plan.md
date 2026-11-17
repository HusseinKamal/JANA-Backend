# Phase 4 Implementation Plan — Lessons & Booking

Target project: `d:\AndroidApps\JANA\jana-backend`
Root package: `com.jana` (never `com.jana.backend`)
API prefix: `/api/v1/`
Branch: current working branch

---

## Exploration Summary

### Codebase State Entering Phase 4

All Phase 3 work is complete. The following exist and must NOT change except where noted:

| File | Key Facts |
|---|---|
| `common/BaseEntity.kt` | UUID `id`, `createdAt: Instant`, `updatedAt: Instant`. All new entities extend this. |
| `common/Exceptions.kt` | `NotFoundException`, `BadRequestException`, `ConflictException`, `ForbiddenException`, `UnauthorizedException`. Do not add new types. |
| `auth/User.kt` | `id: UUID`, `email`, `fullName`, `role: UserRole`. `fullName` lives here, NOT on profile tables. |
| `teacher/TeacherProfile.kt` | `user: User` (OneToOne LAZY), `approvalStatus: TeacherApprovalStatus`. **No direct `userId` field — user_id FK column exists in DB but is not exposed.** |
| `teacher/TeacherRepository.kt` | `findByUserId`, `JpaSpecificationExecutor<TeacherProfile>`. |
| `teacher/TeacherAvailabilityRepository.kt` | `findAllByTeacherIdAndDayOfWeek(teacherId, dayOfWeek)`. ✅ Exists. |
| `teacher/TeacherAvailabilityExceptionRepository.kt` | `existsByTeacherIdAndExceptionDate(teacherId, date)`. ✅ Exists. |
| `teacher/TeacherSubjectRepository.kt` | `existsByTeacherIdAndSubjectId(teacherId, subjectId)`. ✅ Exists. |
| `teacher/TeacherController.kt` | `GET /me`, `PUT /me`, `GET /`, `GET /{id}`, `/me/subjects/**`. All under `@PreAuthorize("hasRole('TEACHER')")`. |
| `student/StudentController.kt` | `GET /me`, `PUT /me`. Both under `@PreAuthorize("hasRole('STUDENT')")`. |
| `student/StudentProfile.kt` | `user: User` (LAZY). `fullName` on `user`, not here. |
| `student/StudentRepository.kt` | `findByUserId(userId)`. ✅ Exists. |
| `auth/AuthRepositories.kt` | `UserRepository` with `findById`, `findByEmail`. ✅ |
| `config/SecurityConfig.kt` | Already has `GET /api/v1/lessons` and `GET /api/v1/lessons/{id}` as public. ✅ No changes needed. |
| `subject/Subject.kt` | `SubjectStatus { ACTIVE, INACTIVE }`. |
| `subject/SubjectRepository.kt` | `findById`. ✅ |
| `build.gradle.kts` | MockK 1.13.12, Testcontainers, JUnit5 all present. ✅ No dependency additions needed. |
| `src/test/resources/application-test.yml` | `@ServiceConnection` pattern used. No JWT env var required (uses literal secret). |
| `auth/AuthIntegrationTest.kt` | Pattern to follow for `BookingConcurrencyTest`: `@SpringBootTest`, `@Testcontainers`, `@ServiceConnection` on a `PostgreSQLContainer<Nothing>("postgres:16-alpine")` companion object field. |
| `README.md` | Phase 5 = "Lessons & bookings ⏳ Pending". Must be updated to ✅ Done. The workflow calls this Phase 4 internally; the README calls it Phase 5 — update the README Phase 5 row. |
| `db/migration/V3__subjects_availability.sql` | Last applied migration. Next must be `V4__lessons_bookings.sql`. |

---

## Mismatches Discovered and Resolutions

### MISMATCH-1 — `TeacherProfile` has no direct `userId` column

**Discovery**: `TeacherProfile.user` is `FetchType.LAZY` with no exposed FK column. `verifyOwnership(lesson, userId)` needs to compare `lesson.teacher`'s user ID without triggering a lazy load chain (`lesson.teacher` → load TeacherProfile → access `.user` → load User). The spec explicitly requires avoiding this.

**Resolution**: Add `@Column(name = "user_id", insertable = false, updatable = false) val userId: UUID? = null` to `TeacherProfile`. The `user_id` column already exists in the DB (defined in V2 migration). No schema change required. `verifyOwnership` then uses `lesson.teacher.userId` — a plain column read on the already-loaded `TeacherProfile` proxy, zero extra queries.

**File**: `src/main/kotlin/com/jana/teacher/TeacherProfile.kt`

---

### MISMATCH-2 — SecurityConfig lessons rules already present

**Discovery**: `SecurityConfig` already has:
```kotlin
.requestMatchers(HttpMethod.GET, "/api/v1/lessons").permitAll()
.requestMatchers(HttpMethod.GET, "/api/v1/lessons/{id}").permitAll()
```

**Resolution**: No changes needed to `SecurityConfig.kt`. ✅

---

### MISMATCH-3 — README Phase numbering

**Discovery**: The README's Phase 5 row is "Lessons & bookings ⏳ Pending". The spec commit message says "Update README Phase 4 to ✅", referring to this workflow's internal Phase 4 label — but the README row is Phase 5.

**Resolution**: Update README Phase 5 row from `⏳ Pending` to `✅ Done`. Do not touch Phase 4 (already ✅).

---

### MISMATCH-4 — `LessonRepository.hasConflict` with optional `excludeId`

**Discovery**: JPQL null UUID parameters require care. `(:excludeId IS NULL OR l.id != :excludeId)` works in Hibernate but adds ambiguity.

**Resolution**: Two distinct repository methods:
- `hasConflict(teacherId, statuses, startAt, endAt): Boolean` — used during `createLesson`
- `hasConflictExcluding(teacherId, statuses, startAt, endAt, excludeId): Boolean` — used during `updateLesson`

Both use a `statuses: Collection<LessonStatus>` parameter (passed `setOf(LessonStatus.SCHEDULED, LessonStatus.LIVE)` from the service) rather than hardcoded enum literals in JPQL, which avoids Hibernate version-specific fully-qualified class syntax in JPQL strings.

---

### MISMATCH-5 — `BookingRepository.findUpcomingForStudent` requires `countQuery`

**Discovery**: Spring Data JPA throws `IllegalArgumentException` when `@Query` with `JOIN FETCH` is used for a `Page<>` return type without an explicit `countQuery`. Hibernate cannot derive the count query from a fetch-join query.

**Resolution**: Provide `countQuery` without the `JOIN FETCH`:
```kotlin
@Query(
  value = "SELECT b FROM Booking b JOIN FETCH b.lesson l WHERE b.student.id = :studentId AND b.status = :status AND l.startAt >= :from ORDER BY l.startAt ASC",
  countQuery = "SELECT COUNT(b) FROM Booking b JOIN b.lesson l WHERE b.student.id = :studentId AND b.status = :status AND l.startAt >= :from"
)
fun findUpcomingForStudent(..., status: BookingStatus, ...): Page<Booking>
```
Service calls it with `BookingStatus.CONFIRMED`.

---

### MISMATCH-6 — `BookingRepository.findStudentsByTeacher` returns `Page<User>`

**Discovery**: The spec says `SELECT DISTINCT b.student` from confirmed bookings of a teacher's lessons. This returns `Page<User>`. Pagination on DISTINCT queries with join requires an explicit `countQuery`.

**Resolution**:
```kotlin
@Query(
  value = "SELECT DISTINCT b.student FROM Booking b JOIN b.lesson l WHERE l.teacher.id = :teacherProfileId AND b.status = :status",
  countQuery = "SELECT COUNT(DISTINCT b.student.id) FROM Booking b JOIN b.lesson l WHERE l.teacher.id = :teacherProfileId AND b.status = :status"
)
fun findStudentsByTeacher(@Param("teacherProfileId") id: UUID, @Param("status") status: BookingStatus, pageable: Pageable): Page<User>
```
Service calls it with `BookingStatus.CONFIRMED`.

---

### MISMATCH-7 — `TeacherController`/`StudentController` extension paths

**Discovery**: `TeacherController` uses `@GetMapping("/{id}")`. New paths `/me/lessons` and `/me/students` must be `@GetMapping("/me/lessons")` etc., which Spring MVC routes correctly before the `/{id}` wildcard. The `Authentication` extension `fun Authentication.userId()` is already defined as a private top-level function in `TeacherController.kt`; it must be reused (not redefined in the same file), and the same private helper already exists in `StudentController.kt`.

**Resolution**: Add two `@GetMapping("/me/lessons")` and `@GetMapping("/me/students")` methods to `TeacherController`. Inject `LessonService` and `BookingService` into `TeacherController`. Add `@GetMapping("/me/bookings")` and `@GetMapping("/me/lessons")` to `StudentController`. Inject `BookingService` into `StudentController`. No `@PreAuthorize` changes needed (these are `/me` paths that already rely on `@PreAuthorize("hasRole('TEACHER')")` / `hasRole('STUDENT')`).

---

### MISMATCH-8 — `Lesson.toResponse()` requires accessing `teacher.user.fullName`

**Discovery**: `LessonResponse` needs `teacherName` which is `teacher.user.fullName`. `teacher.user` is LAZY. Within `@Transactional` service methods this is safe, but it triggers an extra query per lesson in listing scenarios.

**Resolution**: Accept the extra query per lesson in the mapping extension `Lesson.toResponse()`. All `LessonService` methods that return responses are `@Transactional(readOnly = true)`, so the session is open. For the browse endpoint (a potential N+1), the volume is bounded by the page size (default 20). This is acceptable for Phase 4 — optimisation via JOIN FETCH can be added later.

---

## Implementation Plan

This work decomposes into two FEATs with a strict dependency order. FEAT-001 must be completed before FEAT-002. See FEAT artifacts under `.agents/tasks/task-phase4-lessons-booking/` for detailed coder instructions.

---

- [ ] **FEAT-001 — DB Migration + TeacherProfile fix + Complete Lesson Package**

  Steps (ordered by dependency):

  1. Add `userId: UUID?` read-only derived column to `TeacherProfile.kt` (no migration; column exists in DB).
     File: `src/main/kotlin/com/jana/teacher/TeacherProfile.kt`

  2. Create `V4__lessons_bookings.sql` migration.
     File: `src/main/resources/db/migration/V4__lessons_bookings.sql`
     Tables: `lessons` and `bookings` per spec.

  3. Create `Lesson.kt` entity with `LessonType` and `LessonStatus` enums.
     File: `src/main/kotlin/com/jana/lesson/Lesson.kt`

  4. Create `LessonRepository.kt` with `findByIdForUpdate` (`@Lock(PESSIMISTIC_WRITE)`), `findScheduled`, `hasConflict`, `hasConflictExcluding`, `findAllByTeacherIdOrderByStartAtDesc`.
     File: `src/main/kotlin/com/jana/lesson/LessonRepository.kt`

  5. Create `LessonDtos.kt` with `CreateLessonRequest`, `UpdateLessonRequest`, `LessonResponse`, `LessonSummaryResponse`, plus `Lesson.toResponse()` and `Lesson.toSummary()` extensions.
     File: `src/main/kotlin/com/jana/lesson/LessonDtos.kt`

  6. Create `LessonService.kt` with `createLesson`, `getLesson`, `browseScheduledLessons`, `getMyLessons`, `updateLesson`, `deleteLesson`, `startLesson`, `completeLesson`, `cancelLesson`, plus private `verifyOwnership` and `validateAvailability`.
     File: `src/main/kotlin/com/jana/lesson/LessonService.kt`

  7. Create `LessonController.kt` at `/api/v1/lessons`.
     File: `src/main/kotlin/com/jana/lesson/LessonController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes with 0 errors.

---

- [ ] **FEAT-002 — Complete Booking Package + Extensions + Tests + README**

  Depends on FEAT-001 being committed first.

  Steps (ordered by dependency):

  1. Create `Booking.kt` entity with `BookingStatus` and `PaymentStatus` enums.
     File: `src/main/kotlin/com/jana/booking/Booking.kt`

  2. Create `BookingRepository.kt` with all required queries (see MISMATCH-4, -5, -6 resolutions above).
     File: `src/main/kotlin/com/jana/booking/BookingRepository.kt`

  3. Create `BookingDtos.kt` with `CreateBookingRequest`, `BookingResponse`, `BookingSummaryResponse`, `StudentSummaryResponse`, plus `Booking.toResponse()` and `Booking.toSummary()` extensions.
     File: `src/main/kotlin/com/jana/booking/BookingDtos.kt`

  4. Create `BookingService.kt` with `bookLesson`, `getBooking`, `getMyBookings`, `getUpcomingLessons`, `cancelBooking`, `getStudentsByTeacher`.
     File: `src/main/kotlin/com/jana/booking/BookingService.kt`

  5. Create `BookingController.kt` at `/api/v1/bookings`.
     File: `src/main/kotlin/com/jana/booking/BookingController.kt`

  6. Extend `TeacherController.kt`: inject `LessonService` and `BookingService`; add `GET /me/lessons` and `GET /me/students`.
     File: `src/main/kotlin/com/jana/teacher/TeacherController.kt`

  7. Extend `StudentController.kt`: inject `BookingService`; add `GET /me/bookings` and `GET /me/lessons`.
     File: `src/main/kotlin/com/jana/student/StudentController.kt`

  8. Create `LessonServiceTest.kt` (MockK, 10 test cases per spec).
     File: `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt`

  9. Create `BookingServiceTest.kt` (MockK, 10 test cases per spec).
     File: `src/test/kotlin/com/jana/booking/BookingServiceTest.kt`

  10. Create `BookingConcurrencyTest.kt` (`@SpringBootTest`, `@Testcontainers`, `@Disabled`).
      File: `src/test/kotlin/com/jana/booking/BookingConcurrencyTest.kt`

  11. Update README.md Phase 5 row.
      File: `README.md`

  Verify:
  - `.\gradlew.bat compileKotlin --no-daemon` — passes
  - `.\gradlew.bat test --tests "com.jana.lesson.LessonServiceTest" --no-daemon` — all 10 pass
  - `.\gradlew.bat test --tests "com.jana.booking.BookingServiceTest" --no-daemon` — all 10 pass
  - `BookingConcurrencyTest` and `AuthIntegrationTest` are acceptable failures if Docker is unavailable.

---

## Business Rules Checklist (verify during implementation)

- Only APPROVED teachers can create lessons (`approvalStatus == APPROVED`).
- Teacher must have the subject assigned (`teacherSubjectRepository.existsByTeacherIdAndSubjectId`).
- `ONE_TO_ONE` lessons silently override `capacity = 1`.
- Lesson times validated against weekly availability slots and exception dates.
- No overlapping SCHEDULED/LIVE lessons for the same teacher.
- Lesson starts as `SCHEDULED`. Valid transitions only: `SCHEDULED→LIVE`, `LIVE→COMPLETED`, `DRAFT/SCHEDULED→CANCELLED`.
- Only `DRAFT/SCHEDULED` lessons can be updated or cancelled.
- Only `DRAFT` lessons can be deleted.
- Cancelling a lesson cascades all `CONFIRMED` bookings to `CANCELLED` with `cancelledAt` set.
- Capacity enforced with `@Lock(PESSIMISTIC_WRITE)` on `findByIdForUpdate` + `enrolledCount` increment.
- Decrement `enrolledCount` when a booking is cancelled.
- Teachers cannot book their own lessons.
- Duplicate booking prevented by service check + unique partial index.
- Times stored as UTC `Instant`; `timezone` is display-only.
- Never expose JPA entities through REST (use DTOs).
- Never expose Zoom start URLs to students (not applicable in Phase 4, but keep the pattern in mind).
- Multi-step DB writes wrapped in `@Transactional`.

---

## Verification Commands (from project root)

```
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

Expected: `LessonServiceTest` and `BookingServiceTest` pass. `AuthIntegrationTest` and `BookingConcurrencyTest` may be skipped/fail if Docker is unavailable.

---

## Commit Message

```
feat: implement Phase 4 — lesson lifecycle, booking system, capacity management, pessimistic concurrency
```
