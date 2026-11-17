# Phase 2 — Verification Record

## Commands Run

### 1. `.\gradlew.bat compileKotlin --no-daemon`
**Result:** BUILD SUCCESSFUL  
All main Kotlin sources compiled without errors.

**Issue fixed during this run:**  
`AuthController.kt` had a KDoc block comment `/** ... /api/v1/auth/** (permitAll) ... */` where the `/**` inside the comment triggered Kotlin's nested comment support, leaving the outer comment unclosed. Fixed by converting to `//` line comments.

---

### 2. `.\gradlew.bat compileTestKotlin --no-daemon`
**Result:** BUILD SUCCESSFUL  
All test Kotlin sources compiled without errors.

**Issue fixed during this run:**  
`AuthServiceTest.kt` initially tried to mock `io.jsonwebtoken.Claims.get("type")` via `mockk { every { get("type") } returns "refresh" }`. MockK treats `Map.get` as a `DynamicCall` for Java interface types, causing a "Argument type mismatch" compile error. Fixed by delegating `parseClaims` to a real `JwtService` instance instead of mocking `Claims.get` directly.

---

### 3. `.\gradlew.bat test --tests "com.jana.auth.AuthServiceTest" --no-daemon`
**Result:** BUILD SUCCESSFUL — 10/10 tests passed

Tests executed:
1. `register_success` — PASSED
2. `register_duplicateEmail_throwsConflict` — PASSED
3. `register_adminRole_throwsBadRequest` — PASSED
4. `login_success` — PASSED
5. `login_wrongPassword_throwsUnauthorized` — PASSED
6. `login_suspendedUser_throwsUnauthorized` — PASSED
7. `refresh_success_rotatesToken` — PASSED
8. `refresh_revokedToken_throwsUnauthorized` — PASSED
9. `forgotPassword_unknownEmail_silentlySucceeds` — PASSED
10. `verifyEmail_invalidOtp_throwsBadRequest` — PASSED

---

### 4. Integration Tests (Docker unavailable)
Docker Desktop is not running (`failed to connect to the docker API`).  
`AuthIntegrationTest.kt` compiled cleanly via `compileTestKotlin`.  
Tests require Docker to run (Testcontainers with `@ServiceConnection` for PostgreSQL).

---

## Files Created

| File | Purpose |
|---|---|
| `src/main/resources/db/migration/V2__user_profiles.sql` | student_profiles, teacher_profiles, device_tokens tables |
| `src/test/resources/application-test.yml` | Full test configuration with JWT, mail, flyway settings |
| `src/main/kotlin/com/jana/auth/User.kt` | User entity + UserRole/UserStatus/AuthProvider enums |
| `src/main/kotlin/com/jana/auth/RefreshToken.kt` | RefreshToken entity |
| `src/main/kotlin/com/jana/auth/PasswordResetToken.kt` | PasswordResetToken + EmailVerificationToken entities |
| `src/main/kotlin/com/jana/auth/AuthRepositories.kt` | 4 JPA repositories with @Modifying bulk-delete queries |
| `src/main/kotlin/com/jana/auth/AuthDtos.kt` | JANA-specific DTOs including UserSummary with profileComplete |
| `src/main/kotlin/com/jana/auth/AuthService.kt` | Full auth service (register, login, google, refresh, logout, forgot/reset password, verify/resend) |
| `src/main/kotlin/com/jana/auth/AuthController.kt` | Thin controller delegating to AuthService, /api/v1/auth/** |
| `src/main/kotlin/com/jana/student/StudentProfile.kt` | StudentProfile entity |
| `src/main/kotlin/com/jana/student/StudentRepository.kt` | StudentRepository |
| `src/main/kotlin/com/jana/student/StudentDtos.kt` | StudentProfileResponse, UpdateStudentProfileRequest |
| `src/main/kotlin/com/jana/student/StudentService.kt` | StudentService (get/update my profile) |
| `src/main/kotlin/com/jana/student/StudentController.kt` | /api/v1/students/me (GET/PUT, STUDENT role) |
| `src/main/kotlin/com/jana/teacher/TeacherProfile.kt` | TeacherProfile entity + TeacherApprovalStatus enum |
| `src/main/kotlin/com/jana/teacher/TeacherRepository.kt` | TeacherRepository |
| `src/main/kotlin/com/jana/teacher/TeacherDtos.kt` | TeacherProfileResponse, UpdateTeacherProfileRequest, TeacherSummaryResponse |
| `src/main/kotlin/com/jana/teacher/TeacherService.kt` | TeacherService (get/update/list/public) |
| `src/main/kotlin/com/jana/teacher/TeacherController.kt` | /api/v1/teachers/me (TEACHER), /api/v1/teachers (public) |
| `src/main/kotlin/com/jana/user/DeviceToken.kt` | DeviceToken entity |
| `src/main/kotlin/com/jana/user/DeviceTokenRepository.kt` | DeviceTokenRepository |
| `src/main/kotlin/com/jana/user/UserDtos.kt` | RegisterDeviceRequest |
| `src/main/kotlin/com/jana/user/UserController.kt` | /api/v1/users/device-token (POST/DELETE) |
| `src/main/kotlin/com/jana/admin/AdminUserDtos.kt` | AdminUserResponse, ChangeRoleRequest, ChangeStatusRequest |
| `src/main/kotlin/com/jana/admin/AdminUserController.kt` | /api/v1/admin/users, /api/v1/admin/teachers/{id}/approve |
| `src/test/kotlin/com/jana/auth/AuthServiceTest.kt` | 10 MockK unit tests |
| `src/test/kotlin/com/jana/auth/AuthIntegrationTest.kt` | 5 Testcontainers integration tests (compile-verified) |
| `README.md` | Phase 2 status marked Done |
