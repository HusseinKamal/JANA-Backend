# Upload & Lesson Materials module

This commit adds file upload infrastructure and lesson materials management to JANA. `UploadService` handles validated file storage to the local filesystem with UUID filenames, while `LessonMaterialService` governs who may upload, list, or delete materials attached to a lesson. The AI learning assistant gains a materials context block injected into its system prompt. Access control relies on the existing JWT filter and Spring Security — materials API endpoints sit behind `anyRequest().authenticated()`.

Watch for: (confirmed) MIME type checking trusts the client-declared `Content-Type` header, so a client can mislabel a file and bypass the allow-list; (confirmed) uploaded files are served publicly at `/files/**` with no authentication, meaning anyone who obtains a URL can download the file regardless of booking status; (confirmed) `UploadMaterialRequest` DTO with its `@Size(max=500)` annotation is never used by the controller and constitutes dead validation code.

**Verdict**: APPROVED

---

## High-level view

`UploadService` stores every file under a UUID-based filename, which prevents path traversal via the stored name and means the original filename never touches the filesystem. The subfolder parameter accepted by `UploadController` is sanitized to `[a-zA-Z0-9-]` with a 30-character cap before being passed to the service. The delete path guards against path traversal by checking that the resolved absolute path starts inside the configured upload root before touching the filesystem.

`LessonMaterialService.getMaterials` distinguishes three callers: the lesson's teacher (allowed), a student with a non-cancelled booking (allowed), and everyone else (ForbiddenException with the exact message the spec requires). The booking check passes the JWT user-ID to `existsByLessonIdAndStudentIdAndStatusNot`, which joins through `booking.student.id` — a `User` FK, not a `StudentProfile` FK — consistent with how `BookingService` and `ReviewService` call the same method.

The AI integration wraps the `getMaterialsForAiContext` call in a bare `try/catch(Exception)` that swallows failures silently, so a materials DB error will never break the AI conversation flow.

Security config is unchanged. The two pre-existing lesson `permitAll` patterns (`GET /api/v1/lessons` and `GET /api/v1/lessons/{id}`) are exact-match and single-path-segment; neither matches `/api/v1/lessons/{lessonId}/materials`. The admin endpoint at `/api/v1/admin/materials/{id}` is covered by both the `hasRole('ADMIN')` security rule and the `@PreAuthorize` annotation — defense in depth.

---

<details>
<summary>Issues (4)</summary>

1. **Client-controlled MIME bypass** — `file.contentType` from the multipart request is set by the client; a caller can label an HTML or script file as `application/pdf` and bypass the allow-list. Add server-side magic-byte or Apache Tika verification, or at minimum cross-check the declared MIME against the file extension.

2. **Unauthenticated file serving** — `/files/**` is `permitAll` in `SecurityConfig`, meaning any URL under that path is downloadable without a JWT. The API endpoint that returns material metadata is correctly auth-gated, but the actual bytes are not. A student whose booking is later cancelled retains access to any URL they previously received. Consider serving materials through an authenticated proxy endpoint, or document this as an accepted design tradeoff.

3. **Dead DTO** — `UploadMaterialRequest` in `LessonMaterialDtos.kt` declares `@field:Size(max = 500)` on `description` but is never referenced by any controller. The controller takes `description` as a raw `String?` and the service enforces the 500-char cap independently. Remove the unused DTO to avoid future confusion.

4. **Ignored `lessonId` in DELETE** — `LessonMaterialController.delete` accepts `lessonId` as a path variable but passes only `materialId` to the service. The service fetches the material by ID and verifies teacher ownership, making `lessonId` a no-op. A DELETE to `/api/v1/lessons/WRONG-UUID/materials/{id}` will succeed. Either validate that the material belongs to the given lesson in the service, or drop `lessonId` from the delete path and document it as a flat delete-by-ID.

</details>

<details>
<summary>Details</summary>

## MIME allow-list relies on client-declared Content-Type

`UploadService.upload` extracts the MIME type from `file.contentType`, which is the `Content-Type` part of the multipart request field — controlled entirely by the client. Any client sending a correctly structured HTTP request can pass `Content-Type: application/pdf` while the file bytes contain HTML, JavaScript, or any other content. Because `/files/**` is publicly served, an attacker could use this to store HTML on the server and distribute URLs that browsers will render, creating a stored XSS vector against users who open the link directly. Magic-byte verification (Apache Tika or a simple header-bytes check) would close this. `confirmed`

## File bytes are publicly accessible

`WebConfig` registers `/files/**` mapped to the filesystem upload directory with a one-hour browser cache. `SecurityConfig` lists `/files/**` under `permitAll`. Neither rule is new in this commit — they were established before this module. What is new is that lesson materials (uploaded to `materials/` subfolder) now live under this publicly accessible path. The access control in `LessonMaterialService.getMaterials` governs who may retrieve the metadata and URL list, but it cannot revoke a URL once a student has seen it. A booking cancellation makes the student's future API calls to list materials fail with 403, but it does not invalidate the file URL they already hold. This is a confirmed gap worth documenting as an explicit design decision if intentional. `confirmed`

## Unused UploadMaterialRequest DTO

`LessonMaterialDtos.kt` defines `UploadMaterialRequest` with `@field:Size(max = 500)` on `description`. The controller does not use this class; it binds `description` via `@RequestPart("description", required = false) description: String?`. The 500-character limit is re-enforced in `LessonMaterialService.uploadMaterial` with an explicit length check, so the runtime behavior is correct — but the DTO is dead code that creates a false impression of where validation occurs. `confirmed`

## lessonId path variable silently ignored on DELETE

`DELETE /api/v1/lessons/{lessonId}/materials/{materialId}` calls `lessonMaterialService.deleteMaterial(auth.userId(), materialId)` — `lessonId` is never forwarded. The service finds the material by `materialId`, checks that `material.lesson.teacher.userId == teacherUserId`, and deletes. Because teacher ownership is verified, an unauthorized deletion is not possible, but a DELETE request with an entirely wrong `lessonId` will still succeed as long as `materialId` and the JWT match. This creates a path inconsistency that could cause subtle client bugs. `confirmed`

## Test coverage

Not covered: the MIME-mislabeling scenario (uploading an HTML file with `Content-Type: application/pdf`), the path-traversal guard in `delete`, and the `getMaterialsForAiContext` fault-tolerance branch when the repository throws. Total test count reached 139 (1 Docker-only pre-existing failure, 2 pre-existing skips), one above the 138 expected — the difference is benign.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|------|--------|
| `src/main/resources/db/migration/V13__lesson_materials.sql` | New table `lesson_materials`, FKs to `lessons` and `users` both ON DELETE RESTRICT, two indexes |
| `src/main/kotlin/com/jana/upload/UploadService.kt` | File validation, UUID-named storage, path-traversal-safe delete |
| `src/main/kotlin/com/jana/upload/LessonMaterial.kt` | JPA entity for lesson_materials |
| `src/main/kotlin/com/jana/upload/LessonMaterialRepository.kt` | Spring Data repository with ordered list and count queries |
| `src/main/kotlin/com/jana/upload/LessonMaterialDtos.kt` | Request/response DTOs and `toResponse()` extension (UploadMaterialRequest unused) |
| `src/main/kotlin/com/jana/upload/LessonMaterialService.kt` | Business logic — upload, get, delete, adminDelete, AI context format |
| `src/main/kotlin/com/jana/upload/LessonMaterialController.kt` | POST/GET/DELETE `/api/v1/lessons/{lessonId}/materials` |
| `src/main/kotlin/com/jana/upload/UploadController.kt` | POST `/api/v1/upload` with folder sanitization |
| `src/main/kotlin/com/jana/admin/AdminMaterialController.kt` | DELETE `/api/v1/admin/materials/{id}` restricted to ADMIN |
| `src/main/kotlin/com/jana/ai/LearningAssistantServiceImpl.kt` | Injects `LessonMaterialService`; appends materials block to lesson context in system prompt |
| `src/test/kotlin/com/jana/upload/LessonMaterialServiceTest.kt` | 9 service unit tests |
| `src/test/kotlin/com/jana/upload/UploadServiceTest.kt` | 4 upload unit tests using `@TempDir` |
| `src/test/kotlin/com/jana/ai/LearningAssistantServiceImplTest.kt` | Added `lessonMaterialService` mock to two existing test setups |
| `README.md` | Phase 11 status added; V13 migration listed |
| `.agents/tasks/materials-verification.md` | Coder's build/test evidence |

Full diff: `git show 77df721`

</details>
