# Zoom integration: meeting lifecycle, SDK signatures, and webhook processing

This change implements the full Zoom server-to-server OAuth integration: meeting creation tied to lesson creation, host/attendee credential endpoints, an on-demand SDK-signature endpoint, and a webhook handler that drives `SCHEDULED→LIVE→COMPLETED` lesson state transitions. The implementation follows the conditional-bean pattern so the codebase runs cleanly without Zoom credentials configured. The separation between `TeacherZoomCredentials` and `StudentZoomCredentials` as distinct types makes the start-URL isolation a compile-time guarantee rather than a runtime condition.

Watch for: `JANA_ENCRYPTION_KEY` in `.env.example` carries a predictable placeholder string instead of an empty value — if deployed as-is the AES-256-GCM key is derived from a known string. Non-blocking, but inconsistent with every other secret in the same file.

**Verdict**: APPROVED

---

## High-level view

The `ZoomConfig` factory method returns exactly one `ZoomMeetingService` bean — the real `ZoomMeetingServiceImpl` when `jana.zoom.account-id` is non-blank, and `ZoomNoOpMeetingService` (which surfaces 503 on credential operations and silently no-ops on write paths) otherwise. This avoids the `@ConditionalOnProperty`-with-empty-string trap documented in the plan.

Lesson creation calls `createMeetingForLesson` outside the outer `@Transactional` boundary on purpose: a Zoom HTTP failure throws before any DB write, so there is nothing to roll back, and the caller's try/catch prevents the lesson save from being poisoned by a rollback-only marker. All other `LessonResponse`-returning methods fetch the `ZoomMeeting` and pass it to `toResponse(zoomMeeting?)`, so the `zoomInfo` field is populated consistently across the entire lesson API.

The student path and teacher path use separate return types (`StudentZoomCredentials` has no `startUrl` field), so the start URL cannot leak to students through an accidental null omission. The student path additionally verifies a `CONFIRMED` booking exists and that the lesson is in `SCHEDULED` or `LIVE` state before proceeding. The `generateSdkSignature` endpoint repeats the same ownership/booking check per role, so a student cannot obtain a host-role SDK signature by calling the signature endpoint directly.

The webhook handler verifies HMAC-SHA256 (`v0:$timestamp:$body` message format) using `MessageDigest.isEqual` for constant-time comparison, returns HTTP 401 on missing or invalid headers when the secret is configured, and returns 200 on internal processing errors to prevent Zoom retry floods. Status transitions are idempotent: `meeting.started` is a no-op if the meeting is already `STARTED`, `ENDED`, or `CANCELLED`; `meeting.ended` is a no-op if already `ENDED` or `CANCELLED`.

---

<details>
<summary>Issues (3)</summary>

1. **Predictable JANA_ENCRYPTION_KEY default** — `.env.example` sets `JANA_ENCRYPTION_KEY=change-this-32-char-random-string`. Every other secret in that file is empty. If this value reaches production unchanged, AES-256-GCM encrypts with a key derived from a known string. Change to `JANA_ENCRYPTION_KEY=` (empty), consistent with the surrounding entries.

2. **Missing webhook spec test 4** — The plan required test 4 to verify that a blank `webhookSecretToken` lets a request through without signature checking. The implementation replaces it with "missing headers → 401 when secret is configured." The blank-secret bypass path is correct in production code but has no explicit test.

3. **HTTP 401 instead of 400 for invalid/missing signature** — The plan spec said to return 400 on signature failure; the implementation returns 401. No behavioral concern, but it deviates from the written spec.

</details>

<details>
<summary>Details</summary>

### Ownership and booking guards

`getTeacherCredentials` checks `lesson.teacher.userId != teacherUserId` and throws `ForbiddenException` before touching any encrypted material. `getStudentCredentials` checks both the lesson joinability state (`SCHEDULED` or `LIVE`) and `bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, userId, BookingStatus.CONFIRMED)`. The student `StudentZoomCredentials` DTO has no `startUrl` field, so the isolation is enforced at the type level — there is no code path in the student credential method that touches `startUrlEncrypted`.

### AES-256-GCM encryption

`ZoomEncryptionService.encrypt` generates a 12-byte random IV via `SecureRandom`, initialises `AES/GCM/NoPadding` with `GCMParameterSpec(128, iv)`, and stores `Base64(IV || ciphertext)`. The lazy `secretKey` field throws `IllegalStateException` if `jana.encryption-key` is blank at first use — the service does not fall through to a weaker key.

`.env.example` sets `JANA_ENCRYPTION_KEY=change-this-32-char-random-string` while every other secret entry in the same file is empty. This is a **confirmed** configuration hygiene gap: if deployed unchanged, the AES-256-GCM key is derived from a known string. The comment `# Generate with: openssl rand -base64 32` is correct guidance but the non-empty default undermines it.

### JJWT HS256 SDK signature

`buildSdkJwt` calls `Keys.hmacShaKeyFor(props.sdkSecret.toByteArray(UTF_8))` and signs with `Jwts.SIG.HS256`. If `sdkSecret` is shorter than 32 bytes, `Keys.hmacShaKeyFor` throws `WeakKeyException` at call time — a misconfiguration surface that will manifest immediately in testing but not at startup.

### Webhook HMAC and status transitions

Missing timestamp or signature headers return 401 when the secret is configured. The `else` branch (blank secret) logs a warning and allows the request through — correct dev-mode behavior.

The spec plan said to return 400 on signature failure; the implementation returns 401. The 401 is semantically more accurate for an authentication check, but it deviates from the plan's stated requirement. Code and tests are consistent with each other (both use 401).

The url_validation challenge handler calls `hmacSha256Hex(zoomProperties.webhookSecretToken, plainToken)`. When the secret is blank, the HMAC is computed over an empty key, producing a wrong response to Zoom. This combination is unreachable in practice — Zoom only sends url_validation challenges to registered endpoints that already have a secret configured.

The plan's spec test 4 ("blank webhookSecretToken → allows through without signature check") is not present. Test 4 as implemented covers "missing headers → 401 when secret is configured" instead. The bypass path is exercised nowhere in the test suite — **possible** regression risk on that branch if the logic is later changed.

### Non-fatal Zoom failure in lesson create/cancel

`LessonService.createLesson` saves the lesson, then calls `zoomMeetingService.createMeetingForLesson(lesson)` in a try/catch. Because `createMeetingForLesson` is not `@Transactional` and the Zoom HTTP call happens before any DB write inside it, a Zoom failure throws before saving — no partial DB state to roll back. The outer `@Transactional` transaction (from `createLesson`) is not marked rollback-only because the exception is caught before it escapes the transactional boundary.

### V5 migration

The spec called for `zoom_meeting_id VARCHAR(100)`; the migration uses `VARCHAR(50)`. Zoom meeting IDs are 9–11 digits for user meetings, well under 50 characters. `start_url_encrypted` is `NOT NULL` and `start_url_encrypted TEXT NOT NULL` matches the entity field (non-nullable `String`).

### Test coverage

The service test has 11 cases (spec required 10): creates meeting and captures encrypted URL; propagates `ServiceUnavailableException` from ZoomClient; teacher credentials success; teacher ownership mismatch → 403; missing ZoomMeeting → 404; student credentials success; no confirmed booking → 403; non-joinable lesson → 400; `meeting.started` → LIVE/STARTED; `meeting.ended` → COMPLETED/ENDED; unknown Zoom meeting ID → no-op.

The webhook controller test has 4 cases: invalid signature → 401; url_validation challenge; valid signature + event delegation; missing headers → 401 when secret configured. The blank-secret bypass path (spec test 4) is not covered.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `src/main/kotlin/com/jana/zoom/ZoomMeeting.kt` | New entity with `ZoomMeetingStatus` enum |
| `src/main/kotlin/com/jana/zoom/ZoomMeetingRepository.kt` | New repository with `findByLessonId` / `findByZoomMeetingId` |
| `src/main/kotlin/com/jana/zoom/ZoomDtos.kt` | New: all Zoom request/response DTOs including `LessonZoomInfo` |
| `src/main/kotlin/com/jana/zoom/ZoomEncryptionService.kt` | New AES-256-GCM encrypt/decrypt service |
| `src/main/kotlin/com/jana/zoom/ZoomClient.kt` | New JDK HttpClient wrapper with synchronized token cache |
| `src/main/kotlin/com/jana/zoom/ZoomMeetingService.kt` | New interface |
| `src/main/kotlin/com/jana/zoom/ZoomMeetingServiceImpl.kt` | New real implementation |
| `src/main/kotlin/com/jana/zoom/ZoomNoOpMeetingService.kt` | New no-op 503 fallback |
| `src/main/kotlin/com/jana/zoom/ZoomConfig.kt` | New factory wiring real vs no-op bean |
| `src/main/kotlin/com/jana/zoom/ZoomWebhookController.kt` | New webhook endpoint with HMAC verification |
| `src/main/kotlin/com/jana/lesson/LessonDtos.kt` | Added `LessonZoomInfo`, `zoomInfo` field, updated `toResponse(zoomMeeting?)` |
| `src/main/kotlin/com/jana/lesson/LessonService.kt` | Integrated Zoom create/delete; all response methods include zoomInfo |
| `src/main/kotlin/com/jana/lesson/LessonController.kt` | Added `/zoom/join`, `/zoom/start`, `/zoom/signature` sub-endpoints |
| `src/main/kotlin/com/jana/booking/BookingRepository.kt` | Added `existsByLessonIdAndStudentIdAndStatus` |
| `src/main/kotlin/com/jana/common/Exceptions.kt` | Added `ServiceUnavailableException` (503) |
| `src/main/kotlin/com/jana/config/SecurityConfig.kt` | Added `permitAll` for `POST /api/v1/zoom/webhooks` |
| `src/main/resources/application.yml` | Added `jana.encryption-key` entry |
| `src/main/resources/db/migration/V5__zoom_meetings.sql` | New `zoom_meetings` table with indexes |
| `.env.example` | Added `JANA_ENCRYPTION_KEY` entry with placeholder value |
| `README.md` | Phase 7 marked ✅ Done |
| `src/test/kotlin/com/jana/zoom/ZoomMeetingServiceImplTest.kt` | 11 unit tests for service impl |
| `src/test/kotlin/com/jana/zoom/ZoomWebhookControllerTest.kt` | 4 standalone MockMvc tests for webhook controller |
| `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt` | Updated for Zoom mock injection |
| `.agents/tasks/phase5-verification.md` | Coder's build/test evidence |

Full diff: `git diff c08d74a..HEAD`

</details>
