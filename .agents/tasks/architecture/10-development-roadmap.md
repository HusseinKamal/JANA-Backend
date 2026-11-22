# Jana – Development Roadmap

> Cross-references: [00-current-state.md](00-current-state.md) · [01-system-architecture.md](01-system-architecture.md) · [02-backend-architecture.md](02-backend-architecture.md) · [03-database-erd.md](03-database-erd.md) · [04-api-endpoints.md](04-api-endpoints.md) · [11-gradle-structure.md](11-gradle-structure.md)

---

## Assumptions

All effort estimates are in **person-days** (1 PD = 8 hours of productive work) and assume:

- One senior backend developer and one mid-level backend developer working in parallel on backend phases.
- One senior KMP developer and one mid-level KMP developer working in parallel on frontend phases.
- Backend and frontend phases are concurrent streams; frontend phases depend on the corresponding backend phases being deployed to a dev environment.
- Testing time is included in each estimate (unit tests for every new service and use case; integration tests for every new API group; Testcontainers for DB-touching tests).
- Design (wireframes) is assumed already complete before each frontend phase begins.
- No estimate covers DevOps, CI/CD pipeline setup, or server provisioning.
- "Compiles" means the Gradle build passes with zero errors and zero fatal warnings on all target platforms (JVM for backend; Android, iOS, Desktop for frontend).

---

## 1. What Exists vs What Must Be Added

### Backend (source-verified, V1–V15)

| Category | Exists | Must Be Added |
|---|---|---|
| Auth | Register, login, Google OAuth, refresh, logout, password reset, email verification | PARENT role, parent-profile auto-creation on registration |
| User roles | STUDENT, TEACHER, ADMIN | PARENT |
| Teacher | Profile, subjects, availability, approval, discovery | Branding, per-teacher subscription plans |
| Student | Profile, bookings, subscriptions (global) | Enrollment, teacher-switching context, per-teacher subscriptions |
| Parent | Nothing | Full parent module (profile, children, progress reads) |
| Live lessons | Full lifecycle (DRAFT→LIVE→COMPLETED), Zoom | Attendance tracking |
| Recorded courses | Nothing | Courses, units, recorded lessons, videos, lesson files, purchases |
| Exams | Nothing | Exams, questions, answers, attempts, grading, results |
| Messaging | Nothing | Conversations, messages, WebSocket/STOMP |
| Payments | Mock-only, global subscription purchase | Real gateway adapters, payment_gateways table, per-teacher course purchase |
| Notifications | In-app + FCM push | No major gaps (already event-driven) |
| AI | Gemini conversations, daily limits (in-memory) | Redis-backed daily limit counters |
| File storage | Local filesystem | S3-compatible adapter, raised upload cap for video |
| Redis | Referenced in env vars; not integrated | spring-boot-starter-data-redis, distributed rate limiting |
| WebSocket | Not integrated | spring-boot-starter-websocket, STOMP broker |
| Audit | Immutable audit_logs, admin query API | Additional AuditAction values as new modules add sensitive ops |
| Multi-tenant isolation | lessons + payouts scoped to teacher_id; subscriptions global | teacher_students (enrollment), subscription_plans teacher-scoped, all new resources teacher-scoped |
| Migrations | V1–V15 | V16–V35 (see §3 per phase) |

### Frontend

All four apps (Student, Teacher, Admin, Parent) do not yet exist. No KMP source code is present. The backend exposes REST APIs that are ready for consumption by the Student app as of the Foundation phase.

---

## 2. Rollout Strategy

Three sequential tiers define increasing system capability. Backend phases can begin immediately. Frontend phases require the corresponding backend phase to be merged and deployed to `dev`.

```
FOUNDATION  ──►  CORE  ──►  ADVANCED
 B1, B2, F1    B3–B5, F2–F4   B6–B8, F5–F8
```

Backend phases (B1–B8) and frontend phases (F1–F8) are detailed in §3 and §4 respectively.

---

## 3. Backend Phases

### B1 – Infrastructure & Foundation Tables

**Tier:** Foundation

**Scope:**
- Add `spring-boot-starter-data-redis` and `spring-boot-starter-websocket` to `build.gradle.kts` (libraries only; configuration follows in later phases).
- Extend `users.role` CHECK constraint to include `'PARENT'` and add `PARENT` to the `UserRole` enum.
- Auto-create `parent_profiles` row on PARENT registration (same pattern as STUDENT/TEACHER in `AuthService`).
- Create the `parent_students` junction table.
- Create the `teacher_students` enrollment table.
- Create the `teacher_branding` table.
- Update `SecurityConfig` to allow `/api/v1/parents/**` with PARENT role.
- Replace in-memory `LoginRateLimiter` with Redis-backed sliding-window counter (key `rate_limit:login:{ip}`).

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V16 | `V16__parent_role_and_profile.sql` | Alter `users.role` CHECK to add `'PARENT'`; create `parent_profiles` |
| V17 | `V17__parent_students.sql` | Create `parent_students` junction table |
| V18 | `V18__teacher_students.sql` | Create `teacher_students` enrollment table with `UNIQUE(teacher_id, student_id)` |
| V19 | `V19__teacher_branding.sql` | Create `teacher_branding` table with `UNIQUE(teacher_id)` |

**API endpoints affected (reference [04-api-endpoints.md](04-api-endpoints.md)):**
- `POST /api/v1/auth/register` — MODIFIED to accept `role = "PARENT"`
- `GET/PUT /api/v1/parents/me` — NEW
- `GET/POST/DELETE /api/v1/parents/me/children` — NEW (linking only; content endpoints come in B7)
- Internal: `EnrollmentService.requireActiveEnrollment()` added (called by B2+ modules)

**Dependencies:** None (first backend phase).

**Exit criteria:**
- Gradle build passes with new dependencies.
- All V1–V19 Flyway migrations apply cleanly to a fresh PostgreSQL database.
- Existing auth tests continue to pass.
- New integration tests: PARENT registration creates `parent_profiles` row; PARENT JWT contains `role = PARENT`; login rate limiter uses Redis (Testcontainers Redis).
- `EnrollmentService.requireActiveEnrollment()` unit test: throws `ForbiddenException` when no active row exists.

**Estimated effort:** 10 PD  
*(4 PD: Redis integration + rate limiter migration; 3 PD: PARENT role + profile tables; 3 PD: enrollment + branding tables + tests)*

---

### B2 – Multi-Teacher Isolation & Subscription Refactor

**Tier:** Foundation

**Scope:**
- Migrate `subscription_plans` to add `teacher_id FK→teacher_profiles` (see [06-multi-teacher-isolation.md §10](06-multi-teacher-isolation.md) for data migration strategy — requires product decision on existing global plans before this migration runs).
- Add `teacher_id` to `student_subscriptions` and update the unique index to `(student_id, plan_id, teacher_id)`.
- Implement `com.jana.enrollment` module (enrollment lifecycle CRUD).
- Implement `com.jana.branding` module (GET/PUT branding endpoints).
- Update `SubscriptionController` and `SubscriptionService` to scope all operations to `teacherId`.
- Update `AdminSubscriptionController` to manage plans per teacher.
- Teacher subscription plan endpoints under `/api/v1/teachers/me/subscription-plans`.

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V20 | `V20__subscription_plans_teacher_scope.sql` | Add `teacher_id` column to `subscription_plans`; drop old unique on name; add `UNIQUE(teacher_id, name)`; add index |
| V21 | `V21__student_subscriptions_teacher_scope.sql` | Add `teacher_id` column to `student_subscriptions`; drop V7 partial index; add `UNIQUE(student_id, plan_id, teacher_id) WHERE status='ACTIVE'` |

**API endpoints (ref [04](04-api-endpoints.md)):**
- `POST/DELETE/GET /api/v1/enrollment` — NEW (enrollment module)
- `GET /api/v1/teachers/{teacherId}/branding` — NEW
- `PUT /api/v1/branding/me` — NEW
- `GET /api/v1/teachers/{teacherId}/subscription-plans` — NEW
- `GET/POST/PUT/DELETE /api/v1/teachers/me/subscription-plans` — NEW
- `GET /api/v1/students/me/teachers` — NEW (list enrolled teachers)
- `POST /api/v1/subscriptions` — MODIFIED (now requires enrollment check)

**Dependencies:** B1 (teacher_students table and EnrollmentService must exist).

**Exit criteria:**
- V20 and V21 apply without data loss on a seeded test database.
- Enrollment CRUD integration tests: enroll, withdraw, re-enroll lifecycle.
- Subscription plan creation scoped to teacher: a plan created by teacher A is not returned when browsing teacher B's plans.
- `enrollmentService.requireActiveEnrollment()` is called in `SubscriptionService.purchasePlan()`; test verifies 403 when student is not enrolled.
- Branding upsert test: PUT idempotent, audit log entry created.

**Estimated effort:** 12 PD  
*(5 PD: enrollment module; 3 PD: branding module; 4 PD: subscription refactor + migration strategy + tests)*

---

### B3 – Recorded Courses, LMS & Video

**Tier:** Core

**Scope:**
- Implement `com.jana.course` module: Course CRUD, Unit CRUD, RecordedLesson CRUD, reorder endpoints.
- Implement `com.jana.video` module: Video metadata, upload endpoint (initially local, switches to S3 adapter when B8 is done).
- Create S3 storage abstraction: `StorageService` interface with `LocalStorageService` and stub `S3StorageService`.
- Implement `com.jana.upload` changes: raise multipart max size to 500 MB; route video uploads through `StorageService`.
- Lesson files (`lesson_files`) CRUD for recorded lessons.
- Course purchase flow: `course_purchases` table, payment initiation via existing `PaymentService`.
- Enrollment check on all student-facing course/unit/lesson endpoints.

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V22 | `V22__courses.sql` | Create `courses` table |
| V23 | `V23__units.sql` | Create `units` table |
| V24 | `V24__recorded_lessons.sql` | Create `recorded_lessons` table |
| V25 | `V25__videos.sql` | Create `videos` table |
| V26 | `V26__lesson_files.sql` | Create `lesson_files` table |
| V27 | `V27__course_purchases.sql` | Create `course_purchases` table |

**API endpoints (ref [04](04-api-endpoints.md)):**
- `POST/GET/PUT/DELETE /api/v1/courses` — NEW
- `POST /api/v1/courses/{id}/publish` — NEW
- `POST /api/v1/courses/{id}/archive` — NEW
- `POST /api/v1/courses/{id}/purchase` — NEW
- `GET/POST /api/v1/courses/{id}/units` — NEW
- `PUT/DELETE /api/v1/units/{id}` — NEW
- `PATCH /api/v1/courses/{id}/units/reorder` — NEW
- `GET/POST /api/v1/units/{id}/lessons` — NEW
- `GET/PUT/DELETE /api/v1/recorded-lessons/{id}` — NEW
- `PATCH /api/v1/units/{id}/lessons/reorder` — NEW
- `POST/GET/PUT/DELETE /api/v1/recorded-lessons/{id}/video` — NEW
- `GET/POST/DELETE /api/v1/recorded-lessons/{id}/files` — NEW
- `GET/POST/DELETE /api/v1/lesson-files/{id}` — NEW
- `GET /api/v1/teachers/{id}/courses` — NEW
- `GET /api/v1/students/me/courses` — NEW

**Dependencies:** B1 (enrollment table), B2 (enrollment check in service layer).

**Exit criteria:**
- Full course lifecycle integration test: create → add unit → add recorded lesson → upload video → publish course → student purchases and accesses lesson video.
- Enrollment gate test: student without enrollment gets 403 on course access.
- Soft delete test: deleted course not returned in public listing; existing purchases retain access.
- S3StorageService interface compiles; `LocalStorageService` used as default via `${STORAGE_PROVIDER:local}`.
- `AuditAction.COURSE_PUBLISHED` and `AuditAction.COURSE_UNPUBLISHED` entries created.

**Estimated effort:** 20 PD  
*(6 PD: courses + units + recorded lessons; 5 PD: video upload + storage abstraction; 4 PD: lesson files; 5 PD: course purchase + tests)*

---

### B4 – Exam System

**Tier:** Core

**Scope:**
- Implement `com.jana.exam` module: Exam definitions, questions, answers, attempt lifecycle, auto-grading of choice questions, server-side deadline enforcement for TIMED exams.
- Exam scopes: LESSON (attached to `recorded_lessons.id`), UNIT (`units.id`), COURSE (`courses.id`).
- Auto-grade SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE question types on submission.
- TEXT question type leaves attempt status as SUBMITTED (requires teacher manual grading — see feedback in B7).
- Deadline check: on `POST /api/v1/exam-attempts/{id}/submit`, reject if `exams.deadline_at < now()` (server time).
- Max-attempt check: reject if student already has `max_attempts` GRADED or SUBMITTED records for this exam.

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V29 | `V29__exams.sql` | Create `exams` table |
| V30 | `V30__questions_answers.sql` | Create `questions` and `answers` tables |
| V31 | `V31__exam_attempts_student_answers.sql` | Create `exam_attempts` and `student_answers` tables |

> V28 is reserved for payment gateways (B5). The gap in numbering is intentional.

**API endpoints (ref [04](04-api-endpoints.md)):**
- `POST/GET/PUT/DELETE /api/v1/exams` — NEW
- `POST /api/v1/exams/{id}/publish` — NEW
- `GET /api/v1/teachers/{id}/exams` — NEW
- `GET /api/v1/teachers/me/exams` — NEW
- `POST/PUT/DELETE /api/v1/exams/{id}/questions` and `/api/v1/exam-questions/{id}` — NEW
- `POST /api/v1/exams/{id}/attempt` — NEW
- `POST /api/v1/exam-attempts/{id}/submit` — NEW
- `GET /api/v1/exam-attempts/{id}` — NEW
- `GET /api/v1/exams/{id}/attempts` — NEW (teacher view)
- `GET /api/v1/students/me/exam-attempts` — NEW

**Dependencies:** B1 (enrollment), B2 (enrollment check), B3 (exam scope FKs reference courses/units/recorded_lessons).

**Exit criteria:**
- Timed exam: submit before deadline → GRADED; submit after deadline → 400 BAD_REQUEST.
- Max-attempt enforcement: third attempt on `maxAttempts=2` exam returns 400.
- Auto-grading: SINGLE_CHOICE question with correct answer → `is_correct=true`, score earned matches `score_points`.
- TEXT question: attempt status is SUBMITTED (not GRADED) pending teacher review.
- Enrollment gate: student not enrolled with teacher gets 403 on `GET /api/v1/exams/{id}`.
- `AuditAction.EXAM_PUBLISHED` and `AuditAction.EXAM_ATTEMPT_GRADED` entries created.

**Estimated effort:** 15 PD  
*(5 PD: exam + question + answer CRUD; 6 PD: attempt lifecycle + auto-grading logic; 4 PD: tests)*

---

### B5 – Payment Gateways & Live-Lesson Attendance

**Tier:** Core

**Scope:**
- Create `payment_gateways` table (admin-managed configuration; encrypted `config` JSONB).
- Modify `payments` to add `gateway_id FK→payment_gateways` and `teacher_id FK→teacher_profiles`.
- Modify `payments` to add `course_purchase_id FK→course_purchases`.
- Implement at least one real `PaymentProvider` adapter (e.g., Fawry or Paymob — Egyptian market).
- Admin payment gateway CRUD endpoints.
- Create `lesson_attendance` table; populate `joined_at` / `left_at` / `attended` via Zoom webhook events (`participant.joined`, `participant.left`).

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V28 | `V28__payment_gateways_and_payments_update.sql` | Create `payment_gateways`; alter `payments` to add `gateway_id`, `teacher_id`, `course_purchase_id` |
| V32 | `V32__lesson_attendance.sql` | Create `lesson_attendance` table |

**API endpoints (ref [04](04-api-endpoints.md)):**
- `GET/POST/PUT/DELETE /api/v1/admin/payment-gateways` — NEW
- `POST /api/v1/payments/webhooks/{provider}` — MODIFIED (now resolves gateway from DB, not hardcoded config)
- `GET /api/v1/teachers/me/earnings` — MODIFIED (adds per-teacher course revenue)
- Zoom webhook: `participant.joined` / `participant.left` events update `lesson_attendance` — MODIFIED

**Dependencies:** B1 (Redis for idempotency); B3 (course_purchase_id FK).

**Exit criteria:**
- Real gateway adapter unit test: `verifyAndParseWebhook` returns `null` on invalid HMAC and a valid `WebhookParseResult` on correct signature (use gateway's test credentials).
- `payment_gateways.config` stored encrypted at rest (AES-256); plaintext never returned by API.
- Idempotency test: same `(provider, event_id)` processed twice does not activate subscription twice.
- Lesson attendance: Zoom `participant.joined` webhook writes a `lesson_attendance` row; `attended = true` when `duration_minutes >= threshold`.
- `AuditAction.PAYMENT_GATEWAY_CREATED` and `PAYMENT_GATEWAY_UPDATED` entries created.

**Estimated effort:** 14 PD  
*(6 PD: real payment adapter + tests; 4 PD: payment_gateways admin endpoints; 4 PD: lesson attendance + Zoom webhook changes)*

---

### B6 – Real-Time Messaging

**Tier:** Advanced

**Scope:**
- Add `spring-boot-starter-websocket` configuration: STOMP broker with Redis pub/sub (`spring.messaging.broker.relay` or simple broker with Redis `MessageListenerAdapter`).
- Create `com.jana.messaging` module: Conversation CRUD, Message persistence, WebSocket message delivery.
- Conversations require an active enrollment (`teacher_students` check) before creation.
- Parent app can optionally read conversations (read-only); sending is STUDENT/TEACHER only.
- Unread count columns on `conversations` updated atomically on message insert.

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V34 | `V34__conversations_messages.sql` | Create `conversations` and `messages` tables |

**API endpoints (ref [04](04-api-endpoints.md)):**
- `GET/POST /api/v1/conversations` — NEW
- `GET /api/v1/conversations/{id}/messages` — NEW
- `POST /api/v1/conversations/{id}/messages` — NEW (also publishes to WebSocket topic)
- WebSocket destination: `SUBSCRIBE /topic/conversations/{id}` for real-time delivery
- WebSocket send: `SEND /app/conversations/{id}/messages`

**Dependencies:** B1 (Redis, enrollment table), B2 (enrollment check).

**Exit criteria:**
- WebSocket integration test: teacher connects, student sends message, teacher's subscription receives it within 500 ms.
- Persistence test: message is stored in `messages` table with correct `conversation_id` and `sender_id`.
- Enrollment gate test: student not enrolled gets 403 on `POST /api/v1/conversations`.
- `conversations.teacher_unread_count` and `student_unread_count` are updated correctly.

**Estimated effort:** 15 PD  
*(5 PD: WebSocket + STOMP + Redis broker config; 6 PD: messaging module; 4 PD: tests)*

---

### B7 – Parent Module & Teacher Feedback

**Tier:** Advanced

**Scope:**
- Complete `com.jana.parent` module: parent profile updates, children progress reads (delegated to CourseService, ExamService, LessonService with parent-child auth check).
- Implement `com.jana.feedback` module: teacher→student written feedback on a live lesson or exam attempt.
- Parent read-only access to non-private feedback for their children.
- Teacher manual grading endpoint for TEXT-type exam questions (sets `student_answers.is_correct`, updates `exam_attempts.status = GRADED`).

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V33 | `V33__feedback.sql` | Create `feedback` table |

> V16 and V17 (parent_profiles, parent_students) were created in B1.

**API endpoints (ref [04](04-api-endpoints.md)):**
- `GET/PUT /api/v1/parents/me` — MODIFIED (profile endpoints were stubs in B1; full implementation here)
- `GET /api/v1/parents/me/children/{studentId}/progress` — NEW
- `GET /api/v1/parents/me/children/{studentId}/teachers` — NEW
- `GET /api/v1/parents/me/children/{studentId}/courses` — NEW
- `GET /api/v1/parents/me/children/{studentId}/upcoming-lessons` — NEW
- `GET /api/v1/parents/me/children/{studentId}/exam-results` — NEW
- `GET /api/v1/parents/me/children/{studentId}/feedback` — NEW (non-private only)
- `POST /api/v1/feedback` — NEW (teacher→student)
- `GET /api/v1/students/me/feedback` — NEW
- `PUT /api/v1/exam-attempts/{id}/grade` — NEW (teacher manual grade for TEXT questions)
- `GET/DELETE /api/v1/admin/parents/**` — NEW

**Dependencies:** B1 (parent_profiles, parent_students), B3 (CourseService), B4 (ExamService).

**Exit criteria:**
- Parent access test: parent with active link to student can retrieve student's course progress; parent without link gets 403.
- Feedback test: teacher creates feedback on a lesson; student can read it via `GET /api/v1/students/me/feedback`; parent reads it via their child's feedback endpoint.
- Private feedback (`is_private=true`) is not returned to parent endpoint.
- Manual grading: TEXT attempt graded by teacher transitions `exam_attempts.status` to GRADED; `score` and `passed` updated.
- Admin parent CRUD tests pass.

**Estimated effort:** 12 PD  
*(5 PD: parent content endpoints; 4 PD: feedback module; 3 PD: manual grading + admin parent endpoints)*

---

### B8 – Redis Caching, S3 Migration & Roles Table

**Tier:** Advanced

**Scope:**
- Replace AI daily limit tracking (currently in-memory) with Redis keys `ai_limit:{userId}:{date}`.
- Add Spring Cache (`@Cacheable`) to teacher public profile and subscription plan list queries; TTL 5 minutes.
- Complete `S3StorageService` using `software.amazon.awssdk:s3`; activate via `${STORAGE_PROVIDER:s3}`; migrate existing local uploads to S3 bucket (or leave existing files, serve new uploads from S3).
- Create `roles` table (V35) and seed system roles; wire to admin permissions management UI.
- Raise file upload size limits: `spring.servlet.multipart.max-file-size=500MB`.

**DB migrations:**

| Version | File | Description |
|---|---|---|
| V35 | `V35__roles_table.sql` | Create `roles` table; insert system roles (`STUDENT`, `TEACHER`, `ADMIN`, `PARENT`) |

**API endpoints (ref [04](04-api-endpoints.md)):**
- `GET /api/v1/admin/roles` — NEW (list all roles for permissions UI)
- Existing `GET /api/v1/teachers/{id}` and `GET /api/v1/subscription-plans` — MODIFIED (now cache-backed)

**Dependencies:** B1 (Redis Spring dependency), B3 (video storage migration).

**Exit criteria:**
- Cache test: second call to `GET /api/v1/teachers/{id}` does not hit the DB (verified with query counter in test).
- S3 upload test: file upload stores to S3 bucket (use LocalStack Testcontainer); presigned URL returned.
- AI limit test: daily limit counter persists across JVM restart (Redis survives restart; in-memory did not).
- V35 migration applies; roles table seeded; admin can query roles.

**Estimated effort:** 10 PD  
*(4 PD: S3 adapter + migration; 3 PD: Redis caching + AI limit; 3 PD: roles table + admin endpoint + tests)*

---

## 4. Frontend Phases

Frontend phases are organized by application and tier. All phases require the Jana Shared library (F1) and the specified backend phase to be available on `dev`.

---

### F1 – Workspace Scaffolding & Jana Shared Library

**Tier:** Foundation  
**Backend dependency:** B1 (auth endpoints, device token)

**Scope:**
- Create the full Gradle multi-project workspace structure (see [11-gradle-structure.md](11-gradle-structure.md)).
- Implement `jana-shared` library with these modules:
  - `core`: `BaseViewModel`, `UiState`, `Intent`, `Effect`, navigation primitives, `LanguageManager` (AR/EN + RTL/LTR).
  - `network`: Ktor client setup, `AuthInterceptor` (injects Bearer token), `TokenRefreshPlugin` (auto-refresh on 401), error response parsing.
  - `data`: Room base (`BaseDao`, `AppDatabase`), DataStore for user session and preferences.
  - `design`: Material 3 theme tokens, shared layout composables (`JanaScaffold`, `JanaTopBar`, `LoadingOverlay`, `ErrorState`), RTL-aware spacing.
  - `resources`: Shared string resources (`strings.xml` via CMP Resources), shared icons.
- Verify all four app skeletons (student, teacher, admin, parent) compile with `implementation(projects.janaShared.core)`.

**Exit criteria:**
- `./gradlew :jana-student:app:compileKotlinAndroid` passes (all four apps).
- `./gradlew :jana-student:app:iosSimulatorArm64Test` passes (or equivalent iOS compile step).
- `./gradlew :jana-student:app:compileKotlinDesktop` passes (all four apps).
- `janaShared:core` unit tests pass (ViewModel lifecycle, StateFlow emission).

**Estimated effort:** 10 PD  
*(4 PD: Gradle structure + version catalog; 4 PD: shared library modules; 2 PD: compile verification across all platforms)*

---

### F2 – Student App: Auth & Teacher Discovery

**Tier:** Foundation  
**Backend dependency:** B1 (auth, enrollment endpoint stubs), B2 (enrollment, branding)

**Scope:**
- `feature-auth` module: login, register (STUDENT role), forgot/reset password, email verification screens + ViewModel + use cases.
- `feature-teacher-discovery` module: teacher list (search/filter by subject), teacher detail screen (profile + branding), enrollment action.
- Teacher branding applied to teacher detail screen (logo, colors, tagline).
- Room tables: `UserSession`, `EnrolledTeacher` for offline caching.
- DataStore: access token + refresh token storage.

**Consumed APIs:**  
`POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/forgot-password`, `/auth/reset-password`, `/auth/verify-email`; `GET /teachers`, `GET /teachers/{id}`, `GET /teachers/{id}/branding`; `POST /api/v1/enrollment`, `GET /api/v1/students/me/teachers`

**Exit criteria:**
- Android UI test: student registers, logs in, browses teacher list, opens teacher detail, enrolls, sees teacher branding applied. Full navigation round trip.
- Token auto-refresh: access token expired → silent refresh via `TokenRefreshPlugin` → original request retried.
- Offline: teacher list cached in Room; displayed when network unavailable.
- iOS and Desktop compile with no errors.

**Estimated effort:** 12 PD  
*(5 PD: auth feature; 5 PD: teacher discovery + branding; 2 PD: session caching + tests)*

---

### F3 – Student App: Subscriptions & Live Lessons

**Tier:** Core  
**Backend dependency:** B2 (per-teacher subscription plans), B1 (live lessons + Zoom)

**Scope:**
- `feature-subscriptions` module: browse teacher subscription plans, purchase flow (payment gateway redirect), subscription status screen.
- `feature-live-lessons` module: upcoming live lessons list, Zoom join (Zoom SDK or WebView), lesson detail.
- Booking flow: select lesson slot, confirm booking (uses subscription credits).
- Student profile screen (`feature-profile`).
- Push notification handling for lesson reminders (FCM foreground/background).

**Consumed APIs:**  
`GET /teachers/{id}/subscription-plans`, `POST /subscriptions`, `GET /subscriptions/me`; `GET /lessons`, `GET /lessons/{id}`, `POST /bookings`, `GET /lessons/{id}/zoom/join`, `POST /lessons/{id}/zoom/signature`; `GET /students/me`, `PUT /students/me`; `POST /users/device-token`

**Exit criteria:**
- Android UI test: student subscribes to plan, books a lesson, opens Zoom join URL.
- Subscription plan list displays only the selected teacher's plans (multi-teacher isolation verified in UI).
- Zoom SDK signature generated by backend; student joins meeting.
- FCM device token registered on first launch.

**Estimated effort:** 10 PD  
*(4 PD: subscriptions; 4 PD: live lessons + Zoom; 2 PD: profile + notifications)*

---

### F4 – Student App: Recorded Courses & Exams

**Tier:** Core  
**Backend dependency:** B3 (courses, videos), B4 (exams)

**Scope:**
- `feature-courses` module: course list (teacher-scoped), unit list, recorded lesson player (ExoPlayer on Android; Compose media on Desktop).
- `feature-exams` module: exam list, timed exam attempt (countdown timer driven by server-issued `timeLimitSeconds`), open exam attempt, results screen with per-question feedback.
- Course purchase flow (redirects to gateway; polls for activation).
- Video progress tracking (local Room table: `LessonProgress`).

**Consumed APIs:**  
`GET /teachers/{id}/courses`, `GET /courses/{id}`, `GET /courses/{id}/units`, `GET /units/{id}/lessons`, `GET /recorded-lessons/{id}`, `GET /recorded-lessons/{id}/video`, `GET /recorded-lessons/{id}/files`; `POST /courses/{id}/purchase`; `GET /teachers/{id}/exams`, `GET /exams/{id}`, `POST /exams/{id}/attempt`, `POST /exam-attempts/{id}/submit`, `GET /exam-attempts/{id}`, `GET /students/me/exam-attempts`

**Exit criteria:**
- Timed exam: countdown timer starts from `timeLimitSeconds`; on expiry auto-submits attempt.
- Video player on Android: HLS/MP4 from S3 presigned URL; progress bar; resume from last position (Room).
- Exam results: correct answers highlighted; score and pass/fail displayed.
- iOS and Desktop compile with platform-specific video player implementations.

**Estimated effort:** 15 PD  
*(6 PD: courses + video player; 7 PD: exam attempt UI + timer; 2 PD: purchase flow + progress caching)*

---

### F5 – Student App: AI, Messaging & Notifications

**Tier:** Advanced  
**Backend dependency:** B6 (messaging + WebSocket), existing AI endpoints

**Scope:**
- `feature-ai` module: AI conversation list, chat screen (send/receive messages, lesson context selector).
- `feature-messaging` module: teacher conversation list, real-time chat screen (WebSocket/STOMP via Ktor websocket client), message persistence in Room.
- `feature-notifications` module: notifications list, unread badge, mark-read actions.
- Student feedback view (`GET /students/me/feedback`) shown on profile or dedicated screen.

**Consumed APIs:**  
`GET/POST /ai/conversations`, `POST /ai/conversations/{id}/messages`, `POST /ai/lessons/{id}/summarize`, `POST /ai/lessons/{id}/practice-questions`; `GET/POST /conversations`, `GET /conversations/{id}/messages`; WebSocket `SUBSCRIBE /topic/conversations/{id}`; `GET /notifications`, `PUT /notifications/{id}/read`, `PUT /notifications/read-all`; `GET /students/me/feedback`

**Exit criteria:**
- WebSocket integration test: student sends a message, teacher's connected session receives it in <1 second (staging environment).
- AI conversation: message sent → Gemini response rendered in chat bubble; token usage not exposed to client.
- Notifications: badge count decrements on mark-read; list reflects server state on next launch.

**Estimated effort:** 10 PD  
*(3 PD: AI feature; 5 PD: WebSocket messaging; 2 PD: notifications + feedback)*

---

### F6 – Teacher App

**Tier:** Core + Advanced  
**Backend dependency:** B2, B3, B4, B5, B6, B7

**Scope (full teacher app feature set):**
- Auth (teacher role registration, approval-pending state)
- Dashboard: live lesson summary, student count, earnings overview
- Teacher branding editor (logo, colors, tagline upload)
- Student management: enrolled student list, student progress view, feedback compose
- Subscription plan management: create/edit/deactivate plans
- Live lesson scheduling + Zoom start
- Recorded course CRUD: course → unit → lesson hierarchy, video upload, file upload
- Exam CRUD: create exam, add questions and answers, publish, view attempts, manual grade TEXT questions
- Student messaging (WebSocket chat with enrolled students)
- Payment history / earnings
- Settings: profile, availability, subjects

**Consumed APIs:** All teacher-role endpoints from [04-api-endpoints.md](04-api-endpoints.md) §6, §9–§14, §15.

**Exit criteria:**
- Teacher registers, is approved by admin, creates a course with a unit, records a lesson, uploads a video, creates an exam with 3 questions, publishes the course.
- Teacher schedules a live lesson, starts it via Zoom start URL.
- Teacher views all enrolled students and sends feedback to one.
- Android, iOS, and Desktop compile cleanly.

**Estimated effort:** 25 PD  
*(6 PD: dashboard + branding + settings; 7 PD: course/unit/lesson CRUD + uploads; 5 PD: exam CRUD + grading; 4 PD: student management + feedback; 3 PD: messaging; 2 PD: live lessons + earnings — plus 2 PD integration)*

---

### F7 – Admin App

**Tier:** Advanced  
**Backend dependency:** B1–B8 (all backend phases)

**Scope:**
- Super admin auth (manual DB-seeded admin account)
- Global dashboard: user totals, active teachers, revenue summary
- User CRUD: list all users, change role/status, teacher approval/suspension
- Teacher CRUD + branding management override
- Student CRUD + parent-student link management
- Parent CRUD
- Subscription plan management (per-teacher)
- Payment gateway management (create/edit gateway, toggle active/default)
- Transaction management: payment history with filter
- Enrollment management: view/suspend enrollments
- Course management: moderate courses, archive
- Exam management: view attempts, moderate
- Audit log viewer
- Roles and permissions management (V35)

**Consumed APIs:** All `/api/v1/admin/**` endpoints from [04-api-endpoints.md](04-api-endpoints.md) §20.

**Exit criteria:**
- Admin approves a teacher, creates a payment gateway, views audit log entry for the approval.
- Admin suspends an enrollment; student gets 403 on subsequent course access.
- Android, iOS, Desktop compile cleanly.

**Estimated effort:** 18 PD  
*(4 PD: auth + dashboard; 6 PD: user/teacher/student/parent CRUD; 4 PD: payment gateway + transaction management; 4 PD: audit log + enrollment + course management)*

---

### F8 – Parent App

**Tier:** Advanced  
**Backend dependency:** B7 (parent endpoints)

**Scope:**
- Parent auth (register with PARENT role, email verification)
- Link children: search student by email, link, view pending/active links
- Multi-child navigation: switch between linked children
- Per-child views: enrolled teachers, course progress, upcoming lessons, exam results, teacher feedback (non-private)
- Push notifications (lesson reminders for child's upcoming lessons)
- Optional teacher messaging: read-only view of child's conversation history

**Consumed APIs:** All `/api/v1/parents/**` endpoints from [04-api-endpoints.md](04-api-endpoints.md) §7.

**Exit criteria:**
- Parent registers, links two student accounts, switches between them in the navigation.
- Parent views child's course list and exam results.
- Private feedback not visible to parent.
- Android, iOS, Desktop compile cleanly.

**Estimated effort:** 12 PD  
*(3 PD: auth + profile; 4 PD: child linking + multi-child nav; 5 PD: child progress views)*

---

## 5. Phase Summary Table

### Backend

| Phase | Tier | DB migrations | Key deliverables | Effort (PD) |
|---|---|---|---|---|
| B1 | Foundation | V16–V19 | PARENT role, enrollment table, branding table, Redis rate limiter | 10 |
| B2 | Foundation | V20–V21 | Enrollment API, branding API, subscription per-teacher refactor | 12 |
| B3 | Core | V22–V27 | Courses, units, recorded lessons, videos, files, purchases, S3 abstraction | 20 |
| B4 | Core | V29–V31 | Exams, questions, answers, attempts, auto-grading | 15 |
| B5 | Core | V28, V32 | Real payment gateway adapter, gateway admin, lesson attendance | 14 |
| B6 | Advanced | V34 | Messaging module, WebSocket/STOMP, Redis pub/sub broker | 15 |
| B7 | Advanced | V33 | Parent content endpoints, teacher feedback, manual grading | 12 |
| B8 | Advanced | V35 | Redis cache, S3 full migration, roles table | 10 |
| **Total** | | **V16–V35** | | **108 PD** |

### Frontend

| Phase | Tier | Backend requires | Key deliverables | Effort (PD) |
|---|---|---|---|---|
| F1 | Foundation | B1 | Workspace, jana-shared library, 4 app skeletons | 10 |
| F2 | Foundation | B1, B2 | Student auth, teacher discovery, enrollment, branding | 12 |
| F3 | Core | B2, existing | Student subscriptions, live lessons, Zoom join, profile | 10 |
| F4 | Core | B3, B4 | Student courses, video player, exam attempt, results | 15 |
| F5 | Advanced | B6, existing AI | Student AI chat, teacher messaging, notifications, feedback | 10 |
| F6 | Advanced | B2–B7 | Full teacher app | 25 |
| F7 | Advanced | B1–B8 | Full admin app | 18 |
| F8 | Advanced | B7 | Full parent app | 12 |
| **Total** | | | | **112 PD** |

**Grand total: ~220 PD** (backend + frontend combined, concurrent streams, ~11 months for a 2+2 team under stated assumptions)
