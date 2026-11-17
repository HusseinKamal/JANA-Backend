# Phase 1 Foundation: auth scaffold, JWT layer, and security boundary for JANA

This change replaces the existing `com.wearverse`-era codebase, delivering the JANA backend starting point under the `com.jana` root package: Kotlin 2.1 / Spring Boot 3.3 / PostgreSQL 16. The foundation covers the JPA base entity, exception hierarchy, global error handler, JWT token issuance and stateless validation, Spring Security authorization rules, email service abstraction, Firebase/FCM initialization, OpenAPI documentation, and a V1 Flyway migration scoped to user identity and token tables. A second iteration resolved the first-pass blocking findings: the JWT secret has no fallback (startup fails without it), the 500 handler returns a static message, and the JWT filter now distinguishes expired tokens from tampered ones with separate response codes. Watch for: JWT key size validation is deferred — the HMAC key is initialized lazily, so a present-but-short `JWT_SECRET` clears startup and throws on the first auth request instead of at boot (confirmed); `JwtService.isValid()` is dead code with the original broad-catch behavior and will mislead future callers (confirmed); `application-prod.yml` does not override the `["*"]` CORS default (confirmed).

**Verdict**: APPROVED

---

## High-level view

`JwtService.isValid()` remains with the original broad-catch behavior — not called anywhere in Phase 1, but a Phase 2 auth service calling it before `parseClaims()` to avoid a try-catch would treat expired refresh tokens as invalid, breaking the refresh flow. The filter itself returns distinct `TOKEN_EXPIRED` vs. `TOKEN_INVALID` codes correctly; `isValid()` is the trap.

The CORS config uses `allowedOriginPatterns` with `allowCredentials = true` — Spring reflects the actual `Origin` header under pattern-matching, which is what makes wildcard-with-credentials work in dev. The gap is production: `application-prod.yml` only overrides SQL logging; `jana.cors.allowed-origins` defaults to `["*"]` and needs an explicit override before live traffic.

The V1 migration adds `full_name`, `avatar_url`, `provider`, and `provider_id` to `users` beyond the Phase 1 spec. With `ddl-auto: validate`, every future `User` entity must declare all four columns or startup fails. The migration comment documents the Phase 3 contract (student/teacher profiles must not redeclare `full_name`).

The HMAC key in `JwtService` is initialized lazily — the same soft-start pattern used for optional Firebase initialization. Unlike Firebase (genuinely optional), a misconfigured JWT key isn't a graceful fallback: auth just fails at runtime. A *missing* `JWT_SECRET` fails startup (no YAML fallback), but a *present-but-short* one doesn't.

The build passes with zero tests; no test classes exist yet. JUnit 5, MockK, Testcontainers, and `spring-security-test` are wired into `build.gradle.kts` for Phase 2.

---

<details>
<summary>Issues (3)</summary>

1. **JWT lazy key init** — `JwtService`'s HMAC key is initialized lazily; a present-but-short `JWT_SECRET` passes startup and throws `WeakKeyException` on the first auth call. Move `Keys.hmacShaKeyFor(...)` into an `init {}` block so a misconfigured key fails at bean construction.

2. **JwtService.isValid() trap** — catches all exceptions broadly (the pre-fix behavior), conflating expired and tampered tokens. Not called in Phase 1, but a Phase 2 auth service calling it in the refresh flow would misclassify expired tokens as invalid. Remove it or replace with split-catch matching the filter.

3. **Production CORS wildcard** — `application-prod.yml` does not override `jana.cors.allowed-origins`; production inherits `["*"]`. Add a commented placeholder or document in the README that `JANA_CORS_ALLOWED_ORIGINS` must be set before go-live.

</details>

---

<details>
<summary>Details</summary>

### JWT lazy key initialization

`JwtService` declares its signing key with `by lazy`, which means `Keys.hmacShaKeyFor(props.secret.toByteArray())` runs on the first call to `generateAccessToken`, `generateRefreshToken`, or `parseClaims` — not at bean construction. JJWT throws `WeakKeyException` for secrets shorter than 32 bytes. A placeholder value shorter than 32 bytes passes startup and produces a `WeakKeyException` on the first auth request, surfacing as an HTTP 500 rather than a boot failure. Moving the key derivation to an `init {}` block makes the validation eager and the failure immediate.

### JwtService.isValid() as Phase 2 trap

After the filter rewrite, `isValid()` is unreachable in the current codebase. It still catches a broad `Exception`, returning `false` for both expired and tampered tokens. If a Phase 2 auth service calls `isValid()` before `parseClaims()` to guard a refresh-token check, it would treat an expired refresh token as invalid rather than expired — the refresh endpoint would return a generic `TOKEN_INVALID` error instead of prompting re-authentication. Remove the method or rewrite it with separate catches matching the filter's behavior.

### Production CORS gap

`application-prod.yml` overrides SQL logging and log levels only. The CORS default (`["*"]`) carries through to production unless overridden at deploy time via `JANA_CORS_ALLOWED_ORIGINS` or a prod config file. The iteration 2 fix wired `CorsProperties` + `allowedOriginPatterns` correctly; the missing piece is a visible reminder — a commented-out example in `application-prod.yml` or a note in the README's env var table would prevent this from being silently missed during deployment.

### V1 schema: Flyway-enforced column ownership

The `users` table adds `full_name`, `avatar_url`, `provider`, and `provider_id` beyond the Phase 1 spec definition. Because `ddl-auto: validate` is active, Phase 2 and 3 entity classes mapped against `users` must include all four columns or startup fails. The migration comment documents the ownership contract: `full_name` lives on `users`, not on `student_profiles` or `teacher_profiles`.

</details>

---

<details>
<summary>Files changed</summary>

| File | Description |
|---|---|
| `build.gradle.kts` | Kotlin 2.1.10 / Spring Boot 3.3.5 full dependency set |
| `JanaApplication.kt` | Entry point with `@ConfigurationPropertiesScan` |
| `common/BaseEntity.kt` | JPA base entity — UUID PK, `created_at` / `updated_at` |
| `common/Exceptions.kt` | `ApiException` hierarchy, `ForbiddenException`, `ApiErrorResponse` |
| `common/GlobalExceptionHandler.kt` | `@RestControllerAdvice`; static 500 message |
| `common/EmailService.kt` | SMTP + NoOp email pair, conditional registration |
| `common/JsonbMapType.kt` | Hibernate custom type for JSONB-as-TEXT |
| `config/JanaProperties.kt` | FCM, Mail, Upload, Zoom, Gemini, CORS properties |
| `config/JwtProperties.kt` | JWT config with prefix `jana.jwt`; no-fallback secret |
| `config/JwtService.kt` | JWT generation and claim parsing |
| `config/JwtAuthFilter.kt` | Stateless filter with split expiry/tamper responses |
| `config/SecurityConfig.kt` | Filter chain, CORS, JSON 401/403 |
| `config/OpenApiConfig.kt` | 14 tags, two servers, `bearerAuth` scheme |
| `config/FcmConfig.kt` | Firebase Admin SDK initialization, graceful no-op |
| `config/WebConfig.kt` | Static file serving at `/files/**` |
| `application.yml` | Main config; JWT secret has no fallback |
| `application-dev.yml` | Dev overrides (show-sql, 24h token TTL) |
| `application-prod.yml` | Prod overrides (show-sql, log levels) |
| `db/migration/V1__init_foundation.sql` | users, refresh_tokens, email/password-reset token tables |
| `docker-compose.yml` | postgres:16-alpine, redis:7-alpine, app with healthcheck |
| `Dockerfile` | Multi-stage build (gradle 8.11 + temurin 21 JRE) |
| `.env.example` | All environment variables with safe defaults |
| `.gitignore` | `.env`, `firebase-service-account.json` excluded |
| `README.md` | Overview, stack, quick start, env ref, phase status |

[Full diff: `git -C d:\AndroidApps\JANA\jana-backend diff HEAD~1 HEAD`]

</details>
