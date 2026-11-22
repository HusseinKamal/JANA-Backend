# Phase 9 — Production Readiness: Implementation Plan

> Written by the planning step. The coding agent follows this list top-to-bottom; each item leaves
> the codebase in a compilable state before the next one begins.

---

## Exploration Findings (ground truth for the coder)

### Codebase root
`d:/AndroidApps/JANA/jana-backend`

### Build & test commands (Windows)
```
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

### V10 index cross-check (all 7 candidates are truly new)

| Candidate index | Verdict | Reason |
|---|---|---|
| `idx_lessons_status_start ON lessons (status, start_at) WHERE status = 'SCHEDULED'` | **NEW** | V4 has `idx_lessons_status (status)` and `idx_lessons_start_at (start_at)` as separate single-column indexes; no composite or partial index exists |
| `idx_bookings_student_status ON bookings (student_id, status)` | **NEW** | V4 has `idx_bookings_student_id (student_id)` only; no composite with `status` |
| `idx_refresh_tokens_active ON refresh_tokens (token_hash) WHERE revoked = FALSE` | **NEW** | V1's `UNIQUE` constraint on `token_hash` creates an implicit full-table index; the partial index covering only active rows is a distinct object and coexists without conflict |
| `idx_student_subs_active ON student_subscriptions (student_id, end_at) WHERE status = 'ACTIVE'` | **NEW** | V6 has `idx_student_subs_student (student_id)` and `idx_student_subs_status (status, end_at)`; V7 has `uq_active_student_plan (student_id, plan_id) WHERE status='ACTIVE'`. None match `(student_id, end_at) WHERE status='ACTIVE'` |
| `idx_teacher_profiles_approved_rating ON teacher_profiles (average_rating DESC) WHERE approval_status = 'APPROVED'` | **NEW** | V2 has `idx_teacher_profiles_user_id` only |
| `idx_ai_messages_role_created ON ai_messages (conversation_id, role, created_at)` | **NEW** | V8 has `idx_ai_messages_student_date (conversation_id, created_at)`; adding `role` as the second column makes it a distinct index |
| `idx_notifications_user_type_action ON notifications (user_id, type, action_value, created_at)` | **NEW** | V9 has `idx_notifications_user_id` and `idx_notifications_unread (user_id, is_read) WHERE is_read=FALSE`. Neither matches this composite. |
| `idx_notifications_unread` (spec mentions as already existing) | **SKIP** | Confirmed in V9: `CREATE INDEX idx_notifications_unread ON notifications(user_id, is_read) WHERE is_read = FALSE` |

### Real class / method / package names for fixes

**Fix A**
- File: `src/main/kotlin/com/jana/teacher/TeacherAvailabilityService.kt`
- Method: `updateAvailability(userId: UUID, availabilityId: UUID, req: UpdateAvailabilityRequest): AvailabilityResponse`
- Local vars: entity is `av`, request is `req`
- Repository method `existsByTeacherIdAndDayOfWeekAndStartTime(teacherId: UUID, dayOfWeek: Int, startTime: LocalTime): Boolean` **already exists** in `TeacherAvailabilityRepository` — no repository change needed
- Teacher ID accessed via `av.teacher.id!!` (lazy proxy is live inside the same `@Transactional`)
- Guard must run BEFORE the mutation block (`req.dayOfWeek?.let { av.dayOfWeek = it }`)

**Fix B**
- File: `src/main/kotlin/com/jana/lesson/LessonService.kt`
- Method: `cancelLesson(userId: UUID, lessonId: UUID): LessonResponse`
- The real code **already calls `findAllByLessonIdAndStatus` twice**: once to build `affectedStudentIds` (line ~1), once to build `confirmed` (line ~6). Both call `bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)`.
- The code **already uses `saveAll(confirmed)`** — Rule 6 is already satisfied.
- The fix merges the two calls into one: query once → `.also { booking -> ... }.map { it.student.id!! }` for student IDs → then cancel and `saveAll`.
- `LessonServiceTest.cancelLesson_cascadesToBookings` stubs `findAllByLessonIdAndStatus` to return a list (any number of calls). After fix it is called once instead of twice; the stub remains valid and no test change is needed for LessonServiceTest.

**Fix C**
- File 1 (new method): `src/main/kotlin/com/jana/notification/NotificationRepository.kt`
  - `Notification` entity has `user: User` (ManyToOne, `user_id` FK) and `actionValue: String?` mapped to `action_value`
  - `createdAt: Instant?` inherited from `BaseEntity` (`created_at` column, `@CreationTimestamp`)
  - Spring Data derived-query: `existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(userId: UUID, type: String, actionValue: String, cutoff: Instant): Boolean`
  - `userId` resolves to `user.id` path (same pattern as the existing `countByUserIdAndIsReadFalse` method — confirmed working)
- File 2 (new constructor param + dedup): `src/main/kotlin/com/jana/notification/NotificationScheduler.kt`
  - Add `notificationRepository: NotificationRepository` as a constructor parameter (Spring injects it via `@Component`)
  - In `sendLessonStartingReminders`, inside the student `for` loop, before the `try { notificationService.createInternal(... type="LESSON_STARTING_SOON" ...) }` block, add:
    ```kotlin
    val cutoff = Instant.now().minus(60, ChronoUnit.MINUTES)
    if (notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
            studentId, "LESSON_STARTING_SOON", lessonId.toString(), cutoff
        )) continue
    ```
  - Add `@Transactional(readOnly = true)` annotation from `org.springframework.transaction.annotation.Transactional` to `sendLessonStartingReminders`
  - The teacher notification (outside the student loop) does NOT get a dedup check per spec — `continue` only applies inside the for-loop

**LoginRateLimiter wiring**
- Create: `src/main/kotlin/com/jana/config/LoginRateLimiter.kt`, package `com.jana.config`
- `ApiException` constructor signature (from `Exceptions.kt`): `ApiException(val status: HttpStatus, override val message: String, val code: String = status.name)` — the spec code matches exactly
- `GlobalExceptionHandler` handles `ApiException` already — 429 responses work automatically; no handler change needed
- Testability approach: add `internal var clock: () -> Long = { System.currentTimeMillis() }` as a mutable field on the companion object or on the instance. Using an instance field avoids any Spring wiring complication (Spring constructs `@Component` beans with the default lambda). Tests set `rateLimiter.clock = { fakeTimeMs }` before calling the method.
- Change `System.currentTimeMillis()` usages in the `Window` data class and `windows.compute` to use `clock()` instead

**Modified AuthService.login**
- File: `src/main/kotlin/com/jana/auth/AuthService.kt`
- Change signature: `fun login(request: LoginRequest, clientIp: String): AuthResponse`
- Add `private val loginRateLimiter: LoginRateLimiter` to the constructor
- Call `loginRateLimiter.recordFailedAttempt(clientIp)` on every failed login path (`UnauthorizedException`) and `loginRateLimiter.reset(clientIp)` just before `return issueTokens(...)` on success
- `AuthService` is `@Service` not `@EnableConfigurationProperties`-only — Spring autowires `LoginRateLimiter` by type

**Modified AuthController.login**
- File: `src/main/kotlin/com/jana/auth/AuthController.kt`
- Import `jakarta.servlet.http.HttpServletRequest`
- Change parameter name from `request` to `body` for `LoginRequest` to avoid shadowing the new `HttpServletRequest request` param
- Extract `clientIp` as shown in spec

### Breaking changes requiring existing test updates

| Test file | Broken by | Required fix |
|---|---|---|
| `src/test/kotlin/com/jana/auth/AuthServiceTest.kt` | `AuthService.login` gains second `clientIp: String` param and `loginRateLimiter` constructor param | 1. Add `loginRateLimiter = mockk()` to setUp; 2. Add `loginRateLimiter` to `AuthService(...)` constructor call; 3. Update `every { loginRateLimiter.reset(any()) }` stub for success path; 4. Add `every { loginRateLimiter.recordFailedAttempt(any()) }` stub for failure-path tests; 5. Change `authService.login(request)` → `authService.login(request, "127.0.0.1")` in 3 tests |
| `src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt` | `NotificationScheduler` gains `notificationRepository: NotificationRepository` constructor param | 1. Add `notificationRepository = mockk()` to setUp; 2. Add `every { notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(any(), any(), any(), any()) } returns false` stub (returns false → notifications pass through); 3. Add `notificationRepository` to `NotificationScheduler(...)` constructor call in setUp |

### Other findings
- **Actuator dependency**: `spring-boot-starter-actuator` already in `build.gradle.kts` — no change needed
- **SecurityConfig**: `/actuator/health` already has `.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()` — no change needed
- **Dockerfile build stage jar path**: `COPY --from=build /app/build/libs/*.jar app.jar` already correct
- **`.env.example`**: `DB_NAME=jana` already present; `REDIS_PASSWORD=` is **missing** and must be added
- **README.md current state**: Phase 9 is listed as "Notifications & FCM push" — the whole file needs rewriting per spec
- **BookingConcurrencyTest**: Body is complete (two tests, capacity=1 and capacity=3). @Disabled wording needs updating; CI comment needs adding
- **application.yml base**: `ddl-auto: validate` is already the base default; prod/dev overlays setting it again are harmless but explicit

### Spec deviations required by real code

1. **Fix A**: The spec pseudocode uses `teacher.id!!` as the teacher ID; in the real code the entity is `av.teacher.id!!` (the loaded `TeacherAvailability` has a lazy `teacher: TeacherProfile`). This is equivalent and correct.

2. **Fix B**: The spec says "Query once … use `saveAll()` for the cascade." The real code already uses `saveAll()`. The only real change is merging the two `findAllByLessonIdAndStatus` calls into one to eliminate the duplicate DB round-trip.

3. **Fix C clock import**: The dedup check uses `ChronoUnit.MINUTES` — add `import java.time.temporal.ChronoUnit` to `NotificationScheduler.kt` if not already present (it currently imports `ChronoUnit` via the existing subscription expiry code, so no new import is needed).

4. **LoginRateLimiter `Window` and `clock`**: The spec's pseudocode passes `System.currentTimeMillis()` directly into `Window`. To make window expiry testable, `clock()` replaces the direct call in both the `Window` construction (`startMs = clock()`) and the expiry comparison (`clock() - existing.startMs > WINDOW_MS`). The `Window` data class must reference `clock()` through the outer class — keep `Window` as a private inner class (not inside `companion object`) so it can access the instance field, or pass `clock()` result as a parameter at creation time (simpler).

5. **`@Transactional(readOnly = true)` on `sendLessonStartingReminders`**: The spec requires this annotation. The dedup check query runs within the method; each `notificationService.createInternal` call uses `REQUIRES_NEW` internally — the `readOnly = true` outer transaction does not block the inner `REQUIRES_NEW` transaction from writing. This is correct.

---

## Implementation Plan

- [ ] 1. **Create V10__performance_indexes.sql**
      Write the migration file with all 7 new indexes. Add a SQL comment above each one stating which existing V1-V9 index was checked and why the new index is non-duplicate. Include a `-- idx_notifications_unread already exists in V9: skipped` comment at the top to document the skipped candidate.
      Files: `src/main/resources/db/migration/V10__performance_indexes.sql`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` (Flyway validates on startup; compilation confirms the file is on classpath — actual migration runs at app start, not during the Gradle test task)

- [ ] 2. **Fix A — TeacherAvailabilityService.updateAvailability duplicate-slot guard**
      In `updateAvailability`, insert the duplicate-slot guard block after the ownership check and BEFORE the mutation block (`req.dayOfWeek?.let { av.dayOfWeek = it }`). Use variables `newDay` and `newStartTime` computed from `req` falling back to `av`'s current values. Call `availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(av.teacher.id!!, newDay, newStartTime)` — this repository method already exists, no new method needed.
      Files: `src/main/kotlin/com/jana/teacher/TeacherAvailabilityService.kt`
      Verify: `.\gradlew.bat test --tests "com.jana.teacher.TeacherAvailabilityServiceTest" --no-daemon` — existing 5 tests pass

- [ ] 3. **Fix B — LessonService.cancelLesson single-query dedup**
      In `cancelLesson`, replace the two separate `findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)` calls with one. Assign the result to `val confirmedBookings`. Derive `affectedStudentIds` from that same list via `.map { it.student.id!! }`. Then iterate over `confirmedBookings` to set `status = CANCELLED` and `cancelledAt`. Call `bookingRepository.saveAll(confirmedBookings)`. The `eventPublisher.publishEvent(LessonCancelledEvent(...))` and the Zoom deletion block remain unchanged.
      Files: `src/main/kotlin/com/jana/lesson/LessonService.kt`
      Verify: `.\gradlew.bat test --tests "com.jana.lesson.LessonServiceTest" --no-daemon` — existing 9 tests pass

- [ ] 4. **Fix C (part 1) — Add dedup query to NotificationRepository**
      Add the derived-query method to the interface:
      ```kotlin
      fun existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
          userId: UUID,
          type: String,
          actionValue: String,
          cutoff: Instant
      ): Boolean
      ```
      Import `java.time.Instant` (likely already present via other imports; verify).
      Files: `src/main/kotlin/com/jana/notification/NotificationRepository.kt`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` — no errors

- [ ] 5. **Fix C (part 2) — Inject NotificationRepository into NotificationScheduler and add dedup check**
      Add `private val notificationRepository: NotificationRepository` as the 5th constructor parameter. Add `@Transactional(readOnly = true)` on `sendLessonStartingReminders` (import `org.springframework.transaction.annotation.Transactional` — currently absent from this file). Inside the student `for` loop, before the `try { notificationService.createInternal(... LESSON_STARTING_SOON ...) }` block, insert:
      ```kotlin
      val cutoff = Instant.now().minus(60, ChronoUnit.MINUTES)
      if (notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
              studentId, "LESSON_STARTING_SOON", lessonId.toString(), cutoff
          )) continue
      ```
      `ChronoUnit` is already imported. The teacher notification block (outside the loop) is unchanged.
      Files: `src/main/kotlin/com/jana/notification/NotificationScheduler.kt`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` — no errors

- [ ] 6. **Create LoginRateLimiter**
      Create `src/main/kotlin/com/jana/config/LoginRateLimiter.kt` with package `com.jana.config`.
      - `@Component` class with `private val windows = ConcurrentHashMap<String, Window>()`.
      - `Window` as a private inner data class (not in companion) with `val count: AtomicInteger` and `val startMs: Long`.
      - Add `internal var clock: () -> Long = { System.currentTimeMillis() }` as an instance field (after the `windows` field). This field is accessible from test code in the same Gradle module via `internal` visibility.
      - In `recordFailedAttempt`: use `clock()` in the `windows.compute` lambda wherever `System.currentTimeMillis()` appears (both in `Window()` default construction and in the expiry comparison).
      - `recordFailedAttempt` throws `ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed login attempts. Please try again in 15 minutes.", "TOO_MANY_REQUESTS")` when `window.count.incrementAndGet() > MAX_ATTEMPTS`.
      - Doc comment must state: in-memory only; not suitable for multi-instance deployments without Redis.
      - `companion object` holds `MAX_ATTEMPTS = 10` and `WINDOW_MS = 15 * 60 * 1000L`.
      - `reset(identifier: String)` removes from map.
      Files: `src/main/kotlin/com/jana/config/LoginRateLimiter.kt`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` — no errors

- [ ] 7. **Wire LoginRateLimiter into AuthService**
      Add `private val loginRateLimiter: LoginRateLimiter` to the `AuthService` constructor (Spring autowires it by type since `LoginRateLimiter` is `@Component`). In `login(request: LoginRequest)`: change signature to `login(request: LoginRequest, clientIp: String): AuthResponse`. Add `loginRateLimiter.recordFailedAttempt(clientIp)` before each `throw UnauthorizedException(...)` in the method body (there are three: user-not-found, suspended-account, wrong-password). Add `loginRateLimiter.reset(clientIp)` immediately before `return issueTokens(user, isNewUser = false)`.
      Files: `src/main/kotlin/com/jana/auth/AuthService.kt`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` — no errors (AuthServiceTest will fail until step 9)

- [ ] 8. **Update AuthController.login to pass clientIp**
      Add import `jakarta.servlet.http.HttpServletRequest`. Change the `login` method signature to accept `HttpServletRequest` as the first parameter (Spring MVC injects it automatically) and rename the `LoginRequest` parameter to `body` to avoid shadowing. Extract `clientIp` with the X-Forwarded-For header logic per spec. Call `authService.login(body, clientIp)`.
      Files: `src/main/kotlin/com/jana/auth/AuthController.kt`
      Verify: `.\gradlew.bat compileKotlin --no-daemon` — no errors

- [ ] 9. **Update AuthServiceTest and NotificationSchedulerTest for broken callers**
      **AuthServiceTest** (`src/test/kotlin/com/jana/auth/AuthServiceTest.kt`):
      - Add `private lateinit var loginRateLimiter: LoginRateLimiter` field.
      - In `setUp()`: add `loginRateLimiter = mockk()` and add `loginRateLimiter = loginRateLimiter` to the `AuthService(...)` constructor call.
      - For success-path tests (`login_success`, `refresh_success_rotatesToken`, `register_success`, `resetPassword` if it calls login internally): add `justRun { loginRateLimiter.reset(any()) }` stub.
      - For failure-path tests (`login_wrongPassword_throwsUnauthorized`, `login_suspendedUser_throwsUnauthorized`): add `justRun { loginRateLimiter.recordFailedAttempt(any()) }` stub (the exception is thrown before the stub matters, but MockK needs the call stubbed to avoid "no behavior defined" errors).
      - Change all `authService.login(request)` → `authService.login(request, "127.0.0.1")`.

      **NotificationSchedulerTest** (`src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt`):
      - Add `private lateinit var notificationRepository: NotificationRepository` field.
      - In `setUp()`: add `notificationRepository = mockk()` and `every { notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(any(), any(), any(), any()) } returns false`.
      - Add `notificationRepository = notificationRepository` to the `NotificationScheduler(...)` constructor call.

      Files: `src/test/kotlin/com/jana/auth/AuthServiceTest.kt`, `src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt`
      Verify: `.\gradlew.bat test --tests "com.jana.auth.AuthServiceTest" --tests "com.jana.notification.NotificationSchedulerTest" --no-daemon` — all pre-existing tests pass

- [ ] 10. **New test: LoginRateLimiterTest**
       Create `src/test/kotlin/com/jana/config/LoginRateLimiterTest.kt` with these four tests:
       - `recordFailedAttempt_underLimit_allows`: call `recordFailedAttempt` 10 times → no exception thrown.
       - `recordFailedAttempt_overLimit_throws429`: call 11 times → 11th call throws `ApiException` with `status = HttpStatus.TOO_MANY_REQUESTS` and `code = "TOO_MANY_REQUESTS"`.
       - `recordFailedAttempt_windowExpired_resetsCounter`: set `rateLimiter.clock = { startTime }`, call 11 times expecting throw on 11th; then set `rateLimiter.clock = { startTime + WINDOW_MS + 1 }` (simulate expired window), call `recordFailedAttempt` for the same IP again → no exception (new window started). Assert the new call does not throw.
       - `reset_clearsAttempts`: call `recordFailedAttempt` 10 times, call `reset(ip)`, then call `recordFailedAttempt` again → no exception (counter cleared).
       Use `LoginRateLimiter.WINDOW_MS` from companion object to compute the expired-window offset.
       Files: `src/test/kotlin/com/jana/config/LoginRateLimiterTest.kt`
       Verify: `.\gradlew.bat test --tests "com.jana.config.LoginRateLimiterTest" --no-daemon` — all 4 tests pass

- [ ] 11. **New test: TeacherAvailabilityServiceDuplicateSlotTest**
       Create `src/test/kotlin/com/jana/teacher/TeacherAvailabilityServiceDuplicateSlotTest.kt`. Use the same MockK setup pattern as the existing `TeacherAvailabilityServiceTest` (same `makeUser`/`makeProfile` helpers). Two tests:
       - `updateAvailability_changingStartTime_duplicateSlot_throwsConflict`: set up an existing `av` with `dayOfWeek=1, startTime=09:00`; pass `req` with `startTime="10:00"`; stub `existsByTeacherIdAndDayOfWeekAndStartTime(profileId, 1, LocalTime.of(10, 0))` → `true`; assert `ConflictException` is thrown.
       - `updateAvailability_changingStartTime_noConflict_succeeds`: same setup; stub exists → `false`; stub `availabilityRepository.save(any())` → return the av; assert no exception and return value is non-null.
       Both tests must stub `availabilityRepository.findById(slotId)` to return the existing `av`. Both must stub `av.teacher` chain so that `av.teacher.user.id` returns the caller's userId (ownership check passes). Use a real `TeacherAvailability` instance (not a mock) so the setter mutations work correctly; construct the `TeacherProfile` and `User` as in the existing test helper.
       Files: `src/test/kotlin/com/jana/teacher/TeacherAvailabilityServiceDuplicateSlotTest.kt`
       Verify: `.\gradlew.bat test --tests "com.jana.teacher.TeacherAvailabilityServiceDuplicateSlotTest" --no-daemon` — both tests pass

- [ ] 12. **New test: NotificationSchedulerDedupTest**
       Create `src/test/kotlin/com/jana/notification/NotificationSchedulerDedupTest.kt`. Use MockK. Two tests:
       - `sendLessonStartingReminders_alreadySentRecently_skipsNotification`: stub `notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(studentId, "LESSON_STARTING_SOON", lessonId.toString(), any())` → `true`. Verify `notificationService.createInternal(userId = studentId, ...)` is called `exactly = 0` times for that student (the teacher notification still fires — verify `createInternal(userId = teacherUserId, ...)` is called exactly 1 time).
       - `sendLessonStartingReminders_notSentRecently_sendsNotification`: stub `existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(...)` → `false`. Verify `createInternal` is called exactly 3 times (2 students + 1 teacher, as in the existing test).
       Construct a minimal `NotificationScheduler` with all 5 mocked constructor params.
       Files: `src/test/kotlin/com/jana/notification/NotificationSchedulerDedupTest.kt`
       Verify: `.\gradlew.bat test --tests "com.jana.notification.NotificationSchedulerDedupTest" --no-daemon` — both tests pass

- [ ] 13. **Update application-prod.yml — complete production overlay**
       Replace the existing minimal file with the full merged content. Preserve all existing settings (show-sql: false, logging levels for root and com.jana) and add:
       - `spring.datasource.hikari.*` pool settings (max 15, min-idle 5, timeouts per spec)
       - `spring.jpa.hibernate.ddl-auto: validate`
       - `server.forward-headers-strategy: NATIVE`
       - `logging.level.org.springframework.web: WARN` and `org.hibernate.SQL: WARN`
       - `logging.pattern.console` with the single-line JSON pattern (use `>-` YAML block scalar; keep `%n` at the end)
       - `management.endpoints.web.exposure.include: health,info,metrics`
       - `management.endpoint.health.show-details: when-authorized`
       The JSON pattern line: `{"ts":"%d{yyyy-MM-dd'T'HH:mm:ss.SSSZ}","level":"%-5level","logger":"%logger{36}","msg":"%msg","thread":"%thread"}%n`
       Files: `src/main/resources/application-prod.yml`
       Verify: `.\gradlew.bat compileKotlin --no-daemon` — no YAML parse errors

- [ ] 14. **Update application-dev.yml — merge debug settings**
       Add to the existing file (keeping the existing `spring.jpa.hibernate.ddl-auto`, `show-sql: true`, and `jana.jwt.access-token-ttl-minutes` override):
       - `spring.jpa.properties.hibernate.format_sql: true`
       - `logging.level.com.jana: DEBUG`
       - `logging.level.org.springframework.security: DEBUG`
       Files: `src/main/resources/application-dev.yml`
       Verify: `.\gradlew.bat compileKotlin --no-daemon` — no YAML parse errors

- [ ] 15. **Update Dockerfile run stage**
       Keep the existing build stage exactly as-is. In the runtime stage, add after the `USER jana` line:
       - `ENV JAVA_OPTS=""`
       - `HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 CMD wget -q --spider http://localhost:8080/actuator/health || exit 1`
       Change the existing `ENTRYPOINT ["java", "-jar", "app.jar"]` to `ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]`.
       Files: `Dockerfile`
       Verify: Visual inspection that the build stage COPY, RUN, and FROM lines are identical to the original

- [ ] 16. **Create docker-compose.prod.yml**
       Create the new file (do NOT modify `docker-compose.yml`). Content per spec: postgres 16-alpine with health check, redis 7-alpine with optional password, app service with `SPRING_PROFILES_ACTIVE: prod` and `JAVA_OPTS` with G1GC settings, `depends_on` with `service_healthy`, volumes `postgres_data` and `redis_data`. Postgres and Redis ports NOT exposed to host. App exposes `8080:8080`. Environment variables reference `${DB_USER}`, `${DB_PASSWORD}`, `${DB_NAME:-jana}`, `${REDIS_PASSWORD:-}`. Healthcheck uses `wget` (matches the alpine base image; curl is not in `eclipse-temurin:21-jre-alpine` by default).
       Files: `docker-compose.prod.yml`
       Verify: `.\gradlew.bat compileKotlin --no-daemon` (non-code change; just confirm no unrelated files were touched)

- [ ] 17. **Update .env.example**
       Add `REDIS_PASSWORD=` under the `# Redis` section. `DB_NAME=jana` is already present — do not duplicate it.
       Files: `.env.example`
       Verify: file contains `REDIS_PASSWORD=` line

- [ ] 18. **Update BookingConcurrencyTest**
       Change `@Disabled` annotation text to: `"Requires Docker for Testcontainers - enable in CI where Docker is available"`. Add the following comment block immediately below the annotation (before the class declaration):
       ```kotlin
       // CI: To enable this test, remove @Disabled and ensure DOCKER_HOST is set.
       // The test requires a live PostgreSQL container to verify PESSIMISTIC_WRITE locking.
       ```
       The body (two tests, helper methods, Testcontainers setup) is already complete — do NOT modify any test logic.
       Files: `src/test/kotlin/com/jana/booking/BookingConcurrencyTest.kt`
       Verify: `.\gradlew.bat test --tests "com.jana.booking.BookingConcurrencyTest" --no-daemon` — test is skipped (not run) due to @Disabled; confirms annotation is syntactically valid

- [ ] 19. **Rewrite README.md**
       Full rewrite per spec section 8. Required sections in order: title + subtitle, Architecture, Tech Stack table, Quick Start (Option 1 Docker Compose, Option 2 local), Production Deployment, Required Secrets for Production, Environment Variables Reference (complete table from application.yml + .env.example, include all variables), API Documentation (Swagger /docs, OpenAPI /v3/api-docs, Bearer auth flow), Database Migrations (V1–V10), Running Tests (./gradlew test, BookingConcurrencyTest note), External Service Setup (Zoom, Gemini, Firebase), note about in-memory login rate limiter being single-instance only, Implementation Status table (phases 1–9 all Done — Phase 9 is "Production Readiness (indexes, hardening, deployment docs)"). Tech stack versions from build.gradle.kts: Kotlin 2.1.10, Spring Boot 3.3.5, PostgreSQL 16, Java 21. Do NOT mention Phase 10.
       Files: `README.md`
       Verify: file renders without broken markdown (visual inspection)

- [ ] 20. **Full build and test verification**
       Run the complete test suite and confirm all tests pass (target ≥ 116).
       Commands:
       ```
       cd d:/AndroidApps/JANA/jana-backend
       .\gradlew.bat compileKotlin --no-daemon
       .\gradlew.bat test --no-daemon
       ```
       Expected: 108 original tests + 4 (LoginRateLimiterTest) + 2 (TeacherAvailabilityServiceDuplicateSlotTest) + 2 (NotificationSchedulerDedupTest) = **116 tests pass**.
       One pre-existing Docker-dependent failure (`AuthIntegrationTest`) is acceptable if Docker is not available in the environment.
       Files: none (verification only)

---

## Commit

After all items pass verification:
```
feat: Phase 9 - production indexes, security hardening, deferred fixes, deployment docs
```

README Phase 9 entry must read "Production Readiness (indexes, hardening, deployment docs)" with status Done.
