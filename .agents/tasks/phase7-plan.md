# Implementation Plan — Phase 7 (AI): Gemini AI Learning Assistant

## Codebase findings that affect every step

| Finding | Impact |
|---|---|
| Package root is `com.jana`, not `com.jana.backend` | All new files go under `com.jana.ai`. |
| `@ConfigurationPropertiesScan` on `JanaApplication.kt` | A new `@ConfigurationProperties` data class placed anywhere under `com.jana` is auto-registered; no extra `@EnableConfigurationProperties` needed. |
| `BaseEntity` supplies `id: UUID?` (`@Id @GeneratedValue(UUID)`), `createdAt: Instant?` (`@CreationTimestamp`, updatable=false), `updatedAt: Instant?` (`@UpdateTimestamp`) | `AiConversation` extends `BaseEntity` (gets both timestamps). `AiMessage` does **NOT** extend `BaseEntity` because the table has no `updated_at` column; it needs its own `@Id` and `@CreationTimestamp createdAt` only. |
| `User.fullName` holds the student/teacher display name; `StudentProfile.fullName` does not exist | Use `studentProfile.user.fullName` for the student name in the AI system prompt. Use `lesson.teacher.user.fullName` for the teacher name. |
| `StudentProfile.preferredLanguage` stores the language code | Used in the system prompt ("respond in student's preferred language"). |
| `Lesson.teacher` is a `TeacherProfile`, not a `User` | To get the teacher's name: `lesson.teacher.user.fullName`. Loading `lesson.teacher.user` in a `@Transactional` service is safe because both are LAZY but within the same session. |
| `Lesson.subject` is a `Subject` with `name: String` | Use `lesson.subject.name` for subject in prompts. |
| `BookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentId, status)` already exists | Use it with `BookingStatus.CONFIRMED` to gate lesson-linked features. The student ID here is the User's UUID (matches `booking.student.id` = `User.id`). |
| `StudentSubscriptionRepository.findActiveByStudentId(studentId, now)` returns `List<StudentSubscription>` | Call `.firstOrNull()` to get the active sub; non-null means subscribed. |
| `GeminiProperties` already defined in `JanaProperties.kt` (prefix `jana.gemini`), `application.yml` already has `jana.gemini.api-key` and `jana.gemini.model` | No changes to `GeminiProperties` or existing YAML keys; only add the new `jana.ai.*` block. |
| Existing JPQL in `SubscriptionRepository` uses `s.status = 'ACTIVE'` (string literal) for `@Enumerated(STRING)` fields | The same string-literal pattern is valid for `m.role = 'USER'` in the AI message count query. |
| Controller pattern: local extension `private fun Authentication.userId() = UUID.fromString(principal as String)` defined at file scope in each controller (see `BookingController.kt`) | Replicate the same local extension in `AiController`. |
| `BadRequestException(message: String)`, `ForbiddenException(message: String)` are in `com.jana.common` | Import them directly; constructor takes a plain `String`. |
| Security: `/api/v1/ai/**` falls under `anyRequest().authenticated()` | No change to `SecurityConfig`; spec says NO `@PreAuthorize` restriction—any authenticated user can call AI endpoints. |
| Existing migrations are V1–V7 (actual file is `V7__active_subscription_unique_index.sql`) | The AI migration must be named `V8__ai_conversations.sql`. |
| Wearverse `GeminiClient` uses `HttpClient` assigned to a `private val` field | For testability, change the field to `internal var` or add a secondary constructor that accepts an `HttpClient`; the second approach is cleaner and matches the spec ("make the HttpClient injectable/overridable"). |
| README Phase 8 is "AI learning assistant (Gemini) ⏳ Pending" | The task specifies commit message "Phase 7" (internal task numbering) and says "update README Phase 7 to ✅". The README Phase 7 row is already "Zoom integration ✅ Done". The row to update is **Phase 8** ("AI learning assistant") in the README, changing it to ✅ Done. |
| Test framework: JUnit 5 + MockK (`io.mockk:mockk:1.13.12`) | No Spring context in service tests; instantiate SUT directly with `mockk()` dependencies in `@BeforeEach fun setUp()`. |

---

## Ordered implementation items

- [ ] 1. **Write Flyway migration `V8__ai_conversations.sql`**

  Create the file at `src/main/resources/db/migration/V8__ai_conversations.sql`.

  ```sql
  -- Phase 7 (AI): AI conversations and messages tables.

  CREATE TABLE ai_conversations (
      id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
      student_id  UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      lesson_id   UUID         REFERENCES lessons(id) ON DELETE SET NULL,
      title       VARCHAR(255) NOT NULL,
      created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
      updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
  );
  CREATE INDEX idx_ai_conversations_student ON ai_conversations(student_id);
  CREATE INDEX idx_ai_conversations_lesson  ON ai_conversations(lesson_id);

  CREATE TABLE ai_messages (
      id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
      conversation_id UUID        NOT NULL REFERENCES ai_conversations(id) ON DELETE CASCADE,
      role            VARCHAR(20) NOT NULL CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM')),
      content         TEXT        NOT NULL,
      token_usage     INT,
      created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
  );
  CREATE INDEX idx_ai_messages_conversation  ON ai_messages(conversation_id);
  CREATE INDEX idx_ai_messages_student_date  ON ai_messages(conversation_id, created_at);
  ```

  Key constraints:
  - `ai_messages` has **no** `updated_at` column.
  - `lesson_id` is nullable with `ON DELETE SET NULL` (not CASCADE).
  - `student_id` on `ai_conversations` is a FK to `users(id)` (not `student_profiles`), matching how `Booking.student` and `StudentSubscription.student` reference `users`.

  Files: `src/main/resources/db/migration/V8__ai_conversations.sql`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — compiles without errors.

---

- [ ] 2. **Add `AiProperties` to `JanaProperties.kt`**

  Append a new `@ConfigurationProperties` data class at the bottom of the existing `JanaProperties.kt`. Because `@ConfigurationPropertiesScan` is already on `JanaApplication`, no explicit registration is needed.

  ```kotlin
  @ConfigurationProperties(prefix = "jana.ai")
  data class AiProperties(
      val freeDailyLimit: Int = 20,
      val subscribedDailyLimit: Int = 100,
      val maxMessageLength: Int = 4000,
      val maxContextMessages: Int = 20
  )
  ```

  Files: `src/main/kotlin/com/jana/config/JanaProperties.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — compiles without errors.

---

- [ ] 3. **Update `application.yml` with AI configuration**

  Under the `jana:` block in `src/main/resources/application.yml`, after the existing `gemini:` section, add:

  ```yaml
  ai:
    free-daily-limit: ${AI_FREE_DAILY_LIMIT:20}
    subscribed-daily-limit: ${AI_SUBSCRIBED_DAILY_LIMIT:100}
    max-message-length: 4000
    max-context-messages: 20
  ```

  Confirm that the existing `jana.gemini.api-key` and `jana.gemini.model` keys are already present (they are — verified in the read). No changes to the `gemini:` block are needed.

  Files: `src/main/resources/application.yml`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — no binding errors from properties.

---

- [ ] 4. **Create `AiConversation` entity**

  File: `src/main/kotlin/com/jana/ai/AiConversation.kt`

  ```kotlin
  package com.jana.ai

  import com.jana.auth.User
  import com.jana.common.BaseEntity
  import com.jana.lesson.Lesson
  import jakarta.persistence.Column
  import jakarta.persistence.Entity
  import jakarta.persistence.FetchType
  import jakarta.persistence.JoinColumn
  import jakarta.persistence.ManyToOne
  import jakarta.persistence.Table

  @Entity
  @Table(name = "ai_conversations")
  class AiConversation(

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "student_id", nullable = false)
      var student: User,

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "lesson_id")
      var lesson: Lesson? = null,

      @Column(nullable = false, length = 255)
      var title: String

  ) : BaseEntity()
  ```

  Notes:
  - Extends `BaseEntity` → gets `id: UUID?`, `createdAt: Instant?`, `updatedAt: Instant?`.
  - `student` is a `User` (FK → `users.id`), not a `StudentProfile`. This matches how `Booking.student` and `StudentSubscription.student` are mapped.
  - `lesson` is nullable (`Lesson?`), column `lesson_id` nullable.

  Files: `src/main/kotlin/com/jana/ai/AiConversation.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 5. **Create `AiMessage` entity with `MessageRole` enum**

  File: `src/main/kotlin/com/jana/ai/AiMessage.kt`

  ```kotlin
  package com.jana.ai

  import jakarta.persistence.Column
  import jakarta.persistence.Entity
  import jakarta.persistence.EnumType
  import jakarta.persistence.Enumerated
  import jakarta.persistence.FetchType
  import jakarta.persistence.GeneratedValue
  import jakarta.persistence.GenerationType
  import jakarta.persistence.Id
  import jakarta.persistence.JoinColumn
  import jakarta.persistence.ManyToOne
  import jakarta.persistence.Table
  import org.hibernate.annotations.CreationTimestamp
  import java.time.Instant
  import java.util.UUID

  enum class MessageRole { USER, ASSISTANT, SYSTEM }

  @Entity
  @Table(name = "ai_messages")
  class AiMessage(

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "conversation_id", nullable = false)
      var conversation: AiConversation,

      @Enumerated(EnumType.STRING)
      @Column(nullable = false, length = 20)
      var role: MessageRole,

      @Column(columnDefinition = "TEXT", nullable = false)
      var content: String,

      @Column(name = "token_usage")
      var tokenUsage: Int? = null

  ) {
      @Id
      @GeneratedValue(strategy = GenerationType.UUID)
      var id: UUID? = null

      @CreationTimestamp
      @Column(name = "created_at", updatable = false, nullable = false)
      var createdAt: Instant? = null
  }
  ```

  Notes:
  - Does **NOT** extend `BaseEntity` (no `updated_at` in the table).
  - `@Id` and `@CreationTimestamp` are defined on the class body fields to match the spec.
  - Column `token_usage` is nullable (`Int?`).

  Files: `src/main/kotlin/com/jana/ai/AiMessage.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 6. **Create `AiRepository.kt` with both repository interfaces**

  File: `src/main/kotlin/com/jana/ai/AiRepository.kt`

  ```kotlin
  package com.jana.ai

  import org.springframework.data.jpa.repository.JpaRepository
  import org.springframework.data.jpa.repository.Query
  import org.springframework.data.repository.query.Param
  import java.time.Instant
  import java.util.Optional
  import java.util.UUID

  interface AiConversationRepository : JpaRepository<AiConversation, UUID> {
      fun findAllByStudentIdOrderByUpdatedAtDesc(studentId: UUID): List<AiConversation>
      fun findByIdAndStudentId(id: UUID, studentId: UUID): Optional<AiConversation>
  }

  interface AiMessageRepository : JpaRepository<AiMessage, UUID> {
      fun findAllByConversationIdOrderByCreatedAtAsc(conversationId: UUID): List<AiMessage>

      /**
       * Counts USER-role messages sent by a student today (UTC).
       * Joins through the conversation's student association.
       * Uses string literal 'USER' for the enum comparison — valid for
       * @Enumerated(STRING) fields (consistent with SubscriptionRepository pattern).
       */
      @Query("""
          SELECT COUNT(m) FROM AiMessage m
          WHERE m.conversation.student.id = :studentId
            AND m.role = 'USER'
            AND m.createdAt >= :startOfDay
            AND m.createdAt < :endOfDay
      """)
      fun countTodayUserMessages(
          @Param("studentId") studentId: UUID,
          @Param("startOfDay") startOfDay: Instant,
          @Param("endOfDay") endOfDay: Instant
      ): Long
  }
  ```

  Notes:
  - `AiConversationRepository.findAllByStudentIdOrderByUpdatedAtDesc` navigates through `AiConversation.student.id` (column `student_id` on `ai_conversations`). The JPA method naming works because `student` is the field name and `Id` resolves `student.id`.
  - `countTodayUserMessages` uses `m.conversation.student.id` to reach the user, navigating two LAZY associations. This is a read-only count so no extra fetch hints are needed.
  - The string literal `'USER'` in JPQL is valid because `MessageRole.USER` is stored as `"USER"` via `@Enumerated(STRING)`.

  Files: `src/main/kotlin/com/jana/ai/AiRepository.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 7. **Create `GeminiClient.kt` (ported from Wearverse, adapted for JANA)**

  File: `src/main/kotlin/com/jana/ai/GeminiClient.kt`

  Adapt the Wearverse `GeminiClient` as follows:
  - Change package to `com.jana.ai`.
  - Change `@Value` annotations to `${jana.gemini.api-key:}` and `${jana.gemini.model:gemini-2.0-flash}`.
  - Remove: `analyzeImage`, `generateImage`, `InlineData`, `GeminiImageRequest`, `GenerationConfig`, `callImageGen`, and the `Base64` import used only by those methods.
  - Keep: `GeminiPart(text: String? = null)` — remove the `inlineData` field entirely since image support is gone.
  - Keep: `GeminiContent(role: String, parts: List<GeminiPart>)`.
  - Keep: `GeminiRequest(contents: List<GeminiContent>)`.
  - Keep: `chat(messages: List<GeminiContent>, systemPrompt: String? = null): String?` with the same system-prompt prepend logic and the same retry/429/503 handling.
  - Add: `data class GeminiResponse(val text: String?, val tokenUsage: Int?)`.
  - Add: `chatWithUsage(messages: List<GeminiContent>, systemPrompt: String? = null): GeminiResponse` — calls the same URL, same request body, but after a 200 response also reads `root["usageMetadata"]["totalTokenCount"]?.asInt()` and returns `GeminiResponse(text, tokenUsage)`. Returns `GeminiResponse(null, null)` on failure (never throws).
  - For testability: change `private val http: HttpClient` to a constructor parameter with a default value:
    ```kotlin
    @Component
    class GeminiClient(
        @Value("\${jana.gemini.api-key:}") private val apiKey: String,
        @Value("\${jana.gemini.model:gemini-2.0-flash}") private val model: String,
        internal val http: HttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build()
    )
    ```
    This allows tests to pass a mocked `HttpClient` via the constructor without changing the Spring-managed primary constructor.

  Important implementation notes for `chatWithUsage`:
  - Reuse the same private `call(req: GeminiRequest): String?` method (or factor it into `callRaw` returning the full response body) so that `chatWithUsage` can extract both the text and the token count from the same HTTP response.
  - The cleanest approach: add a private `callForResponse(req: GeminiRequest): GeminiResponse` that parses both fields from the JSON, then have `chat()` call it and return `result.text`, and `chatWithUsage()` call it and return the full `GeminiResponse`. This avoids making two HTTP calls.
  - Parse `tokenUsage` from: `root["usageMetadata"]?.get("totalTokenCount")?.asInt()`.
  - 503 retry: on third failure return `GeminiResponse(null, null)`.
  - 429: immediately return `GeminiResponse(null, null)`.
  - Blank `apiKey`: return `GeminiResponse(null, null)`.

  Files: `src/main/kotlin/com/jana/ai/GeminiClient.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 8. **Create `AiDtos.kt`**

  File: `src/main/kotlin/com/jana/ai/AiDtos.kt`

  ```kotlin
  package com.jana.ai

  import jakarta.validation.constraints.Max
  import jakarta.validation.constraints.Min
  import jakarta.validation.constraints.NotBlank
  import jakarta.validation.constraints.Size
  import java.time.Instant
  import java.util.UUID

  // ── Request DTOs ──────────────────────────────────────────────────────────────

  data class StartConversationRequest(
      val title: String? = null,
      val lessonId: UUID? = null
  )

  data class SendMessageRequest(
      @field:NotBlank @field:Size(max = 4000)
      val content: String
  )

  data class SummarizeLessonRequest(
      val additionalContext: String? = null
  )

  data class PracticeQuestionsRequest(
      @field:Min(1) @field:Max(10)
      val count: Int = 5,
      val difficulty: String? = null
  )

  // ── Response DTOs ─────────────────────────────────────────────────────────────

  data class AiConversationSummaryResponse(
      val id: UUID,
      val title: String,
      val lessonId: UUID?,
      val lessonTitle: String?,
      val createdAt: Instant?,
      val updatedAt: Instant?,
      val messageCount: Int
  )

  data class AiMessageResponse(
      val id: UUID?,
      val role: MessageRole,
      val content: String,
      val tokenUsage: Int?,
      val createdAt: Instant?
  )

  data class AiConversationDetailResponse(
      val id: UUID,
      val title: String,
      val lessonId: UUID?,
      val lessonTitle: String?,
      val messages: List<AiMessageResponse>
  )

  // ── Mapping extensions ────────────────────────────────────────────────────────

  fun AiConversation.toSummary(messageCount: Int) = AiConversationSummaryResponse(
      id           = id!!,
      title        = title,
      lessonId     = lesson?.id,
      lessonTitle  = lesson?.title,
      createdAt    = createdAt,
      updatedAt    = updatedAt,
      messageCount = messageCount
  )

  fun AiMessage.toResponse() = AiMessageResponse(
      id         = id,
      role       = role,
      content    = content,
      tokenUsage = tokenUsage,
      createdAt  = createdAt
  )
  ```

  Notes:
  - `AiConversation.lesson` may be LAZY; calling `.lesson?.id` and `.lesson?.title` is safe inside a `@Transactional` service. In `toSummary` calls that happen inside a transaction the lazy proxy will initialize correctly.
  - `AiConversationSummaryResponse.lessonTitle` nullable because `lesson` is nullable.

  Files: `src/main/kotlin/com/jana/ai/AiDtos.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 9. **Create `LearningAssistantService` interface**

  File: `src/main/kotlin/com/jana/ai/LearningAssistantService.kt`

  ```kotlin
  package com.jana.ai

  import java.util.UUID

  interface LearningAssistantService {
      fun startConversation(studentId: UUID, request: StartConversationRequest): AiConversationSummaryResponse
      fun sendMessage(conversationId: UUID, studentId: UUID, request: SendMessageRequest): AiConversationDetailResponse
      fun summarizeLesson(lessonId: UUID, studentId: UUID, request: SummarizeLessonRequest): AiMessageResponse
      fun generatePracticeQuestions(lessonId: UUID, studentId: UUID, request: PracticeQuestionsRequest): AiMessageResponse
      fun getConversations(studentId: UUID): List<AiConversationSummaryResponse>
      fun getConversationDetail(conversationId: UUID, studentId: UUID): AiConversationDetailResponse
      fun deleteConversation(conversationId: UUID, studentId: UUID)
  }
  ```

  Files: `src/main/kotlin/com/jana/ai/LearningAssistantService.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 10. **Create `LearningAssistantServiceImpl`**

  File: `src/main/kotlin/com/jana/ai/LearningAssistantServiceImpl.kt`

  Annotate with `@Service`. Constructor-inject (in this order, to match the test setUp):
  `AiConversationRepository`, `AiMessageRepository`, `LessonRepository`, `BookingRepository`,
  `StudentRepository` (interface: `StudentRepository` from `com.jana.student`),
  `StudentSubscriptionRepository`, `GeminiClient`, `AiProperties`.

  ### System prompt helper (private method `buildSystemPrompt`)

  ```
  You are JANA AI, a personalized learning assistant on the JANA live learning platform.

  Student Information:
  - Name: <user.fullName ?: "Student">
  - Preferred Language: <profile.preferredLanguage>

  [If lesson is linked:]
  Lesson Context:
  - Subject: <lesson.subject.name>
  - Title: <lesson.title>
  - Description: <lesson.description ?: "">
  - Teacher: <lesson.teacher.user.fullName ?: "">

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

  ### Rate limit helper (private method `checkRateLimit`)

  Parameters: `studentId: UUID`. Steps:
  1. Get start and end of today in UTC: `startOfDay = Instant.now().truncatedTo(ChronoUnit.DAYS)`, `endOfDay = startOfDay.plus(1, ChronoUnit.DAYS)`.
  2. Count today's USER messages: `aiMessageRepository.countTodayUserMessages(studentId, startOfDay, endOfDay)`.
  3. Determine limit: if `studentSubscriptionRepository.findActiveByStudentId(studentId, Instant.now()).firstOrNull() != null` → `aiProperties.subscribedDailyLimit`, else `aiProperties.freeDailyLimit`.
  4. If count >= limit: throw `BadRequestException("Daily AI message limit ($limit) reached. ${if subscribed "Limit resets at midnight UTC." else "Subscribe to a plan for a higher limit."}")`.

  ### `startConversation(studentId, request)` — no `@Transactional`

  1. If `request.lessonId != null`:
     - Load `lesson = lessonRepository.findById(request.lessonId).orElseThrow { NotFoundException("Lesson not found") }`.
     - Check `bookingRepository.existsByLessonIdAndStudentIdAndStatus(request.lessonId, studentId, BookingStatus.CONFIRMED)` → if false, throw `ForbiddenException("You must have a confirmed booking for this lesson to link it to a conversation")`.
     - Default title: `"Lesson: ${lesson.title}"`.
  2. If `request.lessonId == null`: lesson = null, default title = `"New Conversation"`.
  3. Title = `request.title?.takeIf { it.isNotBlank() } ?: defaultTitle`.
  4. Save `AiConversation(student = userRef, lesson = lesson, title = title)` where `userRef` is a `User` proxy retrieved via `studentSubscriptionRepository` or simply via `studentRepository.findByUserId(studentId).get().user` (use `findByUserId` which returns an Optional; call `.orElseThrow { NotFoundException("Student profile not found") }.user` to get the User).

     **Gotcha**: `AiConversation.student` is typed as `User`. To set it without loading the full entity, use `EntityManager.getReference` or simply call `studentRepository.findByUserId(studentId).orElseThrow { NotFoundException("Student not found") }.user` which returns the `User` from the already-fetched `StudentProfile`. This is the simplest correct approach.

  5. Return `conversation.toSummary(0)`.

  ### `sendMessage(conversationId, studentId, request)` — `@Transactional`

  1. Load conversation: `aiConversationRepository.findByIdAndStudentId(conversationId, studentId).orElseThrow { ForbiddenException("Conversation not found or not accessible") }`.
  2. Call `checkRateLimit(studentId)`.
  3. Load up to `aiProperties.maxContextMessages` previous messages (most recent first → reverse for context): `aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId)`. Take the last `maxContextMessages` entries (use `.takeLast(maxContextMessages)`).
  4. Build `List<GeminiContent>`:
     - Map each prior message: `MessageRole.USER` → Gemini role `"user"`; `MessageRole.ASSISTANT` → `"model"`; `MessageRole.SYSTEM` → `"user"`.
     - Append the new user message as `GeminiContent("user", listOf(GeminiPart(request.content)))`.
  5. Load `studentProfile = studentRepository.findByUserId(studentId).orElseThrow { ... }`.
  6. Build system prompt via `buildSystemPrompt(studentProfile, conversation.lesson)`.
  7. Call `geminiClient.chatWithUsage(geminiContents, systemPrompt)` → `GeminiResponse(text, tokenUsage)`.
  8. Save USER `AiMessage(conversation = conversation, role = MessageRole.USER, content = request.content, tokenUsage = null)`.
  9. Save ASSISTANT `AiMessage(conversation = conversation, role = MessageRole.ASSISTANT, content = text ?: "I'm temporarily unavailable. Please try again in a moment.", tokenUsage = geminiResponse.tokenUsage)`.
  10. Touch `conversation.updatedAt`: because `AiConversation` extends `BaseEntity` with `@UpdateTimestamp`, any `save()` will trigger the update. Call `aiConversationRepository.save(conversation)` after saving both messages.
  11. Load all messages for this conversation and return `AiConversationDetailResponse(id, title, lessonId, lessonTitle, messages)`.

  ### `summarizeLesson(lessonId, studentId, request)` — `@Transactional`

  1. Load `lesson = lessonRepository.findById(lessonId).orElseThrow { NotFoundException(...) }`.
  2. Check `bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentId, BookingStatus.CONFIRMED)` → if false, throw `ForbiddenException("You must have a confirmed booking for this lesson")`.
  3. Call `checkRateLimit(studentId)`.
  4. Build one-shot prompt:
     ```
     Please provide a comprehensive summary of this lesson:
     Title: <lesson.title>
     Subject: <lesson.subject.name>
     Description: <lesson.description ?: "">
     <if request.additionalContext != null: "\nAdditional Context: <request.additionalContext>">

     Format the summary with key topics, main points, and important concepts.
     ```
  5. Load `studentProfile`, build system prompt via `buildSystemPrompt(studentProfile, lesson)`.
  6. Call `geminiClient.chatWithUsage(listOf(GeminiContent("user", listOf(GeminiPart(prompt)))), systemPrompt)`.
  7. Create new conversation: `AiConversation(student = studentProfile.user, lesson = lesson, title = "Summary: ${lesson.title}")`, save.
  8. Save USER `AiMessage(conversation, MessageRole.USER, content = prompt, tokenUsage = null)`.
  9. Save ASSISTANT `AiMessage(conversation, MessageRole.ASSISTANT, content = text ?: "...", tokenUsage = tokenUsage)`.
  10. Return `assistantMessage.toResponse()`.

  ### `generatePracticeQuestions(lessonId, studentId, request)` — `@Transactional`

  Same booking + rate-limit checks as `summarizeLesson`.

  Build prompt:
  ```
  Generate ${request.count} practice questions for this lesson:
  Title: <lesson.title>
  Subject: <lesson.subject.name>
  Description: <lesson.description ?: "">
  Difficulty: <request.difficulty ?: "mixed">

  Format each question as:
  Q{n}: [question]
  Answer: [answer]
  Explanation: [brief explanation]
  ```

  New conversation title: `"Practice Questions: ${lesson.title}"`.

  Same save+return pattern as `summarizeLesson`.

  ### `getConversations(studentId)` — no annotation needed (read-only, no write)

  1. Load all: `aiConversationRepository.findAllByStudentIdOrderByUpdatedAtDesc(studentId)`.
  2. For each conversation, count messages: `aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(c.id!!)` .size — or use a `@Query COUNT` for efficiency. For simplicity (following existing patterns in the codebase), load the list and use `.size`. The spec says `messageCount: Int`, so `.toSummary(messages.size)`.
  3. Return list of `AiConversationSummaryResponse`.

  **Note**: The `toSummary(messageCount)` extension accesses `conversation.lesson?.id` and `conversation.lesson?.title`. The lesson association is LAZY. This call happens inside `getConversations` which is called from the controller. Add `@Transactional(readOnly = true)` to `getConversations` to keep the session open for lazy loading.

  ### `getConversationDetail(conversationId, studentId)` — `@Transactional(readOnly = true)`

  1. Load: `aiConversationRepository.findByIdAndStudentId(conversationId, studentId).orElseThrow { ForbiddenException(...) }`.
  2. Load messages: `aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId)`.
  3. Return `AiConversationDetailResponse(id = c.id!!, title = c.title, lessonId = c.lesson?.id, lessonTitle = c.lesson?.title, messages = messages.map { it.toResponse() })`.

  ### `deleteConversation(conversationId, studentId)` — `@Transactional`

  1. Load: `aiConversationRepository.findByIdAndStudentId(conversationId, studentId).orElseThrow { ForbiddenException(...) }`.
  2. `aiConversationRepository.delete(conversation)` — cascades to `ai_messages` via `ON DELETE CASCADE`.

  Files: `src/main/kotlin/com/jana/ai/LearningAssistantServiceImpl.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 11. **Create `AiController`**

  File: `src/main/kotlin/com/jana/ai/AiController.kt`

  ```kotlin
  package com.jana.ai

  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import jakarta.validation.Valid
  import org.springframework.http.HttpStatus
  import org.springframework.http.ResponseEntity
  import org.springframework.security.core.Authentication
  import org.springframework.web.bind.annotation.*
  import java.util.UUID

  private fun Authentication.userId() = UUID.fromString(principal as String)

  @RestController
  @RequestMapping("/api/v1/ai")
  @Tag(name = "AI Assistant")
  class AiController(private val learningAssistantService: LearningAssistantService) {

      @Operation(summary = "Get all AI conversations for the authenticated user")
      @GetMapping("/conversations")
      fun getConversations(auth: Authentication) =
          ResponseEntity.ok(learningAssistantService.getConversations(auth.userId()))

      @Operation(summary = "Start a new AI conversation")
      @PostMapping("/conversations")
      fun startConversation(
          auth: Authentication,
          @RequestBody request: StartConversationRequest = StartConversationRequest()
      ): ResponseEntity<AiConversationSummaryResponse> =
          ResponseEntity.status(HttpStatus.CREATED)
              .body(learningAssistantService.startConversation(auth.userId(), request))

      @Operation(summary = "Get AI conversation details with messages")
      @GetMapping("/conversations/{id}")
      fun getConversation(
          @PathVariable id: UUID,
          auth: Authentication
      ) = ResponseEntity.ok(learningAssistantService.getConversationDetail(id, auth.userId()))

      @Operation(summary = "Send a message in an AI conversation")
      @PostMapping("/conversations/{id}/messages")
      fun sendMessage(
          @PathVariable id: UUID,
          auth: Authentication,
          @Valid @RequestBody request: SendMessageRequest
      ) = ResponseEntity.ok(learningAssistantService.sendMessage(id, auth.userId(), request))

      @Operation(summary = "Delete an AI conversation")
      @DeleteMapping("/conversations/{id}")
      fun deleteConversation(
          @PathVariable id: UUID,
          auth: Authentication
      ): ResponseEntity<Void> {
          learningAssistantService.deleteConversation(id, auth.userId())
          return ResponseEntity.noContent().build()
      }

      @Operation(summary = "Generate a lesson summary via AI")
      @PostMapping("/lessons/{lessonId}/summarize")
      fun summarizeLesson(
          @PathVariable lessonId: UUID,
          auth: Authentication,
          @RequestBody(required = false) request: SummarizeLessonRequest?
      ) = ResponseEntity.ok(
          learningAssistantService.summarizeLesson(lessonId, auth.userId(), request ?: SummarizeLessonRequest())
      )

      @Operation(summary = "Generate practice questions for a lesson via AI")
      @PostMapping("/lessons/{lessonId}/practice-questions")
      fun generatePracticeQuestions(
          @PathVariable lessonId: UUID,
          auth: Authentication,
          @Valid @RequestBody(required = false) request: PracticeQuestionsRequest?
      ) = ResponseEntity.ok(
          learningAssistantService.generatePracticeQuestions(lessonId, auth.userId(), request ?: PracticeQuestionsRequest())
      )
  }
  ```

  Notes:
  - `private fun Authentication.userId()` is a local file-scope extension (same pattern as `BookingController`).
  - `startConversation` body is optional (defaults to `StartConversationRequest()`).
  - `summarizeLesson` and `generatePracticeQuestions` use `@RequestBody(required = false)` to allow omitting the body entirely; null is replaced with the default data class instance.
  - `@Valid` on `generatePracticeQuestions` validates `count` min/max when a body is provided.
  - No `@PreAuthorize` annotation — any authenticated user can use AI.

  Files: `src/main/kotlin/com/jana/ai/AiController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 12. **Confirm `SecurityConfig.kt` requires no changes**

  The rule `.anyRequest().authenticated()` already covers `/api/v1/ai/**` without any explicit permit. Verify by reading the file (already done) and confirming the path is not in the `permitAll` block.

  Files: none (read-only check).

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — no changes, still compiles.

---

- [ ] 13. **Write `LearningAssistantServiceImplTest.kt`**

  File: `src/test/kotlin/com/jana/ai/LearningAssistantServiceImplTest.kt`

  Test setup pattern (follow `ZoomMeetingServiceImplTest` exactly):
  - Private `lateinit var` fields for all 8 dependencies, all initialized with `mockk()` in `@BeforeEach fun setUp()`.
  - Private shared IDs: `studentId`, `conversationId`, `lessonId`, `anotherStudentId` as `UUID.randomUUID()`.
  - Construct `service = LearningAssistantServiceImpl(aiConversationRepository, aiMessageRepository, lessonRepository, bookingRepository, studentRepository, studentSubscriptionRepository, geminiClient, aiProperties)`.

  Helper builders (private fun):
  - `buildUser(id: UUID = studentId): User` — mockk with `every { user.id } returns id` and `every { user.fullName } returns "Test Student"`.
  - `buildStudentProfile(userId: UUID = studentId): StudentProfile` — mockk with `preferredLanguage = "en"`, `user = buildUser(userId)`.
  - `buildLesson(id: UUID = lessonId): Lesson` — mockk with `id`, `title = "Algebra 101"`, `description = "Learn algebra"`, `subject.name = "Math"`, `teacher.user.fullName = "Teacher Name"`.
  - `buildConversation(id: UUID = conversationId, studentUserId: UUID = studentId): AiConversation` — mockk or real instance with `id`, `student.id = studentUserId`, `lesson = null`, `title = "Test"`, `createdAt`, `updatedAt`.
  - `buildAiProperties()` — `AiProperties(freeDailyLimit = 5, subscribedDailyLimit = 20, maxMessageLength = 4000, maxContextMessages = 10)`.

  ### 13 required test cases:

  **1. `startConversation_withoutLesson_success`**
  - Mock: `studentRepository.findByUserId(studentId)` returns profile mock; `aiConversationRepository.save(any())` returns a conversation with `id` set.
  - Assert: returned `AiConversationSummaryResponse` has `messageCount = 0`, `lessonId = null`.

  **2. `startConversation_withLesson_requiresBooking_throwsForbidden`**
  - Mock: `lessonRepository.findById(lessonId)` returns lesson mock; `bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentId, BookingStatus.CONFIRMED)` returns `false`.
  - Assert: `assertThrows<ForbiddenException>`.

  **3. `startConversation_withLesson_hasBooking_success`**
  - Mock: lesson exists, booking check returns `true`; `studentRepository.findByUserId` returns profile; `save` returns conversation with lesson set.
  - Assert: `lessonId` in response equals `lessonId`.

  **4. `sendMessage_success_persists_userAndAssistantMessages`**
  - Mock: conversation found by `findByIdAndStudentId`; rate limit: `countTodayUserMessages` returns 0, `findActiveByStudentId` returns empty list (free tier, limit 5); `studentRepository.findByUserId` returns profile; `geminiClient.chatWithUsage(any(), any())` returns `GeminiResponse("Answer text", 42)`; two `aiMessageRepository.save(any())` calls; `aiConversationRepository.save(any())`; `findAllByConversationIdOrderByCreatedAtAsc` returns list of 2 saved messages.
  - Assert: `verify { aiMessageRepository.save(match { it.role == MessageRole.USER }) }`, `verify { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT && it.content == "Answer text" }) }`.

  **5. `sendMessage_geminiReturnsNull_persistsFallbackMessage`**
  - Mock: same as above but `chatWithUsage` returns `GeminiResponse(null, null)`.
  - Assert: `verify { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT && it.content.contains("unavailable") }) }`.

  **6. `sendMessage_rateLimitExceeded_throwsBadRequest`**
  - Mock: conversation found; `countTodayUserMessages` returns 5 (== freeDailyLimit = 5); `findActiveByStudentId` returns empty list.
  - Assert: `assertThrows<BadRequestException> { ... }` and message contains "Daily AI message limit".

  **7. `sendMessage_wrongConversationOwner_throwsForbidden`**
  - Mock: `aiConversationRepository.findByIdAndStudentId(conversationId, studentId)` returns `Optional.empty()`.
  - Assert: `assertThrows<ForbiddenException>`.

  **8. `sendMessage_subscribedUser_hasHigherLimit`**
  - Mock: `countTodayUserMessages` returns 10 (> freeDailyLimit=5 but < subscribedDailyLimit=20); `findActiveByStudentId` returns a non-empty list (one `mockk<StudentSubscription>()`); conversation found; full send-message mock chain succeeds.
  - Assert: service completes without throwing; `verify { geminiClient.chatWithUsage(any(), any()) }` was called.

  **9. `summarizeLesson_noBooking_throwsForbidden`**
  - Mock: lesson exists; `existsByLessonIdAndStudentIdAndStatus(lessonId, studentId, BookingStatus.CONFIRMED)` returns `false`.
  - Assert: `assertThrows<ForbiddenException>`.

  **10. `summarizeLesson_withBooking_returnsAssistantMessage`**
  - Mock: lesson exists; booking check returns `true`; rate limit OK (0 messages today, free tier); `studentRepository.findByUserId` returns profile; `geminiClient.chatWithUsage` returns `GeminiResponse("Summary...", 50)`; both messages saved; `aiConversationRepository.save` returns conversation.
  - Assert: returned `AiMessageResponse.role == MessageRole.ASSISTANT`, `content == "Summary..."`.

  **11. `generatePracticeQuestions_success`**
  - Mock: same booking + rate-limit chain; `chatWithUsage` returns `GeminiResponse("Q1: ...", 60)`.
  - Assert: `role == MessageRole.ASSISTANT`, conversation title starts with "Practice Questions:".

  **12. `deleteConversation_wrongOwner_throwsForbidden`**
  - Mock: `findByIdAndStudentId(conversationId, studentId)` returns `Optional.empty()`.
  - Assert: `assertThrows<ForbiddenException>`.

  **13. `deleteConversation_success`**
  - Mock: conversation found; `aiConversationRepository.delete(any())` runs.
  - Assert: `verify { aiConversationRepository.delete(conversation) }`.

  Files: `src/test/kotlin/com/jana/ai/LearningAssistantServiceImplTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.ai.LearningAssistantServiceImplTest" --no-daemon` — all 13 tests pass.

---

- [ ] 14. **Write `GeminiClientTest.kt`**

  File: `src/test/kotlin/com/jana/ai/GeminiClientTest.kt`

  Test setup:
  - `private lateinit var mockHttp: HttpClient` — `mockk()`.
  - `private lateinit var client: GeminiClient`.
  - `@BeforeEach fun setUp()`: `mockHttp = mockk(); client = GeminiClient(apiKey = "test-key", model = "gemini-2.0-flash", http = mockHttp)`.
  - Helper: `private fun makeHttpResponse(statusCode: Int, body: String): HttpResponse<String>` — creates a `mockk<HttpResponse<String>>()` with `every { statusCode() } returns statusCode` and `every { body() } returns body`.

  ### 5 required test cases:

  **1. `chat_success_returnsText`**
  - `every { mockHttp.send(any(), any<HttpResponse.BodyHandler<String>>()) } returns makeHttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":"Hello"}]}}]}""")`.
  - `val result = client.chat(listOf(GeminiContent("user", listOf(GeminiPart("Hi")))))`.
  - Assert: `result == "Hello"`.

  **2. `chat_quota429_returnsNull`**
  - Response status 429, body `""`.
  - Assert: `client.chat(...) == null`; `verify(exactly = 1) { mockHttp.send(any(), any<HttpResponse.BodyHandler<String>>()) }` (no retry on 429).

  **3. `chat_serviceUnavailable503_retriesAndSucceeds`**
  - First two calls return 503, third returns 200 with valid body `{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}`.
  - Use `every { mockHttp.send(any(), any<HttpResponse.BodyHandler<String>>()) } returnsMany listOf(make503(), make503(), makeOk())`.
  - Assert: `result == "OK"` and `verify(exactly = 3) { mockHttp.send(any(), any<HttpResponse.BodyHandler<String>>()) }`.

  **4. `chatWithUsage_extractsTokenCount`**
  - Response 200, body includes `"usageMetadata":{"totalTokenCount":123}`.
  - Full body example: `{"candidates":[{"content":{"parts":[{"text":"Reply"}]}}],"usageMetadata":{"totalTokenCount":123}}`.
  - Assert: `result.text == "Reply"` and `result.tokenUsage == 123`.

  **5. `chat_blankApiKey_returnsNull`**
  - `client = GeminiClient(apiKey = "", model = "gemini-2.0-flash", http = mockHttp)`.
  - Assert: `client.chat(...) == null`; `verify(exactly = 0) { mockHttp.send(any(), any()) }` (no HTTP call made).

  Files: `src/test/kotlin/com/jana/ai/GeminiClientTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.ai.GeminiClientTest" --no-daemon` — all 5 tests pass.

---

- [ ] 15. **Update README.md Phase status table**

  In `README.md`, find the phase status table and change the Phase 8 row from:

  ```markdown
  | Phase 8 | AI learning assistant (Gemini) | ⏳ Pending |
  ```

  to:

  ```markdown
  | Phase 8 | AI learning assistant (Gemini) | ✅ Done |
  ```

  Note: The task spec says "update README Phase 7 to ✅" but the README's Phase 7 is already "✅ Done" (Zoom integration). The AI assistant row is **Phase 8** in the README. Update the Phase 8 row.

  Files: `README.md`

  Verify: visual inspection only.

---

- [ ] 16. **Full compile + test verification**

  Run the two verification commands specified in the spec:

  ```
  cd d:\AndroidApps\JANA\jana-backend
  .\gradlew.bat compileKotlin --no-daemon
  .\gradlew.bat test --no-daemon
  ```

  Expected outcome:
  - `compileKotlin`: BUILD SUCCESSFUL, 0 errors.
  - `test`: approximately 94 unit tests pass. `AuthIntegrationTest` will fail pre-existing (Docker unavailable) — this is expected and not a regression.

  After passing, commit:

  ```
  git add src/main/kotlin/com/jana/ai/ \
          src/test/kotlin/com/jana/ai/ \
          src/main/resources/db/migration/V8__ai_conversations.sql \
          src/main/kotlin/com/jana/config/JanaProperties.kt \
          src/main/resources/application.yml \
          README.md
  git commit -m "feat: implement Phase 7 — Gemini AI learning assistant, conversations, rate limiting"
  ```

  Files: none (verification only).

  Verify: BUILD SUCCESSFUL on both Gradle tasks.

---

## Cross-cutting gotchas for the implementer

| Gotcha | Correct approach |
|---|---|
| `AiConversation.student` is typed as `User` | Obtain the `User` via `studentRepository.findByUserId(studentId).orElseThrow { ... }.user`, not by constructing a `User` or calling `userRepository` (which isn't injected). |
| Lazy loading of `lesson.teacher.user` in system prompt | Call `buildSystemPrompt` inside `@Transactional` methods only; it's already called inside `sendMessage`, `summarizeLesson`, `generatePracticeQuestions` which are all `@Transactional`. |
| `getConversations` calls `toSummary` which accesses `lesson?.title` | Mark `getConversations` with `@Transactional(readOnly = true)` to keep the Hibernate session open. |
| `countTodayUserMessages` JPQL navigates `m.conversation.student.id` | This is a 2-hop navigation in JPQL; Hibernate generates a JOIN. It is valid JPQL even though it crosses two LAZY associations — the JPQL engine uses SQL JOINs, not Java proxy initialization. |
| `AiMessage.id` is nullable (`UUID?`) until persisted | Access `id` only after `save()` returns the managed entity. |
| `AiConversation` `@UpdateTimestamp` auto-updates | Calling `aiConversationRepository.save(conversation)` after sending a message is enough to update `updatedAt`; no manual field mutation needed. |
| `GeminiClient.chat()` vs `chatWithUsage()` sharing HTTP logic | Implement one private `callForResponse(req): GeminiResponse` that returns `GeminiResponse(text, tokenUsage)`. Have `chat()` return `callForResponse(req).text` and `chatWithUsage()` return `callForResponse(req)`. This avoids duplicating the retry/429/503 logic. |
| `GeminiPart` only has `text` field (no `inlineData`) | Remove `inlineData` entirely from `GeminiPart` data class in JANA's version. `@JsonInclude(NON_NULL)` on the mapper still applies — a `null` text field would be omitted, but always pass a non-null text. |
| Spring Boot test: `AuthIntegrationTest` needs Docker/Testcontainers | Pre-existing failure; do not investigate or fix. |
