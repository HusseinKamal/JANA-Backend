# Jana – Summary, Gaps & Document Index

> Generated at the end of the architecture planning phase. All "exists" claims are source-verified against the files and Flyway migrations described in [00-current-state.md](00-current-state.md).

---

## 1. Brief Summary

The current Jana backend is a well-structured **Kotlin / Spring Boot 3.3.5 / Java 21** modular monolith with 20+ domain packages. It was originally built as a **live-tutoring marketplace**: students browse APPROVED teachers, book individual live sessions, and pay via a mock payment provider. The backend has solid foundations in JWT authentication, Zoom integration, Gemini AI conversations, Firebase FCM notifications, and an immutable audit log.

The new specification transforms Jana into a **multi-teacher educational platform** with four independent client applications. The core shift is from a simple tutoring marketplace to a full LMS where every teacher is an independent "tenant" with their own branding, subscription plans, recorded courses, exams, and student roster — plus an entirely new parent-monitoring dimension. None of the four frontend applications exist yet.

The existing backend must be **extended incrementally** rather than replaced. Approximately 20 items are confirmed correct (auth, Zoom, AI, notifications, payouts, audit), 8 require modification (subscriptions, payments, user roles, file storage), and 10 major capabilities must be built from scratch.

---

## 2. What Exists (Source-Verified)

| Capability | Evidence |
|---|---|
| Auth: register, login, Google OAuth, refresh, password reset, email verification | `com.jana.auth.*`, V1 migration |
| JWT stateless security (access + refresh, BCrypt, rate limiting) | `config/SecurityConfig.kt`, `JwtAuthFilter.kt`, `LoginRateLimiter.kt` |
| Three user roles: STUDENT, TEACHER, ADMIN | `UserRole` enum in `User.kt`; `users.role CHECK IN (...)` V1 |
| Teacher profiles, subjects, availability, teacher discovery | `com.jana.teacher.*`, V2–V3 |
| Live lessons lifecycle (DRAFT→LIVE→COMPLETED) | `com.jana.lesson.*`, V4 |
| Zoom Server-to-Server OAuth, meetings, webhook, SDK signature | `com.jana.zoom.*`, V5 |
| Global subscription plans + student subscriptions + mock payment | `com.jana.subscription.*`, `com.jana.payment.*`, V6–V7 |
| AI educational assistant via Gemini (conversations, daily limits) | `com.jana.ai.*`, V8 |
| In-app notifications + FCM push fan-out | `com.jana.notification.*`, V9 |
| Performance indexes | V10 |
| Student-to-teacher reviews | `com.jana.review.*`, V11–V12 |
| Live session materials (file upload, local filesystem) | `com.jana.upload.*`, V13 |
| Teacher payout management | `com.jana.payout.*`, V14 |
| Immutable audit log | `com.jana.audit.*`, V15 |
| Admin endpoints: user/teacher management, subscription plan CRUD, review moderation, payout, broadcast | `com.jana.admin.*` |
| REST under `/api/v1`, OpenAPI docs at `/docs` | All controllers |
| Modular monolith (Controller/Service/Repository/Entity/DTO pattern) | Consistent across all packages |

---

## 3. Gaps — Must Be Built

Each item below is completely absent from the current codebase.

| # | Gap | Required by spec | Planned migration(s) | Roadmap phase |
|---|---|---|---|---|
| 1 | PARENT role, `parent_profiles` table | Parent app auth | V16 | B1 |
| 2 | `parent_students` junction table | Parent monitoring children | V17 | B1 |
| 3 | `teacher_students` enrollment table | Multi-teacher isolation | V18 | B1 |
| 4 | `teacher_branding` table | Dynamic teacher branding | V19 | B1 |
| 5 | Enrollment API (`/api/v1/enrollment`) | Student enroll/withdraw/switch | V18 | B2 |
| 6 | Branding API (`/api/v1/branding`) | Teacher configures branding; client loads it | V19 | B2 |
| 7 | Recorded courses, units, recorded lessons | LMS model | V22–V24 | B3 |
| 8 | Videos (metadata + S3 storage) | Video player in student/teacher apps | V25 | B3 |
| 9 | Lesson files for recorded lessons | Downloadable materials | V26 | B3 |
| 10 | Course purchases | Students buy recorded courses | V27 | B3 |
| 11 | Exams, questions, answers | Exam bank | V29–V30 | B4 |
| 12 | Exam attempts + student answers + auto-grading | Exam lifecycle | V31 | B4 |
| 13 | `payment_gateways` table + admin CRUD | Real gateway management | V28 | B5 |
| 14 | Real payment provider adapter(s) | Webhook-activated purchases | V28 | B5 |
| 15 | `lesson_attendance` table | Zoom attendance tracking | V32 | B5 |
| 16 | Student–teacher messaging (`conversations`, `messages`) | Real-time chat | V34 | B6 |
| 17 | WebSocket / STOMP broker configuration | Real-time messaging | — | B6 |
| 18 | Parent content endpoints (progress, lessons, results, feedback) | Parent app feature set | V16, V17 | B7 |
| 19 | Teacher→student feedback (`feedback` table) | Feedback module | V33 | B7 |
| 20 | `roles` table (admin permissions system) | Fine-grained admin permissions | V35 | B8 |
| 21 | S3-compatible object storage adapter | Videos + large files | — | B8 |
| 22 | Redis integration (Spring dependency + configuration) | Distributed rate limiting, caching, pub/sub | — | B1 / B8 |
| 23 | All four frontend applications | Full platform | — | F1–F8 |

---

## 4. Conflicts — Existing Code vs New Spec

Each conflict requires a schema migration or code change that may break backward compatibility with existing data or clients.

| # | Conflict | Existing behaviour | Required behaviour | Impact |
|---|---|---|---|---|
| C1 | Subscription plans are global, not per-teacher | `subscription_plans` has no `teacher_id`; all students see one platform-wide catalogue | Each teacher owns independent plans | Major: schema migration (V20), service rewrite, existing data migration strategy needed |
| C2 | `student_subscriptions` not teacher-scoped | Unique index is `(student_id, plan_id)` without teacher scope | Active subscription is `UNIQUE(student_id, plan_id, teacher_id)` | Schema migration (V21), drop V7 index |
| C3 | Only 3 user roles (no PARENT) | `users.role CHECK IN ('STUDENT','TEACHER','ADMIN')` | Must include `'PARENT'` | V16 migration alters CHECK constraint; `UserRole` enum extended |
| C4 | The word "lesson" is overloaded | `lessons` table = live scheduled sessions with Zoom | Spec uses "lesson" for both live sessions and LMS recorded content | Naming disambiguation: live sessions stay in `lessons`; recorded LMS content goes into `recorded_lessons` (new table) |
| C5 | Feedback direction is student→teacher only | `reviews` table: student rates teacher after a completed lesson | Spec requires teacher→student feedback as a separate `feedback` table | New `feedback` table (V33); `reviews` is not renamed but is a different concept |
| C6 | No explicit enrollment relationship | Student–teacher link is implicit through bookings | `teacher_students` table required as the basis for all teacher-scoped access control | V18 migration; all existing "students who booked from teacher" records may need backfilling |
| C7 | File storage is local filesystem only | `UploadService` stores at `${UPLOAD_DIR}`, serves via `/files/{uuid}`, max 10 MB | S3-compatible storage for videos (can exceed 500 MB); presigned URLs | `StorageService` interface + `S3StorageService` impl; config flag `${STORAGE_PROVIDER}` |
| C8 | Redis is in env vars but not wired | `REDIS_HOST/PORT/PASSWORD` in `.env.example`; zero Spring Redis dependency | `spring-boot-starter-data-redis`; replace `LoginRateLimiter` in-memory counter | Add dependency, Redis config, replace `LoginRateLimiter` |
| C9 | Payment provider is mock-only | `MockPaymentProvider` only; `PaymentProviderConfig` reads a single configured provider | Multiple real gateways, admin-managed configuration, gateway activation | `payment_gateways` table (V28); real adapter implementations |
| C10 | Teacher profile is a simple profile, not a tenant root | `teacher_profiles` has bio/image/qualifications; used as a session identity record | `teacher_profiles.id` is the tenant key; all new teacher-owned resources FK to it | Conceptual shift (already partially in place for `lessons`, `payouts`, `reviews`); no migration needed for the existing pattern, but all new tables must include `teacher_id FK→teacher_profiles` |

---

## 5. Document Index

All documents are located at `d:\AndroidApps\JANA\jana-backend\.agents\tasks\architecture\`.

| File | Title | Contents | Status |
|---|---|---|---|
| `spec.md` | Jana Specification (condensed) | The authoritative project specification in compressed form | Exists (source) |
| `00-current-state.md` | Current State Inventory | Build config, Flyway migrations V1–V15, package inventory, endpoint inventory, security architecture, external integrations, spec compliance gap analysis | Exists |
| `01-system-architecture.md` | System Architecture | Component diagram (Mermaid), tech stack per layer, key architectural decisions, what is built vs proposed | Exists |
| `02-backend-architecture.md` | Backend Architecture | Existing and proposed module breakdown, standard file layout, naming conventions, cross-cutting concerns (security, error handling, auditing, FCM, file storage, Redis, logging), configuration reference | Exists |
| `03-database-erd.md` | Database ERD & Table Specifications | Spec→DB table name mapping, full Mermaid erDiagram, complete column specs for all tables (EXISTING + NEW + MODIFIED), migration notes | Exists |
| `04-api-endpoints.md` | REST API Endpoint Reference | All endpoints grouped by resource; EXISTING / MODIFIED / NEW labels; request/response shapes; authorization per endpoint; standard error codes | Exists |
| `05-auth-and-authorization.md` | Authentication & Authorization | JWT flow sequences, roles, permission matrix (student/teacher/admin/parent), multi-teacher enrollment authorization model, teacherId scoping rules, security implementation checklist | Exists |
| `06-multi-teacher-isolation.md` | Multi-Teacher Isolation | The multi-tenant model, tenant key definition, current vs target state, enrollment table SQL, enrollment lifecycle, per-table scoping list, branding serving, teacher switching contract, admin bypass, subscription migration plan | Exists |
| `07-payment-workflow.md` | Payment Workflow | Gateway abstraction design (existing + proposed adapters), full payment sequence diagram (Mermaid), state machine diagrams, subscription and course purchase flows, webhook idempotency | Exists |
| `08-zoom-integration.md` | Zoom Integration | Server-to-Server OAuth, meeting lifecycle state diagrams (Mermaid), webhook processing, SDK signature generation, start-URL encryption, lesson attendance tracking, full lifecycle sequence diagram | Exists |
| `09-gemini-integration.md` | Gemini AI Integration | GeminiClient architecture, request/response formats, conversation history management, daily rate limiting (current in-memory + proposed Redis), lesson summarisation, practice question generation, full sequence diagram (Mermaid) | Exists |
| `10-development-roadmap.md` | Development Roadmap | Exists vs must-add matrix, 8 backend phases (B1–B8) and 8 frontend phases (F1–F8) with scope, DB migrations, API endpoints, dependencies, exit criteria, effort in person-days | **Created this session** |
| `11-gradle-structure.md` | Gradle Multi-Project Structure | Workspace directory tree, backend fit (as-is), jana-shared modules, per-app feature module structure, settings.gradle.kts sketches, version catalog, module dependency rules, source sets (commonMain/androidMain/iosMain/desktopMain), application IDs, build variants, signing/config strategy | **Created this session** |
| `99-summary-and-gaps.md` | Summary & Gaps | What exists vs what must be built, gap list (23 items), conflict list (10 items), document index | **Created this session** |
