# Jana Backend – Architecture

> Cross-references: [01-system-architecture.md](01-system-architecture.md) · [03-database-erd.md](03-database-erd.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md) · [11-gradle-structure.md](11-gradle-structure.md)

---

## 1. Module Breakdown

The backend is a **modular monolith**. Every business capability lives in its own top-level package under `com.jana`. There is one `build.gradle.kts`, one Spring Boot application, and one deployable JAR. Modules communicate through Spring bean injection — no HTTP calls between modules.

### 1.1 Existing Modules (source-verified)

| Package | Responsibility | Key files |
|---|---|---|
| `com.jana` | Application entry point | `JanaApplication.kt` |
| `com.jana.common` | Shared exception types, base entity, email service, JSON type helpers | `BaseEntity.kt`, `Exceptions.kt`, `GlobalExceptionHandler.kt`, `EmailService.kt`, `JsonbMapType.kt` |
| `com.jana.config` | Infrastructure configuration (security, JWT, CORS, FCM, OpenAPI) | `SecurityConfig.kt`, `JwtAuthFilter.kt`, `JwtService.kt`, `JwtProperties.kt`, `JanaProperties.kt`, `FcmConfig.kt`, `WebConfig.kt`, `OpenApiConfig.kt`, `LoginRateLimiter.kt` |
| `com.jana.auth` | Registration, login, Google OAuth, token refresh, password reset, email verification | `AuthController.kt`, `AuthService.kt`, `AuthDtos.kt`, `AuthRepositories.kt`, `User.kt`, `RefreshToken.kt`, `PasswordResetToken.kt` |
| `com.jana.user` | FCM device token registration and removal | `UserController.kt`, `UserDtos.kt`, `DeviceToken.kt`, `DeviceTokenRepository.kt` |
| `com.jana.student` | Student profile CRUD, student's bookings and subscriptions views | `StudentController.kt`, `StudentService.kt`, `StudentDtos.kt`, `StudentProfile.kt`, `StudentRepository.kt` |
| `com.jana.teacher` | Teacher profile CRUD, subject assignments, availability windows, availability exceptions, teacher discovery (browse/search), earnings summary | `TeacherController.kt`, `TeacherService.kt`, `TeacherDtos.kt`, `TeacherProfile.kt`, `TeacherRepository.kt`, `TeacherAvailability.kt`, `TeacherAvailabilityController.kt`, `TeacherAvailabilityService.kt`, `TeacherSubject.kt` |
| `com.jana.lesson` | Live lesson lifecycle (DRAFT→SCHEDULED→LIVE→COMPLETED/CANCELLED), capacity management, Zoom meeting creation on SCHEDULED→LIVE | `LessonController.kt`, `LessonService.kt`, `LessonDtos.kt`, `Lesson.kt`, `LessonRepository.kt` |
| `com.jana.booking` | Student booking of live lessons, booking cancellation, payment-status tracking on booking | `BookingController.kt`, `BookingService.kt`, `BookingDtos.kt`, `Booking.kt`, `BookingRepository.kt` |
| `com.jana.subscription` | Subscription plan listing, student subscription purchase and history | `SubscriptionController.kt`, `SubscriptionService.kt`, `SubscriptionDtos.kt`, `SubscriptionPlan.kt`, `StudentSubscription.kt`, `SubscriptionRepository.kt` |
| `com.jana.payment` | Payment initiation, provider-agnostic interface, webhook idempotency, mock provider | `PaymentController.kt`, `PaymentService.kt`, `PaymentDtos.kt`, `Payment.kt`, `PaymentRepository.kt`, `PaymentProvider.kt`, `MockPaymentProvider.kt`, `PaymentProviderConfig.kt`, `WebhookEvent.kt`, `WebhookEventRecorder.kt`, `MockPaymentController.kt` |
| `com.jana.payout` | Teacher revenue-share payout management (admin-driven) | `PayoutController.kt`, `PayoutService.kt`, `PayoutDtos.kt`, `TeacherPayout.kt`, `PayoutRepository.kt` |
| `com.jana.zoom` | Zoom Server-to-Server OAuth, meeting CRUD, start-URL encryption, SDK signature, webhook handler | `ZoomClient.kt`, `ZoomConfig.kt`, `ZoomMeetingServiceImpl.kt`, `ZoomNoOpMeetingService.kt`, `ZoomMeeting.kt`, `ZoomMeetingRepository.kt`, `ZoomEncryptionService.kt`, `ZoomWebhookController.kt`, `ZoomDtos.kt` |
| `com.jana.ai` | Gemini conversation and message storage, daily rate limiting, lesson summarisation, practice question generation | `AiController.kt`, `GeminiClient.kt`, `LearningAssistantServiceImpl.kt`, `AiConversation.kt`, `AiMessage.kt`, `AiRepository.kt`, `AiDtos.kt` |
| `com.jana.notification` | In-app notification persistence, FCM push fan-out, event-driven delivery, scheduled lesson reminders | `NotificationController.kt`, `NotificationService.kt`, `FcmService.kt`, `Notification.kt`, `NotificationRepository.kt`, `NotificationEventListener.kt`, `NotificationEvents.kt`, `NotificationScheduler.kt`, `NotificationDtos.kt` |
| `com.jana.review` | Student-submitted star ratings and comments for completed lessons | `ReviewController.kt`, `ReviewService.kt`, `Review.kt`, `ReviewRepository.kt`, `ReviewDtos.kt` |
| `com.jana.upload` | File upload (local filesystem), lesson material attachment | `UploadController.kt`, `UploadService.kt`, `LessonMaterialController.kt`, `LessonMaterialService.kt`, `LessonMaterial.kt`, `LessonMaterialRepository.kt`, `LessonMaterialDtos.kt` |
| `com.jana.subject` | Platform-wide subject catalogue | `SubjectController.kt`, `SubjectService.kt`, `Subject.kt`, `SubjectRepository.kt`, `SubjectDtos.kt` |
| `com.jana.admin` | Admin-only endpoints: user management, teacher approval, subscription plan CRUD, review moderation, payout management, notification broadcast, subject CRUD, material deletion | `AdminUserController.kt`, `AdminSubscriptionController.kt`, `AdminReviewController.kt`, `AdminPayoutController.kt`, `AdminNotificationController.kt`, `AdminSubjectController.kt`, `AdminMaterialController.kt`, `AdminUserDtos.kt` |
| `com.jana.audit` | Immutable audit log: writes on sensitive operations, admin query API | `AuditLogController.kt`, `AuditLogService.kt`, `AuditLog.kt`, `AuditLogRepository.kt`, `AuditLogDtos.kt`, `AuditAction.kt` |

### 1.2 Proposed New Modules

The following packages do not exist yet. Each is a **proposal** required to meet the full spec. See [10-development-roadmap.md](10-development-roadmap.md) for sequencing.

| Package | Responsibility |
|---|---|
| `com.jana.enrollment` | Explicit teacher–student enrollment lifecycle (enroll, withdraw, re-enroll); basis for multi-teacher isolation and access control. See [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md). |
| `com.jana.branding` | Per-teacher branding (logo, primary/secondary color, banner, tagline); served publicly by teacher ID. |
| `com.jana.course` | Recorded course CRUD, unit CRUD, recorded lesson CRUD; separate from live lessons. |
| `com.jana.video` | Video metadata (title, duration, storage URL, thumbnail); upload to S3-compatible storage. |
| `com.jana.exam` | Exam definitions, questions, answers, timed/open modes, attempt lifecycle, grading, results. |
| `com.jana.messaging` | Student–teacher conversation persistence, real-time delivery via WebSocket/STOMP. |
| `com.jana.parent` | Parent profile, parent–student linking, read-only access to child's progress, notifications. |
| `com.jana.feedback` | Teacher→student written feedback on a lesson or exam attempt (distinct from student→teacher reviews). |

---

## 2. Standard Module File Layout

Every module follows this layout (derived from the existing codebase). Do not deviate from this pattern when adding new modules.

```
com.jana.<module>/
├── <Entity>.kt                  # JPA @Entity extending BaseEntity
├── <Entity>Repository.kt        # interface extending JpaRepository<Entity, UUID>
├── <Entity>Service.kt           # interface (optional — only when multiple impls exist, e.g. ZoomMeetingService)
├── <Entity>ServiceImpl.kt       # @Service implementation (or <Entity>Service.kt if no interface needed)
├── <Entity>Controller.kt        # @RestController with @RequestMapping("/api/v1/...")
└── <Entity>Dtos.kt              # all request and response data classes for this module
```

**When a module has multiple related entities** (e.g., `com.jana.exam` will have `Exam`, `Question`, `Answer`, `ExamAttempt`, `StudentAnswer`), each entity gets its own `Entity.kt` and `EntityRepository.kt` file. DTOs for all entities in the module can share a single `ExamDtos.kt` file. Use separate service and controller files only when the classes would become unmanageable in a single file.

**Mapper pattern**: inline extension functions inside `Dtos.kt` or `ServiceImpl.kt` (e.g., `fun Lesson.toResponse(): LessonResponse`). Do not add a separate `Mapper.kt` file unless the mapping logic is complex enough to warrant it.

---

## 3. Package Structure Mapping

### Current root package: `com.jana`

```
com.jana/
├── JanaApplication.kt
├── common/
├── config/
├── auth/
├── user/
├── student/
├── teacher/
├── lesson/
├── booking/
├── subscription/
├── payment/
├── payout/
├── zoom/
├── ai/
├── notification/
├── review/
├── upload/
├── subject/
├── admin/
└── audit/
```

### Target root package: `com.jana` (same root, additional packages)

```
com.jana/
├── JanaApplication.kt
├── common/
├── config/
├── auth/
├── user/
├── student/
├── teacher/
├── lesson/            (live lessons — keep existing, rename files if needed to disambiguate)
├── booking/
├── enrollment/        [P] new
├── branding/          [P] new
├── subscription/      (refactor: add teacher_id scope)
├── payment/
├── payout/
├── course/            [P] new (recorded courses + units + recorded lessons)
├── video/             [P] new
├── exam/              [P] new
├── zoom/
├── ai/
├── messaging/         [P] new
├── notification/
├── review/
├── feedback/          [P] new
├── upload/
├── subject/
├── parent/            [P] new
├── admin/
└── audit/
```

---

## 4. Naming Conventions

Derived from the existing code. All new code must follow the same conventions.

### Classes
| Kind | Convention | Example |
|---|---|---|
| Entity | Singular PascalCase | `Lesson`, `TeacherProfile`, `StudentSubscription` |
| Repository | `<Entity>Repository` | `LessonRepository`, `TeacherRepository` |
| Service (concrete) | `<Entity>Service` | `LessonService`, `TeacherService` |
| Service (interface) | `<Entity>Service` | `ZoomMeetingService`, `LearningAssistantService` |
| Service (impl) | `<Entity>ServiceImpl` | `ZoomMeetingServiceImpl`, `LearningAssistantServiceImpl` |
| Controller | `<Entity>Controller` | `LessonController`, `TeacherController` |
| DTO file | `<Entity>Dtos.kt` | `LessonDtos.kt`, `TeacherDtos.kt` |
| Admin controller | `Admin<Entity>Controller` | `AdminUserController`, `AdminSubjectController` |
| Event class | Descriptive PascalCase in `NotificationEvents.kt` | `LessonStartedEvent`, `LessonCancelledEvent` |

### DTOs (inside `<Module>Dtos.kt`)
| Purpose | Convention | Example |
|---|---|---|
| Create request | `Create<Entity>Request` | `CreateLessonRequest` |
| Update request | `Update<Entity>Request` | `UpdateTeacherProfileRequest` |
| Detailed response | `<Entity>Response` | `LessonResponse`, `TeacherProfileResponse` |
| Summary/list item | `<Entity>SummaryResponse` or `<Entity>Summary` | `TeacherSummaryResponse`, `SubjectSummary` |
| Public (unauthenticated) view | `<Entity>PublicResponse` | `TeacherPublicResponse` |

### Endpoints
- All paths under `/api/v1/`.
- My-resource shortcuts: `/api/v1/<entities>/me` for the authenticated user's own resource.
- Teacher-scoped resources: `/api/v1/teachers/{teacherId}/<resources>` for public/student access; `/api/v1/<resources>/me` for the authenticated teacher's own write operations.
- Admin paths: `/api/v1/admin/<entities>`.
- Webhook paths: `/api/v1/<service>/webhooks`.

### Database
- Table names: `snake_case` plural (e.g., `teacher_profiles`, `student_subscriptions`).
- Column names: `snake_case` (e.g., `teacher_id`, `created_at`).
- Primary keys: `id UUID DEFAULT gen_random_uuid()`.
- Timestamps: `created_at TIMESTAMPTZ NOT NULL DEFAULT now()`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT now()`.
- Foreign key naming: `<column_name>_fk` or handled implicitly by Flyway migration names.
- Migration file naming: `V{n}__{snake_case_description}.sql` (double underscore before description).

---

## 5. Cross-Cutting Concerns

### 5.1 Security

**Location:** `com.jana.config.SecurityConfig`, `com.jana.config.JwtAuthFilter`

Security is configured in `SecurityConfig.kt` using Spring Security's `HttpSecurity` DSL. It is intentionally kept free of any domain entity or repository reference. The strategy is two-layer:

1. **Path-level rules** in `HttpSecurity.authorizeHttpRequests{}`:
   - Public read-only paths (teacher catalogue, subjects, lesson browse, subscription plans) are permit-all.
   - `/api/v1/admin/**` requires `hasRole("ADMIN")`.
   - Payment and Zoom webhooks are permit-all; signature verification is done in the service layer.
   - Everything else requires a valid JWT (`anyRequest().authenticated()`).

2. **Method-level rules** via `@PreAuthorize` on controller methods:
   - `@PreAuthorize("hasRole('TEACHER')")` on teacher write endpoints.
   - `@PreAuthorize("hasRole('STUDENT')")` on student write endpoints.
   - Resource ownership (e.g., "this lesson belongs to the authenticated teacher") is validated inside the service, not at the security layer.

`JwtAuthFilter` runs before `UsernamePasswordAuthenticationFilter`. It:
- Extracts the Bearer token from `Authorization` header.
- Parses JWT claims using `JwtService.parseClaims()`.
- Rejects expired tokens with `TOKEN_EXPIRED` JSON (so clients can distinguish expiry from tampering).
- Sets `SecurityContextHolder` authentication with `principal = userId.toString()` and authority `ROLE_{roleName}`.

The `teacherId` for ownership checks is **always** derived server-side: `teacherRepository.findByUserId(UUID.fromString(principal))`. See [05-auth-and-authorization.md](05-auth-and-authorization.md).

### 5.2 Error Handling

**Location:** `com.jana.common.GlobalExceptionHandler`, `com.jana.common.Exceptions.kt`

All exception types extend `ApiException(status: HttpStatus, message: String, code: String)`. Available subclasses:

| Class | HTTP status | `code` field |
|---|---|---|
| `NotFoundException` | 404 | `NOT_FOUND` |
| `BadRequestException` | 400 | `BAD_REQUEST` |
| `UnauthorizedException` | 401 | `UNAUTHORIZED` |
| `ConflictException` | 409 | `CONFLICT` |
| `ForbiddenException` | 403 | `FORBIDDEN` |
| `ServiceUnavailableException` | 503 | `SERVICE_UNAVAILABLE` |

`GlobalExceptionHandler` catches `ApiException` and serializes it as:
```json
{ "code": "NOT_FOUND", "message": "Teacher not found", "timestamp": 1718000000000 }
```

Do not add new exception subclasses for special cases; reuse the existing types. Document any `code` value that clients are expected to act on (e.g., `TOKEN_EXPIRED` triggers a silent token refresh in the client).

### 5.3 Auditing

**Location:** `com.jana.audit.AuditLogService`, `com.jana.audit.AuditAction`

`AuditLogService.log(actor, action, entityType, entityId, oldValue?, newValue?, ipAddress?)` writes an immutable row to `audit_logs`. Call it from services (not controllers) for all sensitive operations: user role changes, teacher approval/suspension, payment gateway changes, subscription plan changes, payout status changes.

The `audit_logs` table has no delete or update endpoint. Rows are append-only by convention — no `ON DELETE CASCADE` from related tables.

New `AuditAction` values to add as new modules are built:
- `ENROLLMENT_CREATED`, `ENROLLMENT_WITHDRAWN` (enrollment module)
- `COURSE_PUBLISHED`, `COURSE_UNPUBLISHED` (course module)
- `EXAM_PUBLISHED`, `EXAM_ATTEMPT_GRADED` (exam module)
- `BRANDING_UPDATED` (branding module)
- `PAYMENT_GATEWAY_CREATED`, `PAYMENT_GATEWAY_UPDATED` (payment gateway admin)

### 5.4 Firebase Cloud Messaging (FCM)

**Location:** `com.jana.notification`

Notification delivery is event-driven using Spring application events. The flow:

1. A service (e.g., `LessonService`) publishes a typed event: `eventPublisher.publishEvent(LessonStartedEvent(...))`.
2. `NotificationEventListener` handles the event, calls `NotificationService.send()`.
3. `NotificationService` persists a `Notification` row and calls `FcmService.sendToUser()`.
4. `FcmService` fans out to all active `DeviceToken` records for that user.

`NotificationScheduler` runs a scheduled job for pre-lesson reminders (24h and 1h before start).

When adding new modules, follow this pattern:
- Define a typed event data class in `NotificationEvents.kt`.
- Publish the event from the service.
- Handle it in `NotificationEventListener`.
- Do not call `FcmService` directly from business services.

### 5.5 File Storage

**Location:** `com.jana.upload.UploadService`

Currently uses local filesystem at `${UPLOAD_DIR:./uploads}`. Files are served at `/files/{uuid}` by `WebConfig.kt` as a static resource mapping.

**[PROPOSED]** Replace with an S3-compatible object storage adapter:
- Extract interface `StorageService` with `upload(bytes, contentType, key): String` and `delete(key)`.
- Keep `LocalStorageService` (current implementation) for development.
- Add `S3StorageService` using `software.amazon.awssdk:s3` for production.
- Select implementation via `${STORAGE_PROVIDER:local}` config.
- Raise the upload size limit for video files (current cap is 10 MB per file / 12 MB per request).

### 5.6 Redis [PROPOSED]

Redis is referenced in `README.md` and `.env.example` (`REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`) but **zero Spring Redis dependency or configuration exists** in the codebase. The current `LoginRateLimiter` is in-memory and resets on restart.

Proposed uses:
- **Distributed rate limiting:** Replace `LoginRateLimiter` with a Redis-backed counter (Sliding Window or Token Bucket using `RedisTemplate` or Redisson). Key: `rate_limit:login:{ip}`.
- **WebSocket pub/sub broker:** Use `spring-boot-starter-websocket` with a Redis `SimpleBroker` or Redisson `MessageBroker` for horizontal scaling.
- **Caching:** Cache teacher public profiles and subscription plan lists with a TTL of 5 minutes using Spring Cache (`@Cacheable`).
- **AI rate limit counters:** Current daily AI message limits are tracked in-memory per JVM. Move to Redis keys `ai_limit:{userId}:{date}` for persistence across restarts.

Add `spring-boot-starter-data-redis` and configure via `spring.data.redis.*` properties. See `application.yml` for the already-present env-var placeholders.

### 5.7 Logging

SLF4J is used throughout the existing code (e.g., `LoggerFactory.getLogger(LessonService::class.java)`). Follow the same pattern:
- `log.info(...)` for normal operations.
- `log.warn(...)` for recoverable issues (invalid JWT, Zoom webhook signature mismatch).
- `log.error(...)` for unrecoverable failures (Gemini API down, FCM send failure).
- Do not log sensitive data (passwords, tokens, PII).

---

## 6. Configuration Reference

All runtime configuration is loaded from `src/main/resources/application.yml` via environment variables. Key properties used by backend modules:

| Property / Env var | Module | Default | Notes |
|---|---|---|---|
| `SERVER_PORT` | — | `8080` | |
| `SPRING_DATASOURCE_URL` | all | `jdbc:postgresql://localhost:5432/JANA` | |
| `JWT_SECRET` | config | (required) | App fails to start without this |
| `JWT_ACCESS_TTL_MINUTES` | config | `15` | |
| `JWT_REFRESH_TTL_DAYS` | config | `30` | |
| `UPLOAD_DIR` | upload | `./uploads` | Local filesystem path |
| `UPLOAD_BASE_URL` | upload | `http://localhost:8080/files` | Base URL for served files |
| `GEMINI_MODEL` | ai | `gemini-2.0-flash` | |
| `ZOOM_ACCOUNT_ID`, `ZOOM_CLIENT_ID`, `ZOOM_CLIENT_SECRET` | zoom | (required for Zoom) | Server-to-Server OAuth |
| `ZOOM_SDK_KEY`, `ZOOM_SDK_SECRET` | zoom | (required for SDK signature) | |
| `ZOOM_WEBHOOK_SECRET_TOKEN` | zoom | (required for webhook HMAC) | |
| `FCM_CREDENTIALS_PATH` | notification | `src/main/resources/firebase-service-account.json` | |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | config [P] | — | Env vars exist in .env.example; no Spring config yet |
