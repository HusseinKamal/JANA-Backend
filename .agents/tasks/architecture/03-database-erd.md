# Jana Backend – Database ERD & Table Specifications

> Cross-references: [02-backend-architecture.md](02-backend-architecture.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md)

Claims marked **EXISTING** are verified from migrations V1–V15 in `src/main/resources/db/migration/`. Claims marked **NEW** or **MODIFIED** are design proposals that do not yet exist in the codebase.

---

## 1. Status Legend

| Label | Meaning |
|---|---|
| **EXISTING** | Table/column already created by a Flyway migration (V1–V15). Source-verified. |
| **MODIFIED** | Existing table that requires a new Flyway migration to add or change columns/constraints. |
| **NEW** | Does not exist. Requires a new Flyway migration. |

---

## 2. Spec Name → DB Table Name Mapping

The spec uses conceptual names (PascalCase). The database uses snake_case plurals. The table below is the authoritative mapping for every table in the spec.

| Spec name | DB table name | Status | First migration |
|---|---|---|---|
| Users | `users` | EXISTING | V1 |
| Roles | `roles` | NEW | V35 |
| Teachers | `teacher_profiles` | EXISTING | V2 |
| Students | `student_profiles` | EXISTING | V2 |
| Parents | `parent_profiles` | NEW | V16 |
| ParentStudents | `parent_students` | NEW | V17 |
| TeacherStudents | `teacher_students` | NEW | V18 |
| TeacherBranding | `teacher_branding` | NEW | V19 |
| SubscriptionPlans | `subscription_plans` | EXISTING → MODIFIED | V6 → V20 |
| Subscriptions | `student_subscriptions` | EXISTING → MODIFIED | V6 → V21 |
| Courses | `courses` | NEW | V22 |
| CoursePurchases | `course_purchases` | NEW | V27 |
| Units | `units` | NEW | V23 |
| Lessons *(LMS recorded)* | `recorded_lessons` | NEW | V24 |
| Videos | `videos` | NEW | V25 |
| LessonFiles | `lesson_files` | NEW | V26 |
| Exams | `exams` | NEW | V29 |
| Questions | `questions` | NEW | V30 |
| Answers | `answers` | NEW | V30 |
| ExamAttempts | `exam_attempts` | NEW | V31 |
| StudentAnswers | `student_answers` | NEW | V31 |
| LiveLessons | `lessons` | EXISTING | V4 |
| LessonAttendance | `lesson_attendance` | NEW | V32 |
| Feedback | `feedback` | NEW | V33 |
| Conversations | `conversations` | NEW | V34 |
| Messages | `messages` | NEW | V34 |
| Payments | `payments` | EXISTING → MODIFIED | V6 → V28 |
| PaymentGateways | `payment_gateways` | NEW | V28 |
| Notifications | `notifications` | EXISTING | V9 |
| AIConversations | `ai_conversations` | EXISTING | V8 |
| AIMessages | `ai_messages` | EXISTING | V8 |

**Critical disambiguation:**

- **LiveLessons** (spec) = `lessons` table (EXISTING, V4). This is the existing live scheduled session table with Zoom integration.
- **Lessons** (spec) = `recorded_lessons` table (NEW). This is recorded LMS content inside course units. The name "lessons" is overloaded in the spec; this document uses `recorded_lessons` as the DB name to remove ambiguity.
- **Feedback** (spec) = `feedback` table (NEW). Teacher-to-student written feedback. Distinct from the existing `reviews` table (not in spec) which captures student-to-teacher star ratings.
- **Teachers** (spec) = `teacher_profiles` table. `teacher_profiles.id` (UUID) is the teacher tenant key used as a foreign key across all teacher-scoped resources. See [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md).

---

## 3. Full Mermaid erDiagram

The diagram uses actual DB table names. PK = primary key, FK = foreign key, UK = unique key. Only key columns are shown in entities; full column specs appear in §4.

```mermaid
erDiagram

    %% ── Identity & Access ──────────────────────────────────────────────
    users {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar full_name
        text avatar_url
        varchar role "STUDENT|TEACHER|ADMIN|PARENT"
        varchar status "ACTIVE|SUSPENDED|DELETED"
        boolean email_verified
        varchar provider "LOCAL|GOOGLE"
        varchar provider_id
        timestamptz created_at
        timestamptz updated_at
    }

    roles {
        uuid id PK
        varchar name UK "STUDENT|TEACHER|ADMIN|PARENT"
        varchar display_name
        text description
        boolean is_system
        timestamptz created_at
        timestamptz updated_at
    }

    teacher_profiles {
        uuid id PK
        uuid user_id FK,UK
        text bio
        text profile_image
        text qualifications
        int experience_years
        varchar timezone
        varchar approval_status "PENDING|APPROVED|SUSPENDED"
        numeric average_rating
        int revenue_share_pct
        timestamptz created_at
        timestamptz updated_at
    }

    student_profiles {
        uuid id PK
        uuid user_id FK,UK
        text profile_image
        varchar timezone
        varchar preferred_language
        text bio
        timestamptz created_at
        timestamptz updated_at
    }

    parent_profiles {
        uuid id PK
        uuid user_id FK,UK
        text profile_image
        varchar timezone
        varchar preferred_language
        varchar phone_number
        timestamptz created_at
        timestamptz updated_at
    }

    parent_students {
        uuid id PK
        uuid parent_id FK
        uuid student_id FK
        varchar status "ACTIVE|REMOVED"
        timestamptz linked_at
        timestamptz created_at
        timestamptz updated_at
    }

    teacher_students {
        uuid id PK
        uuid teacher_id FK
        uuid student_id FK
        varchar status "ACTIVE|WITHDRAWN|SUSPENDED"
        timestamptz enrolled_at
        timestamptz withdrawn_at
        timestamptz created_at
        timestamptz updated_at
    }

    teacher_branding {
        uuid id PK
        uuid teacher_id FK,UK
        text logo_url
        text banner_url
        varchar primary_color
        varchar secondary_color
        varchar accent_color
        varchar tagline
        varchar custom_domain UK
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Subscriptions ───────────────────────────────────────────────────
    subscription_plans {
        uuid id PK
        uuid teacher_id FK
        varchar name
        text description
        numeric price
        varchar currency
        int duration_days
        int lesson_credits
        varchar status "ACTIVE|INACTIVE"
        timestamptz created_at
        timestamptz updated_at
    }

    student_subscriptions {
        uuid id PK
        uuid student_id FK
        uuid teacher_id FK
        uuid plan_id FK
        timestamptz start_at
        timestamptz end_at
        varchar status "ACTIVE|EXPIRED|CANCELLED"
        int remaining_credits
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Recorded Courses & Content ──────────────────────────────────────
    courses {
        uuid id PK
        uuid teacher_id FK
        varchar title
        text description
        text thumbnail_url
        numeric price
        varchar currency
        varchar status "DRAFT|PUBLISHED|ARCHIVED"
        varchar level "BEGINNER|INTERMEDIATE|ADVANCED"
        varchar language
        int estimated_duration_minutes
        timestamptz deleted_at
        timestamptz created_at
        timestamptz updated_at
    }

    units {
        uuid id PK
        uuid course_id FK
        varchar title
        text description
        int position
        varchar status "DRAFT|PUBLISHED"
        timestamptz deleted_at
        timestamptz created_at
        timestamptz updated_at
    }

    recorded_lessons {
        uuid id PK
        uuid unit_id FK
        varchar title
        text description
        int position
        boolean is_free_preview
        varchar status "DRAFT|PUBLISHED"
        timestamptz deleted_at
        timestamptz created_at
        timestamptz updated_at
    }

    videos {
        uuid id PK
        uuid recorded_lesson_id FK,UK
        varchar title
        text storage_key
        text storage_url
        text thumbnail_url
        int duration_seconds
        bigint file_size_bytes
        varchar content_type
        varchar processing_status "PENDING|PROCESSING|READY|FAILED"
        timestamptz created_at
        timestamptz updated_at
    }

    lesson_files {
        uuid id PK
        uuid recorded_lesson_id FK
        varchar file_name
        text storage_key
        text storage_url
        varchar file_type
        bigint file_size_bytes
        text description
        int position
        timestamptz created_at
        timestamptz updated_at
    }

    course_purchases {
        uuid id PK
        uuid student_id FK
        uuid course_id FK
        uuid teacher_id FK
        uuid payment_id FK
        numeric amount_paid
        varchar currency
        varchar status "ACTIVE|REFUNDED"
        timestamptz purchased_at
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Exams ───────────────────────────────────────────────────────────
    exams {
        uuid id PK
        uuid teacher_id FK
        varchar title
        text description
        varchar exam_type "TIMED|OPEN"
        varchar scope "LESSON|UNIT|COURSE"
        uuid recorded_lesson_id FK
        uuid unit_id FK
        uuid course_id FK
        int duration_minutes
        int pass_score
        int max_attempts
        timestamptz deadline_at
        varchar status "DRAFT|PUBLISHED|ARCHIVED"
        timestamptz deleted_at
        timestamptz created_at
        timestamptz updated_at
    }

    questions {
        uuid id PK
        uuid exam_id FK
        text question_text
        varchar question_type "SINGLE_CHOICE|MULTIPLE_CHOICE|TRUE_FALSE|TEXT"
        int position
        int score_points
        text explanation
        timestamptz created_at
        timestamptz updated_at
    }

    answers {
        uuid id PK
        uuid question_id FK
        text answer_text
        boolean is_correct
        int position
        timestamptz created_at
        timestamptz updated_at
    }

    exam_attempts {
        uuid id PK
        uuid exam_id FK
        uuid student_id FK
        varchar status "IN_PROGRESS|SUBMITTED|GRADED|TIMED_OUT"
        numeric score
        boolean passed
        int time_limit_seconds
        timestamptz started_at
        timestamptz submitted_at
        timestamptz graded_at
        timestamptz created_at
        timestamptz updated_at
    }

    student_answers {
        uuid id PK
        uuid attempt_id FK
        uuid question_id FK
        uuid selected_answer_id FK
        text text_answer
        boolean is_correct
        numeric score_earned
        timestamptz created_at
    }

    %% ── Live Lessons ────────────────────────────────────────────────────
    lessons {
        uuid id PK
        uuid teacher_id FK
        uuid subject_id FK
        varchar title
        timestamptz start_at
        timestamptz end_at
        varchar timezone
        numeric price
        varchar currency
        int capacity
        int enrolled_count
        varchar lesson_type "ONE_TO_ONE|GROUP"
        varchar status "DRAFT|SCHEDULED|LIVE|COMPLETED|CANCELLED"
        timestamptz created_at
        timestamptz updated_at
    }

    lesson_attendance {
        uuid id PK
        uuid live_lesson_id FK
        uuid student_id FK
        timestamptz joined_at
        timestamptz left_at
        int duration_minutes
        boolean attended
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Feedback & Messaging ────────────────────────────────────────────
    feedback {
        uuid id PK
        uuid teacher_id FK
        uuid student_id FK
        uuid live_lesson_id FK
        uuid exam_attempt_id FK
        text content
        boolean is_private
        timestamptz created_at
        timestamptz updated_at
    }

    conversations {
        uuid id PK
        uuid teacher_id FK
        uuid student_id FK
        timestamptz last_message_at
        int teacher_unread_count
        int student_unread_count
        timestamptz created_at
        timestamptz updated_at
    }

    messages {
        uuid id PK
        uuid conversation_id FK
        uuid sender_id FK
        text content
        varchar message_type "TEXT|IMAGE|FILE"
        text file_url
        boolean is_read
        timestamptz read_at
        timestamptz deleted_at
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Payments ────────────────────────────────────────────────────────
    payments {
        uuid id PK
        uuid user_id FK
        uuid teacher_id FK
        uuid gateway_id FK
        uuid subscription_id FK
        uuid course_purchase_id FK
        numeric amount
        varchar currency
        varchar payment_provider
        varchar provider_transaction_id UK
        varchar status "PENDING|PAID|FAILED|REFUNDED"
        jsonb metadata
        timestamptz created_at
        timestamptz updated_at
    }

    payment_gateways {
        uuid id PK
        varchar name UK
        varchar display_name
        varchar provider_key UK
        boolean is_active
        boolean is_default
        jsonb config
        timestamptz created_at
        timestamptz updated_at
    }

    %% ── Notifications & AI ──────────────────────────────────────────────
    notifications {
        uuid id PK
        uuid user_id FK
        varchar type
        varchar title
        text body
        text image_url
        varchar action_type
        text action_value
        boolean is_read
        timestamptz sent_at
        jsonb meta
        timestamptz created_at
        timestamptz updated_at
    }

    ai_conversations {
        uuid id PK
        uuid student_id FK
        uuid lesson_id FK
        varchar title
        timestamptz created_at
        timestamptz updated_at
    }

    ai_messages {
        uuid id PK
        uuid conversation_id FK
        varchar role "USER|ASSISTANT|SYSTEM"
        text content
        int token_usage
        timestamptz created_at
    }

    %% ── Relationships ───────────────────────────────────────────────────

    users ||--o| teacher_profiles : "has profile"
    users ||--o| student_profiles : "has profile"
    users ||--o| parent_profiles : "has profile"
    users ||--o{ notifications : "receives"
    users ||--o{ ai_conversations : "has"
    users ||--o{ payments : "makes"
    users ||--o{ messages : "sends"
    users ||--o{ teacher_students : "is student in"
    users ||--o{ parent_students : "is monitored"
    users ||--o{ student_subscriptions : "subscribes"
    users ||--o{ course_purchases : "buys"
    users ||--o{ exam_attempts : "attempts"
    users ||--o{ lesson_attendance : "attends"
    users ||--o{ conversations : "is student in"
    users ||--o{ feedback : "receives feedback"

    teacher_profiles ||--o| teacher_branding : "configures"
    teacher_profiles ||--o{ teacher_students : "has students"
    teacher_profiles ||--o{ subscription_plans : "owns"
    teacher_profiles ||--o{ courses : "teaches"
    teacher_profiles ||--o{ lessons : "schedules (live)"
    teacher_profiles ||--o{ exams : "creates"
    teacher_profiles ||--o{ feedback : "gives"
    teacher_profiles ||--o{ conversations : "in"
    teacher_profiles ||--o{ student_subscriptions : "receives"
    teacher_profiles ||--o{ course_purchases : "earns from"

    parent_profiles ||--o{ parent_students : "monitors"

    subscription_plans ||--o{ student_subscriptions : "subscribed via"
    student_subscriptions ||--o{ payments : "paid via"

    courses ||--o{ units : "contains"
    courses ||--o{ exams : "has course exam"
    courses ||--o{ course_purchases : "purchased via"

    units ||--o{ recorded_lessons : "contains"
    units ||--o{ exams : "has unit exam"

    recorded_lessons ||--o| videos : "has"
    recorded_lessons ||--o{ lesson_files : "has files"
    recorded_lessons ||--o{ exams : "has lesson exam"

    exams ||--o{ questions : "contains"
    exams ||--o{ exam_attempts : "taken via"
    questions ||--o{ answers : "has"
    exam_attempts ||--o{ student_answers : "records"
    answers ||--o{ student_answers : "selected in"
    exam_attempts ||--o{ feedback : "associated with"

    lessons ||--o{ lesson_attendance : "records"
    lessons ||--o{ feedback : "associated with"
    lessons ||--o{ ai_conversations : "context for"

    conversations ||--o{ messages : "contains"

    payment_gateways ||--o{ payments : "processes"
    course_purchases ||--o{ payments : "paid via"

    ai_conversations ||--o{ ai_messages : "contains"
```

---

## 4. Table Column Specifications

Columns marked **(EXISTING)** are confirmed in the named Flyway migration. Columns marked **(NEW in Vn)** are proposed.

---

### 4.1 `users` — EXISTING (V1) · MODIFIED (V16)

Spec: **Users**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | Platform-wide user identity key |
| `email` | `VARCHAR(255)` | NOT NULL, UNIQUE | Login identifier; lowercase enforced by application |
| `password_hash` | `VARCHAR(255)` | NULLABLE | BCrypt hash. NULL for OAuth-only accounts |
| `full_name` | `VARCHAR(255)` | NULLABLE | Canonical display name; profile tables must not duplicate this |
| `avatar_url` | `TEXT` | NULLABLE | Profile picture URL |
| `role` | `VARCHAR(20)` | NOT NULL, DEFAULT `'STUDENT'`, CHECK IN (`'STUDENT'`,`'TEACHER'`,`'ADMIN'`,`'PARENT'`) | Primary role discriminator; used in JWT claims and Spring Security authorities. `'PARENT'` **added in V16**. |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'SUSPENDED'`,`'DELETED'`) | Soft-delete via `'DELETED'`; suspended accounts cannot log in |
| `email_verified` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Flipped to `TRUE` after OTP verification |
| `provider` | `VARCHAR(20)` | NOT NULL, DEFAULT `'LOCAL'` | Auth provider: `'LOCAL'` or `'GOOGLE'` |
| `provider_id` | `VARCHAR(255)` | NULLABLE | OAuth subject ID from Google; NULL for LOCAL accounts |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Row creation timestamp |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Last modification timestamp |

Soft delete: `status = 'DELETED'` (logical). No hard DELETE endpoint exists.

Existing indexes (V1): `idx_users_email` (unique), `idx_users_provider_id` (partial, WHERE `provider_id IS NOT NULL`).

---

### 4.2 `roles` — NEW (V35)

Spec: **Roles**

Purpose: Named roles for the admin permissions management feature ("Admin roles and permissions"). The `users.role` column remains the runtime discriminator for JWT performance; this table is used by admin UI and the permissions engine.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | Role identifier |
| `name` | `VARCHAR(50)` | NOT NULL, UNIQUE | Machine-readable role name. System values: `'STUDENT'`, `'TEACHER'`, `'ADMIN'`, `'PARENT'` |
| `display_name` | `VARCHAR(100)` | NOT NULL | Human-readable label for admin UI |
| `description` | `TEXT` | NULLABLE | Explanation of what this role can do |
| `is_system` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | `TRUE` for the four platform-defined roles; prevents deletion |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Seed data (applied in V35): Insert rows for `STUDENT`, `TEACHER`, `ADMIN`, `PARENT` with `is_system = TRUE`.

---

### 4.3 `teacher_profiles` — EXISTING (V2, V14)

Spec: **Teachers**. This table's `id` is the **teacher tenant key** referenced across all teacher-scoped resources.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | Teacher tenant key; used as FK in courses, exams, branding, etc. |
| `user_id` | `UUID` | NOT NULL, UNIQUE, FK → `users(id)` ON DELETE CASCADE | 1:1 link to the user identity record |
| `bio` | `TEXT` | NULLABLE | Teacher self-description |
| `profile_image` | `TEXT` | NULLABLE | Storage URL for profile photo |
| `qualifications` | `TEXT` | NULLABLE | Academic/professional credentials |
| `experience_years` | `INT` | NULLABLE | Years of teaching experience |
| `timezone` | `VARCHAR(50)` | NOT NULL, DEFAULT `'UTC'` | IANA timezone for availability calculations |
| `approval_status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'PENDING'`, CHECK IN (`'PENDING'`,`'APPROVED'`,`'SUSPENDED'`) | New teachers start PENDING; admin must approve before they can create resources |
| `average_rating` | `NUMERIC(3,2)` | NULLABLE | Computed from `reviews`; updated when a new review is submitted |
| `revenue_share_pct` | `INT` | NOT NULL, DEFAULT `92`, CHECK BETWEEN 1 AND 100 | Added V14. Percentage of lesson revenue retained by teacher |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing indexes (V2): `idx_teacher_profiles_user_id`.
Existing index (V10): partial index on `average_rating DESC WHERE approval_status = 'APPROVED'` for teacher discovery.

---

### 4.4 `student_profiles` — EXISTING (V2)

Spec: **Students**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | Student profile key |
| `user_id` | `UUID` | NOT NULL, UNIQUE, FK → `users(id)` ON DELETE CASCADE | 1:1 link to user identity |
| `profile_image` | `TEXT` | NULLABLE | Storage URL for profile photo |
| `timezone` | `VARCHAR(50)` | NOT NULL, DEFAULT `'UTC'` | For scheduling and lesson reminders |
| `preferred_language` | `VARCHAR(20)` | NOT NULL, DEFAULT `'en'` | UI language preference; `'ar'` or `'en'` |
| `bio` | `TEXT` | NULLABLE | Student self-description |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing index (V2): `idx_student_profiles_user_id`.

Note: Most FK columns in other tables that relate to "a student" use `users.id` directly (following the existing convention in `bookings`, `ai_conversations`). `student_profiles.id` is used only when specifically joining to profile fields.

---

### 4.5 `parent_profiles` — NEW (V16)

Spec: **Parents**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | Parent profile key |
| `user_id` | `UUID` | NOT NULL, UNIQUE, FK → `users(id)` ON DELETE CASCADE | 1:1 link to user identity (`role = 'PARENT'`) |
| `profile_image` | `TEXT` | NULLABLE | Storage URL |
| `timezone` | `VARCHAR(50)` | NOT NULL, DEFAULT `'UTC'` | |
| `preferred_language` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ar'` | |
| `phone_number` | `VARCHAR(50)` | NULLABLE | Optional contact number for verification |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

---

### 4.6 `parent_students` — NEW (V17)

Spec: **ParentStudents**. Junction table linking parents to the students they monitor.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `parent_id` | `UUID` | NOT NULL, FK → `parent_profiles(id)` ON DELETE CASCADE | The monitoring parent |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE CASCADE | The monitored student (references `users.id`, not `student_profiles.id`) |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'REMOVED'`) | `REMOVED` when parent-student link is dissolved |
| `linked_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Timestamp when the link was established |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE (parent_id, student_id)` — one record per parent–student pair; re-linking updates the existing record's status.

Indexes: `idx_parent_students_parent ON parent_students(parent_id, status)`, `idx_parent_students_student ON parent_students(student_id, status)`.

Access rule: Before a parent accesses any student data, `parent_students` must have an `ACTIVE` row for that `(parent_id, student_id)` pair. See [05-auth-and-authorization.md §5 Rule 5](05-auth-and-authorization.md).

---

### 4.7 `teacher_students` — NEW (V18)

Spec: **TeacherStudents**. The enrollment pivot table that makes multi-teacher isolation possible. See [06-multi-teacher-isolation.md §4](06-multi-teacher-isolation.md).

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | The teacher tenant |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | The enrolled student |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'WITHDRAWN'`,`'SUSPENDED'`) | Enrollment state |
| `enrolled_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | When the enrollment last became ACTIVE |
| `withdrawn_at` | `TIMESTAMPTZ` | NULLABLE | Set when student withdraws |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Row creation; for re-enrollments enrolled_at is updated but created_at stays |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE (teacher_id, student_id)` — only one enrollment record per pair. Re-enrollment updates the existing row (`status = 'ACTIVE'`, `enrolled_at = now()`), it does not insert a new row.

Indexes: `idx_teacher_students_student ON teacher_students(student_id, status)`, `idx_teacher_students_teacher ON teacher_students(teacher_id, status)`.

Access rule: Every service method returning teacher-scoped content to a STUDENT caller must call `enrollmentService.requireActiveEnrollment(studentId, teacherId)` before querying data. Admin callers bypass this check.

---

### 4.8 `teacher_branding` — NEW (V19)

Spec: **TeacherBranding**. Per-teacher visual theme served to client apps.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, UNIQUE, FK → `teacher_profiles(id)` ON DELETE CASCADE | Exactly one branding record per teacher |
| `logo_url` | `TEXT` | NULLABLE | Storage URL of the teacher's logo image |
| `banner_url` | `TEXT` | NULLABLE | Storage URL of the teacher's banner/cover image |
| `primary_color` | `VARCHAR(9)` | NULLABLE | Hex color code, e.g. `'#FF6B35'` |
| `secondary_color` | `VARCHAR(9)` | NULLABLE | Secondary theme color |
| `accent_color` | `VARCHAR(9)` | NULLABLE | Accent color for buttons and highlights |
| `tagline` | `VARCHAR(255)` | NULLABLE | Short marketing slogan displayed on teacher profile |
| `custom_domain` | `VARCHAR(255)` | NULLABLE, UNIQUE | Optional vanity subdomain; must be globally unique |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

This table is upserted (INSERT ON CONFLICT DO UPDATE) via `PUT /api/v1/branding/me`. 404 is not an error on `GET /api/v1/teachers/{teacherId}/branding` — returns 204 No Content if no branding has been configured.

---

### 4.9 `subscription_plans` — EXISTING (V6) · MODIFIED (V20)

Spec: **SubscriptionPlans**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | **(NEW in V20)** NOT NULL after data migration, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Teacher who owns this plan. See migration plan §6 for existing data handling. |
| `name` | `VARCHAR(100)` | NOT NULL | Plan display name. Existing global UNIQUE constraint on `name` dropped; replaced by UNIQUE(`teacher_id`, `name`) in V20. |
| `description` | `TEXT` | NULLABLE | Plan details shown to students |
| `price` | `NUMERIC(10,2)` | NOT NULL | Plan price |
| `currency` | `VARCHAR(10)` | NOT NULL, DEFAULT `'EGP'` | ISO 4217 currency code |
| `duration_days` | `INT` | NOT NULL | Subscription duration |
| `lesson_credits` | `INT` | NOT NULL | Number of live lesson bookings included |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'INACTIVE'`) | Inactive plans cannot be purchased but existing subscriptions continue |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

V20 changes: drop `UNIQUE(name)` → add `UNIQUE(teacher_id, name)`, add `teacher_id` column.

Index added in V20: `idx_subscription_plans_teacher ON subscription_plans(teacher_id, status)`.

---

### 4.10 `student_subscriptions` — EXISTING (V6) · MODIFIED (V21)

Spec: **Subscriptions**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Subscribing student |
| `teacher_id` | `UUID` | **(NEW in V21)** NOT NULL after data migration, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Teacher whose plan was purchased; added for fast per-teacher queries |
| `plan_id` | `UUID` | NOT NULL, FK → `subscription_plans(id)` ON DELETE RESTRICT | The purchased plan |
| `start_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Subscription start date |
| `end_at` | `TIMESTAMPTZ` | NOT NULL | Subscription expiry date |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'EXPIRED'`,`'CANCELLED'`) | Current state |
| `remaining_credits` | `INT` | NOT NULL, CHECK `>= 0` | Live lesson booking credits left |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

V21 changes: drop existing V7 partial unique index `uq_active_student_plan ON student_subscriptions(student_id, plan_id) WHERE status='ACTIVE'`; add `teacher_id` column; create `UNIQUE(student_id, plan_id, teacher_id) WHERE status='ACTIVE'`.

Indexes added in V21: `idx_student_subs_teacher ON student_subscriptions(teacher_id)`.

---

### 4.11 `courses` — NEW (V22)

Spec: **Courses**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Owning teacher tenant |
| `title` | `VARCHAR(255)` | NOT NULL | Course display title |
| `description` | `TEXT` | NULLABLE | Full course description |
| `thumbnail_url` | `TEXT` | NULLABLE | Cover image URL |
| `price` | `NUMERIC(10,2)` | NOT NULL, DEFAULT `0.00` | Standalone purchase price. `0.00` = free for enrolled students |
| `currency` | `VARCHAR(10)` | NOT NULL, DEFAULT `'EGP'` | |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'DRAFT'`, CHECK IN (`'DRAFT'`,`'PUBLISHED'`,`'ARCHIVED'`) | Only PUBLISHED courses are visible to students |
| `level` | `VARCHAR(20)` | NULLABLE, CHECK IN (`'BEGINNER'`,`'INTERMEDIATE'`,`'ADVANCED'`) | Difficulty level |
| `language` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ar'` | Primary content language |
| `estimated_duration_minutes` | `INT` | NULLABLE | Computed or manually set total duration |
| `deleted_at` | `TIMESTAMPTZ` | NULLABLE | Soft delete timestamp |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Soft delete: `deleted_at IS NOT NULL` hides the course from student queries; teacher and admin can still see archived/deleted courses.

Index: `idx_courses_teacher ON courses(teacher_id, status) WHERE deleted_at IS NULL`.

---

### 4.12 `units` — NEW (V23)

Spec: **Units**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `course_id` | `UUID` | NOT NULL, FK → `courses(id)` ON DELETE CASCADE | Parent course |
| `title` | `VARCHAR(255)` | NOT NULL | Unit display title |
| `description` | `TEXT` | NULLABLE | Unit overview |
| `position` | `INT` | NOT NULL, DEFAULT `0` | Ordering within the course; unique per course |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'DRAFT'`, CHECK IN (`'DRAFT'`,`'PUBLISHED'`) | Draft units not visible to students |
| `deleted_at` | `TIMESTAMPTZ` | NULLABLE | Soft delete |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Index: `idx_units_course ON units(course_id, position) WHERE deleted_at IS NULL`.

---

### 4.13 `recorded_lessons` — NEW (V24)

Spec: **Lessons** (LMS recorded content; not live sessions — see `lessons` for LiveLessons).

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `unit_id` | `UUID` | NOT NULL, FK → `units(id)` ON DELETE CASCADE | Parent unit |
| `title` | `VARCHAR(255)` | NOT NULL | Lesson display title |
| `description` | `TEXT` | NULLABLE | Lesson summary |
| `position` | `INT` | NOT NULL, DEFAULT `0` | Ordering within the unit |
| `is_free_preview` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Free preview lessons visible without purchase/enrollment |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'DRAFT'`, CHECK IN (`'DRAFT'`,`'PUBLISHED'`) | Only PUBLISHED lessons visible to students (unless free preview) |
| `deleted_at` | `TIMESTAMPTZ` | NULLABLE | Soft delete |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Index: `idx_recorded_lessons_unit ON recorded_lessons(unit_id, position) WHERE deleted_at IS NULL`.

---

### 4.14 `videos` — NEW (V25)

Spec: **Videos**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `recorded_lesson_id` | `UUID` | NOT NULL, UNIQUE, FK → `recorded_lessons(id)` ON DELETE CASCADE | 1:1 with recorded_lessons; each lesson has at most one primary video |
| `title` | `VARCHAR(255)` | NULLABLE | Video title (defaults to lesson title if null) |
| `storage_key` | `TEXT` | NOT NULL | S3-compatible object storage key |
| `storage_url` | `TEXT` | NULLABLE | Public URL or presigned URL (refreshed on access) |
| `thumbnail_url` | `TEXT` | NULLABLE | Thumbnail image URL |
| `duration_seconds` | `INT` | NULLABLE | Video duration; set after transcoding |
| `file_size_bytes` | `BIGINT` | NULLABLE | Original file size |
| `content_type` | `VARCHAR(50)` | NOT NULL, DEFAULT `'video/mp4'` | MIME type |
| `processing_status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'PENDING'`, CHECK IN (`'PENDING'`,`'PROCESSING'`,`'READY'`,`'FAILED'`) | Transcoding pipeline state |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

---

### 4.15 `lesson_files` — NEW (V26)

Spec: **LessonFiles**. Supplementary files (PDF, PPTX, DOCX) attached to a recorded lesson.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `recorded_lesson_id` | `UUID` | NOT NULL, FK → `recorded_lessons(id)` ON DELETE CASCADE | Parent recorded lesson |
| `file_name` | `VARCHAR(255)` | NOT NULL | Display file name (e.g. `Chapter1.pdf`) |
| `storage_key` | `TEXT` | NOT NULL | S3-compatible object storage key |
| `storage_url` | `TEXT` | NULLABLE | Public or presigned access URL |
| `file_type` | `VARCHAR(50)` | NULLABLE | MIME type (e.g. `application/pdf`) |
| `file_size_bytes` | `BIGINT` | NULLABLE | File size in bytes |
| `description` | `TEXT` | NULLABLE | Optional description of the file content |
| `position` | `INT` | NOT NULL, DEFAULT `0` | Download list ordering |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Index: `idx_lesson_files_lesson ON lesson_files(recorded_lesson_id, position)`.

---

### 4.16 `course_purchases` — NEW (V27)

Spec: **CoursePurchases**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Purchasing student |
| `course_id` | `UUID` | NOT NULL, FK → `courses(id)` ON DELETE RESTRICT | Purchased course |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Denormalized for fast teacher revenue queries |
| `payment_id` | `UUID` | NULLABLE, FK → `payments(id)` ON DELETE SET NULL | Associated payment; NULL if course was free |
| `amount_paid` | `NUMERIC(10,2)` | NOT NULL | Amount paid at time of purchase |
| `currency` | `VARCHAR(10)` | NOT NULL, DEFAULT `'EGP'` | Currency at time of purchase |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ACTIVE'`, CHECK IN (`'ACTIVE'`,`'REFUNDED'`) | |
| `purchased_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Exact purchase time |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE(student_id, course_id) WHERE status = 'ACTIVE'` — prevents duplicate active purchases; allows re-purchase after refund.

Indexes: `idx_course_purchases_student ON course_purchases(student_id)`, `idx_course_purchases_course ON course_purchases(course_id)`.

Access rule: Course content is accessible if `course_purchases` has an ACTIVE row for `(student_id, course_id)` **or** if the student has an active enrollment with that teacher and the course `price = 0`.

---

### 4.17 `exams` — NEW (V29)

Spec: **Exams**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Owning teacher |
| `title` | `VARCHAR(255)` | NOT NULL | Exam display title |
| `description` | `TEXT` | NULLABLE | Instructions shown to students |
| `exam_type` | `VARCHAR(20)` | NOT NULL, DEFAULT `'OPEN'`, CHECK IN (`'TIMED'`,`'OPEN'`) | TIMED exams enforce a countdown; OPEN have no time limit |
| `scope` | `VARCHAR(20)` | NOT NULL, CHECK IN (`'LESSON'`,`'UNIT'`,`'COURSE'`) | What level of content this exam covers |
| `recorded_lesson_id` | `UUID` | NULLABLE, FK → `recorded_lessons(id)` ON DELETE CASCADE | Set when `scope = 'LESSON'` |
| `unit_id` | `UUID` | NULLABLE, FK → `units(id)` ON DELETE CASCADE | Set when `scope = 'UNIT'` |
| `course_id` | `UUID` | NULLABLE, FK → `courses(id)` ON DELETE CASCADE | Set when `scope = 'COURSE'` |
| `duration_minutes` | `INT` | NULLABLE | Required when `exam_type = 'TIMED'` |
| `pass_score` | `INT` | NOT NULL, DEFAULT `60` | Minimum percentage to pass |
| `max_attempts` | `INT` | NOT NULL, DEFAULT `1` | 0 = unlimited attempts |
| `deadline_at` | `TIMESTAMPTZ` | NULLABLE | Server-validated submission deadline; null = no deadline |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'DRAFT'`, CHECK IN (`'DRAFT'`,`'PUBLISHED'`,`'ARCHIVED'`) | Draft exams not visible to students |
| `deleted_at` | `TIMESTAMPTZ` | NULLABLE | Soft delete |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Check constraint: exactly one of `recorded_lesson_id`, `unit_id`, `course_id` must be non-null matching the `scope` value.

Index: `idx_exams_teacher ON exams(teacher_id, status) WHERE deleted_at IS NULL`.

Business rules: Exam deadlines are validated server-side when a student starts an attempt. The server records `started_at` and `time_limit_seconds` on `exam_attempts`; submission after the deadline or timeout is automatically rejected or marked TIMED_OUT.

---

### 4.18 `questions` — NEW (V30)

Spec: **Questions**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `exam_id` | `UUID` | NOT NULL, FK → `exams(id)` ON DELETE CASCADE | Parent exam |
| `question_text` | `TEXT` | NOT NULL | The question body (may contain HTML/Markdown) |
| `question_type` | `VARCHAR(20)` | NOT NULL, DEFAULT `'SINGLE_CHOICE'`, CHECK IN (`'SINGLE_CHOICE'`,`'MULTIPLE_CHOICE'`,`'TRUE_FALSE'`,`'TEXT'`) | Determines how `student_answers` are recorded and graded |
| `position` | `INT` | NOT NULL, DEFAULT `0` | Display ordering within the exam |
| `score_points` | `INT` | NOT NULL, DEFAULT `1` | Points awarded for a correct answer |
| `explanation` | `TEXT` | NULLABLE | Shown to student after attempt grading |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

---

### 4.19 `answers` — NEW (V30)

Spec: **Answers**. Answer options for choice-type questions.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `question_id` | `UUID` | NOT NULL, FK → `questions(id)` ON DELETE CASCADE | Parent question |
| `answer_text` | `TEXT` | NOT NULL | The answer option text |
| `is_correct` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Whether this is a correct answer option |
| `position` | `INT` | NOT NULL, DEFAULT `0` | Display ordering |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Security note: `is_correct` must never be returned to a student before the attempt is graded/submitted. The API must strip this field from student-facing responses.

---

### 4.20 `exam_attempts` — NEW (V31)

Spec: **ExamAttempts**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `exam_id` | `UUID` | NOT NULL, FK → `exams(id)` ON DELETE RESTRICT | The exam being attempted |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | The attempting student |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'IN_PROGRESS'`, CHECK IN (`'IN_PROGRESS'`,`'SUBMITTED'`,`'GRADED'`,`'TIMED_OUT'`) | Attempt lifecycle state |
| `score` | `NUMERIC(5,2)` | NULLABLE | Percentage score; calculated when GRADED |
| `passed` | `BOOLEAN` | NULLABLE | Whether score ≥ `exams.pass_score`; set when GRADED |
| `time_limit_seconds` | `INT` | NULLABLE | Copied from `exam.duration_minutes * 60` at attempt start; NULL for OPEN exams |
| `started_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | Server-recorded attempt start time |
| `submitted_at` | `TIMESTAMPTZ` | NULLABLE | When the student submitted |
| `graded_at` | `TIMESTAMPTZ` | NULLABLE | When auto-grading completed |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Business rules: The number of rows in `exam_attempts` for a `(student_id, exam_id)` pair is validated against `exams.max_attempts` before a new attempt is allowed. TIMED_OUT status is set by a server-side scheduler when `started_at + time_limit_seconds` has elapsed.

Index: `idx_exam_attempts_student ON exam_attempts(student_id, exam_id)`.

---

### 4.21 `student_answers` — NEW (V31)

Spec: **StudentAnswers**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `attempt_id` | `UUID` | NOT NULL, FK → `exam_attempts(id)` ON DELETE CASCADE | Parent attempt |
| `question_id` | `UUID` | NOT NULL, FK → `questions(id)` ON DELETE RESTRICT | The question answered |
| `selected_answer_id` | `UUID` | NULLABLE, FK → `answers(id)` ON DELETE RESTRICT | Chosen answer option; NULL for TEXT-type questions |
| `text_answer` | `TEXT` | NULLABLE | Free-text response; used when `question_type = 'TEXT'` |
| `is_correct` | `BOOLEAN` | NULLABLE | Set during grading; NULL until graded |
| `score_earned` | `NUMERIC(5,2)` | NOT NULL, DEFAULT `0` | Points earned for this answer |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE(attempt_id, question_id)` — one answer row per question per attempt.

---

### 4.22 `lessons` — EXISTING (V4)

Spec: **LiveLessons**. Scheduled live teaching sessions; not to be confused with `recorded_lessons`.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Hosting teacher |
| `subject_id` | `UUID` | NOT NULL, FK → `subjects(id)` ON DELETE RESTRICT | Subject (from platform-wide catalogue) |
| `title` | `VARCHAR(255)` | NOT NULL | Lesson title |
| `description` | `TEXT` | NULLABLE | Lesson description |
| `start_at` | `TIMESTAMPTZ` | NOT NULL | Scheduled start time |
| `end_at` | `TIMESTAMPTZ` | NOT NULL | Scheduled end time; enforced `end_at > start_at` |
| `timezone` | `VARCHAR(100)` | NOT NULL, DEFAULT `'UTC'` | IANA timezone of the teacher at scheduling time |
| `price` | `NUMERIC(10,2)` | NOT NULL, DEFAULT `0` | Per-booking price; `0` = free or subscription-covered |
| `currency` | `VARCHAR(10)` | NOT NULL, DEFAULT `'EGP'` | |
| `capacity` | `INT` | NOT NULL, DEFAULT `1`, CHECK `>= 1` | Maximum students |
| `enrolled_count` | `INT` | NOT NULL, DEFAULT `0`, CHECK `>= 0 AND <= capacity` | Current booking count; incremented atomically |
| `lesson_type` | `VARCHAR(20)` | NOT NULL, DEFAULT `'ONE_TO_ONE'`, CHECK IN (`'ONE_TO_ONE'`,`'GROUP'`) | |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'DRAFT'`, CHECK IN (`'DRAFT'`,`'SCHEDULED'`,`'LIVE'`,`'COMPLETED'`,`'CANCELLED'`) | Lifecycle state; transitions are enforced by `LessonService` |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing indexes (V4): `idx_lessons_teacher_id`, `idx_lessons_subject_id`, `idx_lessons_start_at`, `idx_lessons_status`.

Additional index (V10): composite `(status, start_at)`.

No soft delete. Cancelled lessons remain with `status = 'CANCELLED'` for audit and refund processing.

---

### 4.23 `lesson_attendance` — NEW (V32)

Spec: **LessonAttendance**. Attendance records for live lesson sessions.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `live_lesson_id` | `UUID` | NOT NULL, FK → `lessons(id)` ON DELETE RESTRICT | The live lesson attended |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Attending student |
| `joined_at` | `TIMESTAMPTZ` | NULLABLE | Zoom join timestamp (from webhook or SDK event) |
| `left_at` | `TIMESTAMPTZ` | NULLABLE | Zoom leave timestamp |
| `duration_minutes` | `INT` | NULLABLE | Computed: `EXTRACT(EPOCH FROM (left_at - joined_at)) / 60` |
| `attended` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Set to TRUE when `joined_at IS NOT NULL` |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE(live_lesson_id, student_id)` — one attendance record per student per lesson.

---

### 4.24 `feedback` — NEW (V33)

Spec: **Feedback**. Teacher-to-student written feedback on a lesson or exam attempt. Distinct from `reviews` (student-to-teacher star ratings).

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Teacher authoring the feedback |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Student receiving the feedback |
| `live_lesson_id` | `UUID` | NULLABLE, FK → `lessons(id)` ON DELETE SET NULL | Optional association with a live lesson |
| `exam_attempt_id` | `UUID` | NULLABLE, FK → `exam_attempts(id)` ON DELETE SET NULL | Optional association with an exam attempt |
| `content` | `TEXT` | NOT NULL | Feedback text body |
| `is_private` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | If TRUE, visible only to the student and teacher; parent cannot see it |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Indexes: `idx_feedback_teacher_student ON feedback(teacher_id, student_id)`, `idx_feedback_exam_attempt ON feedback(exam_attempt_id) WHERE exam_attempt_id IS NOT NULL`.

Access rule: Students can read their own feedback. Parents can read non-private feedback for their linked children. Teacher can read and delete their own feedback. Admin can access all.

---

### 4.25 `conversations` — NEW (V34)

Spec: **Conversations**. One-to-one messaging thread between a student and a teacher.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `teacher_id` | `UUID` | NOT NULL, FK → `teacher_profiles(id)` ON DELETE RESTRICT | Teacher participant |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Student participant |
| `last_message_at` | `TIMESTAMPTZ` | NULLABLE | Updated when a new message is sent; used for sorting |
| `teacher_unread_count` | `INT` | NOT NULL, DEFAULT `0` | Unread messages for the teacher |
| `student_unread_count` | `INT` | NOT NULL, DEFAULT `0` | Unread messages for the student |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Unique constraint: `UNIQUE(teacher_id, student_id)` — exactly one conversation per pair. Created on first message if not already existing.

Access rule: Conversations are only creatable between enrolled pairs (student must be ACTIVE enrolled with the teacher). Admin can read all conversations.

Indexes: `idx_conversations_teacher ON conversations(teacher_id, last_message_at DESC)`, `idx_conversations_student ON conversations(student_id, last_message_at DESC)`.

---

### 4.26 `messages` — NEW (V34)

Spec: **Messages**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `conversation_id` | `UUID` | NOT NULL, FK → `conversations(id)` ON DELETE CASCADE | Parent conversation |
| `sender_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | Message author |
| `content` | `TEXT` | NOT NULL | Message body text |
| `message_type` | `VARCHAR(20)` | NOT NULL, DEFAULT `'TEXT'`, CHECK IN (`'TEXT'`,`'IMAGE'`,`'FILE'`) | |
| `file_url` | `TEXT` | NULLABLE | Storage URL for IMAGE or FILE messages |
| `is_read` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Whether the recipient has read this message |
| `read_at` | `TIMESTAMPTZ` | NULLABLE | Timestamp when marked read |
| `deleted_at` | `TIMESTAMPTZ` | NULLABLE | Soft delete — sender can unsend a message; content replaced with null/placeholder |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Index: `idx_messages_conversation ON messages(conversation_id, created_at DESC) WHERE deleted_at IS NULL`.

Real-time delivery: New messages are broadcast via STOMP WebSocket to the recipient's user queue (`/user/queue/messages`). The REST API provides history and pagination. See [04-api-endpoints.md §16](04-api-endpoints.md) for the WebSocket specification.

---

### 4.27 `payments` — EXISTING (V6) · MODIFIED (V28)

Spec: **Payments**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `user_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE RESTRICT | The payer (always a student) |
| `teacher_id` | `UUID` | **(NEW in V28)** NULLABLE, FK → `teacher_profiles(id)` ON DELETE SET NULL | Denormalized for teacher revenue queries |
| `gateway_id` | `UUID` | **(NEW in V28)** NULLABLE, FK → `payment_gateways(id)` ON DELETE SET NULL | Gateway used for this payment |
| `subscription_id` | `UUID` | NULLABLE, FK → `student_subscriptions(id)` ON DELETE RESTRICT | Set when payment is for a subscription |
| `course_purchase_id` | `UUID` | **(NEW in V28)** NULLABLE, FK → `course_purchases(id)` ON DELETE RESTRICT | Set when payment is for a course purchase |
| `amount` | `NUMERIC(10,2)` | NOT NULL | Payment amount |
| `currency` | `VARCHAR(10)` | NOT NULL, DEFAULT `'EGP'` | |
| `payment_provider` | `VARCHAR(50)` | NOT NULL | Gateway identifier string (e.g. `'MOCK'`, `'STRIPE'`). Retained as denormalized log field. |
| `provider_transaction_id` | `VARCHAR(255)` | UNIQUE, NULLABLE | External transaction ID; set on webhook callback |
| `status` | `VARCHAR(20)` | NOT NULL, DEFAULT `'PENDING'`, CHECK IN (`'PENDING'`,`'PAID'`,`'FAILED'`,`'REFUNDED'`) | Payment state; only `PAID` activates the purchase |
| `metadata` | `JSONB` | NULLABLE | Raw gateway response payload for debugging |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Business rule: Payment status transitions to `PAID` only on verified gateway webhook (see `webhook_events` idempotency table). Never trust client-side payment confirmation.

Existing indexes (V6): `idx_payments_user_id`, `idx_payments_status`.

---

### 4.28 `payment_gateways` — NEW (V28)

Spec: **PaymentGateways**. Admin-managed configuration table for available payment providers.

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `name` | `VARCHAR(100)` | NOT NULL, UNIQUE | Internal gateway name (e.g. `'STRIPE'`, `'PAYMOB'`, `'FAWRY'`) |
| `display_name` | `VARCHAR(100)` | NOT NULL | Label shown in admin UI |
| `provider_key` | `VARCHAR(50)` | NOT NULL, UNIQUE | Matches the `PaymentProvider` strategy key in `PaymentProviderConfig` |
| `is_active` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Only active gateways are selectable for new payments |
| `is_default` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | Default gateway used when none is specified. CHECK that at most one row has `is_default = TRUE`. |
| `config` | `JSONB` | NULLABLE | Encrypted gateway credentials (API keys, secrets). Never returned to clients. |
| `supported_currencies` | `TEXT[]` | NULLABLE | Array of supported ISO currency codes |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Security note: `config` JSONB contains sensitive credentials. The API layer must never return this column to any client, including admin. Use a separate key management service or encrypt at the application layer before persisting.

---

### 4.29 `notifications` — EXISTING (V9)

Spec: **Notifications**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `user_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE CASCADE | Recipient |
| `type` | `VARCHAR(50)` | NOT NULL | Notification category (e.g. `LESSON_STARTING`, `EXAM_GRADED`) |
| `title` | `VARCHAR(255)` | NOT NULL | Notification title |
| `body` | `TEXT` | NULLABLE | Notification body text |
| `image_url` | `TEXT` | NULLABLE | Optional image URL |
| `action_type` | `VARCHAR(50)` | NULLABLE | Deep-link action type (e.g. `OPEN_LESSON`, `OPEN_COURSE`) |
| `action_value` | `TEXT` | NULLABLE | Deep-link action payload (e.g. lesson ID) |
| `is_read` | `BOOLEAN` | NOT NULL, DEFAULT `FALSE` | |
| `sent_at` | `TIMESTAMPTZ` | NULLABLE | When the FCM push was sent |
| `meta` | `JSONB` | NOT NULL, DEFAULT `'{}'` | Additional structured data |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing indexes (V9): `idx_notifications_user_id`, `idx_notifications_unread (user_id, is_read) WHERE is_read = FALSE`.

Additional indexes (V10): composite `(user_id, type, action_value, created_at)`.

---

### 4.30 `ai_conversations` — EXISTING (V8)

Spec: **AIConversations**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `student_id` | `UUID` | NOT NULL, FK → `users(id)` ON DELETE CASCADE | Conversation owner |
| `lesson_id` | `UUID` | NULLABLE, FK → `lessons(id)` ON DELETE SET NULL | Optional live lesson context for AI-grounded responses |
| `title` | `VARCHAR(255)` | NOT NULL | Conversation title (auto-generated from first message) |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |
| `updated_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing indexes (V8): `idx_ai_conversations_student`, `idx_ai_conversations_lesson`.

---

### 4.31 `ai_messages` — EXISTING (V8)

Spec: **AIMessages**

| Column | Type | Constraints | Description |
|---|---|---|---|
| `id` | `UUID` | PK, DEFAULT `gen_random_uuid()` | |
| `conversation_id` | `UUID` | NOT NULL, FK → `ai_conversations(id)` ON DELETE CASCADE | Parent conversation |
| `role` | `VARCHAR(20)` | NOT NULL, CHECK IN (`'USER'`,`'ASSISTANT'`,`'SYSTEM'`) | Message role in the LLM conversation |
| `content` | `TEXT` | NOT NULL | Message text |
| `token_usage` | `INT` | NULLABLE | Gemini token count for this message |
| `created_at` | `TIMESTAMPTZ` | NOT NULL, DEFAULT `now()` | |

Existing indexes (V8, V10): `idx_ai_messages_conversation`, composite `(conversation_id, created_at)`.

---

## 5. Indexes and Unique Constraints Summary

### 5.1 Existing indexes (V1–V15)

| Table | Index name | Columns | Type |
|---|---|---|---|
| `users` | `idx_users_email` | `email` | UNIQUE |
| `users` | `idx_users_provider_id` | `provider_id` WHERE `provider_id IS NOT NULL` | Partial |
| `refresh_tokens` | `idx_refresh_tokens_user_id` | `user_id` | Regular |
| `student_profiles` | `idx_student_profiles_user_id` | `user_id` | Regular |
| `teacher_profiles` | `idx_teacher_profiles_user_id` | `user_id` | Regular |
| `teacher_profiles` | *(V10)* | `average_rating DESC WHERE approval_status='APPROVED'` | Partial DESC |
| `lessons` | `idx_lessons_teacher_id` | `teacher_id` | Regular |
| `lessons` | `idx_lessons_subject_id` | `subject_id` | Regular |
| `lessons` | `idx_lessons_start_at` | `start_at` | Regular |
| `lessons` | `idx_lessons_status` | `status` | Regular |
| `lessons` | *(V10)* | `(status, start_at)` | Composite |
| `bookings` | `idx_bookings_lesson_id` | `lesson_id` | Regular |
| `bookings` | `idx_bookings_student_id` | `student_id` | Regular |
| `bookings` | `uq_active_booking` | `(lesson_id, student_id) WHERE status != 'CANCELLED'` | Partial UNIQUE |
| `bookings` | *(V10)* | `(student_id, status)` | Composite |
| `student_subscriptions` | `idx_student_subs_student` | `student_id` | Regular |
| `student_subscriptions` | `idx_student_subs_status` | `(status, end_at)` | Composite |
| `student_subscriptions` | `uq_active_student_plan` | `(student_id, plan_id) WHERE status='ACTIVE'` | Partial UNIQUE — **REPLACED in V21** |
| `student_subscriptions` | *(V10)* | `(student_id, end_at) WHERE status='ACTIVE'` | Partial |
| `payments` | `idx_payments_user_id` | `user_id` | Regular |
| `payments` | `idx_payments_status` | `status` | Regular |
| `refresh_tokens` | *(V10)* | `(token_hash) WHERE revoked=FALSE` | Partial |
| `ai_conversations` | `idx_ai_conversations_student` | `student_id` | Regular |
| `ai_conversations` | `idx_ai_conversations_lesson` | `lesson_id` | Regular |
| `ai_messages` | `idx_ai_messages_conversation` | `conversation_id` | Regular |
| `ai_messages` | *(V10)* | `(conversation_id, role, created_at)` | Composite |
| `notifications` | `idx_notifications_user_id` | `user_id` | Regular |
| `notifications` | `idx_notifications_unread` | `(user_id, is_read) WHERE is_read=FALSE` | Partial |
| `notifications` | *(V10)* | `(user_id, type, action_value, created_at)` | Composite |

### 5.2 New indexes (V17–V36)

| Table | Migration | Columns |
|---|---|---|
| `parent_students` | V17 | `(parent_id, status)`, `(student_id, status)` |
| `teacher_students` | V18 | `(student_id, status)`, `(teacher_id, status)` |
| `subscription_plans` | V20 | `(teacher_id, status)` |
| `student_subscriptions` | V21 | UNIQUE `(student_id, plan_id, teacher_id) WHERE status='ACTIVE'`; `(teacher_id)` |
| `courses` | V22 | `(teacher_id, status) WHERE deleted_at IS NULL` |
| `units` | V23 | `(course_id, position) WHERE deleted_at IS NULL` |
| `recorded_lessons` | V24 | `(unit_id, position) WHERE deleted_at IS NULL` |
| `lesson_files` | V26 | `(recorded_lesson_id, position)` |
| `course_purchases` | V27 | `(student_id)`, `(course_id)`, UNIQUE `(student_id, course_id) WHERE status='ACTIVE'` |
| `exams` | V29 | `(teacher_id, status) WHERE deleted_at IS NULL`; `(recorded_lesson_id)`; `(unit_id)`; `(course_id)` |
| `exam_attempts` | V31 | `(student_id, exam_id)` |
| `student_answers` | V31 | UNIQUE `(attempt_id, question_id)` |
| `lesson_attendance` | V32 | UNIQUE `(live_lesson_id, student_id)` |
| `feedback` | V33 | `(teacher_id, student_id)`, `(exam_attempt_id) WHERE exam_attempt_id IS NOT NULL` |
| `conversations` | V34 | UNIQUE `(teacher_id, student_id)`, `(teacher_id, last_message_at DESC)`, `(student_id, last_message_at DESC)` |
| `messages` | V34 | `(conversation_id, created_at DESC) WHERE deleted_at IS NULL` |
| `payments` | V28 | `(teacher_id)`, `(gateway_id)` |

---

## 6. Soft Delete Strategy

| Table | Strategy | Column | Query filter required |
|---|---|---|---|
| `users` | Logical delete via status | `status = 'DELETED'` | `WHERE status != 'DELETED'` on most queries |
| `courses` | Soft delete | `deleted_at TIMESTAMPTZ` | `WHERE deleted_at IS NULL` |
| `units` | Soft delete | `deleted_at TIMESTAMPTZ` | `WHERE deleted_at IS NULL` |
| `recorded_lessons` | Soft delete | `deleted_at TIMESTAMPTZ` | `WHERE deleted_at IS NULL` |
| `exams` | Soft delete | `deleted_at TIMESTAMPTZ` | `WHERE deleted_at IS NULL` |
| `messages` | Soft delete (content cleared) | `deleted_at TIMESTAMPTZ` | `WHERE deleted_at IS NULL` or return placeholder |
| All others | No soft delete | — | Hard deletions are restricted by FK RESTRICT rules |

Tables that must never be deleted (FK RESTRICT): `lessons`, `exam_attempts`, `student_subscriptions`, `payments`, `course_purchases`.

---

## 7. Migration Plan

### 7.1 Existing migration baseline

The last existing migration is `V15__audit_logs.sql`. All new migrations must start at V16. The double-underscore separator (`V{n}__{description}`) is required by Flyway.

All existing primary keys use `UUID` (`gen_random_uuid()`). No ID type migration is required.

### 7.2 New migration sequence

| Version | Filename | Description | Depends on |
|---|---|---|---|
| V16 | `V16__parent_role_and_profiles.sql` | Extend `users.role` CHECK to include `'PARENT'`; create `parent_profiles` | V1, V2 |
| V17 | `V17__parent_students.sql` | Create `parent_students` junction table | V16 |
| V18 | `V18__teacher_students.sql` | Create `teacher_students` enrollment table | V2 |
| V19 | `V19__teacher_branding.sql` | Create `teacher_branding` table | V2 |
| V20 | `V20__subscription_plans_teacher_scope.sql` | Add `teacher_id` (nullable) to `subscription_plans`; drop global UNIQUE(name); add UNIQUE(teacher_id, name) | V2, V6 |
| V21 | `V21__student_subscriptions_teacher_scope.sql` | Add `teacher_id` to `student_subscriptions`; drop V7 index; create new scoped index | V20 |
| V22 | `V22__courses.sql` | Create `courses` table | V2 |
| V23 | `V23__units.sql` | Create `units` table | V22 |
| V24 | `V24__recorded_lessons.sql` | Create `recorded_lessons` table | V23 |
| V25 | `V25__videos.sql` | Create `videos` table | V24 |
| V26 | `V26__lesson_files.sql` | Create `lesson_files` table | V24 |
| V27 | `V27__course_purchases.sql` | Create `course_purchases` table | V22 |
| V28 | `V28__payment_gateways.sql` | Create `payment_gateways`; add `teacher_id`, `gateway_id`, `course_purchase_id` to `payments` | V6, V27 |
| V29 | `V29__exams.sql` | Create `exams` table | V22, V23, V24 |
| V30 | `V30__questions_answers.sql` | Create `questions` and `answers` tables | V29 |
| V31 | `V31__exam_attempts_answers.sql` | Create `exam_attempts` and `student_answers` tables | V29, V30 |
| V32 | `V32__lesson_attendance.sql` | Create `lesson_attendance` table | V4 |
| V33 | `V33__feedback.sql` | Create `feedback` table | V2, V4, V31 |
| V34 | `V34__conversations_messages.sql` | Create `conversations` and `messages` tables | V2 |
| V35 | `V35__roles.sql` | Create `roles` table; seed system roles | — |
| V36 | `V36__new_table_indexes.sql` | Performance indexes for all tables added in V17–V35 | All preceding |

### 7.3 Critical migration details

#### V16 — Extending the CHECK constraint on `users.role`

PostgreSQL does not allow `ALTER TABLE ... ALTER CONSTRAINT`. The CHECK must be dropped and re-added:

```sql
-- Drop the existing unnamed check constraint generated by V1
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;

-- Add the updated constraint including PARENT
ALTER TABLE users ADD CONSTRAINT users_role_check
    CHECK (role IN ('STUDENT', 'TEACHER', 'ADMIN', 'PARENT'));

-- Create parent_profiles table
CREATE TABLE parent_profiles (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          UUID        NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    profile_image    TEXT,
    timezone         VARCHAR(50) NOT NULL DEFAULT 'UTC',
    preferred_language VARCHAR(20) NOT NULL DEFAULT 'ar',
    phone_number     VARCHAR(50),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_parent_profiles_user_id ON parent_profiles(user_id);
```

Note: If the CHECK constraint in V1 was created with an explicit name (verify by inspecting the actual migration), replace `users_role_check` with the correct name.

#### V20 — Subscription plans teacher scoping

This migration has a **breaking change** for existing data. The strategy for existing global plans:

```sql
-- Step 1: Add teacher_id as NULLABLE (allows existing rows to remain valid)
ALTER TABLE subscription_plans
    ADD COLUMN teacher_id UUID REFERENCES teacher_profiles(id) ON DELETE RESTRICT;

-- Step 2: Archive existing global plans (they have no teacher and can no longer be used)
-- This is irreversible. Confirm no active subscriptions depend on these plans first.
UPDATE subscription_plans
    SET status = 'INACTIVE'
    WHERE teacher_id IS NULL;

-- Step 3: Drop global unique constraint on name
ALTER TABLE subscription_plans DROP CONSTRAINT subscription_plans_name_key;

-- Step 4: Add teacher-scoped unique constraint
ALTER TABLE subscription_plans
    ADD CONSTRAINT uq_plan_teacher_name UNIQUE (teacher_id, name);

-- Step 5: Performance index
CREATE INDEX idx_subscription_plans_teacher
    ON subscription_plans(teacher_id, status)
    WHERE teacher_id IS NOT NULL;
```

**Data migration decision required:** Existing `student_subscriptions` rows that reference now-INACTIVE global plans remain valid (their `plan_id` FK is RESTRICT, not CASCADE). Those subscriptions continue to their `end_at` date. After all existing subscriptions expire, a follow-up migration can enforce `teacher_id NOT NULL` on both `subscription_plans` and `student_subscriptions`. **Do not enforce NOT NULL in V20 without product sign-off.**

#### V21 — Student subscriptions teacher scoping

```sql
-- Add teacher_id to student_subscriptions
ALTER TABLE student_subscriptions
    ADD COLUMN teacher_id UUID REFERENCES teacher_profiles(id) ON DELETE RESTRICT;

-- Back-fill teacher_id from subscription_plans for rows that have a teacher-scoped plan
UPDATE student_subscriptions ss
    SET teacher_id = sp.teacher_id
    FROM subscription_plans sp
    WHERE ss.plan_id = sp.id
      AND sp.teacher_id IS NOT NULL;

-- Drop the old V7 partial unique index
DROP INDEX IF EXISTS uq_active_student_plan;

-- Create the new scoped index (nullable teacher_id handled: NULLs are distinct in PostgreSQL partial indexes)
CREATE UNIQUE INDEX uq_active_student_plan
    ON student_subscriptions(student_id, plan_id, teacher_id)
    WHERE status = 'ACTIVE';

-- Additional index for teacher revenue queries
CREATE INDEX idx_student_subs_teacher
    ON student_subscriptions(teacher_id)
    WHERE teacher_id IS NOT NULL;
```

#### V28 — Payment gateways and payments extension

```sql
CREATE TABLE payment_gateways (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                VARCHAR(100) NOT NULL UNIQUE,
    display_name        VARCHAR(100) NOT NULL,
    provider_key        VARCHAR(50) NOT NULL UNIQUE,
    is_active           BOOLEAN     NOT NULL DEFAULT FALSE,
    is_default          BOOLEAN     NOT NULL DEFAULT FALSE,
    config              JSONB,
    supported_currencies TEXT[],
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Add columns to existing payments table
ALTER TABLE payments
    ADD COLUMN teacher_id UUID REFERENCES teacher_profiles(id) ON DELETE SET NULL,
    ADD COLUMN gateway_id UUID REFERENCES payment_gateways(id) ON DELETE SET NULL,
    ADD COLUMN course_purchase_id UUID REFERENCES course_purchases(id) ON DELETE RESTRICT;

CREATE INDEX idx_payments_teacher ON payments(teacher_id) WHERE teacher_id IS NOT NULL;
CREATE INDEX idx_payments_gateway ON payments(gateway_id) WHERE gateway_id IS NOT NULL;

-- Seed the existing mock gateway as a reference entry
INSERT INTO payment_gateways (name, display_name, provider_key, is_active, is_default)
    VALUES ('MOCK', 'Mock Payment (Dev)', 'MOCK', TRUE, TRUE);
```
