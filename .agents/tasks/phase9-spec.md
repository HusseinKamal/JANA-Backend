Implement Phase 9 - Production Readiness (final phase) of the JANA backend (Kotlin + Spring Boot) at d:/AndroidApps/JANA/jana-backend. Next migration version is V10. All existing 108 unit tests must keep passing. Read first: src/main/kotlin/com/jana/config/SecurityConfig.kt, auth/AuthController.kt, auth/AuthService.kt, teacher/TeacherAvailabilityService.kt, lesson/LessonService.kt, booking/BookingConcurrencyTest.kt, notification/NotificationScheduler.kt, notification/NotificationRepository.kt, src/main/resources/application.yml, application-prod.yml, docker-compose.yml, Dockerfile, README.md, and ALL migrations V1-V9 in src/main/resources/db/migration (to avoid duplicate indexes). (Paths relative to d:/AndroidApps/JANA/jana-backend; verify real locations/packages by looking, e.g. BookingConcurrencyTest may live under src/test.)

Goal: performance indexes, login brute-force protection, three deferred bug fixes, structured production logging, production Docker Compose, complete deployment README.

## 1. Deferred fixes
Fix A - TeacherAvailabilityService.updateAvailability duplicate-slot guard. Add at start of updateAvailability:
```
val newDay = request.dayOfWeek ?: availability.dayOfWeek
val newStartTime = request.startTime?.let { LocalTime.parse(it) } ?: availability.startTime
if ((request.dayOfWeek != null || request.startTime != null) &&
    (newDay != availability.dayOfWeek || newStartTime != availability.startTime)) {
    if (availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(teacher.id!!, newDay, newStartTime)) {
        throw ConflictException("An availability slot already exists for day $newDay at $newStartTime")
    }
}
```
(Adapt to the real names/types in the code; add the repository method if missing.)

Fix B - LessonService.cancelLesson queries findAllByLessonIdAndStatus(CONFIRMED) twice. Query once:
```
val confirmedBookings = bookingRepository.findAllByLessonIdAndStatus(lesson.id!!, BookingStatus.CONFIRMED)
val affectedStudentIds = confirmedBookings.map { it.student.id!! }
confirmedBookings.forEach { booking -> booking.status = BookingStatus.CANCELLED; booking.cancelledAt = Instant.now() }
bookingRepository.saveAll(confirmedBookings)
eventPublisher.publishEvent(LessonCancelledEvent(lesson, affectedStudentIds))
```
Must use saveAll() for the cascade, not a loop of save(). Keep any other existing cascade side effects (e.g. credit refunds) intact; adapt to the real code.

Fix C - NotificationScheduler reminder deduplication (scheduler fires every 5 min). Add to NotificationRepository:
```
fun existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(userId: UUID, type: String, actionValue: String, cutoff: Instant): Boolean
```
(adapt property names to the actual Notification entity). In NotificationScheduler.sendLessonStartingReminders, before notificationService.createInternal:
```
val cutoff = Instant.now().minus(60, ChronoUnit.MINUTES)
if (notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(studentId, "LESSON_STARTING_SOON", lesson.id.toString(), cutoff)) { continue }
```
Inject NotificationRepository directly into NotificationScheduler (read-only query; use @Transactional(readOnly=true) where applicable).

## 2. Login brute-force protection
Create src/main/kotlin/com/jana/config/LoginRateLimiter.kt:
```
package com.jana.config

import com.jana.common.ApiException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Simple in-memory login rate limiter. Tracks failed attempts per IP within a rolling window.
 * NOT suitable for multi-instance deployments without Redis - use only until Redis is added. */
@Component
class LoginRateLimiter {
    companion object { const val MAX_ATTEMPTS = 10; const val WINDOW_MS = 15 * 60 * 1000L }
    private data class Window(val count: AtomicInteger = AtomicInteger(0), val startMs: Long = System.currentTimeMillis())
    private val windows = ConcurrentHashMap<String, Window>()
    fun recordFailedAttempt(identifier: String) {
        val window = windows.compute(identifier) { _, existing ->
            if (existing == null || System.currentTimeMillis() - existing.startMs > WINDOW_MS) Window() else existing
        }!!
        if (window.count.incrementAndGet() > MAX_ATTEMPTS) {
            throw ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed login attempts. Please try again in 15 minutes.", "TOO_MANY_REQUESTS")
        }
    }
    fun reset(identifier: String) { windows.remove(identifier) }
}
```
(Verify the real ApiException constructor/package. The doc comment must state it is in-memory only and that Redis-backed limiting should replace it for multi-instance. Make the window-expiry testable, e.g. an injectable clock/time-source or internal hook, without changing default behavior.)
Wire in: AuthService.login(request, clientIp) calls rateLimiter.recordFailedAttempt(clientIp) on failed login and rateLimiter.reset(clientIp) on success. AuthController.login:
```
@PostMapping("/login")
fun login(request: HttpServletRequest, @Valid @RequestBody body: LoginRequest): ResponseEntity<AuthResponse> {
    val clientIp = request.getHeader("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim() ?: request.remoteAddr
    return ResponseEntity.ok(authService.login(body, clientIp))
}
```
No GlobalExceptionHandler change needed (ApiException handler covers 429). Update existing tests/callers of login for the new signature.

## 3. V10__performance_indexes.sql (src/main/resources/db/migration)
Read V1-V9 first. Add ONLY indexes not already present (under any name). Candidates:
```
CREATE INDEX idx_lessons_status_start ON lessons (status, start_at) WHERE status = 'SCHEDULED';
CREATE INDEX idx_bookings_student_status ON bookings (student_id, status);
CREATE INDEX idx_refresh_tokens_active ON refresh_tokens (token_hash) WHERE revoked = FALSE;
CREATE INDEX idx_student_subs_active ON student_subscriptions (student_id, end_at) WHERE status = 'ACTIVE';
CREATE INDEX idx_teacher_profiles_approved_rating ON teacher_profiles (average_rating DESC) WHERE approval_status = 'APPROVED';
CREATE INDEX idx_ai_messages_role_created ON ai_messages (conversation_id, role, created_at);
CREATE INDEX idx_notifications_user_type_action ON notifications (user_id, type, action_value, created_at);
```
idx_notifications_unread already exists in V9 - do NOT recreate. Verify every column/table name against the real schema; skip any duplicate (PostgreSQL would reject it and block startup). Explain skipped ones in a SQL comment.

## 4. application-prod.yml (complete production overlay) and application-dev.yml
prod:
```
spring:
  datasource:
    hikari:
      maximum-pool-size: 15
      minimum-idle: 5
      connection-timeout: 20000
      idle-timeout: 300000
      max-lifetime: 1200000
      leak-detection-threshold: 60000
  jpa:
    show-sql: false
    hibernate:
      ddl-auto: validate
server:
  forward-headers-strategy: NATIVE
logging:
  level:
    root: WARN
    com.jana: INFO
    org.springframework.web: WARN
    org.hibernate.SQL: WARN
  pattern:
    console: >-
      {"ts":"%d{yyyy-MM-dd'T'HH:mm:ss.SSSZ}","level":"%-5level","logger":"%logger{36}","msg":"%msg","thread":"%thread"}%n
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics
  endpoint:
    health:
      show-details: when-authorized
```
The JSON log pattern must stay on a single line per entry. Preserve any pre-existing prod settings that are still needed (merge, do not drop needed ones). Note: with `>-` folding the pattern must still render as one line; ensure the trailing %n is kept. Make sure /actuator/health is reachable unauthenticated in SecurityConfig (Docker healthchecks use it) and the actuator dependency exists in build.gradle.kts; add only if missing.
dev (application-dev.yml):
```
spring:
  jpa:
    hibernate:
      ddl-auto: validate
    show-sql: true
    properties:
      hibernate.format_sql: true
logging:
  level:
    com.jana: DEBUG
    org.springframework.security: DEBUG
```
(Merge with existing dev file contents.)

## 5. docker-compose.prod.yml (new file; keep docker-compose.yml UNCHANGED)
```
version: '3.9'
services:
  postgres:
    image: postgres:16-alpine
    restart: unless-stopped
    environment:
      POSTGRES_DB: ${DB_NAME:-jana}
      POSTGRES_USER: ${DB_USER}
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    volumes:
      - postgres_data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ${DB_USER:-jana} -d ${DB_NAME:-jana}"]
      interval: 10s
      timeout: 5s
      retries: 10
      start_period: 30s
    # Postgres port NOT exposed to host in production
  redis:
    image: redis:7-alpine
    restart: unless-stopped
    command: redis-server --requirepass ${REDIS_PASSWORD:-}
    volumes:
      - redis_data:/data
    # Redis port NOT exposed to host in production
  app:
    build:
      context: .
      dockerfile: Dockerfile
    restart: unless-stopped
    ports:
      - "8080:8080"
    env_file: .env
    environment:
      SPRING_PROFILES_ACTIVE: prod
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/${DB_NAME:-jana}
      SPRING_DATASOURCE_USERNAME: ${DB_USER}
      SPRING_DATASOURCE_PASSWORD: ${DB_PASSWORD}
      JAVA_OPTS: >-
        -Xmx512m -Xms256m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom
    depends_on:
      postgres:
        condition: service_healthy
    volumes:
      - ./uploads:/app/uploads
    healthcheck:
      test: ["CMD-SHELL", "wget -q --spider http://localhost:8080/actuator/health || exit 1"]
      interval: 30s
      timeout: 10s
      retries: 3
      start_period: 60s
volumes:
  postgres_data:
  redis_data:
```
(Verify env var names against application.yml.) Add to .env.example: DB_NAME=jana and REDIS_PASSWORD= (if not already present).

## 6. Dockerfile run stage
```
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S jana && adduser -S jana -G jana
COPY --from=build /app/build/libs/*.jar app.jar
RUN mkdir -p /app/uploads && chown -R jana:jana /app
USER jana
EXPOSE 8080
ENV JAVA_OPTS=""
HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
  CMD wget -q --spider http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```
(Keep the existing build stage; adapt jar copy to the real build output, ensure only the boot jar matches.)

## 7. BookingConcurrencyTest
Keep @Disabled("Requires Docker for Testcontainers - enable in CI where Docker is available"). Verify the body sets up a lesson with capacity=1, fires N concurrent threads, asserts exactly 1 CONFIRMED booking; complete it if incomplete. Do NOT remove @Disabled and do NOT run it. Add the comment:
```
// CI: To enable this test, remove @Disabled and ensure DOCKER_HOST is set.
// The test requires a live PostgreSQL container to verify PESSIMISTIC_WRITE locking.
```

## 8. README.md - complete rewrite
Sections: title 'JANA Backend' (Live online learning platform backend - Kotlin + Spring Boot + PostgreSQL); Architecture (Clean Architecture + modular monolith, package structure overview); Tech Stack table (Kotlin 2.1, Spring Boot 3.3, PostgreSQL 16, Flyway, JWT, Redis, Zoom SDK, Google Gemini, Firebase FCM, Docker; verify versions against build.gradle.kts); Quick Start (prereqs Java 21+, PostgreSQL 16+ or Docker, Docker Compose optional; Option 1 Docker Compose: git clone, cp .env.example .env, edit, docker compose up -d, API http://localhost:8080, Swagger http://localhost:8080/docs; Option 2 local: start PostgreSQL, cp .env.example .env, set DB_HOST/DB_USER/DB_PASSWORD, export env, ./gradlew bootRun); Production Deployment (cp .env.example .env, set ALL secrets, docker compose -f docker-compose.prod.yml up -d); Required Secrets for Production (JWT_SECRET 64+ chars via openssl rand -base64 64; JANA_ENCRYPTION_KEY 32+ chars for Zoom start URL encryption; DB_USER+DB_PASSWORD; GEMINI_API_KEY from Google AI Studio; ZOOM_ACCOUNT_ID, ZOOM_CLIENT_ID, ZOOM_CLIENT_SECRET, ZOOM_SDK_KEY, ZOOM_SDK_SECRET; ZOOM_WEBHOOK_SECRET_TOKEN; FCM_CREDENTIALS_PATH; MAIL_HOST/MAIL_USERNAME/MAIL_PASSWORD or blank to use console OTP logs); Environment Variables Reference (complete table of all env vars with descriptions and defaults, derived from application*.yml and .env.example); API Documentation (Swagger /docs, OpenAPI /v3/api-docs, Bearer auth flow: register -> login -> use accessToken); Database Migrations (Flyway auto on startup, V1-V10); Running Tests (./gradlew test needs no Docker; BookingConcurrencyTest requires Docker, disabled; to enable in CI remove @Disabled); External Service Setup (Zoom: Server-to-Server OAuth app, copy Account ID/Client ID/Secret, Meeting SDK app for SDK keys, webhook URL https://your-domain/api/v1/zoom/webhooks; Gemini: key from https://aistudio.google.com/, set GEMINI_API_KEY; Firebase: create project, download service account JSON, set FCM_CREDENTIALS_PATH); a note about the in-memory login rate limiter being single-instance only; Implementation Status table with phases 1-9 all marked Done: 1 Foundation, 2 Authentication & Users, 3 Teachers/Subjects & Availability, 4 Lessons & Booking, 5 Zoom Integration, 6 Subscriptions & Payments, 7 Gemini AI, 8 Notifications (FCM push, events, scheduled reminders), 9 Production Readiness (indexes, hardening, deployment docs). Do not mention a Phase 10.

## 9. Tests (MockK, JUnit 5)
- src/test/kotlin/com/jana/config/LoginRateLimiterTest.kt: recordFailedAttempt_underLimit_allows; recordFailedAttempt_overLimit_throws429; recordFailedAttempt_windowExpired_resetsCounter; reset_clearsAttempts.
- src/test/kotlin/com/jana/teacher/TeacherAvailabilityServiceDuplicateSlotTest.kt: updateAvailability_changingStartTime_duplicateSlot_throwsConflict; updateAvailability_changingStartTime_noConflict_succeeds.
- src/test/kotlin/com/jana/notification/NotificationSchedulerDedupTest.kt: sendLessonStartingReminders_alreadySentRecently_skipsNotification; sendLessonStartingReminders_notSentRecently_sendsNotification.
Optionally also update/add a LessonService cancel test only if existing tests break.

## 10. Verification (Windows PowerShell)
cd d:/AndroidApps/JANA/jana-backend; .\gradlew.bat compileKotlin --no-daemon (fix ALL errors); .\gradlew.bat test --no-daemon. Target: at least 116 passing tests (108 existing + 4 + 2 + 2). One pre-existing Docker-dependent failure (AuthIntegrationTest) is acceptable.

## 11. Commit
Commit message: `feat: Phase 9 - production indexes, security hardening, deferred fixes, deployment docs`. README Phase 9 marked done.

## Rules
1. Read all V1-V9 migrations before writing V10; no duplicate indexes.
2. LoginRateLimiter is in-memory only; document it in a comment.
3. server.forward-headers-strategy: NATIVE in application-prod.yml is required.
4. BookingConcurrencyTest stays @Disabled; do not run it.
5. docker-compose.yml (dev) unchanged; only add docker-compose.prod.yml.
6. Fix B must use saveAll() for the cascade.
7. NotificationScheduler dedup check uses a read-only query.
8. JSON log pattern on a single line per entry.
9. All deferred fixes A, B, C MUST be in this commit.
