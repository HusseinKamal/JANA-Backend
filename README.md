# JANA Backend

Backend for **JANA**, a live online learning platform connecting students with teachers through scheduled interactive lessons.

> JANA is NOT a traditional recorded-course or LMS platform. Its primary focus is live lessons, teacher-student interaction, subscriptions, and personalized AI learning assistance.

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
| Auth | Spring Security + JWT |
| API Docs | OpenAPI / Swagger |
| Live Lessons | Zoom Meeting SDK + Zoom REST API |
| AI | Google Gemini API |
| Push | Firebase FCM |
| Cache | Redis |

---

## Quick Start (Docker)

```bash
# 1. Clone the repository
git clone <repo-url> && cd jana-backend

# 2. Create your environment file
cp .env.example .env
# Edit .env and fill in JWT_SECRET and any external service credentials

# 3. Start all services
docker compose up
```

The API will be available at **http://localhost:8080**  
Swagger UI: **http://localhost:8080/docs**

---

## Local Development (without Docker)

**Prerequisites:**
- Java 21
- PostgreSQL 16 running locally (database: `jana`, user: `jana`, password: `jana_dev`)

```bash
# Run with the dev profile
./gradlew bootRun --args='--spring.profiles.active=dev'

# Or build and run the JAR
./gradlew bootJar
java -jar build/libs/jana-backend-0.0.1.jar
```

---

## API Documentation

| URL | Description |
|---|---|
| http://localhost:8080/docs | Swagger UI |
| http://localhost:8080/v3/api-docs | OpenAPI JSON spec |
| http://10.0.2.2:8080/docs | Swagger UI from Android Emulator |

---

## Environment Variables

| Variable | Default | Description |
|---|---|---|
| `DB_HOST` | `localhost` | PostgreSQL host |
| `DB_PORT` | `5432` | PostgreSQL port |
| `DB_NAME` | `jana` | Database name |
| `DB_USER` | `jana` | Database user |
| `DB_PASSWORD` | `jana_dev` | Database password |
| `JWT_SECRET` | *(must be set)* | HMAC-SHA secret for JWT signing (min 256 bits) |
| `JWT_ACCESS_TTL_MINUTES` | `15` | Access token TTL in minutes |
| `JWT_REFRESH_TTL_DAYS` | `30` | Refresh token TTL in days |
| `ZOOM_ACCOUNT_ID` | *(optional)* | Zoom Server-to-Server OAuth account ID |
| `ZOOM_CLIENT_ID` | *(optional)* | Zoom OAuth client ID |
| `ZOOM_CLIENT_SECRET` | *(optional)* | Zoom OAuth client secret |
| `ZOOM_SDK_KEY` | *(optional)* | Zoom Meeting SDK key |
| `ZOOM_SDK_SECRET` | *(optional)* | Zoom Meeting SDK secret |
| `ZOOM_WEBHOOK_SECRET_TOKEN` | *(optional)* | Zoom webhook verification token |
| `GEMINI_API_KEY` | *(optional)* | Google Gemini API key |
| `GEMINI_MODEL` | `gemini-2.0-flash` | Gemini model name |
| `FCM_CREDENTIALS_PATH` | `src/main/resources/firebase-service-account.json` | Firebase service account JSON path |
| `MAIL_HOST` | *(optional)* | SMTP host (no-op mailer used if empty) |
| `MAIL_PORT` | `587` | SMTP port |
| `MAIL_USERNAME` | *(optional)* | SMTP username |
| `MAIL_PASSWORD` | *(optional)* | SMTP password |
| `MAIL_FROM` | `noreply@jana.com` | Sender email address |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `UPLOAD_DIR` | `./uploads` | Filesystem path for uploaded files |
| `UPLOAD_BASE_URL` | `http://localhost:8080/files` | Public base URL for uploaded files |
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring profile (`dev` or `prod`) |

---

## Project Structure

```
src/main/kotlin/com/jana/
├── JanaApplication.kt          # Entry point
├── common/                     # Shared infrastructure
│   ├── BaseEntity.kt           # JPA base class (UUID id, timestamps)
│   ├── Exceptions.kt           # Domain exception hierarchy
│   ├── GlobalExceptionHandler.kt
│   ├── EmailService.kt         # SMTP + no-op email
│   └── JsonbMapType.kt         # Hibernate JSONB custom type
└── config/                     # Spring configuration
    ├── JanaProperties.kt       # App config properties (FCM, Mail, Upload, Zoom, Gemini)
    ├── JwtProperties.kt        # JWT config properties
    ├── JwtService.kt           # JWT token generation and validation
    ├── JwtAuthFilter.kt        # Stateless JWT authentication filter
    ├── SecurityConfig.kt       # Spring Security filter chain
    ├── OpenApiConfig.kt        # Swagger / OpenAPI setup
    ├── FcmConfig.kt            # Firebase Admin SDK initialization
    └── WebConfig.kt            # Static file serving for uploads
```

---

## Phase Status

| Phase | Description | Status |
|---|---|---|
| Phase 1 | Foundation (infrastructure, config, DB schema) | ✅ Done |
| Phase 2 | Authentication (register, login, email verify, password reset) | ✅ Done |
| Phase 3 | User profiles (student & teacher)   | ✅ Done    |
| Phase 4 | Subjects & teacher availability     | ✅ Done    |
| Phase 5 | Lessons & bookings | ✅ Done |
| Phase 6 | Subscriptions & payments | ✅ Done |
| Phase 7 | Zoom integration | ✅ Done |
| Phase 8 | AI learning assistant (Gemini) | ✅ Done |
| Phase 9  | Notifications & FCM push                     | ✅ Done    |
| Phase 10 | Reviews & admin panel                        | ⏳ Pending |
