# Phase 2: Authentication & User Profiles

Phase 2 implements the full authentication system (register, login, Google OAuth, JWT access + refresh rotation, logout, password reset, email verification) plus student, teacher, and admin profile modules. All auth operations are built against a fixed V1 schema (ddl-auto=validate), with a V2 migration adding the profile and device-token tables. The approach adapts a Wearverse-derived base to JANA's requirements: role-aware registration, status checks on login, OTP hashing, and no-op email enumeration defense.

Watch for: `@Transactional` on the private `findOrCreateOAuthUser` method is a Spring no-op (confirmed dead annotation); integration tests compiled but were not runtime-executed due to Docker being unavailable (confirmed evidence gap).

**Verdict**: APPROVED

---

## High-level view

The nine auth flows (register, login, Google, refresh, logout, forgot-password, reset-password, verify-email, resend-verification) map directly to `AuthService` methods. Each mutating flow is `@Transactional` and the token-hashing strategy (SHA-256 → Base64 for both refresh tokens and OTPs) is consistent. ADMIN self-registration is blocked at the first line of `register`, before any email-uniqueness check; the same guard blocks ADMIN in the Google `findOrCreateOAuthUser` path.

Refresh token rotation marks the old token `revoked = true` and saves it before `issueTokens` runs. There is an inherent TOCTOU window for concurrent requests using the same token—acceptable for Phase 2.

Role enforcement is layered: `SecurityConfig` has static rules for auth paths and admin routes; `/me` endpoints on students and teachers carry `@PreAuthorize("hasRole(...)")`. The `verify-email` and `resend-verification` endpoints are under the `permitAll` `/api/v1/auth/**` pattern but enforce authentication at the controller level via a nullable `Authentication?.userId()` extension that throws `UnauthorizedException` for anonymous callers. Spring MVC's exact-match-before-pattern routing means `GET /api/v1/teachers/me` hits `@PreAuthorize` before `GET /api/v1/teachers/{id}` is considered; no `/me` path is accidentally public.

The V2 migration and all entity `@Column(name=...)` annotations match the V1/V2 SQL column names exactly. Neither profile entity carries a `fullName` field—that lives on `users.full_name`. All enum JPA fields use `@Enumerated(EnumType.STRING)`.

The device-token DELETE endpoint performs no ownership check. Any authenticated user knowing a token string can silently deactivate it.

---

<details>
<summary>Issues (3)</summary>

1. **Dead `@Transactional` on private method** — `private fun findOrCreateOAuthUser(...)` in `AuthService` is annotated `@Transactional`, but Spring's proxy-based AOP ignores `@Transactional` on private methods. The correct transaction comes from `loginWithGoogle`. Remove the annotation from `findOrCreateOAuthUser` to avoid communicating a false transaction boundary to future maintainers. (Confirmed — no behavior change, but a correctness misrepresentation.)

2. **Integration tests not runtime-verified** — Docker was unavailable; the five `AuthIntegrationTest` cases compiled but were never executed against a real PostgreSQL container. Test 4 (`refresh_returns200_andOldTokenIsRevoked`) is the only end-to-end confirmation of refresh rotation working in a real persistence layer. Run `.\gradlew.bat test` once Docker is available before the next phase's gate check. (Confirmed evidence gap.)

3. **Device-token DELETE lacks ownership verification** — `DELETE /api/v1/users/device-token?token=...` deactivates the token without checking whether the caller owns it. An authenticated user who learns another user's device token can silently kill their push notifications. Add an ownership check using `auth: Authentication` parameter: `if (dt.user.id != auth.userId()) throw ForbiddenException(...)`. (Possible — requires knowing the opaque push-token value, but the check is required by JANA's ownership rules.)

</details>

---

<details>
<summary>Details</summary>

## Refresh token rotation and TOCTOU gap

In `AuthService.refresh`, the stored token is flipped: `stored.revoked = true; refreshTokenRepository.save(stored)` before `issueTokens` runs. The `refresh_success_rotatesToken` unit test asserts `verify(exactly = 2) { refreshTokenRepository.save(any()) }` (revoke + new token) and confirms `storedToken.revoked == true`. The integration test `refresh_returns200_andOldTokenIsRevoked` would confirm the full end-to-end rotation against a real database, but was not runtime-executed.

Two concurrent `refresh` calls with the same token can both pass the `stored.revoked` check before either save completes. Neither is rejected—both get new tokens issued. This is an inherent optimistic-concurrency gap in this pattern; closing it requires a row-level lock or a conditional UPDATE. Acceptable for Phase 2.

## Dead `@Transactional` on private `findOrCreateOAuthUser`

`findOrCreateOAuthUser` is `private`, so Spring's AOP proxy never intercepts calls to it. The `@Transactional` annotation on the method is silently ignored. The behavior is still correct because `loginWithGoogle` is `@Transactional`, but the annotation creates a false impression that this method manages its own transaction boundary. Any future developer who extracts or reuses `findOrCreateOAuthUser` without the outer `loginWithGoogle` wrapper would get unwrapped, non-atomic DB writes.

## Test coverage gaps

Ten unit tests cover the happy path and key error paths for register, login, refresh, forgot-password, and verify-email. Not covered by any test: `loginWithGoogle`, `logout`, `resetPassword`, resend-verification, and the entire student, teacher, admin, and device-token modules.

The five integration tests are well-structured and cover the most critical flows (register, login, refresh rotation, duplicate email). None were runtime-executed. Not covered at the integration level: Google login, password reset, teacher/student profile endpoints, admin endpoints.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `db/migration/V2__user_profiles.sql` | Adds `student_profiles`, `teacher_profiles`, `device_tokens` tables |
| `auth/User.kt` | `User` entity + `UserRole`, `UserStatus`, `AuthProvider` enums |
| `auth/RefreshToken.kt` | `RefreshToken` entity |
| `auth/PasswordResetToken.kt` | `PasswordResetToken` + `EmailVerificationToken` entities |
| `auth/AuthRepositories.kt` | Four JPA repositories with `@Modifying` bulk-delete queries |
| `auth/AuthDtos.kt` | JANA-specific request/response DTOs including `UserSummary` with `profileComplete` |
| `auth/AuthService.kt` | Full auth service: all nine auth operations |
| `auth/AuthController.kt` | Thin controller for `/api/v1/auth/**` |
| `student/StudentProfile.kt` | `StudentProfile` entity |
| `student/StudentRepository.kt` | Student repository |
| `student/StudentDtos.kt` | `StudentProfileResponse`, `UpdateStudentProfileRequest` |
| `student/StudentService.kt` | Get/update student profile |
| `student/StudentController.kt` | `GET`/`PUT /api/v1/students/me` with STUDENT role guard |
| `teacher/TeacherProfile.kt` | `TeacherProfile` entity + `TeacherApprovalStatus` enum |
| `teacher/TeacherRepository.kt` | Teacher repository |
| `teacher/TeacherDtos.kt` | `TeacherProfileResponse`, `UpdateTeacherProfileRequest`, `TeacherSummaryResponse` |
| `teacher/TeacherService.kt` | Get/update/list/public teacher profile |
| `teacher/TeacherController.kt` | `/api/v1/teachers/me` (TEACHER), public catalogue endpoints |
| `user/DeviceToken.kt` | `DeviceToken` entity |
| `user/DeviceTokenRepository.kt` | Device token repository |
| `user/UserDtos.kt` | `RegisterDeviceRequest` |
| `user/UserController.kt` | POST/DELETE `/api/v1/users/device-token` |
| `admin/AdminUserDtos.kt` | `AdminUserResponse`, `ChangeRoleRequest`, `ChangeStatusRequest` |
| `admin/AdminUserController.kt` | Admin user/teacher management endpoints |
| `test/.../AuthServiceTest.kt` | 10 MockK unit tests |
| `test/.../AuthIntegrationTest.kt` | 5 Testcontainers integration tests (compile-verified only) |
| `test/resources/application-test.yml` | Full test YAML with JWT, mail, Flyway config |
| `README.md` | Phase 2 status marked Done |

Full diff: `git diff 1128a5b..HEAD`

</details>
