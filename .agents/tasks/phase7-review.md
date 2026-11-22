# Gemini AI Learning Assistant (Phase 7)

This change wires a Gemini-powered learning assistant into the JANA backend. Students can start AI conversations, optionally anchored to a lesson they have a confirmed booking for, send messages with per-tier daily limits, and trigger one-shot lesson summaries and practice-question generation. The module adds two new tables (`ai_conversations`, `ai_messages`), a `GeminiClient` adapted for text-only use, a `LearningAssistantServiceImpl` handling all business rules, an `AiController` with no role restriction beyond authentication, and 18 unit tests covering all specified behaviors.

Watch for: **503 retry fires without any delay between attempts (confirmed)**; **`startConversation` holds a LAZY User proxy without `@Transactional` — works today but fragile (possible)**; `generatePracticeQuestions_success` test validates conversation title against a hardcoded mock, not the actual `save` argument (confirmed).

**Verdict**: APPROVED

---

## High-level view

The V8 migration is structurally correct. `ai_conversations` carries `updated_at` (AiConversation extends BaseEntity); `ai_messages` does not (AiMessage owns its own `@Id` and `@CreationTimestamp` only). The FK from `ai_conversations.lesson_id` uses `ON DELETE SET NULL`, preserving conversation history when a lesson is deleted.

The GeminiClient shares a single `callForResponse` path between `chat` and `chatWithUsage`, so no duplicate HTTP calls are made. Blank-key guard, 429 no-retry, 503 three-attempt loop, and 30 s per-request timeout are present. The retry loop fires all three attempts without any sleep between them; against a briefly overloaded Gemini endpoint the retries are unlikely to succeed.

The service enforces the CONFIRMED-booking gate before any lesson-linked operation and the per-tier daily limit before any Gemini call. When Gemini returns null, the USER message is still persisted and the ASSISTANT message is saved with a fallback string — conversation history is never lost.

The system prompt includes only the student's own name and preferred language, plus public lesson fields (subject, title, description, teacher display name). No payment data, student IDs, or other-student records reach Gemini.

Ownership is verified via `findByIdAndStudentId` → `orElseThrow { ForbiddenException(...) }` on every conversation-scoped operation. The controller has no `@PreAuthorize`, and `/api/v1/ai/**` falls under `.anyRequest().authenticated()` — no AI route is inadvertently public.

---

<details>
<summary>Issues (3)</summary>

1. **503 retry without delay** — All three attempts fire back-to-back with no sleep. Add an exponential or fixed delay (e.g. 1 s, 2 s) between 503 retries for meaningful backoff.

2. **`startConversation` lazy proxy fragility** — `studentRepository.findByUserId` returns a detached `StudentProfile` with a LAZY `user` proxy. The proxy is passed to `AiConversation(student = studentProfile.user)`, which Hibernate resolves by FK id without materializing. This works with `open-in-view: false` today because no property is accessed on the proxy. Any future change that accesses `studentProfile.user.fullName` or similar inside this non-transactional method will throw `LazyInitializationException` in production while all unit tests continue to pass. Add `@Transactional` to `startConversation` or use `EntityManager.getReference(User::class.java, studentId)` to make the intent explicit.

3. **`generatePracticeQuestions_success` title assertion is against a mock** — The test sets up `every { aiConversationRepository.save(any()) } returns savedConversation` where `savedConversation.title` is hardcoded. The assertion `assert(savedConversation.title.startsWith("Practice Questions:"))` verifies the mock, not the production code path. Replace with `verify { aiConversationRepository.save(match { it.title.startsWith("Practice Questions:") }) }`.

</details>

<details>
<summary>Details</summary>

## V8 migration and entity alignment

`ai_conversations.student_id` is a FK to `users(id)` — consistent with how `Booking.student` and `StudentSubscription.student` target `users` rather than `student_profiles`. The `CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM'))` constraint on `ai_messages.role` is a DB-level guard that the `MessageRole` enum alone cannot provide.

## GeminiClient retry gap

The `callForResponse` `repeat(3)` loop falls through on 503 to the next iteration immediately. No sleep, no exponential backoff. If Gemini is overloaded, the second and third requests arrive while the same condition persists. Network exceptions (`IOException`, timeout) break out of the loop immediately — they are not retried, only 503 HTTP responses are.

## `startConversation` LAZY proxy use

`startConversation` is not `@Transactional`. With `open-in-view: false`, the Hibernate session opened by `studentRepository.findByUserId` closes when that call returns. The returned `StudentProfile.user` is a LAZY proxy backed by the `student_profiles.user_id` column. Passing the proxy to `AiConversation(student = studentProfile.user)` works because Hibernate only needs the proxy's embedded id to persist the FK — it never materializes the proxy. The risk is not in the current code; it's that this pattern is invisible to future contributors, and adding any `profile.user.xxx` access in this method without a `@Transactional` annotation will produce a `LazyInitializationException` in production that no unit test will catch.

## Test coverage

All 18 required tests pass. The `countTodayUserMessages` JPQL navigation and lazy-load initialization in `getConversations`/`getConversationDetail` are not exercised by integration tests due to the pre-existing Docker/Testcontainers constraint. Those paths have no contract-level coverage.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `src/main/resources/db/migration/V8__ai_conversations.sql` | New migration: `ai_conversations` and `ai_messages` tables with indexes |
| `src/main/kotlin/com/jana/ai/AiConversation.kt` | New entity extending BaseEntity; student FK to users |
| `src/main/kotlin/com/jana/ai/AiMessage.kt` | New entity, no BaseEntity; own @Id + @CreationTimestamp only |
| `src/main/kotlin/com/jana/ai/AiRepository.kt` | Two repository interfaces; custom JPQL count for daily rate limiting |
| `src/main/kotlin/com/jana/ai/GeminiClient.kt` | Text-only Gemini client with retry, quota, timeout, testable HttpClient |
| `src/main/kotlin/com/jana/ai/AiDtos.kt` | Request/response DTOs and mapping extensions |
| `src/main/kotlin/com/jana/ai/LearningAssistantService.kt` | Service interface |
| `src/main/kotlin/com/jana/ai/LearningAssistantServiceImpl.kt` | Full service implementation with rate limiting, booking gates, system prompt |
| `src/main/kotlin/com/jana/ai/AiController.kt` | REST controller, no PreAuthorize, authentication-only |
| `src/main/kotlin/com/jana/config/JanaProperties.kt` | Added `AiProperties` configuration class |
| `src/main/resources/application.yml` | Added `jana.ai.*` block with env-var overrides |
| `src/test/kotlin/com/jana/ai/GeminiClientTest.kt` | 5 unit tests for GeminiClient |
| `src/test/kotlin/com/jana/ai/LearningAssistantServiceImplTest.kt` | 13 unit tests for service |
| `README.md` | Phase 8 row updated to ✅ Done |

Full diff: `git diff HEAD~1` in `d:\AndroidApps\JANA\jana-backend`

</details>
