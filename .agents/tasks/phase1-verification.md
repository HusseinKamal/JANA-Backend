# Phase 1 Foundation — Verification Report

## Iteration 2 — Review findings resolved

### Findings fixed

| ID | Severity | Label | Fix applied |
|---|---|---|---|
| 1 | blocking | JWT secret public fallback | Removed fallback from `application.yml`; startup fails if `JWT_SECRET` is not set |
| 2 | blocking | Raw exception message in 500 responses | `GlobalExceptionHandler.handleUnexpected` now returns a static "An unexpected error occurred" string |
| 3 | non-blocking | CORS wildcard with credentials | Added `CorsProperties` (`jana.cors.allowed-origins`); `SecurityConfig` reads the property; default remains `["*"]` for dev |
| 4 | non-blocking | Firebase credential file not gitignored | `src/main/resources/firebase-service-account.json` added to `.gitignore` |
| 5 | non-blocking | isValid() conflates expired and tampered tokens | `JwtAuthFilter` now catches `ExpiredJwtException` → `TOKEN_EXPIRED` and `JwtException` → `TOKEN_INVALID` separately |
| 6 | non-blocking | users table extends spec definition | SQL comment added to `V1__init_foundation.sql` documenting `full_name` ownership for Phase 3 |

---

## Commands Run

```
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

## Results

### compileKotlin

```
BUILD SUCCESSFUL in 34s
1 actionable task: 1 executed
```

Exit code: **0** — no compilation errors.

### test

```
BUILD SUCCESSFUL in 25s
4 actionable tasks: 2 executed, 2 up-to-date
```

Exit code: **0** — no test failures (no test classes exist yet; Phase 2 will add auth tests).

---

## Files Changed (Iteration 2)

| File | Change |
|---|---|
| `src/main/resources/application.yml` | Removed JWT secret fallback; added `jana.cors.allowed-origins: ["*"]` |
| `src/main/kotlin/com/jana/common/GlobalExceptionHandler.kt` | Static "An unexpected error occurred" message in 500 handler |
| `src/main/kotlin/com/jana/config/JanaProperties.kt` | Added `CorsProperties` with prefix `jana.cors` |
| `src/main/kotlin/com/jana/config/SecurityConfig.kt` | Injected `CorsProperties`; `corsConfigurationSource()` now uses `corsProperties.allowedOrigins` |
| `src/main/kotlin/com/jana/config/JwtAuthFilter.kt` | Catches `ExpiredJwtException` and `JwtException` separately |
| `src/main/resources/db/migration/V1__init_foundation.sql` | Added comment documenting `full_name` ownership for Phase 3 |
| `.gitignore` | Added `src/main/resources/firebase-service-account.json` |

---

## Iteration 1 — Original implementation

### Commands Run

```
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

### Results

#### compileKotlin

```
BUILD SUCCESSFUL in 1m 8s
1 actionable task: 1 executed
```

Exit code: **0** — no compilation errors.

#### test

```
BUILD SUCCESSFUL in 31s
4 actionable tasks: 3 executed, 1 up-to-date
```

Exit code: **0** — no test failures (no test classes exist yet; Phase 2 will add auth tests).

### Files Created / Rewritten (Iteration 1)

#### Deleted (old code)
- `src/main/kotlin/com/jana/auth/` — entire directory
- `src/main/kotlin/com/jana/billing/` — entire directory
- `src/main/kotlin/com/jana/cohort/` — entire directory
- `src/main/kotlin/com/jana/teacher/` — entire directory
- `src/main/kotlin/com/jana/user/` — entire directory
- `src/main/kotlin/com/jana/common/` — entire directory (recreated below)
- `src/main/resources/db/migration/V1__init.sql`
- `src/main/resources/db/migration/V2__plans.sql`
- `src/main/resources/db/seed/` — entire directory
- `src/test/kotlin/com/jana/ReservationConcurrencyTest.kt`

#### Created / Rewritten

| File | Description |
|---|---|
| `build.gradle.kts` | Full rewrite — Kotlin 2.1.10, Spring Boot 3.3.5, all required deps |
| `src/main/kotlin/com/jana/JanaApplication.kt` | @SpringBootApplication + @ConfigurationPropertiesScan |
| `src/main/kotlin/com/jana/common/BaseEntity.kt` | JPA base entity (UUID id, createdAt, updatedAt) |
| `src/main/kotlin/com/jana/common/Exceptions.kt` | ApiException hierarchy + ForbiddenException + ApiErrorResponse |
| `src/main/kotlin/com/jana/common/GlobalExceptionHandler.kt` | @RestControllerAdvice for ApiException, validation, fallback |
| `src/main/kotlin/com/jana/common/EmailService.kt` | Interface + SmtpEmailService + NoOpEmailService + EmailServiceConfig |
| `src/main/kotlin/com/jana/common/JsonbMapType.kt` | Hibernate custom JSONB type |
| `src/main/kotlin/com/jana/config/JanaProperties.kt` | FcmProperties, MailProperties, UploadProperties, ZoomProperties, GeminiProperties |
| `src/main/kotlin/com/jana/config/JwtProperties.kt` | JWT config (secret, TTLs) |
| `src/main/kotlin/com/jana/config/JwtService.kt` | JWT token generation, validation, parsing |
| `src/main/kotlin/com/jana/config/JwtAuthFilter.kt` | @Component stateless JWT filter |
| `src/main/kotlin/com/jana/config/SecurityConfig.kt` | Spring Security filter chain, CORS, 401/403 JSON handlers |
| `src/main/kotlin/com/jana/config/OpenApiConfig.kt` | Swagger/OpenAPI configuration for JANA |
| `src/main/kotlin/com/jana/config/FcmConfig.kt` | Firebase Admin SDK initialization (graceful no-op when not configured) |
| `src/main/kotlin/com/jana/config/WebConfig.kt` | Static file serving for uploads |
| `src/main/resources/application.yml` | Full rewrite — all jana.* properties, Flyway, JPA, mail, etc. |
| `src/main/resources/application-dev.yml` | Dev overrides (show-sql=true, 24h access token) |
| `src/main/resources/application-prod.yml` | Prod overrides (show-sql=false, log levels) |
| `src/main/resources/db/migration/V1__init_foundation.sql` | users, refresh_tokens, email_verification_tokens, password_reset_tokens |
| `docker-compose.yml` | postgres:16-alpine, redis:7-alpine, app service |
| `Dockerfile` | Multi-stage build (gradle:8.11-jdk21 + eclipse-temurin:21-jre-alpine) |
| `.env.example` | All env variables with safe defaults |
| `README.md` | Project overview, tech stack, quick start, env vars reference, phase status |

### Notes (Iteration 1)

- Root package: `com.jana` (not `com.jana.backend`, not `com.wearverse`)
- `ddl-auto: validate` — no entities exist in Phase 1 so Hibernate validates nothing (no-op, correct)
- `JwtAuthFilter` is a `@Component` injected via SecurityConfig constructor (not a @Bean)
- SecurityConfig references no entities or repositories
- No stub/placeholder controllers
- `.env` is already in `.gitignore`
