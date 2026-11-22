# Jana – System Architecture

> Cross-references: [02-backend-architecture.md](02-backend-architecture.md) · [03-database-erd.md](03-database-erd.md) · [04-api-endpoints.md](04-api-endpoints.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [10-development-roadmap.md](10-development-roadmap.md)

---

## 1. Overview

Jana (جنى) is a multi-platform educational ecosystem with **one centralized backend** and **four independent client applications**. All clients authenticate against the same backend, but each application has its own independent Gradle project, application ID, navigation graph, feature modules, auth flow, and build configuration. No business feature modules are shared between unrelated applications; shared technical infrastructure is extracted to a separate Jana shared library.

### Client applications (all to be built – none exist yet)

| Application | Platforms | Audience |
|---|---|---|
| Jana Student | Android, iOS, Desktop | Students enrolled in one or more teachers |
| Jana Teacher | Android, iOS, Desktop | Teachers managing their own educational content |
| Jana Admin | Android, iOS, Desktop | Super-administrators managing the platform |
| Jana Parent | Android, iOS, Desktop | Parents monitoring their children's progress |

Frontend stack for all four apps: Kotlin, Compose Multiplatform, Clean Architecture, MVI (UiState / Intent / Effect / ViewModel), Koin, Ktor Client, Room Multiplatform, DataStore, Kotlin Coroutines, StateFlow / SharedFlow, Kotlinx Serialization, Navigation 3, Material 3, Compose Multiplatform Resources. Languages: Arabic (RTL) and English (LTR).

### Backend (exists, all code at `d:\AndroidApps\JANA\jana-backend`)

A single Spring Boot application (Kotlin 2.1.10, Spring Boot 3.3.5, Java 21) organised as a **modular monolith** with independent domain packages. The backend exposes:

- A versioned REST API under `/api/v1`.
- [PROPOSED] A WebSocket/STOMP endpoint for real-time messaging.

---

## 2. Component Diagram

Items marked `[P]` are proposed additions; everything else reflects the real codebase as of the current inventory.

```mermaid
graph TB
    subgraph Clients["Client Applications (not yet built)"]
        SA["Jana Student\nAndroid / iOS / Desktop"]
        TA["Jana Teacher\nAndroid / iOS / Desktop"]
        AA["Jana Admin\nAndroid / iOS / Desktop"]
        PA["Jana Parent\nAndroid / iOS / Desktop"]
    end

    subgraph Backend["Jana Backend – Spring Boot (com.jana)"]
        direction TB

        subgraph Transport["Transport"]
            REST["REST API  /api/v1\n(Spring MVC)"]
            WS["WebSocket  /ws  [P]\n(STOMP + SockJS)"]
        end

        subgraph Infra["Infrastructure / Config"]
            SEC["SecurityConfig\nJwtAuthFilter\nLoginRateLimiter"]
            EH["GlobalExceptionHandler"]
            CFG["JanaProperties\nWebConfig\nOpenApiConfig"]
            FCM_CFG["FcmConfig"]
        end

        subgraph Existing["Existing Business Modules"]
            AUTH["auth"]
            USER["user"]
            STUDENT["student"]
            TEACHER["teacher"]
            LESSON["lesson  (live sessions)"]
            BOOKING["booking"]
            SUBSCRIPTION["subscription"]
            PAYMENT["payment"]
            PAYOUT["payout"]
            ZOOM["zoom"]
            AI["ai  (Gemini)"]
            NOTIF["notification"]
            REVIEW["review"]
            UPLOAD["upload"]
            SUBJECT["subject"]
            ADMIN_MOD["admin"]
            AUDIT["audit"]
        end

        subgraph Proposed["Proposed Business Modules  [P]"]
            ENROLL["enrollment  [P]"]
            BRANDING["branding  [P]"]
            COURSE["course  [P]"]
            EXAM["exam  [P]"]
            MESSAGING["messaging  [P]"]
            PARENT_MOD["parent  [P]"]
            FEEDBACK["feedback  [P]"]
        end
    end

    subgraph External["External Services"]
        PG[("PostgreSQL")]
        REDIS[("Redis  [P]")]
        S3["S3 Object Storage  [P]"]
        FCM_SVC["Firebase FCM"]
        GEMINI_SVC["Google Gemini API\n(gemini-2.0-flash)"]
        ZOOM_SVC["Zoom\nServer-to-Server OAuth"]
        SMTP["SMTP Email"]
    end

    SA -->|"HTTPS + Bearer JWT"| REST
    TA -->|"HTTPS + Bearer JWT"| REST
    AA -->|"HTTPS + Bearer JWT"| REST
    PA -->|"HTTPS + Bearer JWT"| REST
    SA -.->|"WebSocket  [P]"| WS
    TA -.->|"WebSocket  [P]"| WS

    REST --> Infra
    REST --> Existing
    REST --> Proposed
    WS -.-> MESSAGING

    Existing --> PG
    Proposed -.-> PG
    AUTH --> SMTP
    NOTIF --> FCM_SVC
    AI --> GEMINI_SVC
    ZOOM --> ZOOM_SVC
    SUBSCRIPTION -.->|"rate-limit  [P]"| REDIS
    MESSAGING -.->|"pub/sub  [P]"| REDIS
    UPLOAD -.->|"object storage  [P]"| S3
```

---

## 3. Tech Stack per Layer

### Backend (single Spring Boot application)

| Concern | Technology | Version | Notes |
|---|---|---|---|
| Language | Kotlin (JVM) | 2.1.10 | All source under `com.jana.*` |
| Framework | Spring Boot | 3.3.5 | Web MVC (not WebFlux) |
| Java toolchain | Java | 21 LTS | |
| ORM | Spring Data JPA / Hibernate | (via Spring Boot BOM) | DDL strategy: `validate`; schema exclusively via Flyway |
| Security | Spring Security | (via Spring Boot BOM) | Stateless JWT, BCrypt passwords |
| Migrations | Flyway | (via Spring Boot BOM) | 15 migrations V1–V15 in `classpath:db/migration` |
| Database | PostgreSQL | — | UUID PKs via `gen_random_uuid()`, JSONB columns, partial indexes |
| Push notifications | Firebase Admin SDK | 9.3.0 | FCM for all four apps |
| AI | Google Gemini REST API | gemini-2.0-flash (default) | Proxied via `com.jana.ai.GeminiClient`; never called directly by clients |
| Video meetings | Zoom | Server-to-Server OAuth | Via `com.jana.zoom.ZoomClient`; HMAC-SHA256 webhook verification |
| Email | spring-boot-starter-mail | (via Spring Boot BOM) | OTP delivery for email verification and password reset; console fallback when SMTP unconfigured |
| Coroutines | kotlinx-coroutines-core/reactor | 1.8.1 | Used in Zoom and Gemini HTTP clients |
| JSON | jackson-module-kotlin | (via Spring Boot BOM) | |
| API docs | springdoc-openapi-starter-webmvc-ui | 2.6.0 | Swagger UI at `/docs`, OpenAPI JSON at `/v3/api-docs` |
| Testing | Spring Boot Test, Testcontainers, MockK, SpringMockK | — | PostgreSQL testcontainer; MockK 1.13.12, SpringMockK 4.0.2 |
| **[PROPOSED]** Redis | spring-boot-starter-data-redis | — | Distributed rate-limiting, caching, WebSocket pub/sub broker |
| **[PROPOSED]** WebSocket | spring-boot-starter-websocket | — | STOMP broker for real-time student–teacher messaging |
| **[PROPOSED]** S3 | software.amazon.awssdk:s3 | — | Object storage for videos and lesson files; replace local filesystem adapter |

### Frontend (not yet built — proposed target)

| Concern | Technology |
|---|---|
| Language | Kotlin (Multiplatform) |
| UI framework | Compose Multiplatform |
| Architecture | Clean Architecture + MVI |
| DI | Koin |
| HTTP | Ktor Client |
| Local DB | Room Multiplatform |
| Preferences | DataStore |
| Async | Kotlin Coroutines, StateFlow, SharedFlow |
| Serialization | Kotlinx Serialization |
| Navigation | Navigation 3 |
| Design system | Material 3 |
| Resources | Compose Multiplatform Resources |
| Platforms | Android, iOS, Desktop |
| Languages | Arabic (RTL), English (LTR) |

---

## 4. Key Architectural Decisions

### Modular monolith, not microservices
The backend is a single deployable JAR with 20+ domain packages under `com.jana`. Each package has Controller → Service → Repository → Entity → DTOs boundaries. Inter-module calls are direct Spring bean injection; there is no network boundary between modules. This keeps operational complexity low while keeping code well-organised.

### Stateless JWT
No server-side session. Every request carries a short-lived access token (default 15 min). Refresh tokens are stored hashed (SHA-256) in the `refresh_tokens` table and rotated on every use. See [05-auth-and-authorization.md](05-auth-and-authorization.md) for the full flow.

### teacher_profiles.id as the multi-tenant key
The spec requires every teacher to be an independent "tenant" with their own branding, subscription plans, courses, and students. The existing `teacher_profiles.id` UUID serves as this tenant key. All teacher-owned resources will carry `teacher_id FK→teacher_profiles` as a mandatory column. See [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md).

### Schema-first with Flyway
DDL is never auto-generated. All schema changes are written as numbered Flyway migrations (`V{n}__{description}.sql`). The JPA DDL strategy is `validate`, which means the application refuses to start if the schema does not match the entities.

### Webhooks verified before activating purchases
Payment and Zoom webhooks are permit-all at the HTTP security layer. Signature verification (HMAC) is performed in the service layer before any state change. Idempotency for payment webhooks is enforced via the `webhook_events` table (unique `(provider, event_id)` index).

### Gemini and Zoom are backend-only
Client applications never call Gemini or Zoom APIs directly. All AI conversations and Zoom meeting operations are proxied through the backend, which holds the credentials. This protects API keys and allows server-side rate limiting and audit logging.

---

## 5. What Is Built vs Proposed

### Currently built (source-verified)
- Auth module: register, login, Google OAuth, refresh, logout, password reset, email verification.
- Teacher profiles, subjects, availability, lessons (live sessions), Zoom meetings.
- Student profiles, bookings, subscriptions (global plans), payments (mock provider only).
- Teacher payouts and earnings.
- AI educational assistant (Gemini, conversation + message storage, daily rate limit).
- Firebase FCM push notifications with in-app notification table.
- Student reviews of teachers/lessons.
- Lesson materials (file upload, local filesystem).
- Admin endpoints: user management, teacher approval, subscription plan CRUD, review moderation, payouts, notifications broadcast, audit log query.
- Audit log (immutable table, V15 migration).

### Not yet built (proposals)
- Explicit teacher–student enrollment table and multi-teacher isolation.
- Teacher branding API.
- Recorded courses, units, recorded lessons, videos.
- Per-teacher subscription plans (requires schema migration of `subscription_plans`).
- Exam system (exams, questions, answers, attempts, student answers).
- Student–teacher real-time messaging (WebSocket, conversations, messages).
- Teacher→student feedback (direction is currently student→teacher only via reviews).
- Parent module (PARENT role, parent–student linking, parent-facing APIs).
- S3 object storage (currently local filesystem only).
- Redis integration (mentioned in README env vars but zero Spring dependency exists).
- Real payment gateway implementations (only mock provider exists).
- Payment gateways admin table.
- Lesson attendance tracking.

Detailed roadmap: see [10-development-roadmap.md](10-development-roadmap.md).
