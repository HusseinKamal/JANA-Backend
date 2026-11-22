# Jana Backend – Zoom Integration

> Cross-references: [03-database-erd.md](03-database-erd.md) · [04-api-endpoints.md](04-api-endpoints.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md)

Claims marked **EXISTING** are verified from source files in `src/main/kotlin/com/jana/zoom/` and Flyway migrations V4–V5. Claims marked **PROPOSED** or **NEW** are design decisions that do not yet exist in the codebase and require implementation.

---

## 1. Status Legend

| Label | Meaning |
|---|---|
| **EXISTING** | Implemented and verified from source. |
| **PROPOSED** | Designed here; not yet implemented. |
| **NEW** | Does not exist; full implementation required. |

---

## 2. Architecture Overview

The backend integrates with Zoom via the **Server-to-Server OAuth** (S2S OAuth) flow. No user-facing OAuth redirect is involved. The platform holds a single set of Zoom server credentials shared across all teachers (single-account model, see §8 for per-teacher considerations).

Key components:

| Component | Location | Status |
|---|---|---|
| `ZoomClient` | `com.jana.zoom.ZoomClient` | EXISTING |
| `ZoomMeetingService` (interface) | `com.jana.zoom.ZoomMeetingService` | EXISTING |
| `ZoomMeetingServiceImpl` | `com.jana.zoom.ZoomMeetingServiceImpl` | EXISTING |
| `ZoomNoOpMeetingService` | `com.jana.zoom.ZoomNoOpMeetingService` | EXISTING |
| `ZoomWebhookController` | `com.jana.zoom.ZoomWebhookController` | EXISTING |
| `ZoomEncryptionService` | `com.jana.zoom.ZoomEncryptionService` | EXISTING |
| `ZoomConfig` | `com.jana.config.ZoomConfig` | EXISTING |
| `zoom_meetings` table | V5 migration | EXISTING |
| `lesson_attendance` table | V32 migration | NEW |

`ZoomNoOpMeetingService` is active when `jana.zoom.account-id` is blank (local dev without Zoom credentials). All methods are no-ops or throw `ServiceUnavailableException` where appropriate.

---

## 3. Server-to-Server OAuth — EXISTING

### 3.1 Token acquisition

`ZoomClient.getAccessToken()` (EXISTING) obtains a bearer token from Zoom:

```
POST https://zoom.us/oauth/token?grant_type=account_credentials&account_id={accountId}
Authorization: Basic Base64(clientId:clientSecret)
Content-Type: application/x-www-form-urlencoded
```

Response:
```json
{ "access_token": "...", "expires_in": 3600 }
```

### 3.2 Token caching — EXISTING

The token is cached in memory in a `@Volatile` field inside `ZoomClient`. The cache logic:

- If a cached token exists and its `expiresAt` is more than **60 seconds** in the future, return the cached token.
- Otherwise, fetch a new token and cache it.
- The fetch method is `@Synchronized` to prevent multiple concurrent threads from each fetching a new token simultaneously.

```kotlin
// EXISTING — from ZoomClient.kt
@Synchronized
fun getAccessToken(): String {
    val now = Instant.now()
    val cached = cachedToken
    if (cached != null && cached.expiresAt.isAfter(now.plusSeconds(60))) {
        return cached.accessToken
    }
    return fetchNewToken(now)
}
```

The 60-second safety margin ensures the token does not expire between the cache check and the API call.

**Important:** The access token, `clientSecret`, and `accountId` are never logged. The `ZoomClient` docstring explicitly states this.

### 3.3 Environment variables — EXISTING

| Variable | Purpose |
|---|---|
| `ZOOM_ACCOUNT_ID` | Server-to-Server OAuth account ID |
| `ZOOM_CLIENT_ID` | OAuth app client ID |
| `ZOOM_CLIENT_SECRET` | OAuth app client secret |
| `ZOOM_SDK_KEY` | Zoom Meeting SDK key (served to mobile clients) |
| `ZOOM_SDK_SECRET` | Zoom Meeting SDK secret (signs the SDK JWT; never sent to clients) |
| `ZOOM_WEBHOOK_SECRET_TOKEN` | Secret for webhook HMAC-SHA256 verification |

---

## 4. Meeting Creation Lifecycle — EXISTING

### 4.1 Trigger

A Zoom meeting is created immediately when a teacher creates a live lesson via `POST /api/v1/lessons`. `LessonService.createLesson()` calls `zoomMeetingService.createMeetingForLesson(lesson)`.

### 4.2 API call

`ZoomClient.createMeeting()` posts to `https://api.zoom.us/v2/users/me/meetings`:

```json
{
  "topic": "JANA Lesson: {lesson.title}",
  "type": 2,
  "start_time": "2025-09-01T10:00:00Z",
  "duration": 60,
  "timezone": "UTC"
}
```

Type 2 is a scheduled meeting. Duration is derived from `lesson.endAt - lesson.startAt` in minutes.

### 4.3 Storage — EXISTING (`zoom_meetings`, V5)

The API response provides:
- `id` (Zoom meeting number, stored as `zoom_meeting_id VARCHAR(50) UNIQUE`)
- `start_url` (host join URL — encrypted before storage)
- `join_url` (participant join URL — stored as plaintext)

The `start_url` is **encrypted using AES-256-GCM** via `ZoomEncryptionService` before being written to `zoom_meetings.start_url_encrypted`. The key is `${JANA_ENCRYPTION_KEY}`. The join URL is stored unencrypted as it contains no host privileges.

**Transaction note:** `createMeetingForLesson()` is intentionally **not** `@Transactional`. The Zoom HTTP call happens before any DB write. If the HTTP call throws, `LessonService` (the caller) catches it, and no partial state is left in the database.

### 4.4 Meeting deletion

`ZoomMeetingService.deleteMeetingForLesson()` calls `ZoomClient.deleteMeeting(zoomMeetingId)`. This method **never throws** — any failure is logged as a warning. The local `zoom_meetings.meeting_status` is set to `CANCELLED` regardless of the API call outcome (eventual consistency with Zoom).

---

## 5. Meeting Start / End Lifecycle — EXISTING

Lesson and meeting statuses mirror each other through webhook events (§6). The state machines:

### 5.1 `zoom_meetings.meeting_status`

```mermaid
stateDiagram-v2
    [*] --> WAITING : Meeting created (createMeetingForLesson)
    WAITING --> STARTED : Zoom webhook meeting.started
    STARTED --> ENDED : Zoom webhook meeting.ended
    WAITING --> CANCELLED : deleteMeetingForLesson() or lesson cancelled
    STARTED --> CANCELLED : Edge case; force-cancelled by admin [PROPOSED]
    ENDED --> [*]
    CANCELLED --> [*]
```

### 5.2 `lessons.status` (driven by Zoom webhook)

```mermaid
stateDiagram-v2
    [*] --> DRAFT : Lesson created
    DRAFT --> SCHEDULED : Teacher explicitly schedules
    SCHEDULED --> LIVE : Zoom webhook meeting.started
    LIVE --> COMPLETED : Zoom webhook meeting.ended
    SCHEDULED --> CANCELLED : Teacher cancels
    LIVE --> CANCELLED : Teacher force-cancels [PROPOSED]
    COMPLETED --> [*]
    CANCELLED --> [*]
```

Both state transitions in `ZoomMeetingServiceImpl.handleWebhook()` are **idempotent** — if the meeting is already in the target state, the update is skipped. The service also refuses to regress state (e.g., a `meeting.started` for an already-`ENDED` meeting is logged and ignored).

---

## 6. Webhook Handling — EXISTING

### 6.1 Endpoint

```
POST /api/v1/zoom/webhooks
```

This path is `permitAll()` in `SecurityConfig` (EXISTING). Authentication is handled by HMAC-SHA256 signature verification inside `ZoomWebhookController`.

### 6.2 Endpoint URL validation — EXISTING

Zoom requires webhook endpoint validation before it will send events. When Zoom sends the validation challenge:

```json
{ "event": "endpoint.url_validation", "payload": { "plainToken": "abc123..." } }
```

The controller responds with:
```json
{
  "plainToken": "abc123...",
  "encryptedToken": "HMAC-SHA256(webhookSecretToken, plainToken) → hex"
}
```

This is implemented in `ZoomWebhookController` EXISTING. It must be completed before any other events can be received.

### 6.3 Request signature verification — EXISTING

For every incoming webhook (after validation):

1. Read `x-zm-request-timestamp` and `x-zm-signature` headers.
2. If `jana.zoom.webhook-secret-token` is blank: **log a warning and skip verification** (dev mode).
3. Construct the message string: `v0:{x-zm-request-timestamp}:{rawBody}`.
4. Compute `HMAC-SHA256(webhookSecretToken, message)` → lowercase hex.
5. Prepend `v0=`: `expected = "v0=" + hexString`.
6. Compare with `x-zm-signature` using `MessageDigest.isEqual()` (constant-time, prevents timing attacks).
7. On mismatch: return `HTTP 401 {"error": "Invalid signature"}`.

```kotlin
// EXISTING — from ZoomWebhookController.kt
val message     = "v0:$timestamp:$rawBody"
val computedHex = hmacSha256Hex(zoomProperties.webhookSecretToken, message)
val expected    = "v0=$computedHex"
if (!MessageDigest.isEqual(expected.toByteArray(), signature.toByteArray())) {
    return ResponseEntity.status(401).body(mapOf("error" to "Invalid signature"))
}
```

### 6.4 Event handling — EXISTING

After signature verification, the controller parses the JSON body and dispatches to `ZoomMeetingService.handleWebhook(eventType, fullPayload)`.

| Event type | Action |
|---|---|
| `endpoint.url_validation` | Challenge response (handled before dispatch) |
| `meeting.started` | `zoom_meetings.meeting_status = STARTED`, `lessons.status = LIVE` |
| `meeting.ended` | `zoom_meetings.meeting_status = ENDED`, `lessons.status = COMPLETED` |
| `meeting.participant_joined` | Capture attendance (§7) **[PROPOSED]** |
| `meeting.participant_left` | Update attendance duration (§7) **[PROPOSED]** |
| Any other | Logged at DEBUG, ignored |

The controller always returns `HTTP 200 {"received": true}` for all successfully-parsed events, regardless of internal processing errors. This prevents Zoom from flood-retrying on transient failures.

---

## 7. Attendance Capture into LessonAttendance — PROPOSED (NEW)

### 7.1 Database table: `lesson_attendance` (V32)

Defined in [03-database-erd.md §4.x](03-database-erd.md). Key columns:

| Column | Type | Description |
|---|---|---|
| `live_lesson_id` | `UUID FK → lessons(id)` | The live lesson (uses the existing `lessons` table) |
| `student_id` | `UUID FK → users(id)` | The attending student |
| `joined_at` | `TIMESTAMPTZ` | When the student joined the Zoom meeting |
| `left_at` | `TIMESTAMPTZ` | When the student left (nullable until they leave) |
| `duration_minutes` | `INT` | Computed from `left_at - joined_at` |
| `attended` | `BOOLEAN` | Set to `true` once `joined_at` is recorded |

### 7.2 Participant events from Zoom

Zoom sends participant events with the following payload structure:

```json
{
  "event": "meeting.participant_joined",
  "payload": {
    "object": {
      "id": "123456789",
      "participant": {
        "user_id": "zoom_user_id_string",
        "user_name": "Student Name",
        "email": "student@example.com",
        "join_time": "2025-09-01T10:02:00Z"
      }
    }
  }
}
```

The `participant.email` is the student's registered email. The backend looks up `users.email` to resolve `student_id`.

### 7.3 Proposed implementation in `ZoomMeetingServiceImpl`

```kotlin
// PROPOSED — extend handleWebhook() switch block

"meeting.participant_joined" -> {
    val email = extractParticipantEmail(objectObj) ?: return
    val joinTime = extractJoinTime(objectObj) ?: Instant.now()
    val meeting = zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId).orElse(null) ?: return
    val student = userRepository.findByEmailIgnoreCase(email).orElse(null) ?: run {
        log.info("Zoom attendance: unrecognized email '$email' in meeting $zoomMeetingId")
        return
    }
    lessonAttendanceRepository.upsertJoined(
        liveLessonId = meeting.lesson.id!!,
        studentId    = student.id!!,
        joinedAt     = joinTime
    )
}

"meeting.participant_left" -> {
    val email   = extractParticipantEmail(objectObj) ?: return
    val leaveTime = extractLeaveTime(objectObj) ?: Instant.now()
    val meeting = zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId).orElse(null) ?: return
    val student = userRepository.findByEmailIgnoreCase(email).orElse(null) ?: return
    lessonAttendanceRepository.updateLeft(
        liveLessonId = meeting.lesson.id!!,
        studentId    = student.id!!,
        leftAt       = leaveTime
    )
}
```

`upsertJoined` uses `INSERT ... ON CONFLICT (live_lesson_id, student_id) DO UPDATE` to handle the case where a student rejoins after a disconnect.

### 7.4 Enabling participant events in Zoom

Zoom does **not** send participant events by default. The platform's Zoom app must have the `meeting.participant_joined` and `meeting.participant_left` event subscriptions enabled in the Zoom Marketplace app configuration. This is a one-time setup step in the Zoom developer portal.

---

## 8. SDK Key / Signature Serving to Mobile — EXISTING

### 8.1 Purpose

The Zoom Meeting SDK for Android/iOS/Desktop requires a signed JWT (SDK signature) to join or host a meeting. This JWT must be generated on the backend using `ZOOM_SDK_SECRET`, which is never sent to mobile clients.

### 8.2 Three credential endpoints — EXISTING

| Endpoint | Auth | Role | Returns |
|---|---|---|---|
| `GET /api/v1/lessons/{id}/zoom/start` | TEACHER | Host (role=1) | `startUrl`, `joinUrl`, `sdkSignature`, `sdkKey`, `meetingNumber` |
| `GET /api/v1/lessons/{id}/zoom/join` | STUDENT | Attendee (role=0) | `joinUrl`, `sdkSignature`, `sdkKey`, `meetingNumber` |
| `POST /api/v1/lessons/{id}/zoom/signature` | Authenticated | 0 or 1 | `sdkSignature`, `sdkKey`, `meetingNumber` |

The teacher start endpoint additionally decrypts `zoom_meetings.start_url_encrypted` before returning it.

**Authorization checks (EXISTING):**
- Teacher endpoint: verifies `lesson.teacher.userId == jwtUserId`.
- Student endpoint: verifies a `CONFIRMED` booking exists for `(lessonId, studentId)` and that `lesson.status IN (SCHEDULED, LIVE)`.
- Signature endpoint: same ownership/booking check based on the requested `role`.

### 8.3 SDK JWT structure — EXISTING

Built using JJWT 0.12.x (`io.jsonwebtoken:jjwt-api:0.12.6`):

```kotlin
// EXISTING — from ZoomMeetingServiceImpl.buildSdkJwt()
Jwts.builder()
    .claim("sdkKey",   props.sdkKey)
    .claim("mn",       meetingNumber)   // meeting number as Long
    .claim("role",     role)            // 0 = attendee, 1 = host
    .claim("appKey",   props.sdkKey)
    .claim("tokenExp", exp.epochSecond)
    .issuedAt(Date.from(now))
    .expiration(Date.from(exp))         // 86400 seconds (24 hours) from now
    .signWith(key, Jwts.SIG.HS256)
    .compact()
```

**Key requirement:** `ZOOM_SDK_SECRET` must be at least 32 characters (256 bits) for HS256.

The SDK JWT is intentionally valid for **24 hours** so that a student who fetches credentials before class can still join without re-fetching if the class runs long or they refresh the app.

---

## 9. Full Lifecycle Sequence Diagram

```mermaid
sequenceDiagram
    participant T as Teacher App
    participant LS as LessonService
    participant ZC as ZoomClient
    participant Zoom as Zoom REST API
    participant DB as PostgreSQL
    participant ZWC as ZoomWebhookController
    participant ZS as ZoomMeetingService
    participant S as Student App

    %% ── Meeting creation ──────────────────────────────────────────────────
    T->>LS: POST /api/v1/lessons {title, startAt, endAt, ...}
    LS->>ZS: createMeetingForLesson(lesson)
    ZS->>ZC: getAccessToken()
    alt Token cached and not expiring within 60s
        ZC-->>ZS: cachedToken
    else Token expired or absent
        ZC->>Zoom: POST /oauth/token?grant_type=account_credentials
        Zoom-->>ZC: {access_token, expires_in}
        ZC-->>ZS: newToken (cached)
    end
    ZS->>Zoom: POST /v2/users/me/meetings {topic, type=2, start_time, duration}
    Zoom-->>ZS: {id, start_url, join_url}
    ZS->>ZS: encrypt(start_url) via ZoomEncryptionService (AES-256-GCM)
    ZS->>DB: INSERT zoom_meetings {zoom_meeting_id, start_url_encrypted, join_url, status=WAITING}
    LS-->>T: 201 LessonResponse

    %% ── Teacher fetches host credentials ──────────────────────────────────
    T->>LS: GET /api/v1/lessons/{id}/zoom/start
    LS->>ZS: getTeacherCredentials(lessonId, teacherUserId)
    ZS->>DB: verify lesson.teacher.userId == jwtUserId
    ZS->>DB: SELECT zoom_meetings WHERE lesson_id
    ZS->>ZS: decrypt(start_url_encrypted)
    ZS->>ZS: buildSdkJwt(meetingNumber, role=1)
    ZS-->>LS: TeacherZoomCredentials
    LS-->>T: {startUrl, joinUrl, sdkSignature, sdkKey, meetingNumber}

    %% ── Teacher starts meeting in Zoom ────────────────────────────────────
    Note over T,Zoom: Teacher opens start_url or launches SDK with sdkSignature

    %% ── Zoom signals meeting started ──────────────────────────────────────
    Zoom->>ZWC: POST /api/v1/zoom/webhooks {event: meeting.started, payload: {object: {id: meetingNum}}}
    ZWC->>ZWC: Verify HMAC-SHA256 (x-zm-signature header)
    ZWC->>ZS: handleWebhook("meeting.started", payload)
    ZS->>DB: UPDATE zoom_meetings SET meeting_status=STARTED
    ZS->>DB: UPDATE lessons SET status=LIVE
    ZWC-->>Zoom: 200 {received: true}

    %% ── Student fetches join credentials ──────────────────────────────────
    S->>LS: GET /api/v1/lessons/{id}/zoom/join
    LS->>ZS: getStudentCredentials(lessonId, studentUserId)
    ZS->>DB: verify booking CONFIRMED and lesson.status IN (SCHEDULED, LIVE)
    ZS->>ZS: buildSdkJwt(meetingNumber, role=0)
    ZS-->>LS: StudentZoomCredentials
    LS-->>S: {joinUrl, sdkSignature, sdkKey, meetingNumber}

    %% ── Student joins meeting ─────────────────────────────────────────────
    Note over S,Zoom: Student launches SDK with sdkSignature

    %% ── Attendance capture [PROPOSED] ────────────────────────────────────
    Zoom->>ZWC: POST /api/v1/zoom/webhooks {event: meeting.participant_joined, payload: {participant: {email: ...}}}
    ZWC->>ZS: handleWebhook("meeting.participant_joined", payload)
    ZS->>DB: resolve student from participant.email
    ZS->>DB: UPSERT lesson_attendance {live_lesson_id, student_id, joined_at, attended=true}
    ZWC-->>Zoom: 200 {received: true}

    %% ── Participant leaves [PROPOSED] ─────────────────────────────────────
    Zoom->>ZWC: POST /api/v1/zoom/webhooks {event: meeting.participant_left}
    ZWC->>ZS: handleWebhook("meeting.participant_left", payload)
    ZS->>DB: UPDATE lesson_attendance SET left_at=now(), duration_minutes=...
    ZWC-->>Zoom: 200 {received: true}

    %% ── Teacher ends meeting ──────────────────────────────────────────────
    Zoom->>ZWC: POST /api/v1/zoom/webhooks {event: meeting.ended}
    ZWC->>ZS: handleWebhook("meeting.ended", payload)
    ZS->>DB: UPDATE zoom_meetings SET meeting_status=ENDED
    ZS->>DB: UPDATE lessons SET status=COMPLETED
    ZWC-->>Zoom: 200 {received: true}
```

---

## 10. Per-Teacher Zoom Account Considerations — PROPOSED

### 10.1 Current approach (single platform account)

The backend uses one set of Zoom credentials shared across all teachers. All meetings are created under `users/me` (the platform's Zoom user). This means:

- All meetings appear in one Zoom account's meeting list.
- The host for all meetings is the platform account, not the individual teacher.
- Teachers receive the `start_url` which allows them to start the meeting as a co-host.
- Zoom's concurrent meeting limit applies to the entire platform collectively.

This is acceptable for the initial launch but becomes a bottleneck at scale.

### 10.2 Per-teacher Zoom credentials (future design)

If per-teacher Zoom accounts are required, the design is:

1. Add optional Zoom credential columns to `teacher_profiles` (or a separate `teacher_zoom_configs` table):
   - `zoom_account_id`, `zoom_client_id`, `zoom_client_secret` (all stored encrypted)
2. `ZoomClient` becomes a factory: `ZoomClientFactory.forTeacher(teacherId)` returns a `ZoomClient` instance initialized with teacher-specific credentials, falling back to the platform account if the teacher has none configured.
3. The teacher Zoom credentials are entered via `PUT /api/v1/teachers/me/zoom-config` and admin-managed via `PUT /api/v1/admin/teachers/{id}/zoom-config`.
4. Each `ZoomClient` instance maintains its own token cache.

**Prerequisite:** Each teacher must create their own Zoom Server-to-Server OAuth application and provide the credentials. This requires Zoom account activation per teacher, which involves user onboarding complexity.

**Decision:** Defer per-teacher Zoom accounts until the platform has a need. Use the single-account model for the initial implementation.

### 10.3 Meeting capacity

Zoom meeting participant limits depend on the platform's Zoom plan. The existing `lessons.capacity` column in the `lessons` table tracks the intended capacity. The `enrolled_count` column is incremented on booking. These are soft limits; Zoom does not enforce `lessons.capacity` at the meeting level.

---

## 11. Error Handling

| Scenario | Existing behavior | Proposed improvement |
|---|---|---|
| Zoom API unavailable on lesson create | `ServiceUnavailableException` propagates to client (503) | Retry with exponential backoff inside `ZoomClient.createMeeting()` (1–3 attempts) |
| Zoom API unavailable on lesson delete | Warning logged; local status set to CANCELLED anyway | No change needed — eventual consistency is acceptable for delete |
| Webhook arrives for unknown meeting ID | Warning logged; returns `200` to Zoom | No change — prevents Zoom retries |
| Webhook signature invalid | Returns `401` | No change — correct behavior |
| Token expired mid-request | `fetchNewToken()` auto-refreshes (synchronized) | No change needed |
| `JANA_ENCRYPTION_KEY` blank | `ZoomEncryptionService` will throw at startup | Add `@PostConstruct` check that key is at least 32 bytes |
| SDK secret < 32 chars | JJWT throws `WeakKeyException` at JWT build time | Validate `ZOOM_SDK_SECRET.length >= 32` at startup |

---

## 12. Implementation Checklist

- [ ] `ZOOM_WEBHOOK_SECRET_TOKEN` is configured (non-blank) in production. Without it, all webhooks are accepted without verification.
- [ ] `endpoint.url_validation` challenge is completed in Zoom Marketplace before going live.
- [ ] `meeting.participant_joined` and `meeting.participant_left` event subscriptions enabled in Zoom app settings (required for attendance capture).
- [ ] `lesson_attendance` table created via V32 migration before deploying attendance handler.
- [ ] `LessonAttendanceRepository.upsertJoined()` uses `INSERT ... ON CONFLICT DO UPDATE` to handle rejoins.
- [ ] `JANA_ENCRYPTION_KEY` is at least 32 bytes.
- [ ] `ZOOM_SDK_SECRET` is at least 32 characters.
- [ ] SDK signature endpoint (`POST /api/v1/lessons/{id}/zoom/signature`) added to `SecurityConfig` as `authenticated()` (not `permitAll()`).
- [ ] No Zoom credentials or token values appear in application logs.
