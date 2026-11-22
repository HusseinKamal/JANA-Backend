# Jana – Authentication & Authorization

> Cross-references: [01-system-architecture.md](01-system-architecture.md) · [02-backend-architecture.md](02-backend-architecture.md) · [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md) · [04-api-endpoints.md](04-api-endpoints.md)

All claims in this document are sourced from the files listed below (source-verified unless marked `[PROPOSED]`):

- `com.jana.auth.User` — `UserRole`, `UserStatus`, `AuthProvider` enums
- `com.jana.auth.AuthService` — registration, login, OAuth, refresh, password reset, email verification
- `com.jana.config.JwtService` — token generation and parsing
- `com.jana.config.JwtAuthFilter` — per-request token validation and Spring Security context population
- `com.jana.config.SecurityConfig` — HTTP security rules
- `com.jana.config.JwtProperties` / `com.jana.config.LoginRateLimiter` — TTL and rate-limit configuration

---

## 1. JWT Access / Refresh Token Flow

### 1.1 Token structure

Both tokens are HS256-signed JWTs produced by `JwtService`. The signing key is derived from `${JWT_SECRET}` (required; application fails to start without it).

**Access token claims:**
```
sub   = userId  (UUID string, e.g. "550e8400-e29b-41d4-a716-446655440000")
role  = roleName (e.g. "STUDENT", "TEACHER", "ADMIN")  — added by PROPOSED PARENT
type  = "access"
iat   = issued-at  (Unix seconds)
exp   = iat + accessTokenTtlMinutes * 60   (default: 15 minutes)
```

**Refresh token claims:**
```
sub   = userId  (UUID string)
type  = "refresh"
iat   = issued-at
exp   = iat + refreshTokenTtlDays * 86400   (default: 30 days)
```

Refresh tokens are stored **hashed** (SHA-256 → Base64) in the `refresh_tokens` table with a `revoked BOOLEAN` flag. The plaintext token is never persisted.

### 1.2 Sequence: initial login

```
Client                        Backend (AuthService)                 DB
  │                                   │                              │
  │── POST /api/v1/auth/login ────────►│                              │
  │   {email, password}               │── SELECT users WHERE email ──►│
  │                                   │◄─ user row ──────────────────│
  │                                   │  verify BCrypt(password, hash)
  │                                   │── INSERT refresh_tokens ─────►│
  │                                   │   (tokenHash = SHA256(token)) │
  │◄── 200 {accessToken, refreshToken, user} ─────────────────────────│
```

### 1.3 Sequence: authenticated request

```
Client                        JwtAuthFilter                         SecurityContext
  │                                   │                              │
  │── GET /api/v1/... ────────────────►│                              │
  │   Authorization: Bearer <access>  │  parseClaims(token)          │
  │                                   │  if expired → 401 TOKEN_EXPIRED
  │                                   │  if invalid → 401 TOKEN_INVALID
  │                                   │  if type ≠ "access" → 401 WRONG_TOKEN_TYPE
  │                                   │── setAuthentication ─────────►│
  │                                   │   principal = userId (String) │
  │                                   │   authority = ROLE_{role}     │
  │                           ───────────────────────────────────────►│
  │                           controller / service reads principal     │
```

The principal available in service methods is `UUID.fromString(authentication.name)`. Services obtain the entity key (e.g., `teacherProfileId`) by looking up the profile from the userId:

```kotlin
// Always derive teacherId from JWT, never from client input
val teacherProfile = teacherRepository.findByUserId(userId)
    .orElseThrow { NotFoundException("Teacher profile not found") }
// teacherProfile.id is the tenant key
```

### 1.4 Token refresh

```
Client                        Backend (AuthService)                 DB
  │── POST /api/v1/auth/refresh ───────►│                              │
  │   {refreshToken}                   │  isValid(token) + type check │
  │                                    │── findByTokenHash ───────────►│
  │                                    │◄─ refresh_tokens row ────────│
  │                                    │  check revoked=false, not expired
  │                                    │── UPDATE revoked=true ────────►│  (rotate: old token invalidated)
  │                                    │── INSERT new refresh_tokens ──►│
  │◄── 200 {newAccessToken, newRefreshToken, user} ───────────────────│
```

Each refresh rotates the refresh token. The old token is immediately revoked. If a refresh token is reused after rotation, the second call returns 401 (`Refresh token not recognized`).

### 1.5 Password reset OTP flow

1. `POST /api/v1/auth/forgot-password` — always returns 200 to prevent user enumeration. If the email exists and is a LOCAL account, a 6-digit OTP is generated (SHA-256 hashed, stored in `password_reset_tokens`), and emailed.
2. `POST /api/v1/auth/reset-password` — verifies OTP hash. On success: updates `password_hash`, marks token used, **revokes all active refresh tokens for that user** (`refreshTokenRepository.deleteAllByUserId`).
3. `POST /api/v1/auth/verify-email` — same OTP pattern for email verification tokens in `email_verification_tokens`.

---

## 2. Roles

### 2.1 Existing roles (source-verified)

Defined in `com.jana.auth.User.UserRole`:

```kotlin
enum class UserRole { STUDENT, TEACHER, ADMIN }
```

The database enforces `users.role CHECK IN ('STUDENT','TEACHER','ADMIN')`.

| Role | How obtained | Profile auto-created |
|---|---|---|
| `STUDENT` | Self-registration or Google OAuth | `student_profiles` row |
| `TEACHER` | Self-registration or Google OAuth | `teacher_profiles` row (`approval_status = PENDING`) |
| `ADMIN` | Manual DB insert only — registration endpoint rejects `role = ADMIN`; Google OAuth also rejects it | None |

New teachers have `approval_status = PENDING` and cannot create lessons until an admin approves them (`PUT /api/v1/admin/teachers/{id}/approve` sets `approval_status = APPROVED`).

### 2.2 Proposed PARENT role [PROPOSED]

The spec requires a PARENT role. Adding it requires:

1. A Flyway migration to extend the `users.role` CHECK constraint: `CHECK IN ('STUDENT','TEACHER','ADMIN','PARENT')`.
2. Add `PARENT` to the `UserRole` enum.
3. Auto-create a `parent_profiles` row on PARENT registration (same pattern as STUDENT/TEACHER).
4. Update `SecurityConfig` to handle `/api/v1/parents/**` paths.
5. Update `AuthService.register()` and `findOrCreateOAuthUser()` to handle the PARENT role.

The PARENT role **cannot** register as ADMIN (enforced at registration time, same as today).

---

## 3. Permission Matrix

The table below covers every currently-existing endpoint group. `✅` = allowed, `❌` = denied (403 or 401), `PUB` = public (no token required).

### 3.1 Public endpoints (no token)

| Endpoint group | All roles |
|---|---|
| `POST /api/v1/auth/**` | PUB |
| `GET /api/v1/teachers/**` | PUB |
| `GET /api/v1/subjects/**` | PUB |
| `GET /api/v1/lessons` (list) | PUB |
| `GET /api/v1/lessons/{id}` | PUB |
| `GET /api/v1/subscription-plans/**` | PUB |
| `POST /api/v1/payments/webhooks/**` | PUB (signature verified in service) |
| `POST /api/v1/zoom/webhooks` | PUB (HMAC-SHA256 verified in controller) |
| `GET /actuator/health` | PUB |
| `GET /files/**` (uploaded files) | PUB |
| `/docs/**`, `/v3/api-docs/**` | PUB |

### 3.2 Student-only endpoints

| Endpoint | Notes |
|---|---|
| `GET /api/v1/students/me` | Own profile |
| `PUT /api/v1/students/me` | Own profile update |
| `GET /api/v1/students/me/bookings` | Own bookings |
| `GET /api/v1/students/me/lessons` | Own upcoming lessons |
| `GET /api/v1/students/me/subscriptions` | Own active subscription |
| `POST /api/v1/bookings` | Book a lesson |
| `POST /api/v1/bookings/{id}/cancel` | Cancel own booking |
| `POST /api/v1/subscriptions` | Purchase subscription |
| `GET /api/v1/subscriptions/me` | Own active subscription |
| `GET /api/v1/subscriptions/me/history` | Subscription history |
| `POST /api/v1/teachers/{id}/reviews` | Submit review for a teacher |
| `GET /api/v1/lessons/{id}/zoom/join` | Get Zoom join URL for a booked lesson |

### 3.3 Teacher-only endpoints

| Endpoint | Notes |
|---|---|
| `GET /api/v1/teachers/me` | Own profile |
| `PUT /api/v1/teachers/me` | Own profile update |
| `GET/POST/PUT/DELETE /api/v1/teachers/me/subjects/{id}` | Manage own subjects |
| `GET /api/v1/teachers/me/lessons` | Own lessons |
| `GET /api/v1/teachers/me/students` | Students who booked the teacher's lessons |
| `GET/POST/PUT/DELETE /api/v1/teachers/me/availability/**` | Manage availability windows and exceptions |
| `GET /api/v1/teachers/me/earnings` | Earnings summary |
| `GET /api/v1/teachers/me/payouts` | Payout history |
| `POST /api/v1/lessons` | Create a live lesson |
| `PUT /api/v1/lessons/{id}` | Update own lesson |
| `DELETE /api/v1/lessons/{id}` | Delete own lesson |
| `POST /api/v1/lessons/{id}/start` | Transition lesson to LIVE |
| `POST /api/v1/lessons/{id}/complete` | Transition lesson to COMPLETED |
| `POST /api/v1/lessons/{id}/cancel` | Cancel lesson |
| `GET /api/v1/lessons/{id}/zoom/start` | Get Zoom start URL |

### 3.4 Admin-only endpoints (`/api/v1/admin/**`)

Locked at `HttpSecurity` level to `hasRole("ADMIN")`. No other role can reach these paths regardless of method-level annotations.

| Endpoint group | Purpose |
|---|---|
| `GET/PUT /api/v1/admin/users/**` | User listing, role change, status change |
| `PUT /api/v1/admin/teachers/{id}/approve` | Approve teacher |
| `GET/POST/PUT/DELETE /api/v1/admin/subscription-plans/**` | Global subscription plan management |
| `GET/DELETE /api/v1/admin/reviews/**` | Review moderation |
| `POST /api/v1/admin/notifications/broadcast` | Broadcast push notification |
| `GET/POST/PUT /api/v1/admin/payouts/**` | Payout management |
| `GET/POST/PUT/DELETE /api/v1/admin/subjects/**` | Subject catalogue management |
| `DELETE /api/v1/admin/materials/{id}` | Delete any uploaded file |
| `GET /api/v1/admin/audit-logs` | Query audit log |

### 3.5 Authenticated (any role) endpoints

| Endpoint | Notes |
|---|---|
| `POST /api/v1/auth/logout` | Revoke refresh token |
| `POST /api/v1/auth/verify-email` | Verify own email |
| `POST /api/v1/auth/resend-verification` | Re-send OTP |
| `POST /api/v1/users/device-token` | Register FCM device token |
| `DELETE /api/v1/users/device-token` | Remove FCM device token |
| `GET/POST/DELETE /api/v1/ai/**` | AI conversations |
| `GET/PUT/DELETE /api/v1/notifications/**` | In-app notifications |
| `GET /api/v1/payments/{id}` | View own payment (service checks ownership) |
| `POST /api/v1/upload` | Upload a file |
| `POST /api/v1/lessons/{id}/zoom/signature` | Generate Zoom SDK signature |
| `GET/POST/DELETE /api/v1/lessons/{lessonId}/materials/**` | Lesson materials |
| `GET /api/v1/bookings/{id}` | View booking (service checks ownership) |
| `GET /api/v1/bookings/me` | Own bookings |

### 3.6 Proposed permission additions [PROPOSED]

| Endpoint group | Required role | Notes |
|---|---|---|
| `GET/POST /api/v1/enrollment/**` | STUDENT (enroll), TEACHER (view enrolled students) | Student-initiated enrollment; teacher reads own student list |
| `GET /api/v1/branding/{teacherId}` | PUB | Public read; write requires TEACHER (own) or ADMIN |
| `PUT /api/v1/branding/me` | TEACHER | Update own branding |
| `GET/POST/PUT/DELETE /api/v1/courses/**` | TEACHER (write), STUDENT (read if enrolled) | Per-teacher scope |
| `GET/POST/PUT/DELETE /api/v1/exams/**` | TEACHER (write), STUDENT (attempt) | Per-teacher scope |
| `/api/v1/messaging/**` | STUDENT, TEACHER | Only between enrolled pairs |
| `/api/v1/parents/**` | PARENT (own), ADMIN | Parent reads own children's data |
| `/api/v1/admin/parents/**` | ADMIN | Parent CRUD |
| `/api/v1/admin/payment-gateways/**` | ADMIN | Payment gateway management |
| `/api/v1/admin/enrollments/**` | ADMIN | Enrollment management |

---

## 4. Multi-Teacher Enrollment Authorization [PROPOSED]

This section describes the target authorization model once the `enrollment` module is implemented. See [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md) for the data model.

### 4.1 The problem

Currently there is no enrollment concept. Students book individual live lessons from any APPROVED teacher. The spec requires:
- A student's access to a teacher's courses, subscription plans, and exams is gated by an active enrollment.
- A student can be enrolled in multiple teachers simultaneously.
- Switching teachers is a client-side UX concept; the backend validates enrollment for every request.

### 4.2 Enrollment check service

Add `EnrollmentService.requireActiveEnrollment(studentId: UUID, teacherId: UUID)`:

```kotlin
fun requireActiveEnrollment(studentId: UUID, teacherId: UUID) {
    val exists = enrollmentRepository
        .existsByStudentIdAndTeacherIdAndStatus(studentId, teacherId, EnrollmentStatus.ACTIVE)
    if (!exists) throw ForbiddenException("Not enrolled with this teacher")
}
```

Call this method at the start of any service method that returns teacher-scoped content to a student.

### 4.3 How teacherId flows through the system

**For TEACHER write operations:**
1. `JwtAuthFilter` sets `principal = userId.toString()`.
2. Controller extracts `userId = UUID.fromString(authentication.name)`.
3. Service calls `teacherRepository.findByUserId(userId)` → gets `teacherProfile`.
4. `teacherProfile.id` is used as the `teacherId` for all DB operations.
5. The client-provided body or path parameter `teacherId` is **never** trusted for ownership.

**For STUDENT read operations on teacher-scoped resources:**
1. The student's `userId` is extracted from the JWT (same as above).
2. The `teacherId` is taken from the **URL path** (e.g., `/api/v1/teachers/{teacherId}/courses`).
3. The service calls `enrollmentService.requireActiveEnrollment(studentId, teacherId)` before returning data.
4. If not enrolled → `ForbiddenException`.
5. If enrolled → return only resources where `resource.teacher_id = teacherId`.

**For ADMIN operations:**
- Admins access all resources. No enrollment check is applied. `teacherId` in the URL is used as a filter parameter.

### 4.4 Subscription plan scoping

After the subscription schema migration (`subscription_plans` gains `teacher_id FK→teacher_profiles`):
- `POST /api/v1/teachers/{teacherId}/subscription-plans` — TEACHER creates a plan for their own tenant only.
- `GET /api/v1/teachers/{teacherId}/subscription-plans` — PUB reads plans for a specific teacher.
- `POST /api/v1/subscriptions` — STUDENT subscribes to a plan; backend verifies `plan.teacher_id` matches `teacherId` in body; calls `enrollmentService.requireActiveEnrollment(studentId, plan.teacherId)` or creates the enrollment if first subscription.

---

## 5. teacherId Scoping Enforcement Rules

These rules apply to every new module and must be followed without exception.

### Rule 1 — Never trust client-provided teacherId for TEACHER write operations
When a teacher creates or updates a resource, derive `teacherId` from `teacherRepository.findByUserId(jwtUserId)`. Never read it from the request body or URL.

**Correct:**
```kotlin
@PostMapping
fun createCourse(@RequestBody req: CreateCourseRequest, auth: Authentication): CourseResponse {
    val userId = UUID.fromString(auth.name)
    return courseService.createCourse(userId, req)  // service derives teacherId from userId
}
```

**Incorrect:**
```kotlin
@PostMapping
fun createCourse(@RequestBody req: CreateCourseRequest): CourseResponse {
    return courseService.createCourse(req.teacherId, req)  // NEVER do this
}
```

### Rule 2 — Always scope DB queries to teacherId
Every repository query for teacher-owned data must include `teacherId` as a filter, even when the teacher performs the query themselves.

```kotlin
// Correct
fun findAllByTeacherId(teacherId: UUID, pageable: Pageable): Page<Course>

// Incorrect — no scope
fun findAll(pageable: Pageable): Page<Course>
```

### Rule 3 — Verify resource ownership before update/delete
When a teacher updates or deletes a resource, load the resource first and verify `resource.teacherId == teacherProfile.id` before proceeding.

```kotlin
val course = courseRepository.findById(courseId)
    .orElseThrow { NotFoundException("Course not found") }
if (course.teacherId != teacherProfile.id)
    throw ForbiddenException("You do not own this course")
```

### Rule 4 — Enrollment check before student access
Before returning any teacher-scoped content to a STUDENT caller, call `enrollmentService.requireActiveEnrollment(studentId, teacherId)` [PROPOSED].

### Rule 5 — Parent access is read-only and child-scoped [PROPOSED]
When a PARENT accesses student data, verify `parentStudentRepository.existsByParentIdAndStudentId(parentId, studentId)` before returning data. No write access to student or teacher data.

---

## 6. Security Implementation Checklist

When implementing a new module, verify all of the following:

- [ ] Controller does not access `teacherRepository` / `studentRepository` directly — only reads `auth.name` from `Authentication`.
- [ ] Service derives tenant key from `jwtUserId`, never from request body.
- [ ] All repository methods include a `teacherId` filter for teacher-owned resources.
- [ ] Ownership check is performed before any mutating operation.
- [ ] Enrollment check is performed before returning teacher-scoped content to students (once enrollment module exists).
- [ ] Sensitive operations call `auditLogService.log(...)` after the state change.
- [ ] New paths are added to `SecurityConfig` with the correct access rule (or inherit from `anyRequest().authenticated()`).
- [ ] Webhook endpoints added to the permit-all list; signature verification added to the handler.
