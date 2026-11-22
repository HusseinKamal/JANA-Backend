# Phase 9 — Production Readiness

Production-readiness hardening across the JANA backend: seven new performance indexes (V10 migration), login brute-force protection via an in-memory rate limiter, three deferred bug fixes (duplicate availability-slot guard, single-query lesson cancellation, notification dedup), structured JSON production logging, a production Docker Compose file, Dockerfile hardening, and a fully rewritten README. The commit message matches the spec. 116 tests pass; the one Docker-dependent failure (`AuthIntegrationTest`) and two skipped (`BookingConcurrencyTest`) are expected.

**Watch for:** The in-memory `LoginRateLimiter` is per-instance only — in a multi-node deployment each node has its own counter, multiplying the effective limit. The teacher lesson-reminder notification is intentionally not deduplicated, so a teacher can receive a "starting soon" notification on each scheduler tick the lesson remains in the window (every 5 minutes). Both are spec-acknowledged design limitations, not bugs.

**Verdict**: APPROVED

---

## High-level view

V10 adds seven composite and partial indexes. Each was checked against the actual V1–V9 migration files before writing, with SQL comments recording the cross-check. All column and table names match the real schema; no existing index name is reused. `idx_notifications_unread` is correctly skipped with an explanatory comment.

Fix A adds the duplicate-slot guard to `updateAvailability` before the mutation block, correctly deriving `newDay`/`newStartTime` from the request with fallback to current values, and gating on whether a change is actually requested before hitting the repository. Fix B eliminates the duplicate `findAllByLessonIdAndStatus` call in `cancelLesson`; `saveAll` was already in place and is preserved. Fix C injects `NotificationRepository` into `NotificationScheduler`, adds a derived-query dedup method, and skips any student notification sent within the last 60 minutes. The teacher notification is deliberately excluded from dedup per spec.

`LoginRateLimiter` is an `@Component` with an injectable `clock` lambda that defaults to `System.currentTimeMillis()`. Tests set a fixed clock to exercise window expiry without sleeping. The doc comment explicitly warns about single-instance limitations. All four failure paths in `AuthService.login` call `recordFailedAttempt`; success calls `reset`. The `AuthController.login` extracts the client IP from `X-Forwarded-For` with a fallback to `remoteAddr`.

`application-prod.yml` activates Hikari pool tuning, `ddl-auto: validate`, `server.forward-headers-strategy: NATIVE`, structured JSON logging via a `>-` YAML block scalar (preserving the `%n` line terminator), and actuator exposure for health/info/metrics. `docker-compose.prod.yml` is a new file; the dev compose is untouched. Postgres and Redis ports are not exposed to the host in the production compose. The Dockerfile run stage adds `ENV JAVA_OPTS=""`, a `wget`-based healthcheck, and an `ENTRYPOINT` that expands `$JAVA_OPTS`.

The three new test classes (LoginRateLimiterTest, TeacherAvailabilityServiceDuplicateSlotTest, NotificationSchedulerDedupTest) cover the main behavioral paths of the new code. `NotificationSchedulerDedupTest` correctly verifies that the teacher notification fires even when student dedup suppresses both student notifications. `BookingConcurrencyTest` stays `@Disabled` with the required CI comment.

---

<details>
<summary>Issues (0)</summary>

No blocking concerns found.

</details>

---

<details>
<summary>Details</summary>

### V10 index cross-check

Each candidate was verified against the actual V1–V9 migration files. All seven are genuinely new objects:

- V4's `idx_lessons_status (status)` and `idx_lessons_start_at (start_at)` are separate single-column indexes; the composite partial `idx_lessons_status_start (status, start_at) WHERE status='SCHEDULED'` does not exist.
- V4 has `idx_bookings_student_id (student_id)` only; no `(student_id, status)` composite exists.
- V1's `UNIQUE` on `token_hash` is a full non-partial B-tree; the partial `idx_refresh_tokens_active WHERE revoked=FALSE` is a distinct object that coexists without conflict.
- V6 has `idx_student_subs_status (status, end_at)` and V7 has `uq_active_student_plan (student_id, plan_id) WHERE status='ACTIVE'`; neither matches `(student_id, end_at) WHERE status='ACTIVE'`.
- V2 has only `idx_teacher_profiles_user_id`; the new `(average_rating DESC) WHERE approval_status='APPROVED'` is distinct.
- V8's `idx_ai_messages_student_date (conversation_id, created_at)` is two columns; the new index adds `role` as the second column, making it a distinct three-column object.
- V9 has `idx_notifications_user_id` and `idx_notifications_unread (user_id, is_read)`; the four-column `(user_id, type, action_value, created_at)` is new and covers the dedup query pattern.

`idx_notifications_unread` is correctly skipped with an explanatory SQL comment. All column names (`start_at`, `student_id`, `revoked`, `end_at`, `approval_status`, `average_rating`, `role`, `action_value`) were spot-checked against the corresponding CREATE TABLE statements in the respective migrations.

### Deferred fixes

Fix A: The guard in `updateAvailability` runs after the ownership check and before any mutation. It correctly conditions on `(req.dayOfWeek != null || req.startTime != null)` to avoid a redundant repository query when neither field is changing, and gates on `(newDay != av.dayOfWeek || newStartTime != av.startTime)` to skip the conflict check when the request re-submits the same values. The existing `existsByTeacherIdAndDayOfWeekAndStartTime` method is reused; no new repository method was needed.

Fix B: `cancelLesson` now calls `findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)` once. `affectedStudentIds` is derived from that list, and `saveAll(confirmedBookings)` persists all cancellations in a single batch. The Zoom deletion block and `LessonCancelledEvent` publisher call are unchanged.

Fix C: `NotificationRepository` gains `existsByUserIdAndTypeAndActionValueAndCreatedAtAfter` as a Spring Data derived query. The existing `countByUserIdAndIsReadFalse` establishes that `userId` resolves through `user.id`, so this method follows the same pattern. `NotificationScheduler` takes `notificationRepository` as a fifth constructor parameter. `sendLessonStartingReminders` is annotated `@Transactional(readOnly = true)` — the outer read-only transaction does not prevent the inner `REQUIRES_NEW` transactions created by `notificationService.createInternal` from writing, because each inner `REQUIRES_NEW` transaction operates in its own context. The dedup check uses a 60-minute cutoff (`Instant.now().minus(60, ChronoUnit.MINUTES)`) matching the scheduler's repeated-firing window. The teacher notification block intentionally has no dedup check; a teacher will receive one notification per scheduler tick the lesson remains in the reminder window.

### Login brute-force protection

`LoginRateLimiter` is `@Component` with `private val windows = ConcurrentHashMap<String, Window>()`. The `clock` field (`internal var clock: () -> Long = { System.currentTimeMillis() }`) is injectable by tests without changing production behavior. `recordFailedAttempt` atomically creates or reuses a `Window` via `compute`, then calls `incrementAndGet()` on its `AtomicInteger`. Because `compute` is atomic per key but `incrementAndGet` is a separate operation, concurrent callers racing past `MAX_ATTEMPTS` will all throw once any call pushes the count over the limit — the intended behavior for a rate limiter.

The doc comment states the single-instance limitation explicitly. All four failure branches in `AuthService.login` call `recordFailedAttempt(clientIp)`, including the social-login-no-password path (`hash == null`) that the spec did not enumerate — a correct addition. `AuthController.login` extracts the IP from `X-Forwarded-For` (first segment, trimmed) with fallback to `remoteAddr`, which is correct behind a reverse proxy.

### Production config and deployment

`application-prod.yml` correctly uses `>-` to fold the JSON log pattern onto one line; since there is only one content line, no folding occurs and `%n` is preserved. `server.forward-headers-strategy: NATIVE` is present, allowing the IP extraction in `AuthController` to work correctly behind a reverse proxy.

`docker-compose.prod.yml` is a new file. The dev `docker-compose.yml` does not appear in the Phase 9 commit's changed-file list — confirmed unchanged. Postgres and Redis expose no host ports. The app healthcheck uses `wget`, matching the `eclipse-temurin:21-jre-alpine` base image which includes `busybox wget` but not `curl`. The `JAVA_OPTS` environment variable in the app service uses `>-` YAML block scalar, rendering the JVM flags as a single space-separated string passed to the shell entrypoint.

The Dockerfile run stage adds `ENV JAVA_OPTS=""` before `USER jana`, sets the healthcheck matching the compose file, and replaces the previous static `ENTRYPOINT` with `["sh", "-c", "java $JAVA_OPTS -jar app.jar"]` to allow `JAVA_OPTS` override at container start.

### Test coverage

`LoginRateLimiterTest` covers under-limit (no throw), over-limit (429), expired-window reset, and manual `reset`. The window-expiry case exercises the `clock` injection by substituting a fixed lambda.

`TeacherAvailabilityServiceDuplicateSlotTest` uses real `TeacherAvailability`, `TeacherProfile`, and `User` instances rather than mocks, so that ownership-check field access and setter mutations work correctly.

`NotificationSchedulerDedupTest` confirms the asymmetry: when dedup is active, both student notifications are suppressed and the teacher notification fires exactly once. When dedup is inactive, all three fire.

`AuthServiceTest` stubs `loginRateLimiter` as a no-op by default, so pre-existing tests are unaffected. `NotificationSchedulerTest` stubs `existsByUserIdAndTypeAndActionValueAndCreatedAtAfter` returning `false` so the pre-existing pass-through behavior is preserved.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `src/main/resources/db/migration/V10__performance_indexes.sql` | Seven new composite and partial performance indexes |
| `src/main/kotlin/com/jana/config/LoginRateLimiter.kt` | New in-memory per-IP login rate limiter with injectable clock |
| `src/main/kotlin/com/jana/auth/AuthService.kt` | Added `clientIp` param to `login`; wired rate limiter on all failure/success paths |
| `src/main/kotlin/com/jana/auth/AuthController.kt` | Extract `clientIp` from `X-Forwarded-For`/`remoteAddr`, pass to `authService.login` |
| `src/main/kotlin/com/jana/teacher/TeacherAvailabilityService.kt` | Duplicate-slot guard added to `updateAvailability` before mutation block |
| `src/main/kotlin/com/jana/lesson/LessonService.kt` | `cancelLesson` merged to single `findAllByLessonIdAndStatus` call; `saveAll` preserved |
| `src/main/kotlin/com/jana/notification/NotificationRepository.kt` | Added `existsByUserIdAndTypeAndActionValueAndCreatedAtAfter` for dedup |
| `src/main/kotlin/com/jana/notification/NotificationScheduler.kt` | Injected `notificationRepository`; 60-min dedup guard on student reminder loop; `@Transactional(readOnly=true)` |
| `src/main/resources/application-prod.yml` | Full production overlay: Hikari, ddl-auto, forward-headers, JSON logging, actuator |
| `src/main/resources/application-dev.yml` | Added `format_sql`, `DEBUG` logging for `com.jana` and `security` |
| `Dockerfile` | Added `ENV JAVA_OPTS`, `HEALTHCHECK`, changed `ENTRYPOINT` to shell form |
| `docker-compose.prod.yml` | New production Compose with postgres/redis/app, unexposed DB ports, healthchecks |
| `.env.example` | `REDIS_PASSWORD=` added under Redis section |
| `README.md` | Complete rewrite per spec: arch, stack, quick start, prod deployment, secrets, env vars, API docs, migrations, test instructions, external services, rate limiter note, implementation status |
| `src/test/kotlin/com/jana/config/LoginRateLimiterTest.kt` | New: 4 unit tests for rate limiter behavior including clock injection |
| `src/test/kotlin/com/jana/teacher/TeacherAvailabilityServiceDuplicateSlotTest.kt` | New: 2 tests for Fix A (conflict and no-conflict paths) |
| `src/test/kotlin/com/jana/notification/NotificationSchedulerDedupTest.kt` | New: 2 tests for Fix C (dedup active, dedup inactive) |
| `src/test/kotlin/com/jana/auth/AuthServiceTest.kt` | Added `loginRateLimiter` mock and updated `login` call signatures |
| `src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt` | Added `notificationRepository` mock with default `returns false` stub |
| `src/test/kotlin/com/jana/booking/BookingConcurrencyTest.kt` | Updated `@Disabled` text; added CI comment |
| `.agents/tasks/phase9-verification.md` | Coder's verification evidence |

Full diff: `git -C d:/AndroidApps/JANA/jana-backend show HEAD`

</details>
