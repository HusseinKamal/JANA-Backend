# Implementation Plan — Phase 7: Zoom Integration

> **Phase numbering note:** The workflow task prompt calls this "Phase 5," but the
> repository README numbers it as **Phase 7** (Phase 5 = Lessons & bookings, already done).
> Every code reference, commit message, and README update in this plan uses **Phase 7**
> to stay consistent with the existing repository.

---

## Codebase Findings & Mismatch Resolution

The following mismatches were found between the spec and the codebase during exploration:

| # | Spec says | Reality | Resolution |
|---|-----------|---------|------------|
| 1 | Add `ZoomProperties` | **Already exists** in `JanaProperties.kt` with all 6 fields | No action needed |
| 2 | `ZOOM_*` env vars in `.env.example` | **Already present** | No action needed |
| 3 | `jana.zoom.*` YAML block | **Already present** in `application.yml` | No action needed |
| 4 | Add `ServiceUnavailableException` (503) | **Missing** from `Exceptions.kt` | Add to `Exceptions.kt` |
| 5 | `jana.encryption-key` property | **Missing** from `JanaProperties.kt` and `application.yml` | Add `EncryptionProperties` class + YAML entry |
| 6 | `JANA_ENCRYPTION_KEY` in `.env.example` | **Missing** | Add line to `.env.example` |
| 7 | `BookingRepository.existsByLessonIdAndStudentIdAndStatus` | **Missing** (only `...StatusNot` exists) | Add derived query to `BookingRepository` |
| 8 | `LessonResponse.zoomInfo`, `LessonZoomInfo`, updated `toResponse(zoomMeeting?)` | **Missing** from `LessonDtos.kt` | Modify `LessonDtos.kt` |
| 9 | `LessonService` creates/deletes meetings, includes ZoomMeeting in all responses | **No Zoom calls** currently | Modify `LessonService.kt` |
| 10 | `LessonController` Zoom sub-endpoints | **Missing** `/zoom/join`, `/zoom/start`, `/zoom/signature` | Modify `LessonController.kt` |
| 11 | `SecurityConfig` `permitAll` webhook | **Missing** | Add one line to `SecurityConfig.kt` |
| 12 | README Phase 7 ✅ Done | Shows ⏳ Pending | Update `README.md` |
| 13 | `@ConditionalOnProperty` on `jana.zoom.account-id` | YAML sets the property to `""` by default via `${ZOOM_ACCOUNT_ID:}`, so `@ConditionalOnProperty` always matches even when Zoom is unconfigured | Use `@ConditionalOnExpression("'\${jana.zoom.account-id:}' != ''")` for the real bean instead |
| 14 | No-op uses `@ConditionalOnMissingBean` | Fine — no conflict with the expression condition | Implement as specified |
| 15 | Zoom Meeting ↔ Lesson package dependency | `zoom.ZoomMeeting` imports `lesson.Lesson`; `lesson.LessonDtos` imports `zoom.ZoomMeeting` | Cross-package coupling is acceptable in a monolith; both directions compile cleanly in Kotlin/JVM |

---

## Ordered Implementation Steps

---

- [ ] **1. Add `ServiceUnavailableException` to `Exceptions.kt`**

  Add a new concrete subclass of `ApiException` mapping HTTP 503. This is the only exception
  class the spec requires that is not yet present. Place it at the bottom of the existing file,
  following the same pattern as `NotFoundException` etc.

  ```
  class ServiceUnavailableException(message: String = "Service temporarily unavailable") :
      ApiException(HttpStatus.SERVICE_UNAVAILABLE, message, "SERVICE_UNAVAILABLE")
  ```

  Files: `src/main/kotlin/com/jana/common/Exceptions.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **2. Add `EncryptionProperties`, update `application.yml` and `.env.example`**

  2a. Add a new `@ConfigurationProperties(prefix = "jana")` data class with a single field
  `encryptionKey: String = ""` to `JanaProperties.kt`. Spring's relaxed binding maps
  `jana.encryption-key` → `encryptionKey`. The `@ConfigurationPropertiesScan` on
  `JanaApplication` picks it up automatically.

  2b. Add `encryption-key: ${JANA_ENCRYPTION_KEY:}` under the `jana:` block in
  `application.yml` (after the existing `mail:` block is fine).

  2c. Add `JANA_ENCRYPTION_KEY=` to `.env.example` under the Zoom block, with a
  comment: `# Generate with: openssl rand -base64 32`.

  Files:
  - `src/main/kotlin/com/jana/config/JanaProperties.kt`
  - `src/main/resources/application.yml`
  - `.env.example`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **3. Add `existsByLessonIdAndStudentIdAndStatus` to `BookingRepository`**

  `ZoomMeetingServiceImpl` needs to verify a student has a **CONFIRMED** booking (not just
  "non-cancelled"). The existing method `existsByLessonIdAndStudentIdAndStatusNot` doesn't
  cover this precisely.

  Add one derived query method to the existing interface:
  ```kotlin
  fun existsByLessonIdAndStudentIdAndStatus(
      lessonId: UUID,
      studentId: UUID,
      status: BookingStatus
  ): Boolean
  ```

  `student_id` in the `bookings` table references `users.id`. The JWT `userId` is the user's
  UUID, which matches `booking.student.id` directly — no StudentProfile lookup required.

  Files: `src/main/kotlin/com/jana/booking/BookingRepository.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **4. Create Flyway migration `V5__zoom_meetings.sql`**

  Create a `zoom_meetings` table with:
  - `id UUID PRIMARY KEY DEFAULT gen_random_uuid()`
  - `lesson_id UUID NOT NULL UNIQUE REFERENCES lessons(id) ON DELETE CASCADE`
  - `zoom_meeting_id VARCHAR(100) NOT NULL`
  - `meeting_status VARCHAR(20) NOT NULL DEFAULT 'WAITING' CHECK (meeting_status IN ('WAITING','STARTED','ENDED','CANCELLED'))`
  - `start_url_encrypted TEXT NOT NULL` — the teacher's Zoom start URL, AES-256-GCM encrypted
  - `join_url TEXT NOT NULL`
  - `created_at TIMESTAMPTZ NOT NULL DEFAULT now()`
  - `updated_at TIMESTAMPTZ NOT NULL DEFAULT now()`

  Add indexes:
  - `CREATE INDEX idx_zoom_meetings_lesson_id ON zoom_meetings(lesson_id);`
  - `CREATE INDEX idx_zoom_meetings_zoom_meeting_id ON zoom_meetings(zoom_meeting_id);`

  Files: `src/main/resources/db/migration/V5__zoom_meetings.sql`

  Verify: Run the application or `./gradlew test` with Testcontainers — Flyway applies
  migration V5 without error.

---

- [ ] **5. Create `ZoomMeeting.kt` entity and `ZoomMeetingRepository.kt`**

  5a. `ZoomMeeting` entity in package `com.jana.zoom`:
  - Extends `BaseEntity` (gets `id`, `createdAt`, `updatedAt`)
  - `@OneToOne(fetch = FetchType.LAZY)` → `Lesson` (JoinColumn `lesson_id`)
  - Fields: `zoomMeetingId: String`, `meetingStatus: ZoomMeetingStatus = WAITING`,
    `startUrlEncrypted: String`, `joinUrl: String`
  - `ZoomMeetingStatus` enum: `WAITING`, `STARTED`, `ENDED`, `CANCELLED`

  5b. `ZoomMeetingRepository` interface extending `JpaRepository<ZoomMeeting, UUID>`:
  - `fun findByLessonId(lessonId: UUID): Optional<ZoomMeeting>`
  - `fun findByZoomMeetingId(zoomMeetingId: String): Optional<ZoomMeeting>`

  Files:
  - `src/main/kotlin/com/jana/zoom/ZoomMeeting.kt`
  - `src/main/kotlin/com/jana/zoom/ZoomMeetingRepository.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **6. Create `ZoomDtos.kt`**

  Define all DTOs in package `com.jana.zoom`:

  **API-request DTOs:**
  ```kotlin
  data class ZoomSdkSignatureRequest(val role: Int)   // 0 = attendee, 1 = host
  ```

  **API-response DTOs:**
  ```kotlin
  data class ZoomCredentialsResponse(
      val zoomMeetingId: String,
      val joinUrl: String,
      val startUrl: String?,   // non-null for teacher only; always null in student path
      val sdkSignature: String
  )
  data class ZoomSdkSignatureResponse(val signature: String)
  ```

  **Internal Zoom REST API data classes (private to the package, used by `ZoomClient`):**
  ```kotlin
  data class ZoomTokenResponse(val accessToken: String, val expiresIn: Int)
  data class ZoomCreateMeetingResponse(
      val id: Long,
      val startUrl: String,
      val joinUrl: String
  )
  ```

  **Webhook URL-validation response:**
  ```kotlin
  data class ZoomUrlValidationResponse(val plainToken: String, val encryptedToken: String)
  ```

  Use `@JsonProperty("access_token")` etc. for Jackson snake_case deserialization on
  the internal Zoom API classes. The public response DTOs use camelCase (Jackson default).

  Files: `src/main/kotlin/com/jana/zoom/ZoomDtos.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **7. Create `ZoomEncryptionService.kt`**

  AES-256-GCM encryption/decryption for the teacher start URL.

  - `@Service` in package `com.jana.zoom`
  - Inject `EncryptionProperties` via constructor (use `@EnableConfigurationProperties(EncryptionProperties::class)`)
  - Lazy-initialized `SecretKey`:
    - Compute `MessageDigest.getInstance("SHA-256").digest(encryptionKey.toByteArray(UTF_8))`
      → 32-byte array → `SecretKeySpec(bytes, "AES")`
    - If `encryptionKey` is blank at encryption time, throw
      `IllegalStateException("jana.encryption-key is not configured")`
  - `encrypt(value: String): String`:
    - Generate 12-byte random IV via `SecureRandom`
    - `Cipher.getInstance("AES/GCM/NoPadding")`, init `ENCRYPT_MODE` with `GCMParameterSpec(128, iv)`
    - Concatenate `iv + ciphertext` → Base64-encode → return
  - `decrypt(encoded: String): String`:
    - Base64-decode → split first 12 bytes as IV, rest as ciphertext
    - Init `DECRYPT_MODE`, return decrypted string

  All imports from `javax.crypto.*`, `java.security.*`, `java.util.Base64` — no extra
  dependencies needed; they are part of the JDK.

  Files: `src/main/kotlin/com/jana/zoom/ZoomEncryptionService.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **8. Create `ZoomClient.kt`**

  HTTP client for the Zoom REST API. Uses `java.net.http.HttpClient` (JDK 11+, no extra dep).

  - `@Component` in package `com.jana.zoom`
  - Inject `ZoomProperties`, Jackson `ObjectMapper`
  - `@EnableConfigurationProperties(ZoomProperties::class)` on the class
  - Internal token cache:
    ```kotlin
    private data class CachedToken(val accessToken: String, val expiresAt: Instant)
    @Volatile private var cachedToken: CachedToken? = null
    ```
  - `@Synchronized fun getAccessToken(): String`:
    - If `cachedToken` is non-null and `expiresAt` > `Instant.now() + 60s` → return cached value
    - Otherwise POST `https://zoom.us/oauth/token?grant_type=account_credentials&account_id={accountId}`
      with `Authorization: Basic Base64(clientId:clientSecret)` and `Content-Type: application/x-www-form-urlencoded`
    - Parse `ZoomTokenResponse`, cache with `expiresAt = now + expiresIn - 60s`
    - Throw `ServiceUnavailableException("Zoom OAuth failed: HTTP {status}")` on non-200
  - `fun createMeeting(topic: String, startAt: Instant, durationMinutes: Int): ZoomCreateMeetingResponse`:
    - POST `https://api.zoom.us/v2/users/me/meetings` with `Authorization: Bearer {token}`
    - Body JSON: `{"topic": ..., "type": 2, "start_time": ISO-8601 string, "duration": ...,
      "settings": {"host_video": true, "participant_video": true}}`
    - Expect HTTP 201; on other status throw `ServiceUnavailableException("Zoom createMeeting failed: HTTP {status}")`
    - Deserialize body to `ZoomCreateMeetingResponse`
  - `fun deleteMeeting(zoomMeetingId: String)`:
    - DELETE `https://api.zoom.us/v2/meetings/{zoomMeetingId}` with bearer token
    - **Non-throwing**: catch all exceptions, log at WARN level, do not rethrow

  Files: `src/main/kotlin/com/jana/zoom/ZoomClient.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **9. Create `ZoomMeetingService.kt` interface and `ZoomNoOpMeetingService.kt`**

  9a. Interface in package `com.jana.zoom`:
  ```kotlin
  interface ZoomMeetingService {
      fun createMeetingForLesson(lesson: Lesson): ZoomMeeting
      fun deleteMeetingForLesson(lessonId: UUID)
      fun getTeacherCredentials(userId: UUID, lessonId: UUID): ZoomCredentialsResponse
      fun getStudentCredentials(userId: UUID, lessonId: UUID): ZoomCredentialsResponse
      fun generateSdkSignature(lessonId: UUID, role: Int): String
      fun handleWebhook(event: String, payload: Map<String, Any>)
  }
  ```

  9b. `ZoomNoOpMeetingService`: plain class (no Spring annotations — wired by `ZoomConfig`).
  Every method throws `ServiceUnavailableException("Zoom integration is not configured")`.

  Files:
  - `src/main/kotlin/com/jana/zoom/ZoomMeetingService.kt`
  - `src/main/kotlin/com/jana/zoom/ZoomNoOpMeetingService.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **10. Create `ZoomMeetingServiceImpl.kt`**

  Real implementation in package `com.jana.zoom`. Annotate `@Service` (or leave unannotated
  and wire via `ZoomConfig` — the latter is cleaner; leave the annotation off and wire via
  `ZoomConfig` to avoid Spring registering it without its dependencies when Zoom is not
  configured).

  Constructor injection: `ZoomMeetingRepository`, `LessonRepository`, `ZoomClient`,
  `ZoomEncryptionService`, `ZoomProperties`, `BookingRepository`.

  **`createMeetingForLesson(lesson)`**:
  - Compute duration in minutes from `lesson.endAt - lesson.startAt`
  - Call `zoomClient.createMeeting(lesson.title, lesson.startAt, durationMinutes)`
  - Encrypt the returned `startUrl` via `zoomEncryptionService.encrypt(startUrl)`
  - Save and return `ZoomMeeting(lesson, zoomMeetingId = response.id.toString(), startUrlEncrypted, joinUrl)`

  **`deleteMeetingForLesson(lessonId)`**:
  - Find meeting by `lessonId` (return early if not found — no error)
  - Call `zoomClient.deleteMeeting(meeting.zoomMeetingId)` (already non-throwing)
  - Set `meeting.meetingStatus = CANCELLED`, save

  **`getTeacherCredentials(userId, lessonId)`**:
  - Load lesson via `LessonRepository.findById` (NotFoundException if absent)
  - Check `lesson.teacher.userId == userId`; throw `ForbiddenException` if not
  - Load `ZoomMeeting` by `lessonId` (NotFoundException if absent, e.g. meeting creation failed on lesson create)
  - Decrypt `startUrlEncrypted` via `zoomEncryptionService.decrypt(...)`
  - `sdkSignature = generateSdkSignature(lessonId, role = 1)`
  - Return `ZoomCredentialsResponse(zoomMeetingId, joinUrl, startUrl = decryptedUrl, sdkSignature)`

  **`getStudentCredentials(userId, lessonId)`**:
  - Load lesson (NotFoundException if absent)
  - Check lesson status is `SCHEDULED` or `LIVE`; throw `BadRequestException("Lesson is not joinable")` otherwise
  - Check `bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, userId, BookingStatus.CONFIRMED)`;
    throw `ForbiddenException("No confirmed booking found for this lesson")` if false
  - Load `ZoomMeeting` by `lessonId` (NotFoundException if absent)
  - `sdkSignature = generateSdkSignature(lessonId, role = 0)`
  - Return `ZoomCredentialsResponse(zoomMeetingId, joinUrl, startUrl = null, sdkSignature)`
    — **never** include `startUrl` in the student path

  **`generateSdkSignature(lessonId, role)`**:
  - Load `ZoomMeeting` by `lessonId` (NotFoundException if absent)
  - Build JJWT 0.12.x HS256 JWT:
    ```kotlin
    val iat  = Instant.now().epochSecond
    val exp  = iat + 86400L
    val key  = Keys.hmacShaKeyFor(zoomProperties.sdkSecret.toByteArray(UTF_8))
    Jwts.builder()
        .claim("sdkKey",   zoomProperties.sdkKey)
        .claim("mn",       meeting.zoomMeetingId)
        .claim("role",     role)
        .claim("appKey",   zoomProperties.sdkKey)
        .claim("tokenExp", exp)
        .issuedAt(Date.from(Instant.ofEpochSecond(iat)))
        .expiration(Date.from(Instant.ofEpochSecond(exp)))
        .signWith(key, Jwts.SIG.HS256)
        .compact()
    ```

  **`handleWebhook(event, payload)`**:
  - Extract `zoomMeetingId` from `payload["payload"]["object"]["id"]` (cast through
    `@Suppress("UNCHECKED_CAST")` Map traversal)
  - Look up `ZoomMeeting` by `zoomMeetingId`; if not found **log at INFO and return** (do not throw)
  - `meeting.started`:
    - Idempotent: if `meeting.meetingStatus == STARTED` → return early
    - Set `meeting.meetingStatus = STARTED`, save
    - If `meeting.lesson.status == LessonStatus.SCHEDULED` → set `LIVE`, save lesson
  - `meeting.ended`:
    - Idempotent: if `meeting.meetingStatus == ENDED` → return early
    - Set `meeting.meetingStatus = ENDED`, save
    - If `meeting.lesson.status == LessonStatus.LIVE` → set `COMPLETED`, save lesson
  - Other events → log at DEBUG and return
  - All DB operations in `@Transactional`

  Files: `src/main/kotlin/com/jana/zoom/ZoomMeetingServiceImpl.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **11. Create `ZoomConfig.kt`**

  Spring `@Configuration` in package `com.jana.zoom` that wires the correct bean.

  - **Real bean**: annotated `@Bean` +
    `@ConditionalOnExpression("'\${jana.zoom.account-id:}' != ''")`
    (not plain `@ConditionalOnProperty` because the YAML sets `account-id: ${ZOOM_ACCOUNT_ID:}`,
    which always produces an empty-string property when the env var is unset — making
    `@ConditionalOnProperty` always match even when Zoom is not configured)
    ```kotlin
    @Bean
    @ConditionalOnExpression("'\${`jana.zoom.account-id`:}' != ''")
    fun zoomMeetingService(
        zoomMeetingRepository: ZoomMeetingRepository,
        lessonRepository: LessonRepository,
        zoomClient: ZoomClient,
        zoomEncryptionService: ZoomEncryptionService,
        zoomProperties: ZoomProperties,
        bookingRepository: BookingRepository
    ): ZoomMeetingService = ZoomMeetingServiceImpl(...)
    ```
  - **No-op bean**: `@Bean @ConditionalOnMissingBean(ZoomMeetingService::class)` → returns
    `ZoomNoOpMeetingService()`
  - Add `@EnableConfigurationProperties(ZoomProperties::class)` on the class

  Files: `src/main/kotlin/com/jana/zoom/ZoomConfig.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **12. Create `ZoomWebhookController.kt`**

  REST controller in package `com.jana.zoom`, path `/api/v1/zoom/webhooks`.

  - `@RestController`, `@RequestMapping("/api/v1/zoom")`, `@Tag(name = "Zoom")`
  - Inject `ZoomMeetingService` and `ZoomProperties`
  - `@EnableConfigurationProperties(ZoomProperties::class)` on the class

  **`POST /webhooks`**:
  - Parameters: `@RequestHeader("x-zm-request-timestamp") timestamp: String?`,
    `@RequestHeader("x-zm-signature") signature: String?`,
    `@RequestBody body: String`

  - **Signature verification** (whenever `zoomProperties.webhookSecretToken` is non-blank):
    - Build the message: `"v0:$timestamp:$body"`
    - Compute `HMAC-SHA256(webhookSecretToken, message)` → lowercase hex
    - Expected signature: `"v0=$hex"`
    - Compare with `signature` header using `MessageDigest.isEqual` (constant-time)
    - If mismatch → return `ResponseEntity.badRequest().body(mapOf("error" to "Invalid signature"))`
    - If `webhookSecretToken` is blank → log at WARN and proceed

  - **Parse body** via Jackson `ObjectMapper` into `Map<String, Any>`

  - **URL-validation challenge**:
    - If `event == "endpoint.url_validation"`:
      - Extract `plainToken` from `payload.plainToken`
      - Compute `HMAC-SHA256(webhookSecretToken, plainToken)` → lowercase hex as `encryptedToken`
      - Return `ResponseEntity.ok(ZoomUrlValidationResponse(plainToken, encryptedToken))`

  - **Regular events**: delegate to `zoomMeetingService.handleWebhook(event, payload)`,
    return `ResponseEntity.ok(mapOf("received" to true))`

  - Wrap entire handler in try/catch; on exception log at ERROR and return 200 (Zoom retries on
    non-2xx, so returning 200 on internal errors prevents flood retries)

  Files: `src/main/kotlin/com/jana/zoom/ZoomWebhookController.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **13. Update `SecurityConfig.kt` — permit Zoom webhook endpoint**

  Add one matcher inside the existing `authorizeHttpRequests` block, after the payment webhook line:
  ```kotlin
  .requestMatchers(HttpMethod.POST, "/api/v1/zoom/webhooks").permitAll()
  ```

  This is required because Zoom sends webhook POST requests without a JWT bearer token.

  Files: `src/main/kotlin/com/jana/config/SecurityConfig.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **14. Update `LessonDtos.kt` — add `LessonZoomInfo` and update `LessonResponse`**

  14a. Add a new data class **after** the existing imports and before the request DTOs:
  ```kotlin
  data class LessonZoomInfo(
      val zoomMeetingId: String,
      val joinUrl: String,
      val meetingStatus: ZoomMeetingStatus
  )
  ```
  Import `com.jana.zoom.ZoomMeetingStatus`.

  14b. Add `val zoomInfo: LessonZoomInfo? = null` as the **last field** of `LessonResponse`.

  14c. Update `Lesson.toResponse()` signature to:
  ```kotlin
  fun Lesson.toResponse(zoomMeeting: ZoomMeeting? = null) = LessonResponse(
      // ... all existing fields unchanged ...
      zoomInfo = zoomMeeting?.let {
          LessonZoomInfo(it.zoomMeetingId, it.joinUrl, it.meetingStatus)
      }
  )
  ```
  Import `com.jana.zoom.ZoomMeeting`. The default `null` parameter means every existing
  `lesson.toResponse()` call site (without a zoom meeting) compiles unchanged.

  Files: `src/main/kotlin/com/jana/lesson/LessonDtos.kt`

  Verify: `./gradlew compileKotlin` — existing call sites still compile with zero changes
  because of the default-null parameter.

---

- [ ] **15. Update `LessonService.kt` — integrate Zoom**

  15a. Add two new constructor parameters:
  ```kotlin
  private val zoomMeetingService: ZoomMeetingService,
  private val zoomMeetingRepository: ZoomMeetingRepository
  ```
  Import `com.jana.zoom.ZoomMeetingService` and `com.jana.zoom.ZoomMeetingRepository`.
  Add a `private val log = LoggerFactory.getLogger(LessonService::class.java)` if not present.

  15b. **`createLesson`** — after `lessonRepository.save(lesson)`:
  ```kotlin
  val zoomMeeting: ZoomMeeting? = try {
      zoomMeetingService.createMeetingForLesson(lesson)
  } catch (e: Exception) {
      log.warn("Failed to create Zoom meeting for lesson ${lesson.id}: ${e.message}")
      null
  }
  return lesson.toResponse(zoomMeeting)
  ```

  15c. **`cancelLesson`** — after `bookingRepository.saveAll(confirmed)`, before the final
  `return`:
  ```kotlin
  try {
      zoomMeetingService.deleteMeetingForLesson(lessonId)
  } catch (e: Exception) {
      log.warn("Failed to delete Zoom meeting for lesson $lessonId: ${e.message}")
  }
  ```
  Return `lesson.toResponse(zoomMeetingRepository.findByLessonId(lessonId).orElse(null))`.

  15d. **All other `LessonResponse`-returning methods** (`getLesson`, `updateLesson`,
  `startLesson`, `completeLesson`) — replace the bare `lesson.toResponse()` call with:
  ```kotlin
  val zm = zoomMeetingRepository.findByLessonId(lesson.id!!).orElse(null)
  return lesson.toResponse(zm)
  ```
  (For `getLesson`, the `lesson` local is `lessonRepository.findById(id).orElseThrow {...}`)

  Files: `src/main/kotlin/com/jana/lesson/LessonService.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **16. Update `LessonController.kt` — add Zoom sub-endpoints**

  Inject `ZoomMeetingService` as a second constructor parameter.

  Add three new handler methods inside the existing `LessonController` class:

  ```kotlin
  @Operation(summary = "Get Zoom join credentials for a confirmed student")
  @GetMapping("/{id}/zoom/join")
  @PreAuthorize("hasRole('STUDENT')")
  fun getZoomJoinCredentials(
      @PathVariable id: UUID,
      auth: Authentication
  ): ResponseEntity<ZoomCredentialsResponse> =
      ResponseEntity.ok(zoomMeetingService.getStudentCredentials(auth.userId(), id))

  @Operation(summary = "Get Zoom start credentials for the lesson owner (teacher)")
  @GetMapping("/{id}/zoom/start")
  @PreAuthorize("hasRole('TEACHER')")
  fun getZoomStartCredentials(
      @PathVariable id: UUID,
      auth: Authentication
  ): ResponseEntity<ZoomCredentialsResponse> =
      ResponseEntity.ok(zoomMeetingService.getTeacherCredentials(auth.userId(), id))

  @Operation(summary = "Generate a Zoom SDK signature on demand")
  @PostMapping("/{id}/zoom/signature")
  @PreAuthorize("isAuthenticated()")
  fun generateZoomSdkSignature(
      @PathVariable id: UUID,
      @RequestBody request: ZoomSdkSignatureRequest
  ): ResponseEntity<ZoomSdkSignatureResponse> =
      ResponseEntity.ok(
          ZoomSdkSignatureResponse(zoomMeetingService.generateSdkSignature(id, request.role))
      )
  ```

  Import `com.jana.zoom.ZoomMeetingService`, `ZoomCredentialsResponse`, `ZoomSdkSignatureRequest`,
  `ZoomSdkSignatureResponse`.

  Files: `src/main/kotlin/com/jana/lesson/LessonController.kt`

  Verify: `./gradlew compileKotlin` — compiles without error.

---

- [ ] **17. Write unit tests — `ZoomMeetingServiceImplTest.kt`**

  Plain JUnit 5 / MockK class (no Spring context), following the same pattern as
  `LessonServiceTest.kt` — all collaborators mocked with `mockk()`, service constructed
  directly in `@BeforeEach`.

  **10 test cases:**

  1. `createMeetingForLesson — creates ZoomMeeting and saves with encrypted start URL`
     - Mock `zoomClient.createMeeting` returns a `ZoomCreateMeetingResponse`
     - Mock `zoomEncryptionService.encrypt` returns a fixed cipher string
     - Mock `zoomMeetingRepository.save` captures the saved entity
     - Assert saved meeting has `zoomMeetingId`, correct `joinUrl`, and `startUrlEncrypted`

  2. `createMeetingForLesson — rethrows ServiceUnavailableException when ZoomClient fails`
     - Mock `zoomClient.createMeeting` throws `ServiceUnavailableException`
     - Assert `assertThrows<ServiceUnavailableException> { service.createMeetingForLesson(lesson) }`

  3. `getTeacherCredentials — returns ZoomCredentialsResponse with decrypted startUrl`
     - Mock lesson with matching `teacher.userId`, mock zoom meeting, mock decrypt
     - Assert response `startUrl == decryptedUrl`, `sdkSignature` non-blank

  4. `getTeacherCredentials — throws ForbiddenException when userId does not match teacher`
     - Lesson's `teacher.userId` is a different UUID
     - Assert `ForbiddenException`

  5. `getTeacherCredentials — throws NotFoundException when no ZoomMeeting for lesson`
     - `zoomMeetingRepository.findByLessonId` returns `Optional.empty()`
     - Assert `NotFoundException`

  6. `getStudentCredentials — returns ZoomCredentialsResponse without startUrl`
     - `bookingRepository.existsByLessonIdAndStudentIdAndStatus` returns `true`
     - Lesson status is `SCHEDULED`
     - Assert `response.startUrl == null`

  7. `getStudentCredentials — throws ForbiddenException when no CONFIRMED booking`
     - `bookingRepository.existsByLessonIdAndStudentIdAndStatus` returns `false`
     - Assert `ForbiddenException`

  8. `getStudentCredentials — throws BadRequestException when lesson is COMPLETED`
     - Lesson status is `COMPLETED`
     - Assert `BadRequestException`

  9. `handleWebhook — meeting.started sets meetingStatus STARTED and lesson status LIVE`
     - Provide a payload map with the Zoom meeting ID
     - `zoomMeetingRepository.findByZoomMeetingId` returns a meeting with status `WAITING`
     - Lesson status is `SCHEDULED`
     - Assert lesson saved with `LIVE`, meeting saved with `STARTED`

  10. `handleWebhook — meeting.ended sets meetingStatus ENDED and lesson status COMPLETED`
      - Lesson status is `LIVE`, meeting status is `STARTED`
      - Assert lesson saved with `COMPLETED`, meeting saved with `ENDED`

  Files: `src/test/kotlin/com/jana/zoom/ZoomMeetingServiceImplTest.kt`

  Verify: `./gradlew test --tests "com.jana.zoom.ZoomMeetingServiceImplTest"` — all 10 pass.

---

- [ ] **18. Write unit tests — `ZoomWebhookControllerTest.kt`**

  Use `@WebMvcTest(ZoomWebhookController::class)` with `@MockkBean ZoomMeetingService` and
  `@MockkBean ZoomProperties` following the Spring MVC slice test pattern. Because the webhook
  endpoint is `permitAll`, no JWT setup is needed.

  **4 test cases:**

  1. `valid HMAC-SHA256 signature — returns 200 and delegates to service`
     - Compute the correct HMAC signature for a fixed body + timestamp
     - `zoomMeetingService.handleWebhook` does nothing (mocked)
     - Assert HTTP 200 and `received: true` in body

  2. `invalid signature — returns 400`
     - Send signature `"v0=invalid"`
     - `zoomProperties.webhookSecretToken` is non-blank
     - Assert HTTP 400

  3. `endpoint.url_validation challenge — returns plainToken and encryptedToken`
     - Body contains `{"event": "endpoint.url_validation", "payload": {"plainToken": "abc123"}}`
     - Assert response body has `plainToken == "abc123"` and non-blank `encryptedToken`
     - `handleWebhook` must NOT be called (verify with MockK `verify(exactly = 0)`)

  4. `blank webhookSecretToken — allows request through without signature check`
     - `zoomProperties.webhookSecretToken` is `""`
     - Send no `x-zm-signature` header
     - Assert HTTP 200 (service is called despite no signature)

  Files: `src/test/kotlin/com/jana/zoom/ZoomWebhookControllerTest.kt`

  Verify: `./gradlew test --tests "com.jana.zoom.ZoomWebhookControllerTest"` — all 4 pass.

---

- [ ] **19. Full build and test pass**

  Run the complete build to confirm all compilation units, tests, and Flyway migrations work
  together.

  ```
  ./gradlew clean build
  ```

  Expected: BUILD SUCCESSFUL, all existing tests still pass, new tests pass.
  Testcontainers will start a PostgreSQL container to run Flyway V5 and integration tests.

  Files: none (verification only)

  Verify: `./gradlew clean build` exits with code 0.

---

- [ ] **20. Update `README.md` — mark Phase 7 as Done**

  Change:
  ```
  | Phase 7 | Zoom integration | ⏳ Pending |
  ```
  to:
  ```
  | Phase 7 | Zoom integration | ✅ Done |
  ```

  Files: `README.md`

  Verify: visual confirmation the table row is updated.

---

- [ ] **21. Commit**

  Stage all new and modified files. Commit message:
  ```
  feat: implement Phase 7 — Zoom integration, meeting creation, SDK signatures, webhooks
  ```

  Files staged (all new + modified):
  - `src/main/kotlin/com/jana/common/Exceptions.kt`
  - `src/main/kotlin/com/jana/config/JanaProperties.kt`
  - `src/main/kotlin/com/jana/config/SecurityConfig.kt`
  - `src/main/kotlin/com/jana/booking/BookingRepository.kt`
  - `src/main/kotlin/com/jana/lesson/LessonDtos.kt`
  - `src/main/kotlin/com/jana/lesson/LessonService.kt`
  - `src/main/kotlin/com/jana/lesson/LessonController.kt`
  - `src/main/kotlin/com/jana/zoom/ZoomMeeting.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomMeetingRepository.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomDtos.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomEncryptionService.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomClient.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomMeetingService.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomNoOpMeetingService.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomMeetingServiceImpl.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomConfig.kt` (new)
  - `src/main/kotlin/com/jana/zoom/ZoomWebhookController.kt` (new)
  - `src/main/resources/application.yml`
  - `src/main/resources/db/migration/V5__zoom_meetings.sql` (new)
  - `src/test/kotlin/com/jana/zoom/ZoomMeetingServiceImplTest.kt` (new)
  - `src/test/kotlin/com/jana/zoom/ZoomWebhookControllerTest.kt` (new)
  - `.env.example`
  - `README.md`

  Verify: `git log --oneline -1` shows the commit.

---

## Dependency Order Summary

The steps are ordered so each leaves the codebase buildable:

```
1 (exception) → 2 (properties) → 3 (repo method) → 4 (migration SQL)
→ 5 (entity+repo) → 6 (DTOs) → 7 (encryption) → 8 (HTTP client)
→ 9 (interface + no-op) → 10 (real impl) → 11 (config/wiring)
→ 12 (webhook controller) → 13 (security) → 14 (lesson DTOs)
→ 15 (lesson service) → 16 (lesson controller)
→ 17–18 (tests) → 19 (full build) → 20 (README) → 21 (commit)
```

Steps 1–3 are independent of each other and can be done in any order.
Steps 5–9 each depend only on what precedes them in the list.
Steps 14–16 must follow steps 5–11 because they import from `com.jana.zoom`.

## Security Checklist

- [ ] `startUrl` (decrypted) is **only** returned in `getTeacherCredentials` path; student path always has `startUrl = null`
- [ ] `startUrlEncrypted` column value is **never** serialized into any response DTO
- [ ] SDK `sdkSecret` is used as a signing key only, never echoed in any response
- [ ] Webhook HMAC verification runs before any payload processing when `webhookSecretToken` is non-blank
- [ ] `@ConditionalOnExpression` correctly gates the real `ZoomMeetingServiceImpl` on a genuinely non-empty `account-id`
