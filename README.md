# JANA Backend

Live online learning platform backend — Kotlin + Spring Boot + PostgreSQL

JANA connects students with teachers through scheduled live lessons. It is not a recorded-course or LMS platform; the focus is live sessions, teacher-student interaction, subscriptions, and personalized AI learning assistance.

---

## Architecture

Clean Architecture with a modular monolith structure. Code is organized by business domain; each module has distinct `presentation`, `application`, `domain`, and `infrastructure` concerns.

```
src/main/kotlin/com/jana/
├── JanaApplication.kt
├── common/          — shared infrastructure (exceptions, base entity, email)
├── config/          — Spring configuration (JWT, security, OpenAPI, FCM, login rate limiter)
├── auth/            — registration, login, token refresh, password reset, email verification
├── user/            — device tokens (push notification registration)
├── student/         — student profiles
├── teacher/         — teacher profiles, subjects, availability, availability exceptions
├── lesson/          — lesson lifecycle (DRAFT → SCHEDULED → LIVE → COMPLETED/CANCELLED)
├── booking/         — lesson bookings with PESSIMISTIC_WRITE locking to prevent overbooking
├── subscription/    — subscription plans and student subscriptions
├── payment/         — payment abstraction (provider-agnostic), webhook events
├── zoom/            — Zoom Server-to-Server OAuth, meeting CRUD, webhook handler
├── ai/              — Gemini conversation and message storage, daily limit enforcement
└── notification/    — in-app notifications, FCM push fan-out, reminder scheduler
```

Architecture rules enforced throughout:
- Controllers contain no business logic.
- Application services coordinate use cases.
- Domain models do not depend on Spring.
- External integrations (Zoom, Gemini, FCM, email) are behind interfaces.
- JPA entities are never exposed directly through REST APIs — DTOs only.

---

## Tech Stack

| Component | Technology |
|---|---|
| Language | Kotlin 2.1.10 |
| Framework | Spring Boot 3.3.5 |
| Build | Gradle Kotlin DSL |
| Java | Java 21 LTS |
| Database | PostgreSQL 16 |
| ORM | Spring Data JPA / Hibernate |
| Migrations | Flyway |
| Auth | Spring Security + JWT (access + refresh tokens) |
| Cache | Redis |
| Live Lessons | Zoom Meeting SDK + Zoom REST API |
| AI | Google Gemini API |
| Push | Firebase FCM |
| Containerization | Docker + Docker Compose |

---

## Quick Start

**Prerequisites:** Java 21+, and either PostgreSQL 16+ running locally or Docker.

### Option 1 — Docker Compose (recommended)

```bash
# 1. Clone the repository
git clone <repo-url>
cd jana-backend

# 2. Create your environment file and fill in secrets
cp .env.example .env
# Edit .env — at minimum set JWT_SECRET to a 64-char random value:
#   openssl rand -base64 64

# 3. Start all services (app + postgres + redis)
docker compose up -d

# API
http://localhost:8080

# Swagger UI
http://localhost:8080/docs
```

### Option 2 — Local (without Docker)

```bash
# 1. Start PostgreSQL 16 locally (database: jana, user: jana, password: jana_dev)

# 2. Create your environment file
cp .env.example .env
# Set DB_HOST, DB_USER, DB_PASSWORD as needed

# 3. Export environment variables
export $(grep -v '^#' .env | xargs)

# 4. Run with the dev profile
./gradlew bootRun
```

---

### Dev seed: live lessons for `test@jana.com`

Dev only, never run against production. With the student `test@jana.com` registered (teacher code `QSBT`),
this adds 3 previous, 1 live, 1 next and 4 upcoming lessons from teacher QSBT. It reads `DB_*` from `.env`
and is safe to re-run (it replaces its own `[TEST]` rows and refreshes the dates):

```powershell
.\gradlew.bat seedTestStudentLives
```

The SQL lives in `scripts/dev-seed/test-student-lives.sql`.

---

## Production Deployment

```bash
# 1. Create environment file with all required secrets (see Required Secrets below)
cp .env.example .env
# Fill in ALL production secrets

# 2. Start with the production Compose file
docker compose -f docker-compose.prod.yml up -d
```

The production Compose file (`docker-compose.prod.yml`) activates the `prod` Spring profile, enforces `ddl-auto: validate`, uses structured JSON logging, enables Hikari connection pool tuning, and does NOT expose PostgreSQL or Redis ports to the host.

---

## Required Secrets for Production

| Secret | How to generate / obtain |
|---|---|
| `JWT_SECRET` | `openssl rand -base64 64` (use 64+ chars) |
| `JANA_ENCRYPTION_KEY` | `openssl rand -base64 32` (32+ chars — used for AES-256-GCM Zoom start-URL encryption) |
| `DB_USER` | Choose a strong username |
| `DB_PASSWORD` | Choose a strong password |
| `GEMINI_API_KEY` | [Google AI Studio](https://aistudio.google.com/) → Get API key |
| `ZOOM_ACCOUNT_ID` | Zoom Marketplace → Server-to-Server OAuth app → Account ID |
| `ZOOM_CLIENT_ID` | Same app → Client ID |
| `ZOOM_CLIENT_SECRET` | Same app → Client Secret |
| `ZOOM_SDK_KEY` | Zoom Marketplace → Meeting SDK app → SDK Key |
| `ZOOM_SDK_SECRET` | Same app → SDK Secret |
| `ZOOM_WEBHOOK_SECRET_TOKEN` | Zoom event subscription → Secret Token |
| `MAIL_HOST` | SMTP provider host (leave blank to use console OTP logging) |
| `MAIL_USERNAME` | SMTP username |
| `MAIL_PASSWORD` | SMTP password |
| `FCM_CREDENTIALS_PATH` | Path to Firebase service account JSON file |

---

## Environment Variables Reference

| Variable | Default | Description |
|---|---|---|
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `jana` | Database name |
| `DB_USER` | `jana` | Database username |
| `DB_PASSWORD` | `jana_dev` | Database password |
| `JWT_SECRET` | *(required)* | HMAC-SHA secret for JWT signing — startup fails if unset |
| `JWT_ACCESS_TTL_MINUTES` | `15` | Access token TTL in minutes |
| `JWT_REFRESH_TTL_DAYS` | `30` | Refresh token TTL in days |
| `JANA_ENCRYPTION_KEY` | *(required in prod)* | AES-256-GCM key for Zoom start-URL encryption |
| `ZOOM_ACCOUNT_ID` | *(optional)* | Zoom Server-to-Server OAuth account ID |
| `ZOOM_CLIENT_ID` | *(optional)* | Zoom OAuth client ID |
| `ZOOM_CLIENT_SECRET` | *(optional)* | Zoom OAuth client secret |
| `ZOOM_SDK_KEY` | *(optional)* | Zoom Meeting SDK key |
| `ZOOM_SDK_SECRET` | *(optional)* | Zoom Meeting SDK secret |
| `ZOOM_WEBHOOK_SECRET_TOKEN` | *(optional)* | Zoom webhook verification token |
| `GEMINI_API_KEY` | *(optional)* | Google Gemini API key |
| `GEMINI_MODEL` | `gemini-2.0-flash` | Gemini model name |
| `FCM_CREDENTIALS_PATH` | `src/main/resources/firebase-service-account.json` | Firebase service account JSON path |
| `MAIL_HOST` | *(optional)* | SMTP host — no-op mailer used when blank |
| `MAIL_PORT` | `587` | SMTP port |
| `MAIL_USERNAME` | *(optional)* | SMTP username |
| `MAIL_PASSWORD` | *(optional)* | SMTP password |
| `MAIL_FROM` | `noreply@jana.com` | Sender email address |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `REDIS_PASSWORD` | *(optional)* | Redis password (required in production) |
| `UPLOAD_DIR` | `./uploads` | Filesystem path for uploaded files |
| `UPLOAD_BASE_URL` | `http://localhost:8080/files` | Public base URL for uploaded files |
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring profile (`dev` or `prod`) |
| `PAYMENT_SUCCESS_URL` | *(optional)* | Payment provider success redirect URL |
| `PAYMENT_FAILURE_URL` | *(optional)* | Payment provider failure redirect URL |
| `LESSON_REMINDER_INTERVAL_MS` | `300000` | Lesson reminder scheduler interval in ms (default 5 min) |
| `AI_FREE_DAILY_LIMIT` | `20` | Daily AI message limit for unsubscribed students |
| `AI_SUBSCRIBED_DAILY_LIMIT` | `100` | Daily AI message limit for subscribed students |

---

## API Documentation

| URL | Description |
|---|---|
| `http://localhost:8080/docs` | Swagger UI |
| `http://localhost:8080/v3/api-docs` | OpenAPI JSON spec |
| `http://10.0.2.2:8080/docs` | Swagger UI from Android Emulator |

**Bearer auth flow:**
1. `POST /api/v1/auth/register` — register and receive tokens
2. `POST /api/v1/auth/login` — log in and receive tokens
3. Use `accessToken` as `Authorization: Bearer <token>` on all protected endpoints
4. `POST /api/v1/auth/refresh` with `refreshToken` to rotate tokens before the access token expires
5. `POST /api/v1/auth/logout` to revoke the refresh token

---

## Teacher Codes

Every teacher has a short, human-friendly teacher code such as `7K3Q` (4 characters from `ABCDEFGHJKMNPQRSTUVWXYZ23456789`, no `0/O/1/I/L`). The teacher UUID is still the primary key and is unchanged.

- Students link to a teacher with the `teacherCode` field:
  - `POST /api/v1/auth/register` and `POST /api/v1/auth/google`: `"teacherCode": "QSBT"` creates the student and links them to that teacher.
  - `POST /api/v1/auth/login`: optional `"teacherCode": "QSBT"`. For a STUDENT, after the password check, the student is linked to that teacher (a withdrawn link is reactivated; already linked is a no-op). Ignored for other roles. Without it, login behaves exactly as before.
  - Unknown code returns 404 `Teacher not found`. A teacher that is not APPROVED returns 400. A wrong password still returns 401 before any teacher lookup.
  - `AuthResponse.teacherCode` holds the code of the teacher linked by that request (null when no code was sent).
  - The old `teacherId` field on register/Google login is deprecated but still works (UUID or code). If both `teacherCode` and `teacherId` are sent they must refer to the same teacher, otherwise 400.
- Anywhere a public/student API accepts a teacher id (deprecated `teacherId` in register/Google login bodies, the enroll body, `/enrollment/{teacherId}`, `/branding/{teacherId}`, `/teachers/{id}` and its `/availability`, `/reviews`, `/courses`, `/exams` sub-paths, and the `teacherId` query on `/lessons` and `/subscription-plans`), you can send either the UUID or the code. Codes are case-insensitive. An unknown code returns 404.
- Responses gain an additive `teacherCode` field (teacher profile, teacher cards, enrolled teachers, branding).
- Admin endpoints still take the teacher UUID only.
## Database Migrations

Flyway runs automatically on startup. Migrations are in `src/main/resources/db/migration/`.

| Migration | Description |
|---|---|
| V1 | Foundation — users, refresh tokens, email/password reset tokens |
| V2 | User profiles — student and teacher profiles, device tokens |
| V3 | Subjects, teacher subjects, availability and exceptions |
| V4 | Lessons and bookings |
| V5 | Zoom meeting storage |
| V6 | Subscriptions, payments, webhook events |
| V7 | Active subscription uniqueness constraint |
| V8 | AI conversations and messages |
| V9 | In-app notifications |
| V10 | Performance indexes (composite and partial) |
| V11 | Reviews — one review per completed lesson per student |
| V12 | Reviews FK cascade fix — restrict lesson/user deletion when reviews exist |
| V13 | Lesson materials — uploaded teaching resources attached to a lesson |
| V14 | Teacher payouts — revenue_share_pct on teacher_profiles, teacher_payouts table |
| V15 | Audit logs — immutable audit_logs table with actor/entity/action indexes |

---

## Running Tests

```bash
# Run all unit tests (no Docker required)
./gradlew test
```

`BookingConcurrencyTest` is `@Disabled` by default because it requires a live PostgreSQL container via Testcontainers. To enable it in CI:

```bash
# Remove @Disabled from BookingConcurrencyTest.kt, then:
./gradlew test --tests "com.jana.booking.BookingConcurrencyTest"
```

Requires `DOCKER_HOST` to be set and Docker to be running. The test verifies PESSIMISTIC_WRITE locking prevents overbooking under concurrent load.

---

## External Service Setup

### Zoom

1. Go to [Zoom Marketplace](https://marketplace.zoom.us/) and create a **Server-to-Server OAuth** app.
2. Copy `Account ID`, `Client ID`, and `Client Secret` into your `.env`.
3. Create a separate **Meeting SDK** app and copy `SDK Key` and `SDK Secret`.
4. Configure an event subscription with endpoint `https://your-domain/api/v1/zoom/webhooks` and copy the `Secret Token`.

### Google Gemini

1. Go to [Google AI Studio](https://aistudio.google.com/) and generate an API key.
2. Set `GEMINI_API_KEY` in your `.env`.
3. Optionally set `GEMINI_MODEL` to override the default (`gemini-2.0-flash`).

### Firebase (FCM Push Notifications)

1. Create a Firebase project at [Firebase Console](https://console.firebase.google.com/).
2. Go to Project Settings → Service Accounts → Generate new private key.
3. Save the JSON file and set `FCM_CREDENTIALS_PATH` to its path.

---

## Login Rate Limiting Note

The `LoginRateLimiter` component is **in-memory only**. It tracks failed login attempts per IP within a 15-minute rolling window and blocks after 10 failures. In a multi-instance deployment, each instance tracks its own window independently — the effective limit becomes `10 × instanceCount`. Replace with a Redis-backed distributed rate limiter before scaling beyond a single instance.

---

## Audit Log

Every critical write operation emits a tamper-resistant audit event stored in the `audit_logs` table. Logs are immutable (no update or delete endpoint is exposed).

**Admin query endpoint:** `GET /api/v1/admin/audit-logs`

| Query parameter | Type | Description |
|---|---|---|
| `actorId` | UUID | Filter by the user who triggered the action |
| `action` | String | Filter by action constant (e.g. `LESSON_CREATED`) |
| `entityType` | String | Filter by entity type (e.g. `Lesson`, `Booking`) |
| `entityId` | String | Filter by specific entity ID |
| `from` | ISO-8601 date-time | Filter events at or after this timestamp |
| `to` | ISO-8601 date-time | Filter events at or before this timestamp |
| `page` / `size` | Int | Pagination (default page=0, size=20) |

**Captured events:**

| Action | Trigger | Actor |
|---|---|---|
| `USER_ROLE_CHANGED` | Admin changes a user's role | Admin user |
| `USER_STATUS_CHANGED` | Admin changes a user's status | Admin user |
| `TEACHER_APPROVED` | Admin approves a teacher | Admin user |
| `LESSON_CREATED` | Teacher creates a lesson | Teacher |
| `LESSON_STARTED` | Teacher starts a lesson | Teacher |
| `LESSON_COMPLETED` | Teacher marks lesson complete | Teacher |
| `LESSON_CANCELLED` | Teacher cancels a lesson | Teacher |
| `BOOKING_CONFIRMED` | Student books a lesson | Student |
| `BOOKING_CANCELLED` | Student cancels a booking | Student |
| `PAYMENT_PAID` | Webhook: payment confirmed | System |
| `PAYMENT_FAILED` | Webhook: payment failed | System |
| `PAYMENT_REFUNDED` | Webhook: payment refunded | System |
| `SUBSCRIPTION_ACTIVATED` | Subscription activated after payment | System/Student |
| `PAYOUT_CREATED` | Admin creates a manual payout | Admin user |
| `PAYOUT_STATUS_CHANGED` | Admin updates payout status | Admin user |
| `REVIEW_DELETED` | Admin deletes a review | Admin user |

> **Future work:** When a revenue-share update endpoint is added to `AdminPayoutController`, it should emit a `TEACHER_REVENUE_SHARE_CHANGED` action with `old/newValue.revenueSharePct`.

---

## Implementation Status

| Phase | Description | Status |
|---|---|---|
| Phase 1 | Foundation (infrastructure, config, DB schema) | ✅ Done |
| Phase 2 | Authentication & Users (register, login, email verify, password reset, JWT) | ✅ Done |
| Phase 3 | Teachers, Subjects & Availability | ✅ Done |
| Phase 4 | Lessons & Booking | ✅ Done |
| Phase 5 | Zoom Integration | ✅ Done |
| Phase 6 | Subscriptions & Payments | ✅ Done |
| Phase 7 | Gemini AI | ✅ Done |
| Phase 8 | Notifications (FCM push, events, scheduled reminders) | ✅ Done |
| Phase 9 | Production Readiness (indexes, hardening, deployment docs) | ✅ Done |
| Phase 10 | Reviews (student review submission, teacher rating recalculation, admin moderation) | ✅ Done |
| Phase 11 | Upload & Lesson Materials (file storage, materials management, AI context integration) | ✅ Done |
| Phase 12 | Teacher Payouts & Earnings (revenue share, earnings calculation, manual payout management) | ✅ Done |
| Phase 13 | Audit Logs (admin query API, all critical operations audited) | ✅ Done |
