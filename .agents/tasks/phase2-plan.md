# Phase 2 Implementation Plan — Authentication & Users

Target project: `d:\AndroidApps\JANA\jana-backend`
Reference project: `D:\AndroidApps\wearverse-backend` (package `com.wearverse`)
Root package: `com.jana` (never `com.jana.backend`)
API prefix: `/api/v1/`

---

## Exploration Summary

### Existing Phase 1 codebase (do not change these files)

| File | Notes |
|---|---|
| `JanaApplication.kt` | Has `@ConfigurationPropertiesScan` — all `@ConfigurationProperties` classes are auto-registered. `@EnableConfigurationProperties` on individual services is harmless but not strictly required. |
| `common/BaseEntity.kt` | UUID PK (`id`), `createdAt`, `updatedAt` via Hibernate timestamps. All new entities must extend this. |
| `common/Exceptions.kt` | `ApiException`, `NotFoundException`, `BadRequestException`, `UnauthorizedException`, `ConflictException`, `ForbiddenException`, `ApiErrorResponse`. Do not add new exception classes. |
| `common/GlobalExceptionHandler.kt` | Handles `ApiException`, `MethodArgumentNotValidException`, generic `Exception`. All 4xx/5xx from controllers flow here. |
| `common/EmailService.kt` | `SmtpEmailService` + `NoOpEmailService` with `@ConditionalOn…`. Already complete — do not touch. |
| `config/JanaProperties.kt` | Contains `MailProperties(fromAddress, fromName, otpTtlMinutes: Long)`. **Property names confirmed.** |
| `config/JwtProperties.kt` | `accessTokenTtlMinutes: Long`, `refreshTokenTtlDays: Long`. **Property names confirmed.** |
| `config/JwtService.kt` | Generates JWTs for both access and refresh tokens (refresh token is a JWT, not a random string). Already complete. |
| `config/JwtAuthFilter.kt` | When no `Authorization` header is present, passes through — `SecurityContext` ends up with `AnonymousAuthenticationToken`, principal = `"anonymousUser"`. |
| `config/SecurityConfig.kt` | **Already complete.** Already has all required `permitAll` rules. No changes needed. |

### V1 SQL schema — exact column names (Hibernate ddl-auto=validate enforces these)

**`users`**: `id`, `email` (UNIQUE NOT NULL), `password_hash` (nullable), `full_name` (nullable), `avatar_url`, `role` CHECK(`STUDENT|TEACHER|ADMIN`) DEFAULT `STUDENT`, `status` CHECK(`ACTIVE|SUSPENDED|DELETED`) DEFAULT `ACTIVE`, `email_verified` DEFAULT `FALSE`, `provider` DEFAULT `'LOCAL'`, `provider_id` (nullable), `created_at`, `updated_at`

**`refresh_tokens`**: `id`, `user_id` FK, `token_hash` UNIQUE, `expires_at`, `revoked` DEFAULT `FALSE`, `created_at`, `updated_at`

**`email_verification_tokens`**: `id`, `user_id` FK, `otp_hash`, `expires_at`, `used` DEFAULT `FALSE`, `created_at`, `updated_at`

**`password_reset_tokens`**: `id`, `user_id` FK, `otp_hash`, `expires_at`, `used` DEFAULT `FALSE`, `created_at`, `updated_at`

---

## Mismatches Between Spec and Actual Codebase

### MISMATCH-1: `full_name` in profile tables

**Conflict**: Spec section 5 (Database Design) lists `full_name` in both `student_profiles` and `teacher_profiles`. V1 SQL comment states: *"student_profiles and teacher_profiles MUST NOT redeclare full_name. The canonical full_name lives on the users table."*

**Resolution**: V2 migration does NOT add `full_name` to either profile table. Neither `StudentProfile` nor `TeacherProfile` entity has a `fullName` field. Spec phrases like `StudentProfile(user OneToOne, fullName, …)` describe what the response DTO exposes (pulled from `user.fullName`), not a column on the profile table. The V1 comment is authoritative because it was written as an explicit constraint after phase 1 schema was finalized.

### MISMATCH-2: `POST /api/v1/auth/**` is `permitAll` — authenticated verify-email/resend-verification endpoints

**Conflict**: Spec marks `verify-email` and `resend-verification` as *authenticated* (they require a valid JWT to identify the caller). Existing `SecurityConfig` has `.requestMatchers(HttpMethod.POST, "/api/v1/auth/**").permitAll()`. Spec also says **"change nothing else"** in SecurityConfig.

**Resolution**: Do not change SecurityConfig. The `JwtAuthFilter` still runs and sets `SecurityContext` when a valid JWT is present. When no JWT is present, `SecurityContext` holds `AnonymousAuthenticationToken` with `principal = "anonymousUser"`. Use a **nullable extension function** in `AuthController`:

```kotlin
private fun Authentication?.userId(): UUID {
    if (this == null || !isAuthenticated || principal == "anonymousUser") {
        throw UnauthorizedException("Authentication required. Please log in.")
    }
    return UUID.fromString(principal as String)
}
```

Controller methods: `fun verifyEmail(auth: Authentication?, ...)` — calling `auth.userId()` on anonymous/null auth throws `UnauthorizedException` (401 via `GlobalExceptionHandler`).

### MISMATCH-3: `GET /api/v1/teachers/{id}` path pattern matches `/api/v1/teachers/me`

**Conflict**: Spring Security's `PathPatternParser` treats `{id}` as a URI template variable matching any single path segment, so `GET /api/v1/teachers/me` is `permitAll` at the HTTP layer. Spec says "verify; /me endpoints must not be accidentally public."

**Resolution**: No SecurityConfig change required. `GET /api/v1/teachers/me` on the controller carries `@PreAuthorize("hasRole('TEACHER')")`. Spring MVC routes exact `/me` before the pattern `/{id}` (exact match wins). Method security rejects non-TEACHER callers with `AccessDeniedException` → 403 via `accessDeniedHandler`. The endpoint is **not** accidentally public — no data is served to unauthorized users. The 403 (instead of 401) for unauthenticated callers is a known, acceptable trade-off of the existing SecurityConfig design.

### MISMATCH-4: `application-test.yml` is minimal

**Current**: only has `spring.flyway.locations`. **Required**: JWT secret, mail properties, `ddl-auto: none`, `flyway.enabled: true`. With Testcontainers `@ServiceConnection`, the datasource connection is auto-injected; env-var fallbacks in YAML are for non-Docker environments.

**Resolution**: Expand `application-test.yml` as specified in Item 2.

### MISMATCH-5: `RefreshTokenRepository` missing `deleteAllByUserId`

**Conflict**: Wearverse `AuthRepositories.kt` does not have this method. JANA spec requires it in `RefreshTokenRepository` for use in `resetPassword` to terminate all sessions.

**Resolution**: Add `deleteAllByUserId` to `RefreshTokenRepository`, `PasswordResetTokenRepository`, and `EmailVerificationTokenRepository`. Use `@Modifying @Query("DELETE FROM ... WHERE ...")` (not a plain derived method) to issue a single bulk DELETE statement instead of a fetch-then-delete loop.

### MISMATCH-6: `UserSummary` needs JANA-specific fields

**Conflict**: Wearverse `UserSummary` has `cartCount`, `wishlistCount`, `orderCount`, `unreadNotificationsCount` — none relevant to JANA. JANA spec requires: `id, email, fullName, avatarUrl, role, status, emailVerified, profileComplete`.

**Resolution**: Create a fresh JANA-specific `UserSummary` with those 8 fields. `profileComplete` is computed inside `issueTokens` by querying `studentRepository.existsByUserId` / `teacherRepository.existsByUserId` depending on the user's role. Both repositories are injected into `AuthService`.

### MISMATCH-7: `GoogleLoginRequest` needs a `role` field

**Conflict**: Wearverse `GoogleLoginRequest` has no `role` field. JANA spec requires new OAuth users to specify their role (STUDENT or TEACHER) at sign-up time.

**Resolution**: Add `val role: UserRole = UserRole.STUDENT` to `GoogleLoginRequest`. This field is used only when creating a **new** user; existing users keep their existing role. ADMIN role via Google login → throw `BadRequestException`.

### MISMATCH-8: `register` must block ADMIN; `login` must check status

**Conflict**: Wearverse `register` has no role restriction, and `login` has no status check.

**Resolution**: In `AuthService.register`: if `request.role == UserRole.ADMIN` throw `BadRequestException("Cannot register with ADMIN role")`. In `AuthService.login`: if `user.status != UserStatus.ACTIVE` throw `UnauthorizedException("Account is suspended or deleted")`.

### MISMATCH-9: `resetPassword` token revocation

**Conflict**: Wearverse iterates `findAll()` looking for unrevoked tokens — N+1 problem. JANA spec says "revoke all refresh tokens."

**Resolution**: Call `refreshTokenRepository.deleteAllByUserId(user.id!!)` in `resetPassword`. Deleting is equivalent to revoking (token not found = cannot be used).

### MISMATCH-10: YAML property key casing for tests

**Confirmed**: Spring Boot relaxed binding maps YAML kebab-case to Kotlin camelCase. YAML keys to use: `access-token-ttl-minutes`, `refresh-token-ttl-days`, `from-address`, `from-name`, `otp-ttl-minutes`. All match the confirmed property class field names.

---

## Implementation Plan

- [ ] 1. **V2 Flyway Migration — `student_profiles`, `teacher_profiles`, `device_tokens`**

      Create the three tables that Phase 2 entities will map to. Column names must exactly match what Hibernate will derive from entity field names and `@Column(name=...)` annotations. The V2 migration may run before entities are compiled, but ddl-auto=validate will check consistency at application startup.

      Files: `src/main/resources/db/migration/V2__user_profiles.sql`

      Content:
      ```sql
      -- student_profiles: no full_name column per V1 comment
      CREATE TABLE student_profiles (
          id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
          user_id            UUID         NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
          profile_image      TEXT,
          timezone           VARCHAR(50)  NOT NULL DEFAULT 'UTC',
          preferred_language VARCHAR(20)  NOT NULL DEFAULT 'en',
          bio                TEXT,
          created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
          updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
      );
      CREATE INDEX idx_student_profiles_user_id ON student_profiles(user_id);

      -- teacher_profiles: no full_name column per V1 comment
      CREATE TABLE teacher_profiles (
          id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
          user_id          UUID          NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
          bio              TEXT,
          profile_image    TEXT,
          qualifications   TEXT,
          experience_years INT,
          timezone         VARCHAR(50)   NOT NULL DEFAULT 'UTC',
          approval_status  VARCHAR(20)   NOT NULL DEFAULT 'PENDING'
                                         CHECK (approval_status IN ('PENDING','APPROVED','SUSPENDED')),
          average_rating   NUMERIC(3,2),
          created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
          updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
      );
      CREATE INDEX idx_teacher_profiles_user_id ON teacher_profiles(user_id);

      -- device_tokens: partial unique index covers only active tokens
      CREATE TABLE device_tokens (
          id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
          user_id    UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          token      VARCHAR(500) NOT NULL,
          is_active  BOOLEAN      NOT NULL DEFAULT TRUE,
          platform   VARCHAR(20)  NOT NULL,
          created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
          updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
      );
      CREATE INDEX idx_device_tokens_user_id ON device_tokens(user_id);
      CREATE UNIQUE INDEX idx_device_tokens_token_active ON device_tokens(token) WHERE is_active = TRUE;
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes (no Kotlin changes in this step).

- [ ] 2. **Expand `application-test.yml`**

      Replace the minimal file with full test configuration. `@ServiceConnection` from Testcontainers auto-overrides the datasource at runtime; the YAML values are fallbacks for environments without Docker.

      Files: `src/test/resources/application-test.yml`

      ```yaml
      spring:
        datasource:
          url:      ${TEST_DB_URL:jdbc:postgresql://localhost:5432/jana_test}
          username: ${TEST_DB_USER:jana}
          password: ${TEST_DB_PASSWORD:jana_dev}
        jpa:
          hibernate:
            ddl-auto: none        # Flyway handles schema; Hibernate must not auto-create
        flyway:
          enabled: true
          locations: classpath:db/migration
        mail:
          host: ""                # disables SmtpEmailService → NoOpEmailService active in tests

      jana:
        jwt:
          secret: test-secret-key-that-is-long-enough-for-testing-purposes
          access-token-ttl-minutes: 15
          refresh-token-ttl-days: 1
        mail:
          from-address: test@jana.com
          from-name: JANA Test
          otp-ttl-minutes: 10
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 3. **Auth Entities — User, RefreshToken, PasswordResetToken, EmailVerificationToken**

      Create the four JPA entities mapped exactly to the V1 schema tables. All column names, nullability, and enum string values must match V1 CHECK constraints precisely. Incorrect enum values or missing `@Column(name=...)` annotations cause Hibernate validation failures at startup.

      Files:
      - `src/main/kotlin/com/jana/auth/User.kt`
      - `src/main/kotlin/com/jana/auth/RefreshToken.kt`
      - `src/main/kotlin/com/jana/auth/PasswordResetToken.kt`

      **`User.kt`** — enums and entity in one file:
      ```
      enum class UserRole { STUDENT, TEACHER, ADMIN }         // matches CHECK constraint
      enum class UserStatus { ACTIVE, SUSPENDED, DELETED }    // matches CHECK constraint
      enum class AuthProvider { LOCAL, GOOGLE }

      @Entity @Table(name = "users")
      class User(
          @Column(nullable = false, unique = true)
          var email: String,
          @Column(name = "password_hash") var passwordHash: String? = null,
          @Column(name = "full_name") var fullName: String? = null,
          @Column(name = "avatar_url") var avatarUrl: String? = null,
          @Enumerated(EnumType.STRING)
          @Column(nullable = false) var role: UserRole = UserRole.STUDENT,
          @Enumerated(EnumType.STRING)
          @Column(nullable = false) var status: UserStatus = UserStatus.ACTIVE,
          @Column(name = "email_verified", nullable = false) var emailVerified: Boolean = false,
          @Enumerated(EnumType.STRING)
          @Column(nullable = false) var provider: AuthProvider = AuthProvider.LOCAL,
          @Column(name = "provider_id") var providerId: String? = null
      ) : BaseEntity()
      ```

      **`RefreshToken.kt`** — maps to `refresh_tokens`:
      ```
      @Entity @Table(name = "refresh_tokens")
      class RefreshToken(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false) var user: User,
          @Column(name = "token_hash", nullable = false, unique = true) var tokenHash: String,
          @Column(name = "expires_at", nullable = false) var expiresAt: Instant,
          var revoked: Boolean = false
      ) : BaseEntity()
      ```

      **`PasswordResetToken.kt`** — both token classes in one file:
      ```
      @Entity @Table(name = "password_reset_tokens")
      class PasswordResetToken(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false) var user: User,
          @Column(name = "otp_hash", nullable = false) var otpHash: String,
          @Column(name = "expires_at", nullable = false) var expiresAt: Instant,
          var used: Boolean = false
      ) : BaseEntity()

      @Entity @Table(name = "email_verification_tokens")
      class EmailVerificationToken(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false) var user: User,
          @Column(name = "otp_hash", nullable = false) var otpHash: String,
          @Column(name = "expires_at", nullable = false) var expiresAt: Instant,
          var used: Boolean = false
      ) : BaseEntity()
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 4. **Auth Repositories**

      Create the four Spring Data JPA repository interfaces. Use `@Modifying @Query` for all bulk-delete operations to issue a single SQL DELETE instead of a fetch-then-delete loop. Import `@Param` from `org.springframework.data.repository.query.Param`.

      Files: `src/main/kotlin/com/jana/auth/AuthRepositories.kt`

      ```kotlin
      interface UserRepository : JpaRepository<User, UUID> {
          fun findByEmail(email: String): Optional<User>
          fun existsByEmail(email: String): Boolean
          fun findByProviderAndProviderId(provider: AuthProvider, providerId: String): Optional<User>
      }

      interface RefreshTokenRepository : JpaRepository<RefreshToken, UUID> {
          fun findByTokenHash(tokenHash: String): Optional<RefreshToken>
          @Modifying
          @Query("DELETE FROM RefreshToken r WHERE r.user.id = :userId")
          fun deleteAllByUserId(@Param("userId") userId: UUID)
      }

      interface PasswordResetTokenRepository : JpaRepository<PasswordResetToken, UUID> {
          fun findTopByUserIdOrderByCreatedAtDesc(userId: UUID): Optional<PasswordResetToken>
          @Modifying
          @Query("DELETE FROM PasswordResetToken t WHERE t.user.id = :userId")
          fun deleteAllByUserId(@Param("userId") userId: UUID)
      }

      interface EmailVerificationTokenRepository : JpaRepository<EmailVerificationToken, UUID> {
          fun findTopByUserIdOrderByCreatedAtDesc(userId: UUID): Optional<EmailVerificationToken>
          @Modifying
          @Query("DELETE FROM EmailVerificationToken t WHERE t.user.id = :userId")
          fun deleteAllByUserId(@Param("userId") userId: UUID)
      }
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 5. **Student and Teacher Entities + Repositories**

      These entities and repositories must exist **before** `AuthService` (Item 7) because `AuthService.issueTokens` injects their repositories to compute `profileComplete`. They also serve the student/teacher profile feature in Items 9–10.

      Files:
      - `src/main/kotlin/com/jana/student/StudentProfile.kt`
      - `src/main/kotlin/com/jana/student/StudentRepository.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherProfile.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherRepository.kt`

      **`StudentProfile.kt`** — maps to `student_profiles`:
      ```
      @Entity @Table(name = "student_profiles")
      class StudentProfile(
          @OneToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false, unique = true)
          var user: User,
          @Column(name = "profile_image") var profileImage: String? = null,
          @Column(nullable = false) var timezone: String = "UTC",
          @Column(name = "preferred_language", nullable = false) var preferredLanguage: String = "en",
          @Column(columnDefinition = "TEXT") var bio: String? = null
          // NO fullName field — lives on users.full_name per MISMATCH-1
      ) : BaseEntity()
      ```

      **`StudentRepository.kt`**:
      ```kotlin
      interface StudentRepository : JpaRepository<StudentProfile, UUID> {
          fun findByUserId(userId: UUID): Optional<StudentProfile>
          fun existsByUserId(userId: UUID): Boolean
      }
      ```

      **`TeacherProfile.kt`** — `TeacherApprovalStatus` enum + entity in same file:
      ```
      enum class TeacherApprovalStatus { PENDING, APPROVED, SUSPENDED }  // matches CHECK constraint

      @Entity @Table(name = "teacher_profiles")
      class TeacherProfile(
          @OneToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false, unique = true)
          var user: User,
          @Column(columnDefinition = "TEXT") var bio: String? = null,
          @Column(name = "profile_image") var profileImage: String? = null,
          @Column(columnDefinition = "TEXT") var qualifications: String? = null,
          @Column(name = "experience_years") var experienceYears: Int? = null,
          @Column(nullable = false) var timezone: String = "UTC",
          @Enumerated(EnumType.STRING)
          @Column(name = "approval_status", nullable = false)
          var approvalStatus: TeacherApprovalStatus = TeacherApprovalStatus.PENDING,
          @Column(name = "average_rating", precision = 3, scale = 2)
          var averageRating: BigDecimal? = null
          // NO fullName field — lives on users.full_name per MISMATCH-1
      ) : BaseEntity()
      ```

      **`TeacherRepository.kt`**:
      ```kotlin
      interface TeacherRepository : JpaRepository<TeacherProfile, UUID> {
          fun findByUserId(userId: UUID): Optional<TeacherProfile>
          fun existsByUserId(userId: UUID): Boolean
          fun findAllByApprovalStatus(status: TeacherApprovalStatus, pageable: Pageable): Page<TeacherProfile>
      }
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 6. **Auth DTOs**

      Create JANA-specific DTOs. `UserSummary` is completely different from wearverse — no cart/wishlist fields. All validation annotations use `@field:` prefix to target the backing field (required for Kotlin data classes with Jakarta Validation).

      Files: `src/main/kotlin/com/jana/auth/AuthDtos.kt`

      Declarations (all in this file):
      - `RegisterRequest(@field:Email email, @field:NotBlank fullName, @field:Size(min=8) password, role: UserRole = STUDENT)`
      - `LoginRequest(@field:Email email, @field:NotBlank password)`
      - `GoogleLoginRequest(@field:NotBlank providerId, @field:Email email, fullName: String? = null, avatarUrl: String? = null, role: UserRole = STUDENT)` — role used only for new users
      - `RefreshRequest(@field:NotBlank refreshToken)`
      - `ForgotPasswordRequest(@field:Email email)`
      - `ResetPasswordRequest(@field:Email email, @field:NotBlank otp, @field:Size(min=8) newPassword)`
      - `VerifyEmailRequest(@field:NotBlank otp)`
      - `UserSummary(id: UUID, email, fullName, avatarUrl, role: UserRole, status: UserStatus, emailVerified: Boolean, profileComplete: Boolean)` — `status` and `profileComplete` are JANA-specific additions
      - `AuthResponse(accessToken, refreshToken, user: UserSummary, isNewUser: Boolean = false)`
      - Extension: `fun User.toSummary(profileComplete: Boolean): UserSummary` — maps fields; never includes `passwordHash` or `tokenHash`

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 7. **AuthService**

      Implement the full service. Adapt wearverse `AuthService` for JANA's differences (role-aware registration, status check on login, Google login with role, JANA-branded emails). Keep all private helper names consistent with the spec.

      Files: `src/main/kotlin/com/jana/auth/AuthService.kt`

      Class declaration:
      ```kotlin
      @Service
      @EnableConfigurationProperties(MailProperties::class)
      class AuthService(
          private val userRepository: UserRepository,
          private val refreshTokenRepository: RefreshTokenRepository,
          private val passwordResetTokenRepository: PasswordResetTokenRepository,
          private val emailVerificationTokenRepository: EmailVerificationTokenRepository,
          private val studentRepository: StudentRepository,
          private val teacherRepository: TeacherRepository,
          private val passwordEncoder: PasswordEncoder,
          private val jwtService: JwtService,
          private val jwtProperties: JwtProperties,
          private val mailProperties: MailProperties,
          private val emailService: EmailService
      )
      ```

      **`register(request: RegisterRequest): AuthResponse` — `@Transactional`**
      1. `if (request.role == UserRole.ADMIN) throw BadRequestException("Cannot register with ADMIN role")`
      2. `if (userRepository.existsByEmail(request.email)) throw ConflictException("An account with this email already exists")`
      3. Create and save `User(email, passwordHash=BCrypt, fullName, role, provider=LOCAL)`
      4. Auto-create profile: STUDENT → `studentRepository.save(StudentProfile(user=user))`; TEACHER → `teacherRepository.save(TeacherProfile(user=user, approvalStatus=PENDING))`
      5. Call `sendVerificationOtp(user)`
      6. Return `issueTokens(user, isNewUser=true)`

      **`login(request: LoginRequest): AuthResponse`** (no `@Transactional` — read-only)
      1. `findByEmail` → `orElseThrow { UnauthorizedException("Invalid email or password") }`
      2. `if (user.status != UserStatus.ACTIVE) throw UnauthorizedException("Account is suspended or deleted")`
      3. `user.passwordHash == null` → `UnauthorizedException("This account uses social sign-in")`
      4. `!passwordEncoder.matches(request.password, hash)` → `UnauthorizedException("Invalid email or password")`
      5. Return `issueTokens(user, isNewUser=false)`

      **`loginWithGoogle(request: GoogleLoginRequest): AuthResponse` — `@Transactional`**
      - Delegate to `findOrCreateOAuthUser(GOOGLE, request.providerId, request.email, request.fullName, request.avatarUrl, request.role)` returning `Pair<User, Boolean>`
      - Return `issueTokens(user, isNew)`

      **`findOrCreateOAuthUser(...): Pair<User, Boolean>` — private `@Transactional`**
      - If `role == ADMIN` → `throw BadRequestException("Cannot register as ADMIN via social login")`
      - Existing by provider+providerId → update null name/avatar, return `(user, false)`
      - Existing by email → update `providerId`, set `emailVerified=true`, return `(user, false)`
      - New user → `userRepository.save(User(email, fullName, avatarUrl, provider, providerId, emailVerified=true, role=role))`, create appropriate profile (`StudentProfile` or `TeacherProfile(approvalStatus=PENDING)`), return `(user, true)`

      **`refresh(request: RefreshRequest): AuthResponse` — `@Transactional`**
      1. `jwtService.isValid(request.refreshToken)` → else `UnauthorizedException`
      2. `parseClaims`; `claims["type"] != "refresh"` → `UnauthorizedException("Not a refresh token")`
      3. `hashToken(request.refreshToken)` → `findByTokenHash` → `orElseThrow UnauthorizedException`
      4. `stored.revoked || stored.expiresAt.isBefore(Instant.now())` → `UnauthorizedException`
      5. `stored.revoked = true; save(stored)`
      6. Return `issueTokens(stored.user)`

      **`logout(refreshToken: String)` — `@Transactional`**
      - `hashToken`, `findByTokenHash`, `ifPresent { it.revoked = true; save(it) }`

      **`forgotPassword(request: ForgotPasswordRequest)` — `@Transactional`**
      - Silent no-op if unknown email (always returns void — prevents user enumeration)
      - Skip if `user.provider != AuthProvider.LOCAL` (social users have no password)
      - `passwordResetTokenRepository.deleteAllByUserId(user.id!!)`
      - `val otp = generateOtp(); save PasswordResetToken(user, hashOtp(otp), now + otpTtlMinutes)`
      - `emailService.sendOtp(user.email, user.fullName, otp, "JANA — Reset Your Password", passwordResetEmailHtml(...))`

      **`resetPassword(request: ResetPasswordRequest): AuthResponse` — `@Transactional`**
      1. Find user by email → `orElseThrow BadRequestException("Invalid request")`
      2. Find latest token → `orElseThrow BadRequestException("No reset request found")`
      3. Check `used`, `expiresAt`, `hashOtp(request.otp) == token.otpHash` → `BadRequestException` on failure
      4. `user.passwordHash = passwordEncoder.encode(request.newPassword); save user`
      5. `token.used = true; save token`
      6. `refreshTokenRepository.deleteAllByUserId(user.id!!)` — revoke all sessions
      7. Return `issueTokens(user)`

      **`verifyEmail(userId: UUID, request: VerifyEmailRequest)` — `@Transactional`**
      1. Find user → `orElseThrow NotFoundException`; if `emailVerified` → `BadRequestException("Email already verified")`
      2. Find latest verification token → `orElseThrow BadRequestException("No verification request found")`
      3. Check `used`, `expiresAt`, OTP hash → `BadRequestException` on failure
      4. `user.emailVerified = true; save; token.used = true; save`

      **`resendVerification(userId: UUID)` — `@Transactional`**
      1. Find user; if `emailVerified` → `BadRequestException("Email already verified")`
      2. `emailVerificationTokenRepository.deleteAllByUserId(userId)`
      3. `sendVerificationOtp(user)`

      **Private helpers**:
      - `issueTokens(user: User, isNewUser: Boolean = false): AuthResponse` — generate JWT access + refresh tokens, persist `RefreshToken(user, hashToken(refresh), Instant.now().plusSeconds(jwtProperties.refreshTokenTtlDays * 24 * 60 * 60))`, compute `profileComplete = when(user.role) { STUDENT -> studentRepository.existsByUserId(user.id!!); TEACHER -> teacherRepository.existsByUserId(user.id!!); ADMIN -> true }`, return `AuthResponse`
      - `sendVerificationOtp(user: User)` — `emailVerificationTokenRepository.deleteAllByUserId(user.id!!)`, generate OTP, save `EmailVerificationToken`, call `emailService.sendOtp` with `verificationEmailHtml`
      - `hashToken(token: String): String` — `MessageDigest.getInstance("SHA-256").digest(token.toByteArray()) |> Base64.getEncoder().encodeToString`
      - `hashOtp(otp: String): String` — same algorithm as `hashToken`
      - `generateOtp(): String` — `String.format("%06d", SecureRandom().nextInt(1_000_000))`
      - `passwordResetEmailHtml(name: String, otp: String, ttlMinutes: Long): String` — JANA-branded HTML (replace "WearVerse" with "JANA")
      - `verificationEmailHtml(name: String, otp: String, ttlMinutes: Long): String` — JANA-branded HTML

      **Never store or log plaintext OTPs.** The `otp` variable must not appear in any log statement.

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 8. **AuthController**

      Thin controller delegating everything to `AuthService`. All endpoints under `/api/v1/auth`. The nullable `Authentication?.userId()` extension handles MISMATCH-2.

      Files: `src/main/kotlin/com/jana/auth/AuthController.kt`

      File-level private extension (not inside the class):
      ```kotlin
      private fun Authentication?.userId(): UUID {
          if (this == null || !isAuthenticated || principal == "anonymousUser") {
              throw UnauthorizedException("Authentication required. Please log in.")
          }
          return UUID.fromString(principal as String)
      }
      ```

      Class: `@RestController @RequestMapping("/api/v1/auth") @Tag(name="Auth")`

      Endpoints — all annotated with `@Operation(summary=...)`:

      | Annotation | Path | Body/Auth | Response |
      |---|---|---|---|
      | `@PostMapping("/register")` | — | `@Valid RegisterRequest` | `ResponseEntity<AuthResponse>` 200 |
      | `@PostMapping("/login")` | — | `@Valid LoginRequest` | `ResponseEntity<AuthResponse>` 200 |
      | `@PostMapping("/google")` | — | `@Valid GoogleLoginRequest` | `ResponseEntity<AuthResponse>` 200 |
      | `@PostMapping("/refresh")` | — | `@Valid RefreshRequest` | `ResponseEntity<AuthResponse>` 200 |
      | `@PostMapping("/logout")` | — | `@Valid RefreshRequest` | `ResponseEntity<Void>` 204 |
      | `@PostMapping("/forgot-password")` | — | `@Valid ForgotPasswordRequest` | `ResponseEntity<Void>` 200 (always) |
      | `@PostMapping("/reset-password")` | — | `@Valid ResetPasswordRequest` | `ResponseEntity<AuthResponse>` 200 |
      | `@PostMapping("/verify-email")` | — | `auth: Authentication?`, `@Valid VerifyEmailRequest` | `ResponseEntity<Void>` 200 |
      | `@PostMapping("/resend-verification")` | — | `auth: Authentication?` | `ResponseEntity<Void>` 200 |

      `verify-email` and `resend-verification` call `auth.userId()` (nullable extension) which throws `UnauthorizedException` for anonymous callers.

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 9. **Student Module — DTOs, Service, Controller**

      Complete the student profile module. `getMyProfile` auto-creates the profile if missing (defensive guard — register already creates it, but handles data-migration edge cases). Pull `fullName`, `avatarUrl`, `email`, `emailVerified` from `User` via the `@OneToOne` relationship.

      Files:
      - `src/main/kotlin/com/jana/student/StudentDtos.kt`
      - `src/main/kotlin/com/jana/student/StudentService.kt`
      - `src/main/kotlin/com/jana/student/StudentController.kt`

      **`StudentDtos.kt`**:
      ```kotlin
      data class StudentProfileResponse(
          val userId: UUID,
          val email: String,
          val fullName: String?,         // from User.fullName
          val avatarUrl: String?,         // from User.avatarUrl
          val profileImage: String?,
          val timezone: String,
          val preferredLanguage: String,
          val bio: String?,
          val emailVerified: Boolean
      )

      data class UpdateStudentProfileRequest(
          val fullName: String? = null,
          val avatarUrl: String? = null,
          val profileImage: String? = null,
          val timezone: String? = null,
          val preferredLanguage: String? = null,
          val bio: String? = null
      )
      ```

      **`StudentService.kt`**:
      - `@Service`, constructor-inject `StudentRepository`, `UserRepository`
      - `getMyProfile(userId: UUID): StudentProfileResponse` — `findByUserId` or create new `StudentProfile(user)` if absent, return DTO
      - `updateMyProfile(userId: UUID, req: UpdateStudentProfileRequest): StudentProfileResponse` — `@Transactional`, update non-null fields on `StudentProfile`, also update `User.fullName` and `User.avatarUrl` if provided, save both, return updated DTO

      **`StudentController.kt`**:
      ```kotlin
      @RestController @RequestMapping("/api/v1/students") @Tag(name="Students")
      class StudentController(private val studentService: StudentService)

      private fun Authentication.userId() = UUID.fromString(principal as String)
      ```
      - `GET /me` — `@PreAuthorize("hasRole('STUDENT')")`, returns `StudentProfileResponse`
      - `PUT /me` — `@PreAuthorize("hasRole('STUDENT')")`, `@Valid @RequestBody UpdateStudentProfileRequest`, returns `StudentProfileResponse`

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 10. **Teacher Module — DTOs, Service, Controller**

      The teacher controller handles both authenticated `/me` endpoints (TEACHER role) and public catalogue endpoints (permitAll via SecurityConfig). Spring MVC routes exact `/me` before `/{id}` pattern.

      Files:
      - `src/main/kotlin/com/jana/teacher/TeacherDtos.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherService.kt`
      - `src/main/kotlin/com/jana/teacher/TeacherController.kt`

      **`TeacherDtos.kt`**:
      ```kotlin
      // Authenticated — full profile for the teacher themselves
      data class TeacherProfileResponse(
          val userId: UUID,
          val email: String,
          val fullName: String?,              // from User.fullName
          val avatarUrl: String?,
          val bio: String?,
          val profileImage: String?,
          val qualifications: String?,
          val experienceYears: Int?,
          val timezone: String,
          val approvalStatus: TeacherApprovalStatus,
          val averageRating: BigDecimal?,
          val emailVerified: Boolean
      )

      data class UpdateTeacherProfileRequest(
          val fullName: String? = null,
          val avatarUrl: String? = null,
          val bio: String? = null,
          val profileImage: String? = null,
          val qualifications: String? = null,
          val experienceYears: Int? = null,
          val timezone: String? = null
          // approvalStatus and averageRating are not user-editable
      )

      // Public — truncated view for student-facing catalogue
      data class TeacherSummaryResponse(
          val userId: UUID,
          val fullName: String?,
          val avatarUrl: String?,
          val bio: String?,
          val profileImage: String?,
          val experienceYears: Int?,
          val averageRating: BigDecimal?,
          val timezone: String
      )
      ```

      **`TeacherService.kt`**:
      - `@Service`, constructor-inject `TeacherRepository`, `UserRepository`
      - `getMyProfile(userId: UUID): TeacherProfileResponse` — find or create `TeacherProfile(user, approvalStatus=PENDING)` if absent, return full DTO
      - `updateMyProfile(userId: UUID, req: UpdateTeacherProfileRequest): TeacherProfileResponse` — `@Transactional`, update non-null fields, also update `User.fullName` and `User.avatarUrl`, save both, return updated DTO
      - `getPublicProfile(userId: UUID): TeacherSummaryResponse` — find teacher by user ID, throw `NotFoundException` if not found or `approvalStatus != APPROVED`
      - `listApprovedTeachers(pageable: Pageable): Page<TeacherSummaryResponse>` — `findAllByApprovalStatus(APPROVED, pageable).map { toSummary(it) }`

      **`TeacherController.kt`**:
      ```kotlin
      @RestController @RequestMapping("/api/v1/teachers") @Tag(name="Teachers")
      class TeacherController(private val teacherService: TeacherService)

      private fun Authentication.userId() = UUID.fromString(principal as String)
      ```
      - `GET /me` — `@PreAuthorize("hasRole('TEACHER')")`, returns `TeacherProfileResponse`
      - `PUT /me` — `@PreAuthorize("hasRole('TEACHER')")`, returns `TeacherProfileResponse`
      - `GET /` (or empty path on class) — public, paginated `Page<TeacherSummaryResponse>` with `@RequestParam page: Int = 0, size: Int = 20`
      - `GET /{id}` — public, `@PathVariable id: UUID`, returns `TeacherSummaryResponse`

      Note: `GET /me` matches before `GET /{id}` in Spring MVC routing. `@PreAuthorize("hasRole('TEACHER')")` protects the /me endpoint (see MISMATCH-3).

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 11. **User Module — DeviceToken entity, repository, DTOs, controller**

      Device token management for push notifications. The `POST` endpoint upserts (reactivates if token exists); `DELETE` deactivates. No service class needed — the controller delegates directly to the repository (operations are simple enough).

      Files:
      - `src/main/kotlin/com/jana/user/DeviceToken.kt`
      - `src/main/kotlin/com/jana/user/DeviceTokenRepository.kt`
      - `src/main/kotlin/com/jana/user/UserDtos.kt`
      - `src/main/kotlin/com/jana/user/UserController.kt`

      **`DeviceToken.kt`** — maps to `device_tokens`:
      ```
      @Entity @Table(name = "device_tokens")
      class DeviceToken(
          @ManyToOne(fetch = FetchType.LAZY)
          @JoinColumn(name = "user_id", nullable = false) var user: User,
          @Column(nullable = false) var token: String,
          @Column(name = "is_active", nullable = false) var isActive: Boolean = true,
          @Column(nullable = false) var platform: String
      ) : BaseEntity()
      ```

      **`DeviceTokenRepository.kt`**:
      ```kotlin
      interface DeviceTokenRepository : JpaRepository<DeviceToken, UUID> {
          fun findByToken(token: String): Optional<DeviceToken>
          fun findAllByUserIdAndIsActiveTrue(userId: UUID): List<DeviceToken>
      }
      ```

      **`UserDtos.kt`**:
      ```kotlin
      data class RegisterDeviceRequest(
          @field:NotBlank val token: String,
          @field:NotBlank @field:Pattern(regexp = "ANDROID|IOS|WEB") val platform: String
      )
      ```

      **`UserController.kt`** — authenticated, no role restriction:
      ```kotlin
      @RestController @RequestMapping("/api/v1/users") @Tag(name="Users")
      class UserController(
          private val deviceTokenRepository: DeviceTokenRepository,
          private val userRepository: UserRepository
      )
      private fun Authentication.userId() = UUID.fromString(principal as String)
      ```
      - `POST /device-token` — register/reactivate token; upsert by token string: if exists set `user=currentUser`, `isActive=true`; else save new `DeviceToken`; return 200
      - `DELETE /device-token?token=...` — `@RequestParam token: String`; `findByToken(token).ifPresent { it.isActive = false; save }` return 204

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes.

- [ ] 12. **Admin Module — DTOs, Controller**

      Admin-only user management. `hasRole('ADMIN')` at class level (applies to all methods). The teacher-approval endpoint requires `TeacherRepository`. Use Spring Data JPA's `findAll(pageable)` for the user list.

      Files:
      - `src/main/kotlin/com/jana/admin/AdminUserDtos.kt`
      - `src/main/kotlin/com/jana/admin/AdminUserController.kt`

      **`AdminUserDtos.kt`**:
      ```kotlin
      data class AdminUserResponse(
          val id: UUID,
          val email: String,
          val fullName: String?,
          val avatarUrl: String?,
          val role: UserRole,
          val status: UserStatus,
          val emailVerified: Boolean,
          val provider: AuthProvider,
          val createdAt: Instant?
          // passwordHash NEVER included
      )

      data class ChangeRoleRequest(
          @field:NotNull val role: UserRole
      )

      data class ChangeStatusRequest(
          @field:NotNull val status: UserStatus
      )
      ```

      **`AdminUserController.kt`**:
      ```kotlin
      @RestController
      @RequestMapping("/api/v1/admin")
      @PreAuthorize("hasRole('ADMIN')")
      @Tag(name = "Admin")
      class AdminUserController(
          private val userRepository: UserRepository,
          private val teacherRepository: TeacherRepository
      )
      ```

      Endpoints:
      - `GET /users?page=0&size=20` — `findAll(PageRequest.of(page, size, Sort.by("createdAt").descending()))`, map to `AdminUserResponse`, return `Page<AdminUserResponse>`
      - `GET /users/{id}` — `findById` → `orElseThrow NotFoundException`, return `AdminUserResponse`
      - `PUT /users/{id}/role` — `@Valid @RequestBody ChangeRoleRequest`; find user, `user.role = req.role`, save, return updated `AdminUserResponse`
      - `PUT /users/{id}/status` — `@Valid @RequestBody ChangeStatusRequest`; find user, `user.status = req.status`, save, return updated `AdminUserResponse`
      - `PUT /teachers/{id}/approve` — `{id}` is the **user ID**; find `TeacherProfile` by `userId` → `orElseThrow NotFoundException`, set `approvalStatus = APPROVED`, save, return 200 with `TeacherProfileResponse` (or a simple `{"message":"Teacher approved"}` map response)

      Note: Changing a user's role to ADMIN via the API is intentional (admin-only action). No additional guard needed — only ADMINs can call this.

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — passes; full build still clean.

- [ ] 13. **Unit Tests — `AuthServiceTest` (MockK)**

      Pure unit tests with no Spring context. Use `mockk<T>()` for all dependencies. All 10 test cases must pass. Test file location: `src/test/kotlin/com/jana/auth/AuthServiceTest.kt`.

      Files: `src/test/kotlin/com/jana/auth/AuthServiceTest.kt`

      Test cases (all `@Test` in a `@ExtendWith(MockKExtension::class)` class):

      1. **`register_success`** — `existsByEmail` returns `false`; verify `save` called on `userRepository`, appropriate profile repository, and `emailVerificationTokenRepository`; verify `emailService.sendOtp` called; `AuthResponse.isNewUser == true`

      2. **`register_duplicateEmail_throwsConflict`** — `existsByEmail` returns `true`; verify `ConflictException` thrown; verify `userRepository.save` NOT called

      3. **`register_adminRole_throwsBadRequest`** — request with `role=ADMIN`; verify `BadRequestException` thrown before any repo call

      4. **`login_success`** — `findByEmail` returns active LOCAL user; `passwordEncoder.matches` returns `true`; verify `AuthResponse` returned with `isNewUser == false`

      5. **`login_wrongPassword_throwsUnauthorized`** — `passwordEncoder.matches` returns `false`; verify `UnauthorizedException` thrown

      6. **`login_suspendedUser_throwsUnauthorized`** — user has `status=SUSPENDED`; verify `UnauthorizedException` thrown before password check

      7. **`refresh_success_rotatesToken`** — valid refresh JWT, `findByTokenHash` returns unrevoked/unexpired token; verify old token `revoked=true` saved; new `AuthResponse` returned

      8. **`refresh_revokedToken_throwsUnauthorized`** — `findByTokenHash` returns a revoked token; verify `UnauthorizedException` thrown

      9. **`forgotPassword_unknownEmail_silentlySucceeds`** — `findByEmail` returns `Optional.empty()`; verify no exception thrown; verify `emailService.sendOtp` NOT called

      10. **`verifyEmail_invalidOtp_throwsBadRequest`** — `findTopByUserIdOrderByCreatedAtDesc` returns token with wrong `otpHash`; verify `BadRequestException` thrown; `emailVerified` NOT set to true

      MockK setup: `every { jwtService.generateAccessToken(any(), any()) } returns "access-token"` etc. Use `verify(exactly = 0) { ... }` to assert NOT called. Use `slot<T>()` to capture saved entities when needed.

      Verify: `.\gradlew.bat test --tests "com.jana.auth.AuthServiceTest" --no-daemon` — all 10 tests pass.

- [ ] 14. **Integration Tests — `AuthIntegrationTest` (Testcontainers)**

      Full Spring context with a real PostgreSQL container. Uses `@SpringBootTest(webEnvironment = RANDOM_PORT)`, `@ActiveProfiles("test")` to load `application-test.yml`, and `@ServiceConnection` for the Testcontainers datasource. Flyway migrations run automatically against the container.

      Files: `src/test/kotlin/com/jana/auth/AuthIntegrationTest.kt`

      Setup:
      ```kotlin
      @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
      @ActiveProfiles("test")
      @Testcontainers
      class AuthIntegrationTest {
          companion object {
              @Container @JvmStatic
              val postgres = PostgreSQLContainer<Nothing>("postgres:16-alpine")
                  .apply { withDatabaseName("jana_test"); withUsername("jana"); withPassword("jana_dev") }
          }
          @Autowired lateinit var restTemplate: TestRestTemplate
          // helper: POST to /api/v1/auth/register, return AuthResponse
      }
      ```

      Test cases (each `@Test`):

      1. **`register_returns200WithTokens`** — POST `/api/v1/auth/register` with valid body; expect HTTP 200, response body has non-null `accessToken`, `refreshToken`, `user.email`

      2. **`login_returns200WithTokens`** — register first, then POST `/api/v1/auth/login`; expect 200 with tokens

      3. **`verifyEmail_wrongOtp_returns400`** — register (gets JWT), POST `/api/v1/auth/verify-email` with `{"otp":"000000"}` and Bearer token; expect 400

      4. **`refresh_returns200_andOldTokenIsRevoked`** — register, capture refreshToken, POST `/api/v1/auth/refresh`; expect 200 with new tokens; then POST `/api/v1/auth/refresh` with the OLD refreshToken; expect 401

      5. **`duplicateRegistration_returns409`** — register once, register again with same email; expect 409

      `JWT_SECRET` does not need to be set as an env var — `application-test.yml` overrides it.

      Verify: `.\gradlew.bat test --tests "com.jana.auth.AuthIntegrationTest" --no-daemon` — passes when Docker is available. When Docker is unavailable, confirm the class compiles cleanly via `.\gradlew.bat compileTestKotlin --no-daemon`.

- [ ] 15. **Full Build Verification**

      Run the complete test suite to confirm no regressions, all units pass, and (when Docker is available) integration tests pass. Fix any compilation errors or test failures before proceeding.

      Files: none (verification only)

      Verify:
      1. `.\gradlew.bat compileKotlin --no-daemon` — zero errors
      2. `.\gradlew.bat test --no-daemon` — all tests pass (unit tests at minimum; integration tests require Docker)

- [ ] 16. **README Phase Status Update**

      Update the Phase Status table to mark Phase 2 as done.

      Files: `README.md`

      Change the Phase 2 row from `⏳ Pending` to `✅ Done`:
      ```markdown
      | Phase 2 | Authentication (register, login, email verify, password reset) | ✅ Done |
      ```

      Verify: `.\gradlew.bat compileKotlin --no-daemon` — still passes; file diff shows only the Phase 2 status change.

---

## File Creation Checklist

All files to create (none exist yet):

```
src/main/resources/db/migration/V2__user_profiles.sql           [Item 1]
src/test/resources/application-test.yml                         [Item 2 — overwrite]
src/main/kotlin/com/jana/auth/User.kt                           [Item 3]
src/main/kotlin/com/jana/auth/RefreshToken.kt                   [Item 3]
src/main/kotlin/com/jana/auth/PasswordResetToken.kt             [Item 3]
src/main/kotlin/com/jana/auth/AuthRepositories.kt               [Item 4]
src/main/kotlin/com/jana/student/StudentProfile.kt              [Item 5]
src/main/kotlin/com/jana/student/StudentRepository.kt           [Item 5]
src/main/kotlin/com/jana/teacher/TeacherProfile.kt              [Item 5]
src/main/kotlin/com/jana/teacher/TeacherRepository.kt           [Item 5]
src/main/kotlin/com/jana/auth/AuthDtos.kt                       [Item 6]
src/main/kotlin/com/jana/auth/AuthService.kt                    [Item 7]
src/main/kotlin/com/jana/auth/AuthController.kt                 [Item 8]
src/main/kotlin/com/jana/student/StudentDtos.kt                 [Item 9]
src/main/kotlin/com/jana/student/StudentService.kt              [Item 9]
src/main/kotlin/com/jana/student/StudentController.kt           [Item 9]
src/main/kotlin/com/jana/teacher/TeacherDtos.kt                 [Item 10]
src/main/kotlin/com/jana/teacher/TeacherService.kt              [Item 10]
src/main/kotlin/com/jana/teacher/TeacherController.kt           [Item 10]
src/main/kotlin/com/jana/user/DeviceToken.kt                    [Item 11]
src/main/kotlin/com/jana/user/DeviceTokenRepository.kt          [Item 11]
src/main/kotlin/com/jana/user/UserDtos.kt                       [Item 11]
src/main/kotlin/com/jana/user/UserController.kt                 [Item 11]
src/main/kotlin/com/jana/admin/AdminUserDtos.kt                 [Item 12]
src/main/kotlin/com/jana/admin/AdminUserController.kt           [Item 12]
src/test/kotlin/com/jana/auth/AuthServiceTest.kt                [Item 13]
src/test/kotlin/com/jana/auth/AuthIntegrationTest.kt            [Item 14]
README.md                                                        [Item 16 — update]
```

Files that must NOT be changed: `JanaApplication.kt`, `common/*`, `config/*` (all existing files in Phase 1).

---

## Cross-cutting Reminders

- Root package is `com.jana` — never `com.jana.backend`. Verify every file's `package` declaration.
- Never expose `passwordHash` or `tokenHash` in any DTO or response.
- Never log plaintext OTPs (`otp` variable must not appear in any `log.*` call).
- `@field:` prefix is required on all Jakarta Validation annotations in Kotlin data classes (e.g., `@field:Email`, `@field:NotBlank`, `@field:Size`).
- `@Enumerated(EnumType.STRING)` is required on all enum JPA fields — without it, Hibernate stores the ordinal integer.
- Hibernate `ddl-auto=validate` means every entity field must have a matching column in the database. Missing `@Column(name=...)` for snake_case columns (e.g., `password_hash`, `full_name`) causes startup failure.
- All `@Modifying @Query` methods that modify data must have `@Transactional` on the calling service method (the `@Modifying` annotation alone is not sufficient).
- Commit message when done: `feat: implement Phase 2 - authentication, JWT, student/teacher profiles`
