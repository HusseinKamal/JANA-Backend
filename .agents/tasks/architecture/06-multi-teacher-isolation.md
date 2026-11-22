# Jana – Multi-Teacher Isolation

> Cross-references: [01-system-architecture.md](01-system-architecture.md) · [02-backend-architecture.md](02-backend-architecture.md) · [03-database-erd.md](03-database-erd.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [07-payment-workflow.md](07-payment-workflow.md)

All items described as **existing** are source-verified from the current codebase. Items marked **[PROPOSED]** do not yet exist and must be built. See [10-development-roadmap.md](10-development-roadmap.md) for the implementation sequence.

---

## 1. The Multi-Teacher Model

The spec defines Jana as a "multi-teacher" platform: one student account can be enrolled in multiple independent teachers simultaneously. Each teacher is a self-contained educational "tenant" with their own:

- Branding (logo, colors, banner)
- Student roster
- Subscription plans and pricing
- Recorded courses, units, and lessons
- Live lesson schedule
- Exam bank
- Feedback history

This is conceptually similar to a multi-tenant SaaS where each teacher is a tenant, but all tenants live in the same database schema (shared schema, discriminated by `teacher_id`).

---

## 2. The Tenant Key

**The teacher tenant key is `teacher_profiles.id` (UUID).**

This is source-verified: `teacher_profiles` already exists (V2 migration) and its `id` column is used as the foreign key target by `lessons`, `bookings` (via `lessons.teacher_id`), `zoom_meetings` (via `lessons`), `teacher_subjects`, `teacher_availability`, `teacher_payout`, and `audit_logs`.

The tenant key is **never** taken from client input (request body or query parameter). It is always derived server-side:

```kotlin
val teacherProfile = teacherRepository.findByUserId(jwtUserId)
    .orElseThrow { NotFoundException("Teacher profile not found") }
val teacherId: UUID = teacherProfile.id!!  // this is the tenant key
```

---

## 3. Current State vs Target State

### 3.1 Current state (source-verified)

| Aspect | Current behaviour |
|---|---|
| Student–teacher relationship | Implicit. A student who books a confirmed lesson with a teacher is "their student". No explicit enrollment record. |
| Teacher resource scoping | `lessons` are scoped to `teacher_id FK→teacher_profiles`. `booking` → `lesson` → `teacher_id` chain. No other resources are teacher-scoped. |
| Subscription plans | Global (no `teacher_id`). All students see and buy the same platform-wide plans. |
| Courses | Do not exist. No recorded course, unit, or recorded lesson tables. |
| Exams | Do not exist. |
| Teacher branding | Does not exist. `teacher_profiles` has `bio`, `profile_image`, `qualifications`, `experience_years`. No logo, colors, or branded theme. |
| Implicit isolation | `LessonService.createLesson()` loads `teacherRepository.findByUserId(userId)` → ownership. `TeacherController` lists only the authenticated teacher's data via `/me` endpoints. This is the correct ownership pattern to build on. |
| Teacher switching | No concept. A student just books individual lessons from any approved teacher. |
| Enrollment check | No enrollment check exists. Any ACTIVE student can browse any APPROVED teacher's public data. |

### 3.2 Target state [PROPOSED]

Add an explicit `teacher_students` enrollment table. Gate all teacher-scoped resource access behind an enrollment check. Add per-teacher branding, subscription plans, courses, exams.

---

## 4. Tenant Isolation Strategy [PROPOSED]

### 4.1 Enrollment table

```sql
CREATE TABLE teacher_students (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id      UUID        NOT NULL REFERENCES teacher_profiles(id),
    student_id      UUID        NOT NULL REFERENCES users(id),
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                                CHECK (status IN ('ACTIVE','WITHDRAWN','SUSPENDED')),
    enrolled_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    withdrawn_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (teacher_id, student_id)
);
CREATE INDEX idx_teacher_students_student ON teacher_students(student_id, status);
CREATE INDEX idx_teacher_students_teacher ON teacher_students(teacher_id, status);
```

The `UNIQUE (teacher_id, student_id)` constraint means only one enrollment record per pair. Re-enrollment after withdrawal updates the existing record (`status = ACTIVE`, `enrolled_at = now()`).

### 4.2 Enrollment lifecycle

```
Student calls POST /api/v1/enrollment  {teacherId}
  │
  ├─ Check teacher exists and approval_status = APPROVED
  ├─ Check student is not already ACTIVE enrolled
  ├─ INSERT into teacher_students (status=ACTIVE)
  │   or UPDATE existing row (status=ACTIVE, enrolled_at=now())
  └─ Return EnrollmentResponse

Teacher calls DELETE /api/v1/enrollment/{teacherId}  (student withdraws)
  │
  └─ UPDATE teacher_students SET status=WITHDRAWN, withdrawn_at=now()

Admin can SUSPEND an enrollment via PATCH /api/v1/admin/enrollments/{id}/status
```

### 4.3 Enrollment check in services

Add `EnrollmentService` with this primary guard method:

```kotlin
fun requireActiveEnrollment(studentId: UUID, teacherId: UUID) {
    val active = enrollmentRepository.existsByStudentIdAndTeacherIdAndStatus(
        studentId, teacherId, EnrollmentStatus.ACTIVE
    )
    if (!active) throw ForbiddenException("You are not enrolled with this teacher")
}
```

Call this at the top of every service method that returns or modifies teacher-scoped data for a STUDENT caller. Do not apply it to TEACHER callers (they own the resource) or ADMIN callers (they bypass tenant checks).

---

## 5. Per-Table Scoping List

The table below lists every existing and proposed table, its current `teacher_id` scope status, and what must change.

### 5.1 Existing tables

| Table | Has `teacher_id`? | Scope status | Action required |
|---|---|---|---|
| `users` | No | Platform-wide identity; not tenant-scoped | None |
| `refresh_tokens` | No | Scoped to `user_id`; correct | None |
| `email_verification_tokens` | No | Scoped to `user_id`; correct | None |
| `password_reset_tokens` | No | Scoped to `user_id`; correct | None |
| `student_profiles` | No | One per student; not tenant-scoped | None |
| `teacher_profiles` | N/A | **Is** the tenant root | None |
| `device_tokens` | No | Scoped to `user_id`; correct | None |
| `subjects` | No | Platform-wide catalogue; shared across teachers | None |
| `teacher_subjects` | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | None |
| `teacher_availability` | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | None |
| `teacher_availability_exceptions` | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | None |
| `lessons` (live sessions) | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | Rename column to `live_lesson_teacher_id` only if a separate `live_lessons` table is introduced; otherwise keep as-is |
| `bookings` | Via `lesson_id→lessons→teacher_id` | ✅ Implicitly scoped | None; use JOIN to filter by teacher when needed |
| `zoom_meetings` | Via `lesson_id→lessons→teacher_id` | ✅ Implicitly scoped | None |
| `lesson_materials` | Via `lesson_id→lessons→teacher_id` | ✅ Implicitly scoped | None |
| `subscription_plans` | ❌ No `teacher_id` | ⚠️ **Global — must be migrated** | Add `teacher_id UUID NOT NULL REFERENCES teacher_profiles(id)` via new Flyway migration. Admin creates global template plans; teachers create their own. |
| `student_subscriptions` | Via `plan_id→subscription_plans` (currently global) | ⚠️ **Partial** | After migrating `subscription_plans`, add `teacher_id UUID NOT NULL` to `student_subscriptions` for direct querying. Update V7 unique index to `(student_id, plan_id, teacher_id)` scope. |
| `payments` | No | Scoped to `user_id`; acceptable | Add optional `teacher_id` FK for filtering teacher's revenue |
| `webhook_events` | No | Platform-wide idempotency table | None |
| `teacher_payouts` | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | None |
| `ai_conversations` | No `teacher_id` (has `lesson_id`) | Scoped to `student_id`; acceptable | None for now; optionally add `teacher_id` when teacher-scoped AI context is needed |
| `ai_messages` | Via `conversation_id` | Implicitly student-scoped | None |
| `notifications` | No | Scoped to `user_id`; correct | None |
| `reviews` | Yes (`teacher_id FK→teacher_profiles`) | ✅ Already scoped | None |
| `audit_logs` | No | Platform-wide audit trail | None; `entity_type/entity_id` fields can reference teacher_id as a value |

### 5.2 Proposed new tables

All proposed tables must include `teacher_id UUID NOT NULL REFERENCES teacher_profiles(id)` where applicable.

| Table | `teacher_id` scope | Notes |
|---|---|---|
| `teacher_students` | `teacher_id` as direct column | The enrollment pivot table |
| `teacher_branding` | `teacher_id UNIQUE` | One branding record per teacher |
| `courses` | `teacher_id NOT NULL` | Recorded courses belong to one teacher |
| `units` | Via `course_id→courses→teacher_id` | Implicitly scoped; no direct column needed |
| `recorded_lessons` | Via `unit_id→units→course_id→teacher_id` | Implicitly scoped |
| `videos` | Via `recorded_lesson_id` or direct `teacher_id` | Add direct `teacher_id` for fast filtering |
| `course_purchases` | `teacher_id NOT NULL` | For filtering teacher's course revenue |
| `exams` | `teacher_id NOT NULL` | Exams belong to one teacher |
| `questions` | Via `exam_id→exams→teacher_id` | Implicitly scoped |
| `answers` | Via `question_id` | Implicitly scoped |
| `exam_attempts` | `teacher_id` via `exam_id`; keep `student_id` direct | Implicitly scoped via exam |
| `student_answers` | Via `attempt_id` | Implicitly scoped |
| `live_lessons` | `teacher_id NOT NULL` | If `lessons` is renamed or a new table created |
| `lesson_attendance` | Via `live_lesson_id` | Implicitly scoped |
| `conversations` | `teacher_id NOT NULL`, `student_id NOT NULL` | Direct columns for fast lookup |
| `messages` | Via `conversation_id` | Implicitly scoped |
| `feedback` | `teacher_id NOT NULL`, `student_id NOT NULL` | Teacher→student feedback |
| `parent_profiles` | No | Per-parent profile; not teacher-scoped |
| `parent_students` | No | Parent–student linking; not teacher-scoped |
| `payment_gateways` | No | Platform-wide config; admin-managed |

---

## 6. Branding Serving [PROPOSED]

Each teacher optionally configures a branding theme that client apps use to render teacher-specific UI.

### 6.1 Database table

```sql
CREATE TABLE teacher_branding (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id       UUID        UNIQUE NOT NULL REFERENCES teacher_profiles(id),
    logo_url         TEXT,
    banner_url       TEXT,
    primary_color    VARCHAR(9),    -- e.g. "#FF6B35"
    secondary_color  VARCHAR(9),
    tagline          VARCHAR(255),
    custom_domain    VARCHAR(255),  -- optional vanity subdomain
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

### 6.2 API

| Method | Path | Auth | Notes |
|---|---|---|---|
| `GET` | `/api/v1/teachers/{teacherId}/branding` | PUB | Returns branding or 204 if not configured |
| `PUT` | `/api/v1/branding/me` | TEACHER | Upsert own branding |
| `PUT` | `/api/v1/admin/teachers/{id}/branding` | ADMIN | Admin override |

### 6.3 Client usage

Client apps call `GET /api/v1/teachers/{teacherId}/branding` on teacher selection (enrollment step or teacher switch). The response drives:
- App bar logo and color scheme.
- Teacher-branded course covers.
- Notification templates.

No frontend hardcoding of teacher branding is acceptable. All values come from this API.

---

## 7. Teacher Switching

"Switching teachers" is primarily a **client-side UX concern**. The backend has no concept of a "current teacher session". Instead:

- The student holds a list of enrolled teachers in their client storage (Room Multiplatform / DataStore).
- When the student switches to teacher B, the client loads teacher B's branding, courses, and live lessons by passing `teacherId = B` in API requests.
- The backend validates enrollment for every request; previous teacher A's data remains accessible (the student is still enrolled with A unless they explicitly withdraw).

### 7.1 Backend contract for switching

No new API endpoint is needed for the switch itself. The client simply:

1. Calls `GET /api/v1/teachers/{teacherBId}/branding` to load teacher B's theme.
2. Calls `GET /api/v1/teachers/{teacherBId}/courses` (enrollment-gated) to load teacher B's courses.
3. Continues to call teacher A's endpoints with `teacherAId` to access previous subscriptions and course progress.

The backend enforces enrollment status on every call. Access to either teacher's resources is fully independent.

### 7.2 Re-enrollment

If a student withdraws from a teacher and later re-enrolls, the `teacher_students` record is updated (`status = ACTIVE`, `enrolled_at = now()`). Previous:
- Subscription: remains in `student_subscriptions` with its own `status`; a new subscription can be purchased.
- Course progress: `course_progress` or `lesson_progress` records (to be defined in the course module) retain their state; they are linked to the student, not the enrollment record.
- Exam attempts: retained, linked to the student.

---

## 8. Enrollment Check Flow (End-to-End)

The following describes the complete flow when a student requests teacher-scoped content.

```
Client (Jana Student app)
  │
  │── GET /api/v1/teachers/{teacherId}/courses
  │   Authorization: Bearer <access_token>
  │
Backend JwtAuthFilter
  │── parse token → principal = studentUserId, role = STUDENT
  │
CourseController.listCourses(teacherId, auth)
  │── studentId = UUID.fromString(auth.name)
  │
CourseService.listCourses(studentId, teacherId, pageable)
  │── enrollmentService.requireActiveEnrollment(studentId, teacherId)
  │       └── enrollmentRepository.existsByStudentIdAndTeacherIdAndStatus(
  │               studentId, teacherId, ACTIVE)
  │           if false → ForbiddenException("Not enrolled with this teacher")
  │
  │── courseRepository.findAllByTeacherIdAndStatus(teacherId, PUBLISHED, pageable)
  │── map to CourseResponse[]
  │
  │── 200 [{ courseId, title, description, unitCount, thumbnailUrl, ... }]
```

For TEACHER callers on the same endpoint:
```
TeacherController.listMyCourses(auth)
  │── userId = UUID.fromString(auth.name)
  │── teacherProfile = teacherRepository.findByUserId(userId)   ← derives teacherId from JWT
  │── courseRepository.findAllByTeacherId(teacherProfile.id, pageable)
  │   (no enrollment check — teacher owns all their courses)
```

---

## 9. Admin Bypass

Admin users bypass all enrollment and ownership checks. When an admin calls a teacher-scoped endpoint, the `teacherId` in the URL path is used as a **filter parameter** (not an ownership assertion). This is handled by routing admin access through `/api/v1/admin/` paths that do not call `enrollmentService.requireActiveEnrollment()`.

```kotlin
// Admin course listing — no enrollment check
@GetMapping("/admin/teachers/{teacherId}/courses")
@PreAuthorize("hasRole('ADMIN')")
fun adminListCourses(@PathVariable teacherId: UUID): List<CourseResponse> {
    return courseService.adminListCourses(teacherId)  // no enrollment check in this path
}
```

---

## 10. Migration Plan for Subscription Plans

The most disruptive existing-vs-spec conflict is that `subscription_plans` has no `teacher_id`. The migration must:

1. Create new Flyway migration `V{n}__add_teacher_id_to_subscription_plans.sql`:
   - Add `teacher_id UUID REFERENCES teacher_profiles(id)` as NULLABLE first (to handle existing data).
   - Decide what happens to existing global plans: either assign them to a "platform" admin teacher, archive them, or delete them (product decision — flag to user before implementing).
   - Change `teacher_id` to NOT NULL once existing rows are handled.

2. Add `teacher_id UUID NOT NULL REFERENCES teacher_profiles(id)` to `student_subscriptions`.

3. Drop the existing V7 partial unique index `uq_active_student_plan ON student_subscriptions(student_id, plan_id)` and replace with `uq_active_student_plan ON student_subscriptions(student_id, plan_id, teacher_id)`.

4. Update `SubscriptionPlan` entity, `SubscriptionService`, `SubscriptionRepository`, `SubscriptionController` to scope all queries to `teacherId`.

5. Update admin subscription plan management to require `teacherId` parameter.

**This is a breaking change** to existing subscription data. Do not implement without explicitly confirming the data migration strategy with the product owner.
