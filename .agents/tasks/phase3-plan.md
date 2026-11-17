# Phase 3 Implementation Plan — Subjects, Teacher-Subject Linking & Availability

Target project: `d:\AndroidApps\JANA\jana-backend`
Root package: `com.jana` (never `com.jana.backend`)
API prefix: `/api/v1/`

---

## Exploration Summary

### Codebase state entering Phase 3

All Phase 2 work is complete. The following entities, repositories, services, and controllers
already exist and must NOT be changed except where explicitly noted in the plan items below.

| File | Notes |
|---|---|
| `common/BaseEntity.kt` | UUID PK (`id`), `createdAt: Instant`, `updatedAt: Instant`. All new entities extend this. |
| `common/Exceptions.kt` | `NotFoundException`, `BadRequestException`, `ConflictException`, `ForbiddenException`, `UnauthorizedException`. Do not add new exception types. |
| `auth/User.kt` | `id: UUID`, `email`, `passwordHash`, `fullName`, `avatarUrl`, `role: UserRole`, `status: UserStatus`, `emailVerified`, `provider`, `providerId`. No `fullName` on profile tables — canonical full_name lives on `users`. |
| `teacher/TeacherProfile.kt` | `user: User` (OneToOne LAZY), `bio`, `profileImage`, `qualifications`, `experienceYears`, `timezone`, `approvalStatus: TeacherApprovalStatus`, `averageRating`. **No `fullName` field — it lives on User.** |
| `teacher/TeacherRepository.kt` | `findByUserId`, `existsByUserId`, `findAllByApprovalStatus`. **Missing JpaSpecificationExecutor — must be added in this phase.** |
| `teacher/TeacherDtos.kt` | `TeacherProfileResponse` (full authenticated view), `UpdateTeacherProfileRequest`, `TeacherSummaryResponse` (existing — fields differ from spec; must be replaced). |
| `teacher/TeacherService.kt` | `getMyProfile`, `updateMyProfile`, `getPublicProfile(userId)`, `listApprovedTeachers`. Methods require updates described below. |
| `teacher/TeacherController.kt` | `GET /me`, `PUT /me`, `GET /` (list), `GET /{id}`. Must be extended; availability endpoints are in a new controller. |
| `admin/AdminUserController.kt` | Uses `teacherRepository.findByUserId(id)` for approve endpoint — this is user ID lookup, not profile ID. **Do not change this.** |
| `config/SecurityConfig.kt` | Has `GET /api/v1/subjects/**` permitted. Has `GET /api/v1/teachers` and `GET /api/v1/teachers/{id}` permitted explicitly. **Must be updated to also permit `GET /api/v1/teachers/{id}/availability`.** |
| `src/main/resources/db/migration/V2__user_profiles.sql` | Defines `teacher_profiles(id uuid pk, ...)`. V3 FKs reference `teacher_profiles.id`. |

### Verification commands (from project root)

```
.\gradlew.bat compileKotlin --no-daemon   # compile check after each step
.\gradlew.bat test --no-daemon            # full test suite at the end
```

---

## Mismatches Between Spec and Actual Codebase — Resolved

### MISMATCH-1: `TeacherSummaryResponse` fields differ from spec

**Existing**: `userId, fullName, avatarUrl, bio, profileImage, experienceYears, averageRating, timezone` — no `id` (profile UUID), no `subjects`.  
**Spec**: `id, userId, fullName, profileImage, averageRating, subjects: List<SubjectSummary>`.

**Resolution**: Replace the existing `TeacherSummaryResponse` data class with the spec version.
Update `TeacherService.toSummaryResponse()` and `TeacherController.listTeachers()` to match.
`TeacherProfileResponse` (the full authenticated view) is **not changed**.

### MISMATCH-2: `TeacherController.getPublicProfile` returns `TeacherSummaryResponse`

**Existing**: `GET /{id}` returns `TeacherSummaryResponse` — a slim view.  
**Spec**: `GET /{id}` returns `TeacherPublicResponse` — the full public detail including bio, qualifications, subjects.

**Resolution**: Change the return type to `TeacherPublicResponse` and update the service method accordingly.

### MISMATCH-3: `TeacherService.getPublicProfile(userId)` looks up by user ID

**Existing**: `teacherRepository.findByUserId(userId)`.  
**Spec**: "profile id not user id" — `GET /api/v1/teachers/{id}` uses the teacher profile UUID.

**Resolution**: Change `getPublicProfile` signature to `getPublicProfile(teacherProfileId: UUID)` and use
`teacherRepository.findById(teacherProfileId)`. Update `TeacherController` to pass the path variable directly.
`AdminUserController.approveTeacher` uses `findByUserId` — that endpoint is unaffected and unchanged.

### MISMATCH-4: `TeacherService.listApprovedTeachers` does not support filters

**Existing**: Simple pageable query, no subject/search/rating filters.  
**Spec**: `browseTeachers(subjectId?, search?, minRating?, pageable)` using JpaSpecificationExecutor.

**Resolution**: Replace `listApprovedTeachers` with `browseTeachers`. Implement using a null-safe
`Specification<TeacherProfile>` that applies predicates only when their arguments are non-null.
Requires adding `JpaSpecificationExecutor<TeacherProfile>` to `TeacherRepository`.

### MISMATCH-5: `SecurityConfig` does not permit `GET /api/v1/teachers/{id}/availability`

**Existing**: Two explicit permits: `GET /api/v1/teachers` and `GET /api/v1/teachers/{id}`.  
**Spec**: `GET /{id}/availability` is a public endpoint.

**Resolution**: Replace the two explicit teacher GET permits with one wildcard:
`.requestMatchers(HttpMethod.GET, "/api/v1/teachers/**").permitAll()`
This is safe because `GET /api/v1/teachers/me/**` endpoints carry `@PreAuthorize("hasRole('TEACHER')")`
and Spring MVC routes exact `/me` before the `/{id}` pattern — method security enforces auth regardless.

### MISMATCH-6: README Phase table uses different numbering than workflow

**README Phase 3**: "User profiles (student & teacher)" — already delivered by Phase 2 workflow.  
**README Phase 4**: "Subjects & teacher availability" — this phase's work.  
**Spec commit message / instruction**: "Phase 3 done (✅)".

**Resolution**: Mark both README Phase 3 and Phase 4 as ✅ since user profiles were delivered
alongside auth in the previous round and subjects + availability are delivered now.

### MISMATCH-7: `SubjectSummary` placement creates a cross-package reference

The spec places `SubjectSummary` in `TeacherDtos.kt`. `TeacherService` maps `TeacherSubject.subject`
(a `Subject` entity from the subject package) to `SubjectSummary`.

**Resolution**: Define `SubjectSummary` in `TeacherDtos.kt`. Add `fun Subject.toSubjectSummary()`
as an extension in `TeacherDtos.kt` — teacher DTOs file imports `com.jana.subject.Subject`.
This is a one-directional teacher → subject dependency, acceptable in a modular monolith.

### MISMATCH-8: `TeacherSubjectRepository.findAllByTeacherId` N+1 risk

A simple derived method returns `List<TeacherSubject>` whose `subject` field is lazy-loaded.
Mapping subjects for a page of teachers would issue N+1 queries.

**Resolution**: Annotate with `@Query("SELECT ts FROM TeacherSubject ts JOIN FETCH ts.subject WHERE ts.teacher.id = :teacherId")` to load subject in the same query.

---

## Implementation Plan

- [ ] 1. **Flyway Migration V3 — subjects, teacher_subjects, teacher_availability, teacher_availability_exceptions**

      Create all four tables. FKs reference `teacher_profiles.id` (not `users.id`). Unique constraints,
      check constraints, and indexes as specified. `TIME` columns use no timezone (bare `TIME` type, not `TIMESTAMPTZ`).

      File: `src/main/resources/db/migration/V3__subjects_availability.sql`

      Exact DDL to produce:
      ```sql
      -- ── Subjects ──────────────────────────────────────────────────────────────────
      CREATE TABLE subjects (
          id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
          name        VARCHAR(100)  NOT NULL UNIQUE,
          description TEXT,
          image_url   TEXT,
          status      VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE'
                                    CHECK (status IN ('ACTIVE', 'INACTIVE')),
          created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
          updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
      );
      CREATE INDEX idx_subjects_status ON subjects(status);

      -- ── Teacher Subjects ───────────────────────────────────────────────────────────
      CREATE TABLE teacher_subjects (
          id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
          teacher_id  UUID          NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
          subject_id  UUID          NOT NULL REFERENCES subjects(id) ON DELETE CASCADE,
          created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
          updated_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
          CONSTRAINT uq_teacher_subjects UNIQUE (teacher_id, subject_id)
      );
      CREATE INDEX idx_teacher_subjects_teacher_id ON teacher_subjects(teacher_id);
      CREATE INDEX idx_teacher_subjects_subject_id ON teacher_subjects(subject_id);

      -- ── Teacher Availability ──────────────────────────────────────────────────────
      CREATE TABLE teacher_availability (
          id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
          teacher_id   UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
          day_of_week  INT         NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
          start_time   TIME        NOT NULL,
          end_time     TIME        NOT NULL,
          timezone     VARCHAR(50) NOT NULL DEFAULT 'UTC',
          is_available BOOLEAN     NOT NULL DEFAULT TRUE,
          created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
          updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
          CONSTRAINT chk_avail_end_after_start CHECK (end_time > start_time)
      );
      CREATE UNIQUE INDEX idx_teacher_availability_slot
          ON teacher_availability(teacher_id, day_of_week, start_time);
      CREATE INDEX idx_teacher_availability_teacher_id ON teacher_availability(teacher_id);

      -- ── Teacher Availability Exceptions ───────────────────────────────────────────
      CREATE TABLE teacher_availability_exceptions (
          id             UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
          teacher_id     UUID        NOT NULL REFERENCES teacher_profiles(id) ON DELETE CASCADE,
          exception_date DATE        NOT NULL,
          reason         TEXT,
          created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
          updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
          CONSTRAINT uq_teacher_exception_date UNIQUE (teacher_id, exception_date)
      );
      CREATE INDEX idx_teacher_exceptions_teacher_id
          ON teacher_availability_exceptions(teacher_id);
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes (no Kotlin source changes in this step).

- [ ] 2. **Subject entity + SubjectRepository — `com.jana.subject` package (new package)**

      Create the `Subject` JPA entity and its repository. Hibernate `ddl-auto=validate` will verify
      the entity columns match the V3 migration at startup. All string enum values must match the
      CHECK constraint in V3 exactly (`'ACTIVE'`, `'INACTIVE'`).

      Files:
      - `src/main/kotlin/com/jana/subject/Subject.kt`
      - `src/main/kotlin/com/jana/subject/SubjectRepository.kt`

      **`Subject.kt`** — enum and entity in same file (matches existing pattern in `teacher/TeacherProfile.kt`):
      ```kotlin
      package com.jana.subject

      import com.jana.common.BaseEntity
      import jakarta.persistence.*

      enum class SubjectStatus { ACTIVE, INACTIVE }

      @Entity
      @Table(name = "subjects")
      class Subject(
          @Column(nullable = false, unique = true, length = 100)
          var name: String,

          @Column(columnDefinition = "TEXT")
          var description: String? = null,

          @Column(name = "image_url")
          var imageUrl: String? = null,

          @Enumerated(EnumType.STRING)
          @Column(nullable = false)
          var status: SubjectStatus = SubjectStatus.ACTIVE
      ) : BaseEntity()
      ```

      **`SubjectRepository.kt`**:
      ```kotlin
      package com.jana.subject

      import org.springframework.data.jpa.repository.JpaRepository
      import java.util.UUID

      interface SubjectRepository : JpaRepository<Subject, UUID> {
          fun findAllByStatus(status: SubjectStatus): List<Subject>
          fun findAllByStatusOrderByName(status: SubjectStatus): List<Subject>
          fun existsByNameIgnoreCase(name: String): Boolean
      }
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 3. **New teacher-package entities: TeacherSubject, TeacherAvailability, TeacherAvailabilityException + their repositories**

      Three new entities mapped to the V3 tables, all in the `com.jana.teacher` package (same package
      as `TeacherProfile`). Three new repositories. `LocalTime` fields use `@Column(columnDefinition = "TIME")`
      so Hibernate maps to bare `TIME` (no timezone). `LocalDate` maps to `DATE` by default — no annotation needed.

      Files:
      - `src/main/kotlin/com/jana/teacher/TeacherSubject.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherSubjectRepository.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherAvailability.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherAvailabilityRepository.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherAvailabilityException.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherAvailabilityExceptionRepository.kt`

      **`TeacherSubject.kt`**:
      ```kotlin
      package com.jana.teacher

      import com.jana.common.BaseEntity
      import com.jana.subject.Subject
      import jakarta.persistence.*

      @Entity
      @Table(name = "teacher_subjects")
      class TeacherSubject(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "teacher_id", nullable = false)
          var teacher: TeacherProfile,

          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "subject_id", nullable = false)
          var subject: Subject
      ) : BaseEntity()
      ```

      **`TeacherSubjectRepository.kt`** — use JOIN FETCH to avoid N+1 when loading subjects for
      teacher summary mapping:
      ```kotlin
      package com.jana.teacher

      import org.springframework.data.jpa.repository.JpaRepository
      import org.springframework.data.jpa.repository.Query
      import org.springframework.data.repository.query.Param
      import java.util.Optional
      import java.util.UUID

      interface TeacherSubjectRepository : JpaRepository<TeacherSubject, UUID> {

          @Query("SELECT ts FROM TeacherSubject ts JOIN FETCH ts.subject WHERE ts.teacher.id = :teacherId")
          fun findAllByTeacherId(@Param("teacherId") teacherId: UUID): List<TeacherSubject>

          fun findByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID): Optional<TeacherSubject>
          fun existsByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID): Boolean
          fun deleteByTeacherIdAndSubjectId(teacherId: UUID, subjectId: UUID)
          fun countBySubjectId(subjectId: UUID): Long
      }
      ```

      **`TeacherAvailability.kt`**:
      ```kotlin
      package com.jana.teacher

      import com.jana.common.BaseEntity
      import jakarta.persistence.*
      import java.time.LocalTime

      @Entity
      @Table(name = "teacher_availability")
      class TeacherAvailability(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "teacher_id", nullable = false)
          var teacher: TeacherProfile,

          @Column(name = "day_of_week", nullable = false)
          var dayOfWeek: Int,

          @Column(name = "start_time", nullable = false, columnDefinition = "TIME")
          var startTime: LocalTime,

          @Column(name = "end_time", nullable = false, columnDefinition = "TIME")
          var endTime: LocalTime,

          @Column(nullable = false)
          var timezone: String = "UTC",

          @Column(name = "is_available", nullable = false)
          var isAvailable: Boolean = true
      ) : BaseEntity()
      ```

      **`TeacherAvailabilityRepository.kt`**:
      ```kotlin
      package com.jana.teacher

      import org.springframework.data.jpa.repository.JpaRepository
      import java.util.UUID

      interface TeacherAvailabilityRepository : JpaRepository<TeacherAvailability, UUID> {
          fun findAllByTeacherId(teacherId: UUID): List<TeacherAvailability>
          fun findAllByTeacherIdAndDayOfWeek(teacherId: UUID, dayOfWeek: Int): List<TeacherAvailability>
          fun existsByTeacherIdAndDayOfWeekAndStartTime(
              teacherId: UUID,
              dayOfWeek: Int,
              startTime: java.time.LocalTime
          ): Boolean
      }
      ```

      **`TeacherAvailabilityException.kt`**:
      ```kotlin
      package com.jana.teacher

      import com.jana.common.BaseEntity
      import jakarta.persistence.*
      import java.time.LocalDate

      @Entity
      @Table(name = "teacher_availability_exceptions")
      class TeacherAvailabilityException(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "teacher_id", nullable = false)
          var teacher: TeacherProfile,

          @Column(name = "exception_date", nullable = false)
          var exceptionDate: LocalDate,

          @Column(columnDefinition = "TEXT")
          var reason: String? = null
      ) : BaseEntity()
      ```

      **`TeacherAvailabilityExceptionRepository.kt`**:
      ```kotlin
      package com.jana.teacher

      import org.springframework.data.jpa.repository.JpaRepository
      import java.util.UUID

      interface TeacherAvailabilityExceptionRepository : JpaRepository<TeacherAvailabilityException, UUID> {
          fun findAllByTeacherIdOrderByExceptionDate(teacherId: UUID): List<TeacherAvailabilityException>
          fun existsByTeacherIdAndExceptionDate(
              teacherId: UUID,
              exceptionDate: java.time.LocalDate
          ): Boolean
      }
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 4. **Update TeacherRepository — add JpaSpecificationExecutor**

      `browseTeachers` in TeacherService (Step 9) requires Specification-based queries.
      This is a one-line interface change.

      File: `src/main/kotlin/com/jana/teacher/TeacherRepository.kt`

      Replace the existing interface declaration:
      ```kotlin
      // before
      interface TeacherRepository : JpaRepository<TeacherProfile, UUID> {

      // after
      interface TeacherRepository : JpaRepository<TeacherProfile, UUID>,
                                    JpaSpecificationExecutor<TeacherProfile> {
      ```
      Add import `org.springframework.data.jpa.repository.JpaSpecificationExecutor`.
      All existing methods remain unchanged.

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 5. **SubjectDtos — `com.jana.subject` package**

      Create the subject DTO file. `toResponse()` is an extension function on `Subject` so callers
      never access entity fields directly through the REST boundary.

      File: `src/main/kotlin/com/jana/subject/SubjectDtos.kt`

      ```kotlin
      package com.jana.subject

      import jakarta.validation.constraints.NotBlank
      import jakarta.validation.constraints.Size
      import java.time.Instant
      import java.util.UUID

      data class SubjectResponse(
          val id: UUID,
          val name: String,
          val description: String?,
          val imageUrl: String?,
          val status: SubjectStatus,
          val createdAt: Instant?
      )

      data class CreateSubjectRequest(
          @field:NotBlank @field:Size(max = 100)
          val name: String,
          val description: String? = null,
          val imageUrl: String? = null
      )

      data class UpdateSubjectRequest(
          @field:Size(max = 100)
          val name: String? = null,
          val description: String? = null,
          val imageUrl: String? = null,
          val status: SubjectStatus? = null
      )

      fun Subject.toResponse() = SubjectResponse(
          id          = id!!,
          name        = name,
          description = description,
          imageUrl    = imageUrl,
          status      = status,
          createdAt   = createdAt
      )
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 6. **Update TeacherDtos — add new DTOs, replace TeacherSummaryResponse**

      This step modifies `TeacherDtos.kt`. The existing `TeacherProfileResponse` and
      `UpdateTeacherProfileRequest` are kept unchanged. `TeacherSummaryResponse` is replaced
      with the spec version (adds `id: UUID` and `subjects: List<SubjectSummary>`, removes
      `avatarUrl`, `bio`, `experienceYears`, `timezone`). Two new response types are added:
      `TeacherPublicResponse` and `SubjectSummary`. Availability DTOs are also added here.

      File: `src/main/kotlin/com/jana/teacher/TeacherDtos.kt`

      Complete new content (keep existing `TeacherProfileResponse` and `UpdateTeacherProfileRequest`
      exactly as-is; add all new types below them):

      **New / replaced types to add after the existing ones:**

      ```kotlin
      // ── Subject summary (embedded in teacher responses) ───────────────────────────
      data class SubjectSummary(
          val id: UUID,
          val name: String,
          val imageUrl: String?
      )

      fun com.jana.subject.Subject.toSubjectSummary() = SubjectSummary(
          id       = id!!,
          name     = name,
          imageUrl = imageUrl
      )

      // ── Public teacher responses ───────────────────────────────────────────────────

      /** Slim card used in paginated teacher listings. */
      data class TeacherSummaryResponse(
          val id: UUID,            // TeacherProfile.id
          val userId: UUID,        // User.id
          val fullName: String?,
          val profileImage: String?,
          val averageRating: BigDecimal?,
          val subjects: List<SubjectSummary>
      )

      /** Full public detail shown on a teacher profile page. */
      data class TeacherPublicResponse(
          val id: UUID,
          val userId: UUID,
          val fullName: String?,
          val bio: String?,
          val profileImage: String?,
          val qualifications: String?,
          val experienceYears: Int?,
          val timezone: String,
          val averageRating: BigDecimal?,
          val approvalStatus: TeacherApprovalStatus,
          val subjects: List<SubjectSummary>
      )

      // ── Availability DTOs ──────────────────────────────────────────────────────────

      data class AvailabilityResponse(
          val id: UUID,
          val dayOfWeek: Int,
          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm")
          val startTime: LocalTime,
          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm")
          val endTime: LocalTime,
          val timezone: String,
          val isAvailable: Boolean
      )

      data class CreateAvailabilityRequest(
          @field:Min(1) @field:Max(7)
          val dayOfWeek: Int,
          @field:NotBlank
          @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
          val startTime: String,
          @field:NotBlank
          @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
          val endTime: String,
          val timezone: String = "UTC",
          val isAvailable: Boolean = true
      )

      data class UpdateAvailabilityRequest(
          @field:Min(1) @field:Max(7)
          val dayOfWeek: Int? = null,
          @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
          val startTime: String? = null,
          @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
          val endTime: String? = null,
          val timezone: String? = null,
          val isAvailable: Boolean? = null
      )

      data class AvailabilityExceptionResponse(
          val id: UUID,
          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
          val exceptionDate: LocalDate,
          val reason: String?
      )

      data class CreateAvailabilityExceptionRequest(
          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
          val exceptionDate: LocalDate,
          val reason: String? = null
      )
      ```

      **Required imports** to add at the top of `TeacherDtos.kt`:
      ```kotlin
      import com.fasterxml.jackson.annotation.JsonFormat
      import jakarta.validation.constraints.Max
      import jakarta.validation.constraints.Min
      import jakarta.validation.constraints.NotBlank
      import jakarta.validation.constraints.Pattern
      import java.time.LocalDate
      import java.time.LocalTime
      ```

      **Mapping extension functions** (add at the bottom of the file):
      ```kotlin
      fun TeacherAvailability.toResponse() = AvailabilityResponse(
          id          = id!!,
          dayOfWeek   = dayOfWeek,
          startTime   = startTime,
          endTime     = endTime,
          timezone    = timezone,
          isAvailable = isAvailable
      )

      fun TeacherAvailabilityException.toResponse() = AvailabilityExceptionResponse(
          id             = id!!,
          exceptionDate  = exceptionDate,
          reason         = reason
      )
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 7. **SubjectService — `com.jana.subject` package**

      Full service implementation. `getTeachersBySubject` builds a Specification using
      `JpaSpecificationExecutor` on `TeacherRepository` (injected here) rather than calling
      `TeacherService` — avoids a Spring bean cycle. Subjects are loaded per teacher result
      via `TeacherSubjectRepository.findAllByTeacherId` (JOIN FETCH, defined in Step 3).

      File: `src/main/kotlin/com/jana/subject/SubjectService.kt`

      Class signature:
      ```kotlin
      @Service
      class SubjectService(
          private val subjectRepository: SubjectRepository,
          private val teacherSubjectRepository: com.jana.teacher.TeacherSubjectRepository,
          private val teacherRepository: com.jana.teacher.TeacherRepository
      )
      ```

      Methods:

      **`getAllActive(): List<SubjectResponse>`**
      - `subjectRepository.findAllByStatusOrderByName(SubjectStatus.ACTIVE).map { it.toResponse() }`

      **`getAll(): List<SubjectResponse>`** (admin — includes INACTIVE)
      - `subjectRepository.findAll(Sort.by("name")).map { it.toResponse() }`

      **`getById(id: UUID): SubjectResponse`**
      - `subjectRepository.findById(id).orElseThrow { NotFoundException("Subject not found") }.toResponse()`

      **`getTeachersBySubject(subjectId: UUID, pageable: Pageable): Page<TeacherSummaryResponse>`**
      - Verify subject exists: `subjectRepository.findById(subjectId).orElseThrow { NotFoundException("Subject not found") }`
      - Build a `Specification<TeacherProfile>` that:
        1. Requires `approvalStatus == APPROVED`
        2. Requires the teacher's profile `id` to appear in a subquery:
           `SELECT ts.teacher.id FROM TeacherSubject ts WHERE ts.subject.id = :subjectId`
      - `teacherRepository.findAll(spec, pageable).map { profile -> ... }`
      - For each profile: load subjects via `teacherSubjectRepository.findAllByTeacherId(profile.id!!)`, map to `SubjectSummary`, build `TeacherSummaryResponse`
      - Return type: `Page<com.jana.teacher.TeacherSummaryResponse>`

      **`create(req: CreateSubjectRequest): SubjectResponse`** — `@Transactional`
      - `if (subjectRepository.existsByNameIgnoreCase(req.name)) throw ConflictException("Subject with this name already exists")`
      - Save `Subject(name = req.name.trim(), description = req.description, imageUrl = req.imageUrl)`
      - Return `subject.toResponse()`

      **`update(id: UUID, req: UpdateSubjectRequest): SubjectResponse`** — `@Transactional`
      - Load subject or throw `NotFoundException("Subject not found")`
      - If `req.name != null` and name differs (case-insensitive) from current AND `existsByNameIgnoreCase(req.name)`: throw `ConflictException("Subject with this name already exists")`
      - Apply non-null fields: `req.name?.let { subject.name = it.trim() }`, `req.description?.let { ... }`, `req.imageUrl?.let { ... }`, `req.status?.let { ... }`
      - Save and return `subject.toResponse()`

      **`delete(id: UUID)`** — `@Transactional`
      - Load subject or throw `NotFoundException("Subject not found")`
      - `if (teacherSubjectRepository.countBySubjectId(id) > 0) throw BadRequestException("Cannot delete a subject that has teachers assigned")`
      - `subjectRepository.delete(subject)`

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 8. **TeacherAvailabilityService — `com.jana.teacher` package**

      New service owning all availability CRUD. Resolves teacher profile from `userId` (the JWT
      principal). Ownership checks compare `availability.teacher.user.id` against the caller's `userId`.

      File: `src/main/kotlin/com/jana/teacher/TeacherAvailabilityService.kt`

      Class signature:
      ```kotlin
      @Service
      class TeacherAvailabilityService(
          private val teacherRepository: TeacherRepository,
          private val availabilityRepository: TeacherAvailabilityRepository,
          private val exceptionRepository: TeacherAvailabilityExceptionRepository
      )
      ```

      **Private helper** `resolveProfile(userId: UUID): TeacherProfile`:
      ```kotlin
      teacherRepository.findByUserId(userId)
          .orElseThrow { NotFoundException("Teacher profile not found") }
      ```

      **`getAvailability(teacherProfileId: UUID): List<AvailabilityResponse>`**
      - `availabilityRepository.findAllByTeacherId(teacherProfileId).map { it.toResponse() }`

      **`addAvailability(userId: UUID, req: CreateAvailabilityRequest): AvailabilityResponse`** — `@Transactional`
      1. `val profile = resolveProfile(userId)`
      2. Parse times: `val start = LocalTime.parse(req.startTime, DateTimeFormatter.ofPattern("HH:mm"))`,
         same for `end`. (Validation regex in DTO already guarantees parsability; wrap in try/catch only as a safety net throwing `BadRequestException`.)
      3. `if (!end.isAfter(start)) throw BadRequestException("End time must be after start time")`
      4. `if (availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(profile.id!!, req.dayOfWeek, start)) throw ConflictException("Availability slot already exists for this day and time")`
      5. `val av = availabilityRepository.save(TeacherAvailability(teacher=profile, dayOfWeek=req.dayOfWeek, startTime=start, endTime=end, timezone=req.timezone, isAvailable=req.isAvailable))`
      6. Return `av.toResponse()`

      **`updateAvailability(userId: UUID, availabilityId: UUID, req: UpdateAvailabilityRequest): AvailabilityResponse`** — `@Transactional`
      1. `val av = availabilityRepository.findById(availabilityId).orElseThrow { NotFoundException("Availability slot not found") }`
      2. `if (av.teacher.user.id != userId) throw ForbiddenException()` (default message)
      3. Apply partial update: `req.dayOfWeek?.let { av.dayOfWeek = it }`, parse and set `startTime`/`endTime` if non-null
      4. After applying changes: `if (!av.endTime.isAfter(av.startTime)) throw BadRequestException("End time must be after start time")`
      5. `availabilityRepository.save(av)` and return `av.toResponse()`

      **`deleteAvailability(userId: UUID, availabilityId: UUID)`** — `@Transactional`
      1. Load by id or throw `NotFoundException("Availability slot not found")`
      2. Ownership check or throw `ForbiddenException()`
      3. `availabilityRepository.delete(av)`

      **`getExceptions(teacherProfileId: UUID): List<AvailabilityExceptionResponse>`**
      - `exceptionRepository.findAllByTeacherIdOrderByExceptionDate(teacherProfileId).map { it.toResponse() }`

      **`addException(userId: UUID, req: CreateAvailabilityExceptionRequest): AvailabilityExceptionResponse`** — `@Transactional`
      1. `val profile = resolveProfile(userId)`
      2. `if (exceptionRepository.existsByTeacherIdAndExceptionDate(profile.id!!, req.exceptionDate)) throw ConflictException("Exception already exists for this date")`
      3. Save and return `AvailabilityExceptionResponse`

      **`deleteException(userId: UUID, exceptionId: UUID)`** — `@Transactional`
      1. Load by id or throw `NotFoundException("Availability exception not found")`
      2. `if (ex.teacher.user.id != userId) throw ForbiddenException()`
      3. Delete

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 9. **Update TeacherService — browseTeachers, subject management, updated getPublicProfile**

      Modify the existing `TeacherService.kt`. Keep `getMyProfile` and `updateMyProfile` exactly as-is.
      Replace `getPublicProfile(userId)` and `listApprovedTeachers(pageable)` with new signatures.
      Add `browseTeachers`, `addSubject`, `removeSubject`, `getMySubjects`, updated `toSummaryResponse`.

      File: `src/main/kotlin/com/jana/teacher/TeacherService.kt`

      **Constructor** — add new dependencies:
      ```kotlin
      @Service
      class TeacherService(
          private val teacherRepository: TeacherRepository,
          private val userRepository: com.jana.auth.UserRepository,
          private val subjectRepository: com.jana.subject.SubjectRepository,
          private val teacherSubjectRepository: TeacherSubjectRepository
      )
      ```

      **Replace `getPublicProfile(userId: UUID): TeacherSummaryResponse`** with:
      ```kotlin
      fun getPublicProfile(teacherProfileId: UUID): TeacherPublicResponse {
          val profile = teacherRepository.findById(teacherProfileId)
              .orElseThrow { NotFoundException("Teacher not found") }
          if (profile.approvalStatus != TeacherApprovalStatus.APPROVED)
              throw NotFoundException("Teacher not found")
          val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
              .map { it.subject.toSubjectSummary() }
          return toPublicResponse(profile, subjects)
      }
      ```

      **Replace `listApprovedTeachers(pageable)` with `browseTeachers`**:
      ```kotlin
      fun browseTeachers(
          subjectId: UUID?,
          search: String?,
          minRating: BigDecimal?,
          pageable: Pageable
      ): Page<TeacherSummaryResponse> {
          val spec = buildBrowseSpec(subjectId, search, minRating)
          return teacherRepository.findAll(spec, pageable).map { profile ->
              val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
                  .map { it.subject.toSubjectSummary() }
              toSummaryResponse(profile, subjects)
          }
      }

      private fun buildBrowseSpec(
          subjectId: UUID?,
          search: String?,
          minRating: BigDecimal?
      ): Specification<TeacherProfile> = Specification { root, query, cb ->
          val predicates = mutableListOf<Predicate>()

          // Always APPROVED only
          predicates += cb.equal(
              root.get<TeacherApprovalStatus>("approvalStatus"),
              TeacherApprovalStatus.APPROVED
          )

          // Filter by subject via subquery on teacher_subjects
          if (subjectId != null) {
              val sub = query!!.subquery(UUID::class.java)
              val tsRoot = sub.from(TeacherSubject::class.java)
              sub.select(tsRoot.get<TeacherProfile>("teacher").get("id"))
              sub.where(cb.equal(
                  tsRoot.get<com.jana.subject.Subject>("subject").get<UUID>("id"), subjectId
              ))
              predicates += root.get<UUID>("id").`in`(sub)
          }

          // Full-text search on user.full_name
          if (!search.isNullOrBlank()) {
              val userJoin = root.join<TeacherProfile, com.jana.auth.User>("user")
              predicates += cb.like(
                  cb.lower(userJoin.get("fullName")),
                  "%${search.lowercase()}%"
              )
          }

          // Minimum rating filter
          if (minRating != null) {
              predicates += cb.greaterThanOrEqualTo(
                  root.get("averageRating"), minRating
              )
          }

          cb.and(*predicates.toTypedArray())
      }
      ```

      **Add subject management methods**:
      ```kotlin
      @Transactional
      fun addSubject(userId: UUID, subjectId: UUID): SubjectResponse {
          val profile = teacherRepository.findByUserId(userId)
              .orElseThrow { NotFoundException("Teacher profile not found") }
          val subject = subjectRepository.findById(subjectId)
              .orElseThrow { NotFoundException("Subject not found") }
          if (subject.status == SubjectStatus.INACTIVE)
              throw BadRequestException("Subject is not active")
          if (teacherSubjectRepository.existsByTeacherIdAndSubjectId(profile.id!!, subjectId))
              throw ConflictException("Teacher is already assigned to this subject")
          teacherSubjectRepository.save(TeacherSubject(teacher = profile, subject = subject))
          return subject.toResponse()
      }

      @Transactional
      fun removeSubject(userId: UUID, subjectId: UUID) {
          val profile = teacherRepository.findByUserId(userId)
              .orElseThrow { NotFoundException("Teacher profile not found") }
          if (!teacherSubjectRepository.existsByTeacherIdAndSubjectId(profile.id!!, subjectId))
              throw NotFoundException("Subject not linked to this teacher")
          teacherSubjectRepository.deleteByTeacherIdAndSubjectId(profile.id!!, subjectId)
      }

      fun getMySubjects(userId: UUID): List<SubjectResponse> {
          val profile = teacherRepository.findByUserId(userId)
              .orElseThrow { NotFoundException("Teacher profile not found") }
          return teacherSubjectRepository.findAllByTeacherId(profile.id!!)
              .map { it.subject.toResponse() }
      }
      ```

      **Update private mapping helpers**:
      ```kotlin
      private fun toSummaryResponse(
          profile: TeacherProfile,
          subjects: List<SubjectSummary>
      ) = TeacherSummaryResponse(
          id            = profile.id!!,
          userId        = profile.user.id!!,
          fullName      = profile.user.fullName,
          profileImage  = profile.profileImage,
          averageRating = profile.averageRating,
          subjects      = subjects
      )

      private fun toPublicResponse(
          profile: TeacherProfile,
          subjects: List<SubjectSummary>
      ) = TeacherPublicResponse(
          id              = profile.id!!,
          userId          = profile.user.id!!,
          fullName        = profile.user.fullName,
          bio             = profile.bio,
          profileImage    = profile.profileImage,
          qualifications  = profile.qualifications,
          experienceYears = profile.experienceYears,
          timezone        = profile.timezone,
          averageRating   = profile.averageRating,
          approvalStatus  = profile.approvalStatus,
          subjects        = subjects
      )
      ```

      **Required imports to add**: `Specification`, `Predicate` from `jakarta.persistence.criteria`,
      `com.jana.subject.SubjectRepository`, `com.jana.subject.SubjectStatus`,
      `com.jana.subject.Subject`, `com.jana.subject.SubjectDtos.toResponse`,
      `com.jana.teacher.TeacherSubjectRepository`, `BigDecimal`.

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 10. **SubjectController — public read-only endpoints**

       Public controller (no auth required for GET) under `/api/v1/subjects`.
       Admin write operations are on a separate `AdminSubjectController` (Step 11).

       File: `src/main/kotlin/com/jana/subject/SubjectController.kt`

       ```kotlin
       @RestController
       @RequestMapping("/api/v1/subjects")
       @Tag(name = "Subjects")
       class SubjectController(private val subjectService: SubjectService) {

           @Operation(summary = "List all active subjects")
           @GetMapping
           fun listActive(): ResponseEntity<List<SubjectResponse>> =
               ResponseEntity.ok(subjectService.getAllActive())

           @Operation(summary = "Get a subject by ID")
           @GetMapping("/{id}")
           fun getById(@PathVariable id: UUID): ResponseEntity<SubjectResponse> =
               ResponseEntity.ok(subjectService.getById(id))

           @Operation(summary = "List approved teachers for a subject (paginated)")
           @GetMapping("/{id}/teachers")
           fun getTeachers(
               @PathVariable id: UUID,
               @RequestParam(defaultValue = "0") page: Int,
               @RequestParam(defaultValue = "20") size: Int
           ): ResponseEntity<Page<TeacherSummaryResponse>> =
               ResponseEntity.ok(
                   subjectService.getTeachersBySubject(
                       id,
                       PageRequest.of(page, size, Sort.by("averageRating").descending())
                   )
               )
       }
       ```

       Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 11. **AdminSubjectController — admin CRUD under `/api/v1/admin/subjects`**

       Admin-only controller. All endpoints are gated by `@PreAuthorize("hasRole('ADMIN')")`
       following the pattern in `AdminUserController`. Lives in the `com.jana.admin` package.

       File: `src/main/kotlin/com/jana/admin/AdminSubjectController.kt`

       ```kotlin
       @RestController
       @RequestMapping("/api/v1/admin/subjects")
       @PreAuthorize("hasRole('ADMIN')")
       @Tag(name = "Admin")
       class AdminSubjectController(private val subjectService: SubjectService) {

           @Operation(summary = "List all subjects including INACTIVE")
           @GetMapping
           fun listAll(): ResponseEntity<List<SubjectResponse>> =
               ResponseEntity.ok(subjectService.getAll())

           @Operation(summary = "Create a new subject")
           @PostMapping
           fun create(
               @Valid @RequestBody req: CreateSubjectRequest
           ): ResponseEntity<SubjectResponse> =
               ResponseEntity.status(HttpStatus.CREATED).body(subjectService.create(req))

           @Operation(summary = "Update a subject")
           @PutMapping("/{id}")
           fun update(
               @PathVariable id: UUID,
               @Valid @RequestBody req: UpdateSubjectRequest
           ): ResponseEntity<SubjectResponse> =
               ResponseEntity.ok(subjectService.update(id, req))

           @Operation(summary = "Delete a subject (fails if teachers are assigned)")
           @DeleteMapping("/{id}")
           fun delete(@PathVariable id: UUID): ResponseEntity<Void> {
               subjectService.delete(id)
               return ResponseEntity.noContent().build()
           }
       }
       ```

       Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 12. **Update TeacherController + create TeacherAvailabilityController**

       Split teacher endpoints across two controllers, both on `/api/v1/teachers`, to keep file size
       manageable. Spring MVC handles path-variable ordering: exact `/me` matches before `/{id}`,
       so there is no route ambiguity.

       **Update `TeacherController.kt`** — changes:
       - `listTeachers` now calls `browseTeachers` and accepts `subjectId?, search?, minRating?` params.
         Default pageable: `page=0, size=20, sort=averageRating,DESC`.
       - `getPublicProfile` return type changes from `TeacherSummaryResponse` to `TeacherPublicResponse`.
       - Add three subject management endpoints: `GET /me/subjects`, `POST /me/subjects/{subjectId}` (201),
         `DELETE /me/subjects/{subjectId}` (204).

       File: `src/main/kotlin/com/jana/teacher/TeacherController.kt`

       Revised endpoints to implement (keep existing `GET /me` and `PUT /me` as-is):

       ```kotlin
       @GetMapping
       fun listTeachers(
           @RequestParam(required = false) subjectId: UUID?,
           @RequestParam(required = false) search: String?,
           @RequestParam(required = false) minRating: BigDecimal?,
           @RequestParam(defaultValue = "0") page: Int,
           @RequestParam(defaultValue = "20") size: Int
       ): ResponseEntity<Page<TeacherSummaryResponse>> =
           ResponseEntity.ok(
               teacherService.browseTeachers(
                   subjectId, search, minRating,
                   PageRequest.of(page, size, Sort.by("averageRating").descending())
               )
           )

       @GetMapping("/{id}")
       fun getPublicProfile(@PathVariable id: UUID): ResponseEntity<TeacherPublicResponse> =
           ResponseEntity.ok(teacherService.getPublicProfile(id))

       @GetMapping("/me/subjects")
       @PreAuthorize("hasRole('TEACHER')")
       fun getMySubjects(auth: Authentication): ResponseEntity<List<SubjectResponse>> =
           ResponseEntity.ok(teacherService.getMySubjects(auth.userId()))

       @PostMapping("/me/subjects/{subjectId}")
       @PreAuthorize("hasRole('TEACHER')")
       fun addSubject(
           auth: Authentication,
           @PathVariable subjectId: UUID
       ): ResponseEntity<SubjectResponse> =
           ResponseEntity.status(HttpStatus.CREATED).body(
               teacherService.addSubject(auth.userId(), subjectId)
           )

       @DeleteMapping("/me/subjects/{subjectId}")
       @PreAuthorize("hasRole('TEACHER')")
       fun removeSubject(
           auth: Authentication,
           @PathVariable subjectId: UUID
       ): ResponseEntity<Void> {
           teacherService.removeSubject(auth.userId(), subjectId)
           return ResponseEntity.noContent().build()
       }
       ```

       Also add the `SubjectResponse` import and `Sort` import to `TeacherController.kt`.

       **Create `TeacherAvailabilityController.kt`**:

       All availability endpoints under `/api/v1/teachers`. Teacher self-management endpoints
       (`/me/availability/**`, `/me/availability/exceptions/**`) require `hasRole('TEACHER')`.
       Public read endpoints (`/{id}/availability`) require no authentication.

       File: `src/main/kotlin/com/jana/teacher/TeacherAvailabilityController.kt`

       ```kotlin
       @RestController
       @RequestMapping("/api/v1/teachers")
       @Tag(name = "Teachers")
       class TeacherAvailabilityController(
           private val availabilityService: TeacherAvailabilityService
       ) {

           // ── Public ────────────────────────────────────────────────────────────────

           @Operation(summary = "Get a teacher's weekly availability (public)")
           @GetMapping("/{id}/availability")
           fun getAvailability(
               @PathVariable id: UUID
           ): ResponseEntity<List<AvailabilityResponse>> =
               ResponseEntity.ok(availabilityService.getAvailability(id))

           // ── Teacher self-management ────────────────────────────────────────────────

           @Operation(summary = "Get the authenticated teacher's availability slots")
           @GetMapping("/me/availability")
           @PreAuthorize("hasRole('TEACHER')")
           fun getMyAvailability(auth: Authentication): ResponseEntity<List<AvailabilityResponse>> {
               val profile = /* resolve profile id from userId */ ...
               return ResponseEntity.ok(availabilityService.getAvailability(resolveProfileId(auth)))
           }

           @Operation(summary = "Add a weekly availability slot")
           @PostMapping("/me/availability")
           @PreAuthorize("hasRole('TEACHER')")
           fun addAvailability(
               auth: Authentication,
               @Valid @RequestBody req: CreateAvailabilityRequest
           ): ResponseEntity<AvailabilityResponse> =
               ResponseEntity.status(HttpStatus.CREATED)
                   .body(availabilityService.addAvailability(auth.userId(), req))

           @Operation(summary = "Update an availability slot")
           @PutMapping("/me/availability/{id}")
           @PreAuthorize("hasRole('TEACHER')")
           fun updateAvailability(
               auth: Authentication,
               @PathVariable id: UUID,
               @Valid @RequestBody req: UpdateAvailabilityRequest
           ): ResponseEntity<AvailabilityResponse> =
               ResponseEntity.ok(availabilityService.updateAvailability(auth.userId(), id, req))

           @Operation(summary = "Delete an availability slot")
           @DeleteMapping("/me/availability/{id}")
           @PreAuthorize("hasRole('TEACHER')")
           fun deleteAvailability(
               auth: Authentication,
               @PathVariable id: UUID
           ): ResponseEntity<Void> {
               availabilityService.deleteAvailability(auth.userId(), id)
               return ResponseEntity.noContent().build()
           }

           // ── Availability exceptions ────────────────────────────────────────────────

           @Operation(summary = "Get the authenticated teacher's availability exceptions")
           @GetMapping("/me/availability/exceptions")
           @PreAuthorize("hasRole('TEACHER')")
           fun getExceptions(auth: Authentication): ResponseEntity<List<AvailabilityExceptionResponse>> {
               val profileId = resolveProfileId(auth)
               return ResponseEntity.ok(availabilityService.getExceptions(profileId))
           }

           @Operation(summary = "Add an availability exception date")
           @PostMapping("/me/availability/exceptions")
           @PreAuthorize("hasRole('TEACHER')")
           fun addException(
               auth: Authentication,
               @Valid @RequestBody req: CreateAvailabilityExceptionRequest
           ): ResponseEntity<AvailabilityExceptionResponse> =
               ResponseEntity.status(HttpStatus.CREATED)
                   .body(availabilityService.addException(auth.userId(), req))

           @Operation(summary = "Delete an availability exception")
           @DeleteMapping("/me/availability/exceptions/{id}")
           @PreAuthorize("hasRole('TEACHER')")
           fun deleteException(
               auth: Authentication,
               @PathVariable id: UUID
           ): ResponseEntity<Void> {
               availabilityService.deleteException(auth.userId(), id)
               return ResponseEntity.noContent().build()
           }

           // ── Private helpers ───────────────────────────────────────────────────────

           private fun Authentication.userId() = UUID.fromString(principal as String)

           /**
            * For /me/availability (GET) and /me/availability/exceptions (GET),
            * we need the profile UUID, not the user UUID.
            * Inject TeacherRepository into this controller to resolve it.
            */
           private fun resolveProfileId(auth: Authentication): UUID {
               val userId = auth.userId()
               return teacherRepository.findByUserId(userId)
                   .orElseThrow { NotFoundException("Teacher profile not found") }
                   .id!!
           }
       }
       ```

       > **Implementation note on `resolveProfileId`**: inject `TeacherRepository` into
       > `TeacherAvailabilityController` alongside `TeacherAvailabilityService`. This is the
       > simplest approach to avoid adding a `getMyProfileId(userId)` method to `TeacherService`.
       > Update the constructor accordingly:
       > ```kotlin
       > class TeacherAvailabilityController(
       >     private val availabilityService: TeacherAvailabilityService,
       >     private val teacherRepository: TeacherRepository
       > )
       > ```

       Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 13. **Update SecurityConfig — permit `GET /api/v1/teachers/**`**

       The public endpoint `GET /api/v1/teachers/{id}/availability` added in Step 12 is not covered
       by the existing two explicit permits. Merge the teacher GET permits into one wildcard pattern.

       File: `src/main/kotlin/com/jana/config/SecurityConfig.kt`

       In `securityFilterChain`, replace:
       ```kotlin
       // Teacher catalogue (read-only)
       .requestMatchers(HttpMethod.GET, "/api/v1/teachers").permitAll()
       .requestMatchers(HttpMethod.GET, "/api/v1/teachers/{id}").permitAll()
       ```
       with:
       ```kotlin
       // Teacher catalogue (read-only GET — write and /me/** are secured via @PreAuthorize)
       .requestMatchers(HttpMethod.GET, "/api/v1/teachers/**").permitAll()
       ```

       No other changes to SecurityConfig. `@EnableMethodSecurity` + `@PreAuthorize` on every
       `/me/**` and admin endpoint remain the enforcement layer for authenticated paths.

       Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 14. **Unit tests — SubjectServiceTest and TeacherAvailabilityServiceTest**

       Pure MockK unit tests following the exact pattern of `AuthServiceTest.kt`: real service
       under test, all dependencies mocked with `mockk()`, created in `@BeforeEach`. No Spring
       context required. No `@Transactional` annotation — tests are self-contained.

       Files:
       - `src/test/kotlin/com/jana/subject/SubjectServiceTest.kt`
       - `src/test/kotlin/com/jana/teacher/TeacherAvailabilityServiceTest.kt`

       ### SubjectServiceTest — required test cases

       **Test: `getAllActive_returnsOnlyActiveSubjects`**
       - Setup: `subjectRepository.findAllByStatusOrderByName(ACTIVE)` returns a list with one ACTIVE
         subject. Assert the returned list has size 1 and status = ACTIVE.

       **Test: `create_success`**
       - Setup: `existsByNameIgnoreCase("Math")` → `false`. `subjectRepository.save(any())` returns a
         saved `Subject` with an assigned ID.
       - Assert the returned response has the correct name and `status = ACTIVE`.

       **Test: `create_duplicateName_throwsConflict`**
       - Setup: `existsByNameIgnoreCase("Math")` → `true`.
       - Assert `assertThrows<ConflictException>`.

       **Test: `delete_withTeachersAssigned_throwsBadRequest`**
       - Setup: `subjectRepository.findById(id)` returns a present subject.
         `teacherSubjectRepository.countBySubjectId(id)` → `2L`.
       - Assert `assertThrows<BadRequestException>`.

       **Test: `delete_noTeachers_succeeds`**
       - Setup: subject present, `countBySubjectId` → `0L`. `subjectRepository.delete(any())` → `justRun`.
       - Assert `verify { subjectRepository.delete(any()) }` was called once.

       ### TeacherAvailabilityServiceTest — required test cases

       **Test: `addAvailability_success`**
       - Setup: `teacherRepository.findByUserId(userId)` returns a `TeacherProfile` with a known id.
         `availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(...)` → `false`.
         `availabilityRepository.save(any())` returns the entity with an assigned id.
       - Assert the returned `AvailabilityResponse` has the correct `dayOfWeek`, `startTime`, `endTime`.

       **Test: `addAvailability_duplicateSlot_throwsConflict`**
       - Setup: profile found, `existsByTeacherIdAndDayOfWeekAndStartTime(...)` → `true`.
       - Assert `assertThrows<ConflictException>`.

       **Test: `addAvailability_endTimeBeforeStartTime_throwsBadRequest`**
       - Setup: profile found, times where end <= start (e.g. start "10:00", end "09:00").
       - Assert `assertThrows<BadRequestException>` with message "End time must be after start time".

       **Test: `deleteAvailability_wrongTeacher_throwsForbidden`**
       - Setup: `availabilityRepository.findById(availabilityId)` returns a `TeacherAvailability`
         whose `teacher.user.id` is a **different** UUID than the caller's userId.
       - Assert `assertThrows<ForbiddenException>`.

       **Test: `addException_duplicateDate_throwsConflict`**
       - Setup: profile found, `exceptionRepository.existsByTeacherIdAndExceptionDate(...)` → `true`.
       - Assert `assertThrows<ConflictException>`.

       Verify: `.\gradlew.bat test --no-daemon` — all 5 SubjectServiceTest cases and 5
       TeacherAvailabilityServiceTest cases pass. Full test suite (including Auth tests) remains green.

- [ ] 15. **Update README.md — phase status**

       Mark Phase 3 (User profiles) and Phase 4 (Subjects & availability) as done. User profiles
       were delivered in the previous round; subjects + availability are delivered in this phase.

       File: `README.md`

       In the Phase Status table, update these two rows:
       ```markdown
       | Phase 3 | User profiles (student & teacher)   | ✅ Done    |
       | Phase 4 | Subjects & teacher availability     | ✅ Done    |
       ```

       Verify: visual inspection — the README renders the two rows with ✅.

---

## Commit

After all 15 steps are verified (compileKotlin and test both pass), commit with:

```
feat: implement Phase 3 — subjects, teacher-subject linking, availability management
```

---

## Cross-Cutting Notes for the Implementer

### Package structure after this phase

```
com.jana.subject/
├── Subject.kt                         (entity + SubjectStatus enum)
├── SubjectRepository.kt
├── SubjectDtos.kt                     (SubjectResponse, CreateSubjectRequest, UpdateSubjectRequest, toResponse)
├── SubjectService.kt
└── SubjectController.kt

com.jana.teacher/ (additions)
├── TeacherSubject.kt
├── TeacherSubjectRepository.kt
├── TeacherAvailability.kt
├── TeacherAvailabilityRepository.kt
├── TeacherAvailabilityException.kt
├── TeacherAvailabilityExceptionRepository.kt
├── TeacherAvailabilityService.kt
└── TeacherAvailabilityController.kt

com.jana.admin/ (additions)
└── AdminSubjectController.kt
```

### Key invariants

- Never expose JPA entities through REST responses. All public methods return DTOs.
- Teacher profile ID (`TeacherProfile.id`) ≠ User ID (`User.id`). The public `GET /teachers/{id}` uses profile ID. `AdminUserController.approveTeacher` uses user ID — do not change that endpoint.
- `SubjectSummary` is defined in `TeacherDtos.kt`. `Subject.toSubjectSummary()` extension also lives there to keep all teacher response mapping in one file.
- `SubjectDtos.toResponse()` is a separate extension on `Subject` in `SubjectDtos.kt` — used by the subject and admin controllers.
- The `Specification<TeacherProfile>` in `TeacherService.buildBrowseSpec` only applies non-null predicates to avoid unnecessary JOINs on unfiltered queries.
- `@JsonFormat(pattern = "HH:mm")` on `LocalTime` fields in `AvailabilityResponse` requires Jackson JSR-310 module — this is auto-configured by Spring Boot, no extra dependency needed.
- `@Column(columnDefinition = "TIME")` on `LocalTime` fields prevents Hibernate from mapping to `TIME WITH TIME ZONE` on some PostgreSQL dialects.
- The `deleteByTeacherIdAndSubjectId` repository method issues a DELETE. Mark the calling service method `@Transactional` so it participates in the transaction.
