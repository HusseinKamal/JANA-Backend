# Jana Backend – Gemini AI Integration

> Cross-references: [03-database-erd.md](03-database-erd.md) · [04-api-endpoints.md](04-api-endpoints.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md)

Claims marked **EXISTING** are verified from source files in `src/main/kotlin/com/jana/ai/` and Flyway migration V8. Claims marked **PROPOSED** or **NEW** are design decisions that do not yet exist in the codebase and require implementation.

---

## 1. Status Legend

| Label | Meaning |
|---|---|
| **EXISTING** | Implemented and verified from source. |
| **MODIFIED** | Exists but requires a change. |
| **PROPOSED** | Designed here; not yet implemented. |
| **NEW** | Does not exist; full implementation required. |

---

## 2. Architecture Overview

The Gemini API is accessed **only through the backend**. Mobile and desktop clients never call Gemini directly and never receive or store the `GEMINI_API_KEY`. All conversation history is persisted in the backend database.

Key components:

| Component | Location | Status |
|---|---|---|
| `GeminiClient` | `com.jana.ai.GeminiClient` | EXISTING |
| `LearningAssistantService` (interface) | `com.jana.ai.LearningAssistantService` | EXISTING |
| `LearningAssistantServiceImpl` | `com.jana.ai.LearningAssistantServiceImpl` | EXISTING |
| `AiConversationRepository` | `com.jana.ai.AiConversationRepository` | EXISTING |
| `AiMessageRepository` | `com.jana.ai.AiMessageRepository` | EXISTING |
| `ai_conversations` table | V8 migration | EXISTING |
| `ai_messages` table | V8 migration | EXISTING |
| `RateLimitService` (Redis-backed) | `com.jana.ai.RateLimitService` | PROPOSED |

---

## 3. GeminiClient — EXISTING

### 3.1 HTTP client

`GeminiClient` uses JDK `HttpClient` (no extra dependencies). It communicates with the Gemini REST API:

```
POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
X-goog-api-key: {GEMINI_API_KEY}
Content-Type: application/json
```

The model is configurable via `${GEMINI_MODEL:gemini-2.0-flash}` (default: `gemini-2.0-flash`).

### 3.2 Public methods

| Method | Returns | Purpose |
|---|---|---|
| `chat(messages, systemPrompt?)` | `String?` | Text reply only; null on failure or blank key |
| `chatWithUsage(messages, systemPrompt?)` | `GeminiResponse(text, tokenUsage)` | Reply + token count for quota tracking |

Both methods are wrapper-safe: if `GEMINI_API_KEY` is blank, they return a null/empty response and log a warning. No exception is thrown to the caller.

### 3.3 Request structure

Gemini does not have a dedicated `system` role in the `generateContent` API. The system prompt is prepended as a `user`-role turn with a `"SYSTEM: "` prefix:

```kotlin
// EXISTING — from GeminiClient.buildRequest()
systemPrompt?.let {
    add(GeminiContent("user", listOf(GeminiPart(text = "SYSTEM: $it"))))
}
addAll(messages)
```

Subsequent conversation turns use `"user"` and `"model"` roles (not `"assistant"` — Gemini uses `"model"` for the assistant).

### 3.4 Retry and error handling — EXISTING

| HTTP status | Behavior |
|---|---|
| `200` | Extract `candidates[0].content.parts[0].text` and `usageMetadata.totalTokenCount` |
| `429` | Log warning (quota exhausted, resets in 24h). Return `GeminiResponse(null, null)`. **No retry.** |
| `503` | Log warning. Retry up to **3 total attempts**. After 3 failures, return `GeminiResponse(null, null)`. |
| Any other | Log error with status code and body. Return `GeminiResponse(null, null)`. |
| Exception | Log error with message. Return `GeminiResponse(null, null)`. |

Timeouts: connect 15 seconds, request 30 seconds (per attempt).

When `GeminiResponse.text` is null, `LearningAssistantServiceImpl` stores a fallback message:
```
"I'm temporarily unavailable. Please try again in a moment."
```

---

## 4. Prompt Design — EXISTING / PROPOSED

### 4.1 System prompt structure — EXISTING

`LearningAssistantServiceImpl.buildSystemPrompt()` builds the system prompt from two data sources:

1. **Student profile** — name and preferred language.
2. **Lesson context (optional)** — subject name, lesson title, description, teacher name, and uploaded lesson materials list.

Current system prompt template:

```
You are JANA AI, a personalized learning assistant on the JANA live learning platform.

Student Information:
- Name: {student.user.fullName}
- Preferred Language: {profile.preferredLanguage}

Lesson Context:  [only if conversation is linked to a lesson]
- Subject: {lesson.subject.name}
- Title: {lesson.title}
- Description: {lesson.description}
- Teacher: {lesson.teacher.user.fullName}

Available Lesson Materials:
{list of material file names}
(Students may ask about these materials by name)

Your role:
- Explain concepts step by step in a clear, encouraging manner.
- Generate practice questions tailored to the student's level.
- Summarize lessons and highlight key takeaways.
- Adapt explanations to the student's preferred language and level.
- Respond in the student's preferred language when possible.

Rules:
- Never reveal private information about other students or teachers.
- Politely redirect questions unrelated to educational topics.
- Keep responses educational, clear, and encouraging.
```

### 4.2 Teacher and course context — PROPOSED

The current system prompt only supports live lesson context via `lessons` table. When the student asks about recorded lessons or courses, the context must be expanded. Proposed additions to `buildSystemPrompt()`:

```kotlin
// PROPOSED — add to buildSystemPrompt() when conversation is linked to a recorded lesson

val courseContextSection = if (recordedLesson != null) {
    """

Course Context:
- Teacher: ${recordedLesson.unit.course.teacherProfile.user.fullName}
- Course: ${recordedLesson.unit.course.title} (${recordedLesson.unit.course.level})
- Unit: ${recordedLesson.unit.title}
- Recorded Lesson: ${recordedLesson.title}
- Lesson Description: ${recordedLesson.description ?: ""}"""
} else ""
```

The `ai_conversations` table currently has `lesson_id FK → lessons` (the live lessons table). To support recorded lesson context, the table should gain an optional `recorded_lesson_id FK → recorded_lessons` column via a **NEW** migration. The service would populate whichever is relevant when the conversation is started.

### 4.3 Teacher branding context — PROPOSED

If the student is enrolled with a teacher who has configured branding, the system prompt can be extended to personalize the assistant:

```
Platform Context:
- Platform name: {teacher_branding.tagline ?? "JANA"}
- Responding as the AI assistant for: {teacher.user.fullName}
```

This makes the AI feel more integrated with the teacher's brand. Only added if `teacher_branding` exists for the teacher.

### 4.4 Prompt safety guidelines

The existing system prompt rules already address some safety concerns. Additional guidelines to enforce:

| Concern | Mitigation |
|---|---|
| Prompt injection via student messages | Gemini processes all messages as conversation history; the system prompt is authoritative. No special escaping needed beyond the existing prefix. |
| Student attempting to extract system prompt | The system prompt rule `Never reveal private information` covers this. |
| Student asking for personal data of others | `Never reveal private information about other students or teachers` |
| Off-topic requests | `Politely redirect questions unrelated to educational topics` |
| Harmful or inappropriate content | Gemini's built-in safety filters handle this. Backend checks `geminiResponse.text == null` and uses the fallback message. |

---

## 5. Conversation History Storage — EXISTING

### 5.1 Database tables (V8)

**`ai_conversations`:**

| Column | Type | Description |
|---|---|---|
| `id` | `UUID` PK | Conversation identifier |
| `student_id` | `UUID FK → users(id)` | Owning student |
| `lesson_id` | `UUID FK → lessons(id)` | Optional linked live lesson (nullable) |
| `title` | `VARCHAR(255)` | Display name shown in conversation list |
| `created_at` | `TIMESTAMPTZ` | Auto-set |
| `updated_at` | `TIMESTAMPTZ` | Auto-set |

**`ai_messages`:**

| Column | Type | Description |
|---|---|---|
| `id` | `UUID` PK | Message identifier |
| `conversation_id` | `UUID FK → ai_conversations(id)` | Parent conversation |
| `role` | `VARCHAR(20) CHECK IN ('USER','ASSISTANT','SYSTEM')` | Message origin |
| `content` | `TEXT` | Message text |
| `token_usage` | `INT` | Total tokens for this response (`usageMetadata.totalTokenCount`). NULL for USER messages. |
| `created_at` | `TIMESTAMPTZ` | Auto-set |

### 5.2 Message storage pattern — EXISTING

For every `sendMessage()` call, two rows are always written:

1. `USER` role message with the student's input, `token_usage = null`.
2. `ASSISTANT` role message with Gemini's response (or fallback if Gemini failed), `token_usage = geminiResponse.tokenUsage`.

This means `ai_messages` always has an even number of rows per conversation (alternating USER/ASSISTANT pairs).

### 5.3 Conversation context window — EXISTING

Before calling Gemini, `LearningAssistantServiceImpl.sendMessage()` fetches prior messages:

```kotlin
// EXISTING — from LearningAssistantServiceImpl.sendMessage()
val priorMessages = aiMessageRepository
    .findAllByConversationIdOrderByCreatedAtAsc(conversationId)
    .takeLast(aiProperties.maxContextMessages)   // default: 20
```

This keeps the Gemini request within token budget. `maxContextMessages = 20` means up to 10 exchange pairs. The system prompt is added separately on every call and is not stored in `ai_messages`.

Role translation from storage to Gemini API:

| Stored role | Gemini role |
|---|---|
| `USER` | `"user"` |
| `ASSISTANT` | `"model"` |
| `SYSTEM` | `"user"` (treated same as USER for context rebuilding) |

### 5.4 Conversation management endpoints — EXISTING

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/ai/conversations` | List all conversations (summaries) |
| `POST` | `/api/v1/ai/conversations` | Start a new conversation (optionally linked to a lesson) |
| `GET` | `/api/v1/ai/conversations/{id}` | Full conversation with all messages |
| `POST` | `/api/v1/ai/conversations/{id}/messages` | Send a message and get a reply |
| `DELETE` | `/api/v1/ai/conversations/{id}` | Delete a conversation and all its messages |
| `POST` | `/api/v1/ai/lessons/{lessonId}/summarize` | One-shot lesson summary (creates its own conversation) |
| `POST` | `/api/v1/ai/lessons/{lessonId}/practice-questions` | One-shot practice question generation |

All endpoints require authentication. The service verifies `conversation.student.id == jwtUserId` before returning data.

---

## 6. Rate Limiting Per Plan — EXISTING / PROPOSED

### 6.1 Current DB-based rate limiting — EXISTING

`LearningAssistantServiceImpl.checkRateLimit()` counts today's `USER` role messages in the database:

```kotlin
// EXISTING
val startOfDay = Instant.now().truncatedTo(ChronoUnit.DAYS)
val endOfDay   = startOfDay.plus(1, ChronoUnit.DAYS)
val count      = aiMessageRepository.countTodayUserMessages(studentId, startOfDay, endOfDay)

val isSubscribed = studentSubscriptionRepository.findActiveByStudentId(studentId, now()).firstOrNull() != null
val limit        = if (isSubscribed) aiProperties.subscribedDailyLimit else aiProperties.freeDailyLimit

if (count >= limit) throw BadRequestException("Daily AI message limit ($limit) reached. ...")
```

Limits from `application.yml`:

| Plan | Limit | Env variable |
|---|---|---|
| Free (no active subscription) | 20 messages/day | `AI_FREE_DAILY_LIMIT` |
| Any active subscription | 100 messages/day | `AI_SUBSCRIBED_DAILY_LIMIT` |

The day boundary is UTC midnight (`Instant.now().truncatedTo(ChronoUnit.DAYS)`).

### 6.2 Problem with DB-based approach

The `countTodayUserMessages` query runs on every message send. Under load this means a full-table scan on `ai_messages` with a date range filter per student, every request. It also does not support sub-second granularity burst limiting.

### 6.3 Proposed Redis-backed rate limiting — PROPOSED

When Redis is added (`spring-boot-starter-data-redis`), replace `checkRateLimit()` with a Redis INCR + TTL approach:

```kotlin
// PROPOSED — com.jana.ai.RateLimitService
@Service
class RateLimitService(private val redisTemplate: StringRedisTemplate) {

    fun checkAndIncrement(studentId: UUID, limit: Int) {
        val key = "ai:rl:${studentId}:${LocalDate.now(ZoneOffset.UTC)}"
        val count = redisTemplate.opsForValue().increment(key) ?: 1L
        if (count == 1L) {
            // Set TTL on first increment: expire at next UTC midnight
            val secondsUntilMidnight = secondsUntilUtcMidnight()
            redisTemplate.expire(key, Duration.ofSeconds(secondsUntilMidnight))
        }
        if (count > limit) {
            throw BadRequestException("Daily AI message limit ($limit) reached. Resets at midnight UTC.")
        }
    }

    private fun secondsUntilUtcMidnight(): Long {
        val now  = Instant.now()
        val next = LocalDate.now(ZoneOffset.UTC).plusDays(1)
            .atStartOfDay(ZoneOffset.UTC).toInstant()
        return Duration.between(now, next).seconds.coerceAtLeast(1)
    }
}
```

**Key design:**
- Key format: `ai:rl:{studentId}:{YYYY-MM-DD}`. One key per student per UTC day.
- `INCR` is atomic — no race conditions.
- TTL is set only on the first increment (count == 1) so the key expires automatically at midnight UTC.
- If Redis is unavailable, the service must fall back to the DB-based count (or fail open with a warning, depending on the product decision).

**Subscription plan scoping (after V21 teacher-scoped subscriptions):**

After V21, the subscription check must verify the student has an active subscription to any teacher (for the AI limit), not a subscription for a specific teacher. The existing global check `findActiveByStudentId(studentId, now()).firstOrNull() != null` remains correct for this purpose.

**Future: per-teacher-plan limits (PROPOSED):**

When per-teacher subscription plans support different AI message limits, the key becomes:
`ai:rl:{studentId}:{teacherId}:{YYYY-MM-DD}` and the limit is read from the active subscription's plan config.

### 6.4 Configuration

| `application.yml` key | Env variable | Default | Description |
|---|---|---|---|
| `jana.ai.free-daily-limit` | `AI_FREE_DAILY_LIMIT` | `20` | Daily message limit for unsubscribed students |
| `jana.ai.subscribed-daily-limit` | `AI_SUBSCRIBED_DAILY_LIMIT` | `100` | Daily message limit for subscribed students |
| `jana.ai.max-message-length` | — | `4000` | Max characters per student message (validated in controller) |
| `jana.ai.max-context-messages` | — | `20` | Max prior messages sent to Gemini |

---

## 7. Backend Proxy Pattern

### 7.1 Why backend proxy

The spec requirement is explicit: "Use Gemini only through the backend." The reasons:

1. **API key security:** `GEMINI_API_KEY` is never distributed to mobile apps. Mobile apps are decompilable; any embedded key would be stolen.
2. **Rate limiting:** Centralized enforcement prevents a single student from exhausting the platform's quota.
3. **Cost control:** The backend can track `token_usage` per student and enforce hard stops.
4. **Conversation persistence:** All history is stored server-side. If a student switches devices, their AI history is preserved.
5. **Context injection:** The backend injects lesson/course/teacher context that the mobile client does not need to know about.
6. **Safety layer:** The backend can apply additional input sanitization (max message length from `jana.ai.max-message-length`) before the request reaches Gemini.

### 7.2 Input validation — EXISTING / PROPOSED

| Check | Location | Status |
|---|---|---|
| Max message length (`4000` chars) | PROPOSED — add to `AiController` before service call | PROPOSED |
| Rate limit | `checkRateLimit()` in `LearningAssistantServiceImpl` | EXISTING (DB); Redis migration PROPOSED |
| Conversation ownership | `findByIdAndStudentId()` in service | EXISTING |
| Lesson booking check | `bookingRepository.existsByLessonIdAndStudentId()` | EXISTING |

Proposed input validation in `AiController`:

```kotlin
// PROPOSED
if (request.content.length > aiProperties.maxMessageLength)
    throw BadRequestException("Message exceeds maximum length of ${aiProperties.maxMessageLength} characters")
```

### 7.3 Output handling — EXISTING

`GeminiResponse.text` can be null. The service always stores a message:

```kotlin
// EXISTING — fallback when Gemini is unavailable
content = geminiResponse.text ?: "I'm temporarily unavailable. Please try again in a moment."
```

This guarantees the client always receives a response object, even when Gemini fails. The client cannot distinguish a Gemini-generated response from the fallback string; this is intentional (graceful degradation).

---

## 8. Safety and Error Handling

### 8.1 Gemini built-in safety filters

Gemini's API automatically applies safety filters to both input and output. If a safety filter blocks a request, the `candidates` array in the response will be empty or the finish reason will be `"SAFETY"`. The existing code handles this by checking for `null` text:

```kotlin
// EXISTING — text is null if candidates are empty or safety-blocked
val text = root?.get("candidates")?.firstOrNull()
    ?.get("content")?.get("parts")?.firstOrNull()
    ?.get("text")?.asText()?.trim()
```

A `null` from safety filtering is treated the same as a network failure — the fallback message is stored and returned.

### 8.2 Quota exhaustion (429) — EXISTING

When Gemini returns `429 Too Many Requests`:
- Warning is logged: `"Gemini quota exhausted (429). Quota resets every 24h."`
- `GeminiResponse(null, null)` is returned immediately — no retry.
- The fallback message is stored in `ai_messages`.
- The student's rate limit counter is **not** incremented (they did not consume a reply).

**Operational note:** The Gemini free tier has a per-minute request rate limit and a per-day token limit. Monitor `429` warnings in production logs. If they appear frequently, consider:
1. Upgrading to a paid Gemini plan.
2. Adding a request queue with back-pressure.

### 8.3 Service overload (503) — EXISTING

Up to 3 total attempts with no sleep between them (retries are immediate). After 3 failures, `GeminiResponse(null, null)` is returned and the fallback is stored.

### 8.4 Error scenarios summary

| Scenario | Client sees | Stored in DB |
|---|---|---|
| Gemini API key not configured | Fallback message | Yes (fallback as ASSISTANT) |
| 429 quota exhausted | Fallback message | Yes (fallback as ASSISTANT) |
| 503 × 3 retries | Fallback message | Yes (fallback as ASSISTANT) |
| Other HTTP error | Fallback message | Yes (fallback as ASSISTANT) |
| Student rate limit exceeded | `400 BAD_REQUEST` | No new message stored |
| Student not enrolled in teacher | `403 FORBIDDEN` | No |
| Student has no booking for linked lesson | `403 FORBIDDEN` | No |
| Message > maxMessageLength | `400 BAD_REQUEST` [PROPOSED] | No |

---

## 9. Full Sequence Diagram

```mermaid
sequenceDiagram
    participant C as Student App
    participant AC as AiController
    participant LAS as LearningAssistantService
    participant RL as RateLimitService [PROPOSED: Redis]
    participant GC as GeminiClient
    participant Gemini as Gemini API (google)
    participant DB as PostgreSQL

    C->>AC: POST /api/v1/ai/conversations/{id}/messages {content}
    AC->>AC: Validate message length <= 4000 chars [PROPOSED]
    AC->>LAS: sendMessage(conversationId, studentId, content)
    LAS->>DB: findByIdAndStudentId(conversationId, studentId)
    Note over LAS,DB: Returns ForbiddenException if student does not own conversation

    LAS->>RL: checkAndIncrement(studentId, limit)
    Note over LAS,RL: EXISTING: DB count query. PROPOSED: Redis INCR
    alt Daily limit reached
        RL-->>LAS: throw BadRequestException
        LAS-->>AC: 400 "Daily AI message limit reached"
        AC-->>C: 400 {code: BAD_REQUEST, message: "..."}
    else Within limit
        LAS->>DB: SELECT last 20 ai_messages (by created_at ASC)
        LAS->>LAS: buildSystemPrompt(studentProfile, lesson/course context)
        Note over LAS: Includes student name, language, lesson title,\nteacher name, materials list
        LAS->>GC: chatWithUsage(messages=[...priorMsgs, newUserMsg], systemPrompt)
        GC->>GC: Prepend SYSTEM: {systemPrompt} as user role turn
        GC->>Gemini: POST /v1beta/models/gemini-2.0-flash:generateContent
        Note over GC: Timeout: 30s. Connect timeout: 15s.

        alt HTTP 200
            Gemini-->>GC: {candidates: [{content: {parts: [{text: "..."}]}}], usageMetadata: {totalTokenCount: N}}
            GC-->>LAS: GeminiResponse {text: "AI reply", tokenUsage: N}
        else HTTP 429 (quota exhausted)
            Gemini-->>GC: 429 Too Many Requests
            GC->>GC: Log warning, do NOT retry
            GC-->>LAS: GeminiResponse {text: null, tokenUsage: null}
        else HTTP 503 (overloaded, up to 3 attempts)
            Gemini-->>GC: 503 Service Unavailable
            GC->>GC: Log warning, retry (up to 3 total)
            GC-->>LAS: GeminiResponse {text: null, tokenUsage: null}
        end

        LAS->>DB: INSERT ai_messages {role=USER, content=studentInput, tokenUsage=null}
        LAS->>DB: INSERT ai_messages {role=ASSISTANT, content=aiText or fallback, tokenUsage=N}
        LAS->>DB: SELECT all ai_messages for conversation (for response)
        LAS-->>AC: AiConversationDetailResponse
        AC-->>C: 200 {id, title, messages: [...]}
    end
```

---

## 10. Operational Guidance

### 10.1 Environment variables

| Variable | Purpose | Required in production |
|---|---|---|
| `GEMINI_API_KEY` | Authenticates requests to Gemini API | Yes (AI is disabled without it) |
| `GEMINI_MODEL` | Model name (default: `gemini-2.0-flash`) | No |
| `AI_FREE_DAILY_LIMIT` | Daily limit for unsubscribed students | No (default: 20) |
| `AI_SUBSCRIBED_DAILY_LIMIT` | Daily limit for subscribed students | No (default: 100) |

### 10.2 Monitoring

Track in production logs:
- `WARN "Gemini quota exhausted (429)"` — signals quota overrun; upgrade plan if frequent.
- `WARN "Gemini 503 overloaded"` — transient; acceptable occasionally.
- `WARN "Gemini API key not configured"` — AI is disabled; check env variable.
- `ERROR "Gemini HTTP …"` — unexpected status; investigate.

Track in database:
- Total `token_usage` per student per day: `SELECT SUM(token_usage) FROM ai_messages WHERE created_at BETWEEN ...`
- Students hitting the daily limit frequently: candidates for plan upsell.

### 10.3 Content Licensing

The Gemini API (Google) Terms of Service apply to all generated content. The platform must not use Gemini to generate:
- Exam answer keys that are shared without teacher review.
- Content that could be misrepresented as official educational material.

Generated content in `ai_messages` is advisory; the platform's terms of service should communicate this to users.

### 10.4 Data Privacy

- `ai_conversations` and `ai_messages` contain student-provided text. This is PII and subject to data privacy regulations.
- Do not log message content in application logs.
- Implement a data export endpoint for GDPR/right-to-access compliance (future).
- When a student is deleted (`users.status = DELETED`), `ai_conversations` and `ai_messages` should be cascade-deleted or anonymized according to the retention policy.

---

## 11. Implementation Checklist

- [ ] `GEMINI_API_KEY` environment variable is set in production. Without it, all AI requests silently return the fallback message.
- [ ] `jana.ai.max-message-length` validation added to `AiController` (PROPOSED).
- [ ] `RateLimitService` with Redis implemented when `spring-boot-starter-data-redis` is added (PROPOSED).
- [ ] DB-based `checkRateLimit()` retained as a fallback when Redis is unavailable (PROPOSED).
- [ ] `ai_conversations` table extended with optional `recorded_lesson_id FK → recorded_lessons` column via a new migration (PROPOSED, needed for LMS course context).
- [ ] `buildSystemPrompt()` updated to include teacher branding tagline when available (PROPOSED).
- [ ] `buildSystemPrompt()` updated to include recorded lesson and course context (PROPOSED).
- [ ] No message content is logged at any log level.
- [ ] Token usage is tracked (`ai_messages.token_usage`) for cost monitoring.
- [ ] After V21 (teacher-scoped subscriptions), verify that the subscription check for AI limits continues to use a global check (`findActiveByStudentId`, not teacher-scoped).
