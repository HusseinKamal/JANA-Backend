# Implementation Plan — Reviews Module (Phase 10)

## Spec Mismatches / Findings

| # | Finding | Decision |
|---|---------|----------|
| 1 | `TeacherPublicResponse` already has `averageRating: BigDecimal?` but lacks `reviewCount`. Add `reviewCount: Int?`. | Add the field; update `TeacherService.getPublicProfile` to populate it from `ReviewRepository`. |
| 2 | `SecurityConfig` already has `.requestMatchers(HttpMethod.GET, "/api/v1/teachers/**").permitAll()` — this wildcard already covers `GET /api/v1/teachers/{id}/reviews` and `GET /api/v1/teachers/{id}/reviews/summary`. | No SecurityConfig changes needed for GET endpoints. POST submit falls under `anyRequest().authenticated()` and is additionally guarded by `@PreAuthorize("hasRole('STUDENT')")` on the controller method. Admin delete is covered by the existing `/api/v1/admin/**` → `hasRole("ADMIN")` rule. |
| 3 | `Booking.status` has three values: `CONFIRMED`, `CANCELLED`, `ATTENDED`. LessonService's completeLesson does not mark bookings as `ATTENDED` — bookings stay `CONFIRMED` after a lesson completes. | Check student enrollment using `BookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentId, BookingStatus.CANCELLED)` — this accepts both `CONFIRMED` and `ATTENDED` bookings. |
| 4 | `teacher_id` column in the reviews table is denormalized (it is derivable from `lesson.teacher`). | This is intentional per spec for the `(teacher_id, rating)` composite index used by average-rating queries. Populate it at insert time from `lesson.teacher`. |
| 5 | `BaseEntity` auto-generates `id` via `@GeneratedValue(strategy = GenerationType.UUID)`, plus Hibernate-managed `created_at`/`updated_at`. The SQL DDL must still declare the columns (Flyway runs before Hibernate validates). | V11 migration uses `DEFAULT gen_random_uuid()` for `id` and `DEFAULT now()` for timestamps, consistent with all prior migrations. |
| 6 | `TeacherSummaryResponse` (the slim card for paginated listings) already has `averageRating`. The spec only mentions `TeacherPublicResponse` for review count. | Leave `TeacherSummaryResponse` unchanged to minimize scope. |

---

## Codebase Conventions Observed

- **Package layout**: one package per domain under `com.jana.*`; entity, repository, DTOs, service, controller all in the same package.
- **BaseEntity**: `id: UUID?`, `createdAt: Instant?`, `updatedAt: Instant?` inherited by all JPA entities.
- **Exception hierarchy**: `BadRequestException`, `NotFoundException`, `ConflictException`, `ForbiddenException` from `com.jana.common`.
- **Auth in controllers**: each controller file declares a private `fun Authentication.userId() = UUID.fromString(principal as String)`.
- **Admin controllers**: class-level `@PreAuthorize("hasRole('ADMIN')")`, under `/api/v1/admin/*`, in package `com.jana.admin`.
- **Test style**: JUnit 5 + MockK (`io.mockk:mockk:1.13.12`); `lateinit var` mocks declared at class level; `@BeforeEach setUp()` creates mocks with `mockk()` and constructs the SUT; entity mocks use `mockk<Entity>().also { every { ... } returns ... }`.
- **Build/test**: `./gradlew test` (JUnit Platform). Run tests for a single class: `./gradlew test --tests "com.jana.review.ReviewServiceTest"`.

---

## Implementation Plan

- [ ] 1. Write the Flyway migration `V11__reviews.sql`.

      Create the `reviews` table with all columns, the unique constraint, and four indexes.
      The `id` column uses `gen_random_uuid()` consistent with prior V1–V10 migrations.
      `updated_at` will be managed by application code (Hibernate `@UpdateTimestamp`) and seeded by `DEFAULT now()` in the DDL.

      File: `src/main/resources/db/migration/V11__reviews.sql`

      ```sql
      -- V11: Reviews — one review per student per completed lesson
      CREATE TABLE reviews (
          id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
          lesson_id   UUID        NOT NULL REFERENCES lessons(id),
          student_id  UUID        NOT NULL REFERENCES users(id),
          teacher_id  UUID        NOT NULL REFERENCES teacher_profiles(id),
          rating      SMALLINT    NOT NULL CHECK (rating BETWEEN 1 AND 5),
          comment     TEXT,
          created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
          updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
          CONSTRAINT uq_review_lesson_student UNIQUE (lesson_id, student_id)
      );

      CREATE INDEX idx_reviews_teacher_id     ON reviews (teacher_id);
      CREATE INDEX idx_reviews_student_id     ON reviews (student_id);
      CREATE INDEX idx_reviews_lesson_id      ON reviews (lesson_id);
      CREATE INDEX idx_reviews_teacher_rating ON reviews (teacher_id, rating);
      ```

      Verify: `./gradlew flywayInfo` or start the app — Flyway must report V11 as applied with no errors.
      (If running DB locally: `./gradlew bootRun` startup log must show "Successfully applied 1 migration" for V11.)

---

- [ ] 2. Create the `Review` JPA entity.

      Maps to the `reviews` table. Extends `BaseEntity` (provides `id`, `createdAt`, `updatedAt`).
      Three `@ManyToOne(fetch = FetchType.LAZY)` associations: `lesson`, `student` (User), `teacher` (TeacherProfile).
      `rating` is `Short` matching the `SMALLINT` column.

      File: `src/main/kotlin/com/jana/review/Review.kt`

      ```kotlin
      package com.jana.review

      import com.jana.auth.User
      import com.jana.common.BaseEntity
      import com.jana.lesson.Lesson
      import com.jana.teacher.TeacherProfile
      import jakarta.persistence.Column
      import jakarta.persistence.Entity
      import jakarta.persistence.FetchType
      import jakarta.persistence.JoinColumn
      import jakarta.persistence.ManyToOne
      import jakarta.persistence.Table

      @Entity
      @Table(name = "reviews")
      class Review(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "lesson_id", nullable = false)
          var lesson: Lesson,

          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "student_id", nullable = false)
          var student: User,

          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "teacher_id", nullable = false)
          var teacher: TeacherProfile,

          @Column(nullable = false)
          var rating: Short,

          @Column(columnDefinition = "TEXT")
          var comment: String? = null,
      ) : BaseEntity()
      ```

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 3. Create `ReviewRepository`.

      Extends `JpaRepository<Review, UUID>`.
      Includes:
      - `findAllByTeacherId(teacherProfileId, pageable)` — Spring Data derived query on `review.teacher.id`
      - `existsByStudentIdAndLessonId(studentId, lessonId)` — duplicate-review guard
      - `avgRatingByTeacher(teacherProfileId)` — JPQL AVG aggregate, returns `Double?`
      - `countByTeacherProfileId(teacherProfileId)` — JPQL COUNT, returns `Long`

      File: `src/main/kotlin/com/jana/review/ReviewRepository.kt`

      ```kotlin
      package com.jana.review

      import org.springframework.data.domain.Page
      import org.springframework.data.domain.Pageable
      import org.springframework.data.jpa.repository.JpaRepository
      import org.springframework.data.jpa.repository.Query
      import org.springframework.data.repository.query.Param
      import java.util.UUID

      interface ReviewRepository : JpaRepository<Review, UUID> {

          fun findAllByTeacherId(teacherProfileId: UUID, pageable: Pageable): Page<Review>

          fun existsByStudentIdAndLessonId(studentId: UUID, lessonId: UUID): Boolean

          @Query("SELECT AVG(r.rating) FROM Review r WHERE r.teacher.id = :teacherProfileId")
          fun avgRatingByTeacher(@Param("teacherProfileId") teacherProfileId: UUID): Double?

          @Query("SELECT COUNT(r) FROM Review r WHERE r.teacher.id = :teacherProfileId")
          fun countByTeacherProfileId(@Param("teacherProfileId") teacherProfileId: UUID): Long
      }
      ```

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 4. Create `ReviewDtos.kt` with request, response, summary DTOs and mapping extension.

      - `ReviewResponse`: public response — id, lessonId, teacherProfileId, studentId, studentFullName, studentAvatarUrl, rating, comment, createdAt.
      - `SubmitReviewRequest`: validated input — lessonId (NotNull), rating (Min=1 Max=5 Short), comment (optional String).
      - `ReviewSummaryResponse`: averageRating (Double), totalReviews (Long).
      - Extension function `Review.toResponse(): ReviewResponse`.

      File: `src/main/kotlin/com/jana/review/ReviewDtos.kt`

      ```kotlin
      package com.jana.review

      import jakarta.validation.constraints.Max
      import jakarta.validation.constraints.Min
      import jakarta.validation.constraints.NotNull
      import java.time.Instant
      import java.util.UUID

      data class ReviewResponse(
          val id: UUID,
          val lessonId: UUID,
          val teacherProfileId: UUID,
          val studentId: UUID,
          val studentFullName: String?,
          val studentAvatarUrl: String?,
          val rating: Short,
          val comment: String?,
          val createdAt: Instant?
      )

      data class SubmitReviewRequest(
          @field:NotNull val lessonId: UUID,
          @field:Min(1) @field:Max(5) val rating: Short,
          val comment: String? = null
      )

      data class ReviewSummaryResponse(
          val averageRating: Double,
          val totalReviews: Long
      )

      fun Review.toResponse() = ReviewResponse(
          id               = id!!,
          lessonId         = lesson.id!!,
          teacherProfileId = teacher.id!!,
          studentId        = student.id!!,
          studentFullName  = student.fullName,
          studentAvatarUrl = student.avatarUrl,
          rating           = rating,
          comment          = comment,
          createdAt        = createdAt
      )
      ```

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 5. Add `reviewCount: Int?` to `TeacherPublicResponse` in `TeacherDtos.kt`.

      Add `reviewCount: Int? = null` as a new field after `averageRating` in `TeacherPublicResponse`.
      Do NOT change `TeacherSummaryResponse`.

      File: `src/main/kotlin/com/jana/teacher/TeacherDtos.kt`

      Change the `TeacherPublicResponse` data class from:
      ```kotlin
      data class TeacherPublicResponse(
          ...
          val averageRating: BigDecimal?,
          val approvalStatus: TeacherApprovalStatus,
          ...
      )
      ```
      to:
      ```kotlin
      data class TeacherPublicResponse(
          ...
          val averageRating: BigDecimal?,
          val reviewCount: Int?,
          val approvalStatus: TeacherApprovalStatus,
          ...
      )
      ```

      Verify: `./gradlew compileKotlin` — compilation will FAIL until step 6 updates `toPublicResponse`; that is expected and step 6 fixes it.

---

- [ ] 6. Update `TeacherService` to inject `ReviewRepository`, add `recalculateAverageRating`, and pass `reviewCount` to `toPublicResponse`.

      Three changes in this single file:

      **a) Constructor**: add `private val reviewRepository: ReviewRepository` parameter.

      **b) Add method `recalculateAverageRating(teacherProfileId: UUID)`**:
      ```kotlin
      @Transactional
      fun recalculateAverageRating(teacherProfileId: UUID) {
          val profile = teacherRepository.findById(teacherProfileId)
              .orElseThrow { NotFoundException("Teacher not found") }
          val avg = reviewRepository.avgRatingByTeacher(teacherProfileId)
          profile.averageRating = avg?.let {
              java.math.BigDecimal(it).setScale(2, java.math.RoundingMode.HALF_UP)
          }
          teacherRepository.save(profile)
      }
      ```

      **c) Update `getPublicProfile`**: query review count and pass it to `toPublicResponse`:
      ```kotlin
      fun getPublicProfile(teacherProfileId: UUID): TeacherPublicResponse {
          val profile = teacherRepository.findById(teacherProfileId)
              .orElseThrow { NotFoundException("Teacher not found") }
          if (profile.approvalStatus != TeacherApprovalStatus.APPROVED)
              throw NotFoundException("Teacher not found")
          val subjects = teacherSubjectRepository.findAllByTeacherId(profile.id!!)
              .map { it.subject.toSubjectSummary() }
          val reviewCount = reviewRepository.countByTeacherProfileId(profile.id!!).toInt()
          return toPublicResponse(profile, subjects, reviewCount)
      }
      ```

      **d) Update the private `toPublicResponse` helper** to accept and pass through `reviewCount: Int?`:
      ```kotlin
      private fun toPublicResponse(
          profile: TeacherProfile,
          subjects: List<SubjectSummary>,
          reviewCount: Int? = null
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
          reviewCount     = reviewCount,
          approvalStatus  = profile.approvalStatus,
          subjects        = subjects
      )
      ```

      File: `src/main/kotlin/com/jana/teacher/TeacherService.kt`

      Verify: `./gradlew compileKotlin` — must compile cleanly (fixes the compile error from step 5).

---

- [ ] 7. Create `ReviewService`.

      Depends on: `ReviewRepository`, `LessonRepository`, `BookingRepository`, `UserRepository`, `TeacherService`.
      Note: TeacherService does NOT depend on ReviewService — no circular dependency.

      **Methods**:

      `getReviewsForTeacher(teacherProfileId, pageable)` — read-only, public
      `getSummaryForTeacher(teacherProfileId)` — read-only, public
      `submitReview(studentUserId, teacherProfileId, req)` — transactional; guard sequence:
        1. Load `lesson` via `lessonRepository.findById(req.lessonId)` → `NotFoundException` if absent
        2. `lesson.teacher.id != teacherProfileId` → `BadRequestException("Lesson does not belong to this teacher")`
        3. `lesson.status != LessonStatus.COMPLETED` → `BadRequestException("Can only review completed lessons")`
        4. `!bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(req.lessonId, studentUserId, BookingStatus.CANCELLED)` → `ForbiddenException("You were not enrolled in this lesson")`
        5. `reviewRepository.existsByStudentIdAndLessonId(studentUserId, req.lessonId)` → `ConflictException("You have already reviewed this lesson")`
        6. Load student via `userRepository.findById(studentUserId)` → `NotFoundException`
        7. Save `Review(lesson, student, lesson.teacher, req.rating, req.comment)`
        8. Call `teacherService.recalculateAverageRating(teacherProfileId)`
        9. Return `saved.toResponse()`

      `adminDeleteReview(reviewId)` — transactional:
        1. Load review by ID → `NotFoundException("Review not found")` if absent
        2. Capture `teacherProfileId = review.teacher.id!!`
        3. `reviewRepository.delete(review)`
        4. Call `teacherService.recalculateAverageRating(teacherProfileId)`

      File: `src/main/kotlin/com/jana/review/ReviewService.kt`

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 8. Create `ReviewController`.

      URL prefix: `/api/v1/teachers/{teacherProfileId}/reviews`

      Three endpoints:
      - `GET /api/v1/teachers/{teacherProfileId}/reviews` — public (covered by existing permitAll for GET /teachers/**), paginated, sorted by `createdAt DESC`
      - `GET /api/v1/teachers/{teacherProfileId}/reviews/summary` — public
      - `POST /api/v1/teachers/{teacherProfileId}/reviews` — requires `@PreAuthorize("hasRole('STUDENT')")`, returns `201 CREATED`

      Follow the same `private fun Authentication.userId()` extension pattern used in `TeacherController.kt`.
      Tag: `@Tag(name = "Reviews")`.

      File: `src/main/kotlin/com/jana/review/ReviewController.kt`

      ```kotlin
      package com.jana.review

      import io.swagger.v3.oas.annotations.Operation
      import io.swagger.v3.oas.annotations.tags.Tag
      import jakarta.validation.Valid
      import org.springframework.data.domain.Page
      import org.springframework.data.domain.PageRequest
      import org.springframework.data.domain.Sort
      import org.springframework.http.HttpStatus
      import org.springframework.http.ResponseEntity
      import org.springframework.security.access.prepost.PreAuthorize
      import org.springframework.security.core.Authentication
      import org.springframework.web.bind.annotation.*
      import java.util.UUID

      private fun Authentication.userId() = UUID.fromString(principal as String)

      @RestController
      @RequestMapping("/api/v1/teachers/{teacherProfileId}/reviews")
      @Tag(name = "Reviews")
      class ReviewController(private val reviewService: ReviewService) {

          @Operation(summary = "List reviews for a teacher (public)")
          @GetMapping
          fun getReviews(
              @PathVariable teacherProfileId: UUID,
              @RequestParam(defaultValue = "0") page: Int,
              @RequestParam(defaultValue = "20") size: Int
          ): ResponseEntity<Page<ReviewResponse>> =
              ResponseEntity.ok(
                  reviewService.getReviewsForTeacher(
                      teacherProfileId,
                      PageRequest.of(page, size, Sort.by("createdAt").descending())
                  )
              )

          @Operation(summary = "Get rating summary for a teacher (public)")
          @GetMapping("/summary")
          fun getSummary(
              @PathVariable teacherProfileId: UUID
          ): ResponseEntity<ReviewSummaryResponse> =
              ResponseEntity.ok(reviewService.getSummaryForTeacher(teacherProfileId))

          @Operation(summary = "Submit a review for a completed lesson (student only)")
          @PostMapping
          @PreAuthorize("hasRole('STUDENT')")
          fun submitReview(
              auth: Authentication,
              @PathVariable teacherProfileId: UUID,
              @Valid @RequestBody request: SubmitReviewRequest
          ): ResponseEntity<ReviewResponse> =
              ResponseEntity.status(HttpStatus.CREATED).body(
                  reviewService.submitReview(auth.userId(), teacherProfileId, request)
              )
      }
      ```

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 9. Create `AdminReviewController` for admin moderation (list all reviews, delete by ID).

      Class-level `@PreAuthorize("hasRole('ADMIN')")`, consistent with `AdminUserController`.
      Mounted at `/api/v1/admin/reviews`.

      Two endpoints:
      - `GET /api/v1/admin/reviews?teacherProfileId=&page=&size=` — optional filter by teacherProfileId. If `teacherProfileId` is provided use `reviewService.getReviewsForTeacher(teacherProfileId, pageable)`. If absent, use `reviewRepository.findAll(pageable).map { it.toResponse() }`. To keep all logic in the service layer, add an overloaded `getAllReviews(pageable)` method to `ReviewService` that calls `reviewRepository.findAll(pageable).map { it.toResponse() }`.
      - `DELETE /api/v1/admin/reviews/{reviewId}` — 204 No Content

      Tag: `@Tag(name = "Admin")`.

      Files:
      - `src/main/kotlin/com/jana/admin/AdminReviewController.kt`
      - `src/main/kotlin/com/jana/review/ReviewService.kt` (add `getAllReviews(pageable)`)

      Verify: `./gradlew compileKotlin` — compiles without errors.

---

- [ ] 10. Write `ReviewServiceTest` with 8 MockK unit tests.

      Follow exactly the pattern in `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt`:
      - `lateinit var` mock declarations for all dependencies
      - `@BeforeEach setUp()` creates mocks and constructs `ReviewService` by name
      - Entity mocks built with `mockk<T>().also { every { ... } returns ... }`
      - Shared UUIDs declared at class level

      **Mocks needed**: `ReviewRepository`, `LessonRepository`, `BookingRepository`, `UserRepository`, `TeacherService`

      **8 test cases**:

      | # | Test name | What it exercises |
      |---|-----------|-------------------|
      | 1 | `submitReview_success_returnsReview` | Happy path: COMPLETED lesson, enrolled student, no duplicate → review saved, `recalculateAverageRating` called |
      | 2 | `submitReview_lessonNotFound_throwsNotFoundException` | `lessonRepository.findById` returns empty → `NotFoundException` |
      | 3 | `submitReview_lessonBelongsToDifferentTeacher_throwsBadRequest` | `lesson.teacher.id != teacherProfileId` → `BadRequestException` with message "Lesson does not belong to this teacher" |
      | 4 | `submitReview_lessonNotCompleted_throwsBadRequest` | `lesson.status == SCHEDULED` → `BadRequestException` with message "Can only review completed lessons" |
      | 5 | `submitReview_studentNotEnrolled_throwsForbidden` | `bookingRepository.existsByLessonIdAndStudentIdAndStatusNot` returns false → `ForbiddenException` |
      | 6 | `submitReview_duplicateReview_throwsConflict` | `reviewRepository.existsByStudentIdAndLessonId` returns true → `ConflictException` |
      | 7 | `adminDeleteReview_success_deletesAndRecalculates` | Review found → deleted, `recalculateAverageRating` called once with correct teacherProfileId |
      | 8 | `adminDeleteReview_reviewNotFound_throwsNotFoundException` | `reviewRepository.findById` returns empty → `NotFoundException` |

      For test 1, verify with `verify(exactly = 1) { teacherService.recalculateAverageRating(teacherProfileId) }` and `verify(exactly = 1) { reviewRepository.save(any()) }`.
      For test 7, verify with `verify(exactly = 1) { reviewRepository.delete(any()) }` and `verify(exactly = 1) { teacherService.recalculateAverageRating(teacherProfileId) }`.

      File: `src/test/kotlin/com/jana/review/ReviewServiceTest.kt`

      Verify: `./gradlew test --tests "com.jana.review.ReviewServiceTest"` — all 8 tests pass.

---

- [ ] 11. Update `README.md` — add Phase 10 Reviews row to the Implementation Status table.

      In the `## Implementation Status` table, append a new row after the Phase 9 row:

      ```markdown
      | Phase 10 | Reviews (student review submission, teacher rating recalculation, admin moderation) | ✅ Done |
      ```

      File: `README.md`

      Also update the Migration History table to add:
      ```markdown
      | V11 | Reviews — one review per completed lesson per student |
      ```

      Verify: visual inspection that the table renders correctly.

---

- [ ] 12. Full build and test verification.

      Run the complete test suite to confirm no regressions:

      ```bash
      ./gradlew test
      ```

      Expected: all previously-passing tests continue to pass; 8 new `ReviewServiceTest` tests pass.
      If `TeacherAvailabilityServiceTest` or `LessonServiceTest` reference `TeacherService` constructor by position, check that the new `ReviewRepository` parameter (injected by Spring, mocked in tests) doesn't break those tests. If `TeacherService` is mocked wholesale in those tests (via `mockk<TeacherService>()`), no changes are required.

      Verify: `BUILD SUCCESSFUL` with 0 test failures.

---

## Dependency Order Summary

```
V11__reviews.sql
    └── Review.kt (entity — depends on Lesson, User, TeacherProfile)
        └── ReviewRepository.kt (depends on Review entity)
            └── ReviewDtos.kt (depends on Review entity)
                └── TeacherDtos.kt change (adds reviewCount field — breaks TeacherService compile)
                    └── TeacherService.kt change (injects ReviewRepository, fixes compile, adds recalculate)
                        └── ReviewService.kt (depends on ReviewRepository + TeacherService + LessonRepository + BookingRepository + UserRepository)
                            └── ReviewController.kt (depends on ReviewService)
                            └── AdminReviewController.kt (depends on ReviewService)
                            └── ReviewServiceTest.kt (depends on ReviewService, all mocks)
                                └── README.md update (independent, last)
```

Steps 1–4 are independent of each other (pure additions). Steps 5–6 must be done together (5 breaks compile, 6 fixes it). Steps 7–11 all depend on step 6.
