# Implementation Plan: teacher code (e.g. `7K3Q`)

Build/test: `.\gradlew.bat test --no-daemon` (Windows). Acceptable failures: Docker-dependent `AuthIntegrationTest`; `BookingConcurrencyTest` is @Disabled. Compile only: `.\gradlew.bat compileKotlin compileTestKotlin --no-daemon`.

## Findings (from code read)
- Latest migration is `V36__*.sql` (seeds demo teacher). New migration is `V37__teacher_code.sql` (v37.md: NOT_APPLIED). Flyway files in `src/main/resources/db/migration`. `ddl-auto: validate`, so the entity column must match the SQL.
- `TeacherProfile(...)` is constructed in main code at exactly 4 places: `AuthService.kt` ~L95 (register), ~L341 (findOrCreateOAuthUser), `TeacherService.kt` ~L39 (getMyProfile orElseGet) and ~L52 (updateMyProfile orElseGet). No test constructs it directly. Seed: only V36 SQL (id `22222222-2222-2222-2222-222222222222`).
- `TeacherRepository` (`teacher/TeacherRepository.kt`) extends JpaRepository + JpaSpecificationExecutor.
- `NotFoundException(message)` in `common/` gives 404. Controllers taking `UUID` currently return 400 on a bad value (type mismatch); switching to `String` + resolver gives 404 as required.
- Route conflicts: literal routes under `/api/v1/teachers` are `/me`, `/me/...` only. Spring prefers literals over `/{id}`. Codes are 4 chars, `me` is 2, so no collision. SecurityConfig permits `GET /api/v1/teachers/**`, `/branding/**`, `/subscription-plans/**`, `/lessons`; no security change needed.
- Existing tests that construct changed services: `AuthServiceTest.kt` (L83 builds AuthService; register tests use `RegisterRequest(teacherId = teacherProfileId)` at L146/L185 and mock `teacherRepository.findById`), `ReviewServiceTest`, `SubscriptionServiceTest`, `TeacherAvailabilityService*Test`, `BookingConcurrencyTest` (disabled, still must compile).

## Decisions
- D1. Resolve in the web layer for path and query params (controller injects `TeacherIdResolver`, passes the UUID to the unchanged service). Reason: service signatures and their tests stay stable. Exception: Register/Google request DTOs are resolved inside `AuthService`.
- D2. `TeacherProfile.teacherCode: String` is a required constructor param with no default, so the compiler finds every creation site. Generator is a Spring `@Component`, called at each of the 4 sites.
- D3. UUID detection is strict: match regex `^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$` (not lenient `UUID.fromString`, which accepts malformed strings). Anything else is treated as a code. Blank or unknown gives `NotFoundException("Teacher not found")`.
- D4. Migration backfill in a PL/pgSQL `DO` block (no extension needed), using `random()` over the alphabet with a uniqueness loop.
- D5. Admin endpoints stay UUID-only.

## Items

- [ ] 1. Migration `V37__teacher_code.sql`.
      `ALTER TABLE teacher_profiles ADD COLUMN teacher_code VARCHAR(8);` then a `DO $$` block: alphabet `'ABCDEFGHJKMNPQRSTUVWXYZ23456789'`; for each row with null code, loop: build 4 chars via `substr(alphabet, 1 + floor(random()*length(alphabet))::int, 1)`, exit when no row has that code, update the row. Then `ALTER COLUMN teacher_code SET NOT NULL` and `ADD CONSTRAINT uq_teacher_profiles_teacher_code UNIQUE (teacher_code)`. Do not touch id or any FK.
      Files: `src/main/resources/db/migration/V37__teacher_code.sql`
      Verify: if local Postgres is available, run the app with the dev profile (README "Local") and `SELECT id, teacher_code FROM teacher_profiles WHERE id='22222222-2222-2222-2222-222222222222';` to report the demo code; otherwise state it could not be run (Docker integration test fails by design) and report the code is generated at first migration. Also run item 2's compile.

- [ ] 2. Entity + repository + generator + resolver.
      a) `TeacherProfile.kt`: add `@Column(name = "teacher_code", nullable = false, unique = true, length = 8) var teacherCode: String` as a constructor param (place after `userId`, before `bio`; callers use named args).
      b) `TeacherRepository.kt`: add `fun findByTeacherCode(teacherCode: String): Optional<TeacherProfile>` and `fun existsByTeacherCode(teacherCode: String): Boolean`.
      c) New `teacher/TeacherCodeGenerator.kt` (`@Component`, ctor `(teacherRepository: TeacherRepository, random: java.util.Random = SecureRandom())`, annotate a secondary/primary ctor so Spring uses the SecureRandom default). `fun generate(): String`: 4 chars from alphabet `ABCDEFGHJKMNPQRSTUVWXYZ23456789`, retry while `existsByTeacherCode`, max 50 attempts then throw `IllegalStateException`. Expose `const val ALPHABET`, `CODE_LENGTH` in a companion.
      d) New `teacher/TeacherIdResolver.kt` (`@Component`, ctor `(teacherRepository)`). `fun resolve(raw: String): UUID` per D3: strict UUID regex -> `UUID.fromString(raw.trim())` (no DB hit); else `findByTeacherCode(raw.trim().uppercase())` -> `.id!!`; else `throw NotFoundException("Teacher not found")`.
      e) Add a `normalizeCode` helper (trim + uppercase) used by both generator-adjacent code and the resolver; one place only.
      Files: the four above plus the two new files.
      Verify: `.\gradlew.bat compileKotlin --no-daemon` will fail at the 4 creation sites; that is expected until item 3. Do items 2 and 3 before verifying.

- [ ] 3. Give every created teacher a code. Inject `TeacherCodeGenerator` and pass `teacherCode = teacherCodeGenerator.generate()` at:
      `auth/AuthService.kt` (register ~L95, findOrCreateOAuthUser ~L341; add ctor param), `teacher/TeacherService.kt` (~L39, ~L52; add ctor param). Update test ctor calls: `AuthServiceTest.kt` L83 (add `mockk<TeacherCodeGenerator>()` or relaxed stub returning "ABCD"), `TeacherService` is not built in any test.
      Re-grep `src/main/kotlin` and `src/test/kotlin` for `TeacherProfile(` to confirm no other creator.
      Files: `AuthService.kt`, `TeacherService.kt`, `AuthServiceTest.kt`
      Verify: `.\gradlew.bat compileKotlin compileTestKotlin --no-daemon` succeeds.

- [ ] 4. Auth inputs accept code or UUID (login untouched).
      `auth/AuthDtos.kt`: `RegisterRequest.teacherId: String? = null`, `GoogleLoginRequest.teacherId: String? = null` (same names). `AuthService`: inject `TeacherIdResolver`; in register (~L61) and findOrCreateOAuthUser (param `teacherId: String?`, ~L277) do `val id = resolver.resolve(raw)` then `teacherRepository.findById(id)`; keep the NotFound/not-approved logic; update the call at ~L147. Do NOT modify `login`/`LoginRequest`. Add a resolver ctor arg to `AuthServiceTest` setup.
      Files: `auth/AuthDtos.kt`, `auth/AuthService.kt`, `AuthServiceTest.kt`
      Verify: `.\gradlew.bat test --no-daemon --tests "com.jana.auth.AuthServiceTest"` passes after updating the two teacherId tests (L146, L185) to pass `teacherProfileId.toString()` and mock `resolver.resolve(...)`.

- [ ] 5. Convert controllers (String + resolver; names/paths identical). Inject `TeacherIdResolver` in each, call `resolver.resolve(x)` first:
      - `enrollment/EnrollmentDtos.kt` `EnrollRequest.teacherId: String` with `@field:NotBlank` (was `@NotNull`); `enrollment/EnrollmentController.kt` POST (L39) and `DELETE /api/v1/enrollment/{teacherId}` (L44-50).
      - `branding/BrandingController.kt` `GET /api/v1/branding/{teacherId}` only (admin branding routes stay UUID).
      - `teacher/TeacherController.kt` `GET /api/v1/teachers/{id}` (L73).
      - `teacher/TeacherAvailabilityController.kt` `GET /{id}/availability` (L34-39) only; `/me/...` routes untouched.
      - `review/ReviewController.kt` class-level `{teacherProfileId}`: `GET` list, `GET /summary`, and student `POST` submitReview (all three; the variable name stays).
      - `course/CourseController.kt` `GET /api/v1/teachers/{teacherId}/courses` (L97) and `/courses/{id}` (L108) (resolve `teacherId` only; `{id}` is the course UUID).
      - `exam/ExamController.kt` `GET /api/v1/teachers/{teacherId}/exams` (L130).
      - `lesson/LessonController.kt` query param `teacherId: String?` on `GET /api/v1/lessons` (L43); resolve with `?.let(resolver::resolve)`.
      - `subscription/SubscriptionController.kt` query param `teacherId: String?` on `GET /api/v1/subscription-plans` (L28).
      Re-grep `src/main/kotlin` for `@PathVariable .*[tT]eacher|@RequestParam .*[tT]eacher|teacherId` in request DTOs (e.g. messaging/parent/booking controllers) to catch any other student-facing teacher input; convert any found and list it.
      NOT converted (stay UUID, admin or teacher-self): `admin/AdminPayoutController` (`/teacher/{teacherProfileId}/earnings|lessons`), `admin/AdminReviewController` `teacherProfileId`, `BrandingController` admin GET/PUT `/api/v1/admin/teachers/{teacherId}/branding`, `PayoutService` admin request `teacherProfileId`, subscription admin create-plan `req.teacherId`, all `/api/v1/teachers/me/**`.
      Verify: `.\gradlew.bat compileKotlin compileTestKotlin --no-daemon` succeeds.

- [ ] 6. Response `teacherCode` (additive only).
      `teacher/TeacherDtos.kt`: add `val teacherCode: String` to `TeacherProfileResponse`, `TeacherSummaryResponse`, `TeacherPublicResponse`; populate in the builders in `TeacherService.kt` (~L181, L201, L214) from `profile.teacherCode`. `enrollment/EnrollmentDtos.kt`: `EnrolledTeacherDto.teacherCode`, set in `toEnrolledTeacherDto` from `teacher.teacherCode`. `branding/BrandingDtos.kt`: `BrandingDto.teacherCode`, set in `TeacherBranding.toDto()` from `teacher.teacherCode` (entity has `teacher`; if lazy loading is a concern under no-session, confirm callers are `@Transactional`/same as `BrandingServiceImpl`, which already reads `teacher` in upsert). Remove or rename nothing.
      Verify: `.\gradlew.bat compileKotlin compileTestKotlin --no-daemon`.

- [ ] 7. OpenAPI + docs. Add `@Parameter(description = "Teacher UUID or 4-character teacher code")` (import `io.swagger.v3.oas.annotations.Parameter`) on every converted param from item 5; for body fields use `@Schema(description = ...)` on `RegisterRequest/GoogleLoginRequest/EnrollRequest.teacherId`. README.md: add short "Teacher codes" section (near "Database Migrations"): format, alphabet, accepted wherever teacherId is accepted, `teacherCode` response field, login unchanged, admin endpoints UUID-only. No API_REFERENCE.md exists; skip.
      Files: the item 5 controllers, the three request DTOs, `README.md`
      Verify: `.\gradlew.bat compileKotlin --no-daemon`.

- [ ] 8. Unit tests (MockK, style of `AuthServiceTest.kt`).
      - `teacher/TeacherIdResolverTest.kt`: UUID string passes through with no repository call (`verify(exactly = 0)`); `"7K3Q"` -> id; lowercase/padded `" 7k3q "` normalized; unknown code -> `NotFoundException`; blank -> NotFound; lenient malformed UUID like `"1-1-1-1-1"` -> NotFound.
      - `teacher/TeacherCodeGeneratorTest.kt`: length 4; 500 generated codes only use the allowed alphabet (no 0,O,1,I,L); retries on collision (`existsByTeacherCode` returns true, true, false -> 3 calls, returns the third); exhaustion throws.
      - `AuthServiceTest.kt`: register with a code links the right teacher (resolver mocked to the teacher UUID, enrollment saved for that teacher); register with a UUID string still works; new teacher (role TEACHER) saved profile has `teacherCode` from the generator (capture the `save` arg); unknown code -> NotFound.
      Fix any other test broken by type/ctor changes (`ReviewServiceTest`, `SubscriptionServiceTest`, `BookingConcurrencyTest` compile).
      Verify: `.\gradlew.bat test --no-daemon` — all pass except the known Docker `AuthIntegrationTest`.

- [ ] 9. Final check and commit. Run the full `.\gradlew.bat test --no-daemon`, then `git add` the specific changed/new files (include `.agents/tasks/teacher-code/*` only if the repo already tracks `.agents/tasks`) and commit locally, e.g. `feat: add short teacher code accepted wherever teacherId is used`. Do not push. In the final report list: converted endpoints/DTOs (item 5/6), NOT converted list, and the demo teacher code (from item 1; if not verifiable without Postgres, say so).
