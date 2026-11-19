# Reviews Module — Verification Record

## Commands Run

### 1. Compile Kotlin
```
cd d:\AndroidApps\JANA\jana-backend
.\gradlew.bat compileKotlin --no-daemon
```
**Result:** BUILD SUCCESSFUL in 1m 30s

---

### 2. Full Test Suite
```
.\gradlew.bat test --no-daemon
```
**Result:** BUILD FAILED (pre-existing unrelated failure)

| Metric | Count |
|---|---|
| Tests completed | 126 |
| Tests passed | 125 |
| Tests failed | 1 (AuthIntegrationTest — Docker/Testcontainers unavailable) |
| Tests skipped | 2 (BookingConcurrencyTest @Disabled) |

The `AuthIntegrationTest > initializationError` failure is a pre-existing Docker infrastructure issue:
```
org.testcontainers.containers.ContainerFetchException
  Caused by: java.lang.IllegalStateException (DockerClientProviderStrategy)
```
This test requires a running Docker daemon and was failing before this module was added.

---

### 3. ReviewServiceTest Only
```
.\gradlew.bat test --tests "com.jana.review.ReviewServiceTest" --no-daemon
```
**Result:** BUILD SUCCESSFUL

| Test | Status |
|---|---|
| submitReview_success_returnsReview | PASS |
| submitReview_lessonNotFound_throwsNotFoundException | PASS |
| submitReview_lessonBelongsToDifferentTeacher_throwsBadRequest | PASS |
| submitReview_lessonNotCompleted_throwsBadRequest | PASS |
| submitReview_selfReview_throwsForbidden | PASS |
| submitReview_studentNotEnrolled_throwsForbidden | PASS |
| submitReview_duplicateReview_throwsConflict | PASS |
| adminDeleteReview_success_deletesAndRecalculates | PASS |
| adminDeleteReview_reviewNotFound_throwsNotFoundException | PASS |

---

## Iteration 2 — Review Findings Fixed

### Finding 1 — Zero-reviews stores null not 0.00
**Fix:** `TeacherService.recalculateAverageRating` now uses `?: BigDecimal.ZERO.setScale(2)` so the stored
`averageRating` is always `0.00` when no reviews remain, never null.

### Finding 2 — ON DELETE CASCADE bypasses recalculateAverageRating
**Fix:** Created `V12__fix_reviews_fk_cascade.sql` which drops and re-adds the FK constraints on
`reviews.lesson_id` and `reviews.student_id` **without** `ON DELETE CASCADE`. The teacher cascade
(harmless) is left intact. Deleting a lesson or user now surfaces a FK violation at the application
layer rather than silently deleting reviews and leaving a stale `averageRating`.

### Finding 3 — Missing explicit self-review block
**Fix:** Added an explicit guard in `ReviewService.submitReview` using the read-only mirror column
`lesson.teacher.userId` (avoids an extra User JOIN): if it equals `studentUserId`, throws
`ForbiddenException("Cannot review your own lesson")`.
A corresponding `submitReview_selfReview_throwsForbidden` test was added, bringing the total
ReviewServiceTest count to 9 (suite total: 125 passing + 1 pre-existing Docker failure + 2 skipped).

---

## Files Created / Modified

| File | Action |
|---|---|
| `src/main/resources/db/migration/V11__reviews.sql` | Created (iteration 1) |
| `src/main/resources/db/migration/V12__fix_reviews_fk_cascade.sql` | Created (iteration 2) |
| `src/main/kotlin/com/jana/review/Review.kt` | Created |
| `src/main/kotlin/com/jana/review/ReviewRepository.kt` | Created |
| `src/main/kotlin/com/jana/review/ReviewDtos.kt` | Created |
| `src/main/kotlin/com/jana/review/ReviewService.kt` | Created / updated (self-review guard added) |
| `src/main/kotlin/com/jana/review/ReviewController.kt` | Created |
| `src/main/kotlin/com/jana/admin/AdminReviewController.kt` | Created |
| `src/main/kotlin/com/jana/teacher/TeacherDtos.kt` | Modified — added `reviewCount: Int?` |
| `src/main/kotlin/com/jana/teacher/TeacherService.kt` | Modified — `recalculateAverageRating` now stores 0.00 not null |
| `src/test/kotlin/com/jana/review/ReviewServiceTest.kt` | Updated — 9 tests (added selfReview test, userId mock) |
| `README.md` | Modified — Phase 10 and V11 rows added |
