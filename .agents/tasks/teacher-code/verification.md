# Verification: teacher code

## Commands
- `.\gradlew.bat clean test --no-daemon`: 178 tests completed, 1 failed, 2 skipped.
  - Failed: `AuthIntegrationTest` (initializationError, Testcontainers cannot reach Docker). Pre-existing and accepted.
  - Skipped: `BookingConcurrencyTest` (@Disabled, still compiles) and one other pre-existing skip.
  - All other tests pass, including new `TeacherIdResolverTest` (6), `TeacherCodeGeneratorTest` (3) and 3 new `AuthServiceTest` cases (code links right teacher, unknown code -> NotFound, new teacher gets generated code). Existing UUID register tests updated to pass the UUID string and still pass.
- Not run: the V37 migration and Spring context against Postgres (no Docker/Postgres here). Migration SQL is reviewed only. The demo teacher `22222222-2222-2222-2222-222222222222` gets a random code at first migration; it cannot be known until V37 runs. Query: `SELECT teacher_code FROM teacher_profiles WHERE id='22222222-2222-2222-2222-222222222222';`

## Converted (UUID or code via `TeacherIdResolver`, 404 "Teacher not found" if unknown)
- Body: `RegisterRequest.teacherId`, `GoogleLoginRequest.teacherId` (resolved in `AuthService`), `EnrollRequest.teacherId` (`@NotBlank`).
- `DELETE /api/v1/enrollment/{teacherId}`
- `GET /api/v1/branding/{teacherId}`
- `GET /api/v1/teachers/{id}`, `/{id}/availability`
- `GET|POST /api/v1/teachers/{teacherProfileId}/reviews`, `GET .../reviews/summary`
- `GET /api/v1/teachers/{teacherId}/courses`, `/courses/{id}`
- `GET /api/v1/teachers/{teacherId}/exams`
- Query `teacherId` on `GET /api/v1/lessons`, `GET /api/v1/subscription-plans` (blank still treated as absent).
- `/teachers/me/**` literal routes unchanged.

## Left UUID-only
Admin: `AdminPayoutController` `/teacher/{teacherProfileId}/earnings|lessons`, `AdminReviewController` `teacherProfileId`, `/api/v1/admin/teachers/{teacherId}/branding` GET/PUT, `AdminUserController` `/teachers/{id}/approve`, subscription admin create-plan `teacherId`. Other `teacherId` fields in DTOs are responses only.

## Additive response field `teacherCode`
`TeacherPublicResponse`, `TeacherSummaryResponse` (also built in `SubjectService`), `TeacherProfileResponse`, `EnrolledTeacherDto`, `BrandingDto`.

## Other
- `TeacherProfile( ` creation sites all use `TeacherCodeGenerator`: `AuthService.register`, `findOrCreateOAuthUser`, `TeacherService.getMyProfile`/`updateMyProfile`. Migration V37 (v37.md: NOT_APPLIED).
- `BrandingServiceImpl.getByTeacherId` got `@Transactional(readOnly = true)` so `BrandingDto` can read the lazy `teacher.teacherCode`.
- README "Teacher Codes" section added; no API_REFERENCE.md exists. Not committed (per instruction).
