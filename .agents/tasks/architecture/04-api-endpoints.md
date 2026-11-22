# Jana Backend – REST API Endpoint Reference

> Cross-references: [02-backend-architecture.md](02-backend-architecture.md) · [03-database-erd.md](03-database-erd.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md)

Claims marked **EXISTING** are verified from the current codebase (controllers in `src/main/kotlin/com/jana/`). Claims marked **NEW** or **MODIFIED** are design proposals that do not yet exist.

---

## 1. Status Legend

| Label | Meaning |
|---|---|
| **EXISTING** | Endpoint is implemented; path shown is the current path in the codebase. |
| **MODIFIED** | Endpoint exists but its path, request body, or behavior must change. |
| **NEW** | Endpoint does not exist; must be implemented. |
| **PATH CHANGE** | Existing endpoint moves to a new path; old path should return 301 or be deprecated. |

---

## 2. Conventions

- All paths are under `/api/v1/`.
- Versioning is path-based (e.g., `/api/v1/auth/login`).
- Bearer token (`Authorization: Bearer <access_token>`) required for all authenticated endpoints.
- Teacher write operations derive `teacherId` from JWT, never from the request body. See [05-auth-and-authorization.md §5](05-auth-and-authorization.md).
- Student access to teacher-scoped resources requires an active enrollment validated by `EnrollmentService`. See [06-multi-teacher-isolation.md §4.3](06-multi-teacher-isolation.md).
- Parent access requires an active `parent_students` row for the targeted student.
- Pagination: `?page=0&size=20&sort=createdAt,desc` on list endpoints unless noted otherwise.
- Error response envelope: `{ "code": "NOT_FOUND", "message": "...", "timestamp": 1718000000000 }`.

### Standard error codes

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `BAD_REQUEST` | Invalid input or business rule violation |
| 401 | `UNAUTHORIZED` | Missing or invalid token |
| 401 | `TOKEN_EXPIRED` | Access token has expired; client should silently refresh |
| 401 | `TOKEN_INVALID` | Token signature or format invalid |
| 403 | `FORBIDDEN` | Authenticated but not authorized (wrong role, not owner, not enrolled) |
| 404 | `NOT_FOUND` | Resource does not exist |
| 409 | `CONFLICT` | Unique constraint violation (duplicate enrollment, duplicate booking, etc.) |
| 503 | `SERVICE_UNAVAILABLE` | External service (Zoom, Gemini, FCM) unavailable |

---

## 3. Auth — `/api/v1/auth`

### POST /api/v1/auth/register — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ email, password, fullName, role }` — `role` must be `STUDENT`, `TEACHER`, or `PARENT`; `ADMIN` is rejected |
| **Response** | `200 { accessToken, refreshToken, user: { id, email, fullName, role, emailVerified } }` |
| **Errors** | `409 CONFLICT` — email already registered; `400 BAD_REQUEST` — invalid role |

Auto-creates `student_profiles`, `teacher_profiles` (`approval_status=PENDING`), or `parent_profiles` depending on `role`. After V16, `PARENT` role is accepted here.

---

### POST /api/v1/auth/login — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ email, password }` |
| **Response** | `200 { accessToken, refreshToken, user }` |
| **Errors** | `401 UNAUTHORIZED` — invalid credentials; `403 FORBIDDEN` — account suspended; rate limited (10 failures / 15 min per IP) |

---

### POST /api/v1/auth/google — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ idToken, role }` — `role` only used on first sign-in; subsequent sign-ins ignore it |
| **Response** | `200 { accessToken, refreshToken, user, isNewUser }` |
| **Errors** | `400 BAD_REQUEST` — invalid ID token; `409 CONFLICT` — email registered via LOCAL provider |

---

### POST /api/v1/auth/refresh — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ refreshToken }` |
| **Response** | `200 { accessToken, refreshToken, user }` |
| **Errors** | `401 TOKEN_EXPIRED`, `401 TOKEN_INVALID` — token not found or already revoked |

Rotates the refresh token on each call; the old token is immediately revoked.

---

### POST /api/v1/auth/logout — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | `{ refreshToken }` |
| **Response** | `204 No Content` |

Revokes the specified refresh token. Client must discard both tokens.

---

### POST /api/v1/auth/forgot-password — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ email }` |
| **Response** | `200 { message: "If the email exists, an OTP has been sent" }` — always 200 to prevent enumeration |

---

### POST /api/v1/auth/reset-password — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `{ email, otp, newPassword }` |
| **Response** | `200 { message }` |
| **Errors** | `400 BAD_REQUEST` — invalid or expired OTP |

Revokes all active refresh tokens for the user on success.

---

### POST /api/v1/auth/verify-email — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | `{ otp }` |
| **Response** | `200 { message }` |
| **Errors** | `400 BAD_REQUEST` — invalid or expired OTP; `409 CONFLICT` — already verified |

---

### POST /api/v1/auth/resend-verification — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | None |
| **Response** | `200 { message }` |

---

## 4. Users — `/api/v1/users`

### POST /api/v1/users/device-token — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | `{ token, platform }` — platform: `ANDROID`, `IOS`, `DESKTOP` |
| **Response** | `201 { id, token, platform }` |

---

### DELETE /api/v1/users/device-token — EXISTING

| | |
|---|---|
| **Auth** | None (authenticated by token param) |
| **Request** | `?token={fcmToken}` |
| **Response** | `204 No Content` |

---

## 5. Students — `/api/v1/students`

### GET /api/v1/students/me — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { id, userId, profileImage, timezone, preferredLanguage, bio, user: { fullName, email, avatarUrl } }` |

---

### PUT /api/v1/students/me — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ profileImage?, timezone?, preferredLanguage?, bio? }` |
| **Response** | `200 StudentProfileResponse` |

---

### GET /api/v1/students/me/bookings — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<BookingResponse>` |

---

### GET /api/v1/students/me/lessons — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<LessonResponse>` — upcoming live lessons for the student's bookings |

---

### GET /api/v1/students/me/subscriptions — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { active: StudentSubscriptionResponse?, history: Page<StudentSubscriptionResponse> }` |

---

### GET /api/v1/students/me/teachers — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<{ teacherId, teacherName, enrollmentStatus, enrolledAt, branding: TeacherBrandingSummary? }>` |

Lists all teachers the student is or has been enrolled with. Includes branding summary for quick client-side teacher switching.

---

### GET /api/v1/students/me/courses — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<CourseProgressResponse>` — enrolled/purchased courses with progress |

---

### GET /api/v1/students/me/exam-attempts — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `?teacherId=` (optional filter) |
| **Response** | `200 Page<ExamAttemptSummaryResponse>` |

---

### GET /api/v1/students/me/feedback — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<FeedbackResponse>` — feedback given by teachers to this student |

---

## 6. Teachers — `/api/v1/teachers`

### GET /api/v1/teachers — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `?subjectId=&search=&page=&size=` |
| **Response** | `200 Page<TeacherSummaryResponse>` — only APPROVED teachers |

---

### GET /api/v1/teachers/{id} — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 TeacherPublicResponse` |
| **Errors** | `404 NOT_FOUND` |

---

### GET /api/v1/teachers/me — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 TeacherProfileResponse` |

---

### PUT /api/v1/teachers/me — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ bio?, profileImage?, qualifications?, experienceYears?, timezone? }` |
| **Response** | `200 TeacherProfileResponse` |

---

### GET /api/v1/teachers/me/subjects — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 List<SubjectResponse>` |

---

### POST /api/v1/teachers/me/subjects/{subjectId} — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `201` |
| **Errors** | `409 CONFLICT` — already assigned |

---

### DELETE /api/v1/teachers/me/subjects/{subjectId} — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` |

---

### GET /api/v1/teachers/me/lessons — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<LessonResponse>` — teacher's own live lessons |

---

### GET /api/v1/teachers/me/students — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<StudentSummaryResponse>` |

After V18, also returns enrollment status from `teacher_students`.

---

### GET /api/v1/teachers/{id}/availability — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 { weekly: List<AvailabilityWindow>, exceptions: List<AvailabilityException> }` |

---

### GET /api/v1/teachers/me/availability — EXISTING

### POST /api/v1/teachers/me/availability — EXISTING

### PUT /api/v1/teachers/me/availability/{id} — EXISTING

### DELETE /api/v1/teachers/me/availability/{id} — EXISTING

### GET /api/v1/teachers/me/availability/exceptions — EXISTING

### POST /api/v1/teachers/me/availability/exceptions — EXISTING

### DELETE /api/v1/teachers/me/availability/exceptions/{id} — EXISTING

All require TEACHER auth. See existing `TeacherAvailabilityController`.

---

### GET /api/v1/teachers/me/earnings — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { totalEarnings, pendingPayout, paidOut, currency }` |

---

### GET /api/v1/teachers/me/earnings/lessons — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<LessonEarningResponse>` |

---

### GET /api/v1/teachers/me/payouts — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<PayoutResponse>` |

---

### GET /api/v1/teachers/{teacherProfileId}/reviews — EXISTING

### GET /api/v1/teachers/{teacherProfileId}/reviews/summary — EXISTING

### POST /api/v1/teachers/{teacherProfileId}/reviews — EXISTING

STUDENT only for POST. See existing `ReviewController`.

---

### GET /api/v1/teachers/{teacherId}/branding — NEW

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 TeacherBrandingResponse` or `204 No Content` if no branding configured |
| **Errors** | `404 NOT_FOUND` — teacher does not exist |

---

### PUT /api/v1/branding/me — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ logoUrl?, bannerUrl?, primaryColor?, secondaryColor?, accentColor?, tagline?, customDomain? }` |
| **Response** | `200 TeacherBrandingResponse` |
| **Notes** | Upsert — creates the `teacher_branding` row if it does not exist. `auditLogService.log(BRANDING_UPDATED)` on save. |

---

### GET /api/v1/teachers/{teacherId}/subscription-plans — NEW

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 List<SubscriptionPlanResponse>` — only ACTIVE plans for this teacher |
| **Errors** | `404 NOT_FOUND` |

---

### GET /api/v1/teachers/me/subscription-plans — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 List<SubscriptionPlanResponse>` — own plans including INACTIVE |

---

### POST /api/v1/teachers/me/subscription-plans — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ name, description?, price, currency, durationDays, lessonCredits }` |
| **Response** | `201 SubscriptionPlanResponse` |
| **Errors** | `409 CONFLICT` — plan with this name already exists for this teacher; `400 BAD_REQUEST` — price must be > 0 |
| **Notes** | `teacherId` derived from JWT. Only APPROVED teachers may create plans. |

---

### PUT /api/v1/teachers/me/subscription-plans/{planId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ name?, description?, price?, currency?, durationDays?, lessonCredits?, status? }` |
| **Response** | `200 SubscriptionPlanResponse` |
| **Errors** | `403 FORBIDDEN` — plan belongs to another teacher; `404 NOT_FOUND` |
| **Notes** | Deactivating an ACTIVE plan does not cancel existing subscriptions. |

---

### DELETE /api/v1/teachers/me/subscription-plans/{planId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` — sets `status = INACTIVE` (soft deactivation) |
| **Errors** | `403 FORBIDDEN`, `409 CONFLICT` — plan has active subscriptions |

---

### GET /api/v1/teachers/{teacherId}/courses — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) |
| **Request** | `?page=&size=` |
| **Response** | `200 Page<CourseSummaryResponse>` — only PUBLISHED courses |
| **Errors** | `403 FORBIDDEN` — not enrolled; `404 NOT_FOUND` |

---

### GET /api/v1/teachers/me/courses — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<CourseResponse>` — own courses (all statuses) |

---

---

## 7. Parents — `/api/v1/parents`

All endpoints in this group are **NEW**. All require PARENT role unless noted.

### GET /api/v1/parents/me — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 { id, userId, profileImage, timezone, preferredLanguage, phoneNumber, user: { fullName, email } }` |

---

### PUT /api/v1/parents/me — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Request** | `{ profileImage?, timezone?, preferredLanguage?, phoneNumber? }` |
| **Response** | `200 ParentProfileResponse` |

---

### GET /api/v1/parents/me/children — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 List<LinkedStudentResponse>` — `{ studentId, fullName, avatarUrl, linkStatus, linkedAt }` |

---

### POST /api/v1/parents/me/children — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Request** | `{ studentEmail }` — identifies the student account to link |
| **Response** | `201 { parentStudentId, studentId, studentName, status }` |
| **Errors** | `404 NOT_FOUND` — no student account with that email; `409 CONFLICT` — already linked; `400 BAD_REQUEST` — cannot link to a non-student account |
| **Notes** | Does not require student confirmation in this design; admin can review and remove links. |

---

### DELETE /api/v1/parents/me/children/{studentId} — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `204 No Content` — sets `parent_students.status = REMOVED` |
| **Errors** | `404 NOT_FOUND` — link does not exist |

---

### GET /api/v1/parents/me/children/{studentId}/progress — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 { enrolledTeachers: List<TeacherProgressSummary>, courseProgress: List<CourseProgressSummary> }` |
| **Errors** | `403 FORBIDDEN` — no ACTIVE link to this student |

---

### GET /api/v1/parents/me/children/{studentId}/teachers — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 List<TeacherSummaryResponse>` — teachers the child is enrolled with |
| **Errors** | `403 FORBIDDEN` |

---

### GET /api/v1/parents/me/children/{studentId}/courses — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 Page<CourseProgressResponse>` |
| **Errors** | `403 FORBIDDEN` |

---

### GET /api/v1/parents/me/children/{studentId}/upcoming-lessons — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 Page<LessonResponse>` — upcoming live lessons |
| **Errors** | `403 FORBIDDEN` |

---

### GET /api/v1/parents/me/children/{studentId}/exam-results — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 Page<ExamAttemptSummaryResponse>` — only GRADED or SUBMITTED attempts |
| **Errors** | `403 FORBIDDEN` |

---

### GET /api/v1/parents/me/children/{studentId}/feedback — NEW

| | |
|---|---|
| **Auth** | PARENT |
| **Response** | `200 Page<FeedbackResponse>` — non-private feedback only (`is_private = FALSE`) |
| **Errors** | `403 FORBIDDEN` |

---

## 8. Enrollment — `/api/v1/enrollment`

All endpoints are **NEW**. These create and manage `teacher_students` rows.

### POST /api/v1/enrollment — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ teacherId }` |
| **Response** | `201 { enrollmentId, teacherId, studentId, status, enrolledAt }` |
| **Errors** | `404 NOT_FOUND` — teacher not found; `400 BAD_REQUEST` — teacher not APPROVED; `409 CONFLICT` — already enrolled (ACTIVE) |
| **Notes** | If a WITHDRAWN or SUSPENDED record exists, it is updated to ACTIVE. Audit: `ENROLLMENT_CREATED`. |

---

### DELETE /api/v1/enrollment/{teacherId} — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `204 No Content` — sets `status = WITHDRAWN`, `withdrawn_at = now()` |
| **Errors** | `404 NOT_FOUND` — no ACTIVE enrollment found |
| **Notes** | Audit: `ENROLLMENT_WITHDRAWN`. Does not invalidate existing subscriptions or course progress. |

---

### GET /api/v1/enrollment/{teacherId} — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { teacherId, status, enrolledAt, withdrawnAt }` |
| **Errors** | `404 NOT_FOUND` — no enrollment record |

---

---

## 9. Courses — `/api/v1/courses`

All endpoints are **NEW**.

### POST /api/v1/courses — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title, description?, thumbnailUrl?, price, currency?, level?, language? }` |
| **Response** | `201 CourseResponse` |
| **Notes** | `teacherId` derived from JWT; teacher must be APPROVED. Audit: `COURSE_PUBLISHED` on first publish. |

---

### GET /api/v1/courses/{courseId} — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own) |
| **Request** | Includes units and recorded lesson summaries |
| **Response** | `200 CourseDetailResponse { id, teacherId, title, description, units: List<UnitResponse>, status }` |
| **Errors** | `403 FORBIDDEN`, `404 NOT_FOUND` |

---

### PUT /api/v1/courses/{courseId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title?, description?, thumbnailUrl?, price?, currency?, level?, language?, estimatedDurationMinutes? }` |
| **Response** | `200 CourseResponse` |
| **Errors** | `403 FORBIDDEN` — not owner; `404 NOT_FOUND` |

---

### POST /api/v1/courses/{courseId}/publish — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "PUBLISHED" }` |
| **Errors** | `400 BAD_REQUEST` — course has no published units; `403 FORBIDDEN` |
| **Notes** | Audit: `COURSE_PUBLISHED`. |

---

### POST /api/v1/courses/{courseId}/archive — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "ARCHIVED" }` |
| **Notes** | Audit: `COURSE_UNPUBLISHED`. Students with active access retain it. |

---

### DELETE /api/v1/courses/{courseId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` — sets `deleted_at` |
| **Errors** | `403 FORBIDDEN`, `409 CONFLICT` — course has active purchases |

---

### POST /api/v1/courses/{courseId}/purchase — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ gatewayId? }` |
| **Response** | `201 { paymentId, courseId, redirectUrl? }` — redirectUrl for hosted payment gateway flows |
| **Errors** | `409 CONFLICT` — already purchased; `400 BAD_REQUEST` — course not published |
| **Notes** | Creates a `course_purchases` row (status=PENDING) and a `payments` row (status=PENDING). Payment activation happens via webhook. |

---

---

## 10. Units — `/api/v1/courses/{courseId}/units` and `/api/v1/units`

All endpoints are **NEW**.

### GET /api/v1/courses/{courseId}/units — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own) |
| **Response** | `200 List<UnitResponse>` ordered by `position` |

---

### POST /api/v1/courses/{courseId}/units — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title, description?, position? }` |
| **Response** | `201 UnitResponse` |
| **Errors** | `403 FORBIDDEN`, `404 NOT_FOUND` |

---

### PUT /api/v1/units/{unitId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title?, description?, status? }` |
| **Response** | `200 UnitResponse` |

---

### DELETE /api/v1/units/{unitId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` — sets `deleted_at` |

---

### PATCH /api/v1/courses/{courseId}/units/reorder — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ positions: [{ unitId, position }] }` |
| **Response** | `200 List<UnitResponse>` |

---

---

## 11. Recorded Lessons — `/api/v1/units/{unitId}/lessons` and `/api/v1/recorded-lessons`

All endpoints are **NEW**. "Lessons" here means LMS recorded content (spec: **Lessons**), not live sessions.

### GET /api/v1/units/{unitId}/lessons — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated, `is_free_preview` bypasses for public preview) or TEACHER (own) |
| **Response** | `200 List<RecordedLessonSummaryResponse>` |

---

### POST /api/v1/units/{unitId}/lessons — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title, description?, position?, isFreePreview? }` |
| **Response** | `201 RecordedLessonResponse` |

---

### GET /api/v1/recorded-lessons/{lessonId} — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated, or free-preview) or TEACHER (own) |
| **Response** | `200 RecordedLessonDetailResponse { id, title, video?, files: [], exams: [] }` |

---

### PUT /api/v1/recorded-lessons/{lessonId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title?, description?, position?, isFreePreview?, status? }` |
| **Response** | `200 RecordedLessonResponse` |

---

### DELETE /api/v1/recorded-lessons/{lessonId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` — sets `deleted_at` |

---

### PATCH /api/v1/units/{unitId}/lessons/reorder — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ positions: [{ lessonId, position }] }` |
| **Response** | `200 List<RecordedLessonSummaryResponse>` |

---

---

## 12. Videos — `/api/v1/recorded-lessons/{lessonId}/video`

All endpoints are **NEW**.

### POST /api/v1/recorded-lessons/{lessonId}/video — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | Multipart form upload: `file` (video), `title?`, or JSON: `{ storageKey, title?, durationSeconds? }` for direct S3 upload |
| **Response** | `201 VideoResponse { id, recordedLessonId, storageKey, processingStatus: "PENDING" }` |
| **Errors** | `409 CONFLICT` — lesson already has a video (use PUT to replace) |

---

### PUT /api/v1/recorded-lessons/{lessonId}/video — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | Same as POST |
| **Response** | `200 VideoResponse` |

---

### GET /api/v1/recorded-lessons/{lessonId}/video — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own) |
| **Response** | `200 VideoResponse { id, storageUrl, thumbnailUrl, durationSeconds, processingStatus }` |
| **Notes** | `storageUrl` may be a time-limited presigned S3 URL. |

---

### DELETE /api/v1/recorded-lessons/{lessonId}/video — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` |

---

---

## 13. Lesson Files — `/api/v1/recorded-lessons/{lessonId}/files`

All endpoints are **NEW**. These are supplementary materials for recorded lessons (spec: **LessonFiles**). Note: existing `lesson_materials` endpoints at `/api/v1/lessons/{lessonId}/materials` are for live session materials and remain unchanged.

### GET /api/v1/recorded-lessons/{lessonId}/files — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own) |
| **Response** | `200 List<LessonFileResponse>` ordered by `position` |

---

### POST /api/v1/recorded-lessons/{lessonId}/files — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | Multipart: `file`, `description?`, `position?` |
| **Response** | `201 LessonFileResponse` |

---

### DELETE /api/v1/lesson-files/{fileId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` |

---

---

## 14. Exams — `/api/v1/exams`

All endpoints are **NEW**.

### POST /api/v1/exams — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title, description?, examType, scope, recordedLessonId? \| unitId? \| courseId?, durationMinutes?, passScore?, maxAttempts?, deadlineAt? }` |
| **Response** | `201 ExamResponse` |
| **Notes** | `teacherId` derived from JWT. `scope` determines which of `recordedLessonId`, `unitId`, `courseId` is required. Audit: `EXAM_PUBLISHED` on publish. |

---

### GET /api/v1/exams/{examId} — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own) |
| **Response** | `200 ExamResponse { id, title, examType, scope, questions: List<QuestionResponse> }` |
| **Notes** | `answers[].isCorrect` stripped from student responses. |

---

### PUT /api/v1/exams/{examId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title?, description?, durationMinutes?, passScore?, maxAttempts?, deadlineAt?, status? }` |
| **Response** | `200 ExamResponse` |
| **Errors** | `400 BAD_REQUEST` — cannot change scope/type once published |

---

### DELETE /api/v1/exams/{examId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` — sets `deleted_at` |
| **Errors** | `409 CONFLICT` — exam has in-progress attempts |

---

### POST /api/v1/exams/{examId}/publish — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "PUBLISHED" }` |
| **Errors** | `400 BAD_REQUEST` — no questions added |
| **Notes** | Audit: `EXAM_PUBLISHED`. |

---

### GET /api/v1/teachers/{teacherId}/exams — NEW

| | |
|---|---|
| **Auth** | STUDENT (enrollment-gated) or TEACHER (own, use `/api/v1/teachers/me/exams`) |
| **Response** | `200 Page<ExamSummaryResponse>` — only PUBLISHED for students |

---

### GET /api/v1/teachers/me/exams — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<ExamResponse>` — all statuses |

---

### POST /api/v1/exams/{examId}/questions — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ questionText, questionType, position?, scorePoints?, explanation?, answers: [{ answerText, isCorrect, position? }] }` |
| **Response** | `201 QuestionResponse` |

---

### PUT /api/v1/exam-questions/{questionId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ questionText?, questionType?, position?, scorePoints?, explanation? }` |
| **Response** | `200 QuestionResponse` |

---

### DELETE /api/v1/exam-questions/{questionId} — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` |

---

### POST /api/v1/exams/{examId}/attempt — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `201 ExamAttemptResponse { id, examId, startedAt, timeLimitSeconds?, questions: List<QuestionResponse> }` |
| **Errors** | `403 FORBIDDEN` — not enrolled; `400 BAD_REQUEST` — exceeded max attempts, past deadline, or exam not published |
| **Notes** | Server records `started_at`; for TIMED exams, `time_limit_seconds` is copied from the exam. |

---

### POST /api/v1/exam-attempts/{attemptId}/submit — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ answers: [{ questionId, selectedAnswerId? \| textAnswer? }] }` |
| **Response** | `200 ExamAttemptResultResponse { id, status: "GRADED", score, passed, answers: List<AnswerFeedback> }` |
| **Errors** | `400 BAD_REQUEST` — attempt already submitted or timed out |
| **Notes** | Auto-grades choice questions immediately. TEXT-type questions may need teacher manual grading. Audit: `EXAM_ATTEMPT_GRADED`. |

---

### GET /api/v1/exam-attempts/{attemptId} — NEW

| | |
|---|---|
| **Auth** | STUDENT (own) or TEACHER (for their exam) |
| **Response** | `200 ExamAttemptDetailResponse` — includes score, passed, per-question feedback |

---

### GET /api/v1/exams/{examId}/attempts — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 Page<ExamAttemptSummaryResponse>` — all student attempts for this exam |

---

---

## 15. Live Lessons — `/api/v1/lessons`

These endpoints manage the existing `lessons` table (spec: **LiveLessons**). All are **EXISTING** unless noted.

### GET /api/v1/lessons — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Request** | `?teacherId=&subjectId=&status=&startAfter=&page=&size=` |
| **Response** | `200 Page<LessonResponse>` |

---

### GET /api/v1/lessons/{id} — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 LessonResponse` |

---

### POST /api/v1/lessons — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ subjectId, title, description?, startAt, endAt, timezone, price, currency?, capacity, lessonType }` |
| **Response** | `201 LessonResponse` |

---

### PUT /api/v1/lessons/{id} — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ title?, description?, startAt?, endAt?, price?, capacity?, lessonType? }` |
| **Response** | `200 LessonResponse` |
| **Errors** | `403 FORBIDDEN` — not owner; `400 BAD_REQUEST` — cannot edit LIVE/COMPLETED lesson |

---

### DELETE /api/v1/lessons/{id} — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `204 No Content` |
| **Errors** | `409 CONFLICT` — lesson has confirmed bookings |

---

### POST /api/v1/lessons/{id}/start — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "LIVE" }` |

---

### POST /api/v1/lessons/{id}/complete — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "COMPLETED" }` |

---

### POST /api/v1/lessons/{id}/cancel — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { status: "CANCELLED" }` |

---

### GET /api/v1/lessons/{id}/zoom/join — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { joinUrl }` |

---

### GET /api/v1/lessons/{id}/zoom/start — EXISTING

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 { startUrl }` — decrypted start URL |

---

### POST /api/v1/lessons/{id}/zoom/signature — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | `{ role }` — 0 = attendee, 1 = host |
| **Response** | `200 { signature, sdkKey, meetingNumber }` |

---

### GET /api/v1/lessons/{lessonId}/materials — EXISTING

### POST /api/v1/lessons/{lessonId}/materials — EXISTING

### DELETE /api/v1/lessons/{lessonId}/materials/{materialId} — EXISTING

Existing `LessonMaterialController`; files attached to live sessions.

---

### POST /api/v1/lessons/{id}/attendance — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `201 { attendanceId, joinedAt }` |
| **Notes** | Records `joined_at`. Called from client on Zoom join event or SDK callback. Idempotent. |

---

### PUT /api/v1/lessons/{id}/attendance/leave — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { leftAt, durationMinutes }` |
| **Notes** | Records `left_at`; computes `duration_minutes`. |

---

### GET /api/v1/lessons/{id}/attendance — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Response** | `200 List<LessonAttendanceResponse>` |

---

---

## 16. Bookings — `/api/v1/bookings`

All **EXISTING**.

### POST /api/v1/bookings — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ lessonId }` |
| **Response** | `201 BookingResponse` |
| **Errors** | `409 CONFLICT` — already booked; `400 BAD_REQUEST` — lesson full or not SCHEDULED |

---

### GET /api/v1/bookings/{id} — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated (service checks ownership) |
| **Response** | `200 BookingResponse` |

---

### GET /api/v1/bookings/me — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `200 Page<BookingResponse>` |

---

### POST /api/v1/bookings/{id}/cancel — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 { status: "CANCELLED" }` |

---

---

## 17. Subscriptions — `/api/v1/subscription-plans` and `/api/v1/subscriptions`

### GET /api/v1/subscription-plans — EXISTING · MODIFIED

| | |
|---|---|
| **Auth** | None |
| **Request** | `?teacherId=` **(new required filter after V20)** |
| **Response** | `200 List<SubscriptionPlanResponse>` — ACTIVE plans for the given teacher |
| **Notes** | Without `teacherId`, returns empty list after V20 (all plans are teacher-scoped). The admin path continues to manage individual plans. |

---

### GET /api/v1/subscription-plans/{id} — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Response** | `200 SubscriptionPlanResponse` |

---

### POST /api/v1/subscriptions — EXISTING · MODIFIED

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ planId, gatewayId? }` — `teacherId` no longer in body; derived from `plan.teacher_id` |
| **Response** | `201 { subscriptionId, paymentId, redirectUrl? }` |
| **Errors** | `409 CONFLICT` — already has ACTIVE subscription to this plan; `400 BAD_REQUEST` — plan not ACTIVE; `403 FORBIDDEN` — student not enrolled with this teacher |
| **Notes** | **MODIFIED**: enrollment check added. Auto-enrolls student if creating first subscription with teacher (optional product decision). Payment activated on webhook. |

---

### GET /api/v1/subscriptions/me — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `?teacherId=` (optional filter) |
| **Response** | `200 { active: List<StudentSubscriptionResponse>, expiringSoon: List<...> }` |

---

### GET /api/v1/subscriptions/me/history — EXISTING

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<StudentSubscriptionResponse>` |

---

---

## 18. Payments — `/api/v1/payments`

### GET /api/v1/payments/{id} — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated (service verifies ownership) |
| **Response** | `200 PaymentResponse` |

---

### GET /api/v1/payments/me — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Response** | `200 Page<PaymentResponse>` — own payment history |

---

### POST /api/v1/payments/webhooks/{provider} — EXISTING

| | |
|---|---|
| **Auth** | None (signature verified in service) |
| **Request** | Raw gateway webhook payload |
| **Response** | `200` on success; `400` if signature invalid |
| **Notes** | Idempotent via `webhook_events` table. Activates the subscription or course purchase on `PAID` status. |

---

### GET /api/v1/payments/mock-callback — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Notes** | Dev-only mock gateway callback; not for production |

---

### GET /api/v1/payments/failed — EXISTING

| | |
|---|---|
| **Auth** | None |
| **Notes** | Dev-only mock failure page |

---

---

## 19. Notifications — `/api/v1/notifications`

All **EXISTING**.

### GET /api/v1/notifications — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `200 Page<NotificationResponse>` |

---

### GET /api/v1/notifications/unread-count — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `200 { count }` |

---

### PUT /api/v1/notifications/{id}/read — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `200` |

---

### PUT /api/v1/notifications/read-all — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `200` |

---

### DELETE /api/v1/notifications/{id} — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Response** | `204 No Content` |

---

---

## 20. AI Assistant — `/api/v1/ai`

All **EXISTING**. See `com.jana.ai.AiController`.

### GET /api/v1/ai/conversations — EXISTING

### POST /api/v1/ai/conversations — EXISTING

### GET /api/v1/ai/conversations/{id} — EXISTING

### POST /api/v1/ai/conversations/{id}/messages — EXISTING

### DELETE /api/v1/ai/conversations/{id} — EXISTING

### POST /api/v1/ai/lessons/{lessonId}/summarize — EXISTING

### POST /api/v1/ai/lessons/{lessonId}/practice-questions — EXISTING

All require authentication. AI is backed by Gemini through the backend only. Daily limits enforced: 20 messages (non-subscribed), 100 messages (subscribed). See `application.yml`.

---

---

## 21. Subjects — `/api/v1/subjects`

All **EXISTING**.

### GET /api/v1/subjects — EXISTING

### GET /api/v1/subjects/{id} — EXISTING

### GET /api/v1/subjects/{id}/teachers — EXISTING

---

---

## 22. Upload — `/api/v1/upload`

### POST /api/v1/upload — EXISTING

| | |
|---|---|
| **Auth** | Any authenticated |
| **Request** | Multipart: `file` |
| **Response** | `200 { fileUrl }` |
| **Notes** | Currently stores to local filesystem. After S3 migration, `fileUrl` will be a presigned or public S3 URL. Max 10 MB; will increase for video uploads. |

---

---

## 23. Feedback — `/api/v1/feedback`

All **NEW**. See `feedback` table in §4.24 of [03-database-erd.md](03-database-erd.md). Teacher-to-student direction only.

### POST /api/v1/feedback — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `{ studentId, content, liveLessonId?, examAttemptId?, isPrivate? }` |
| **Response** | `201 FeedbackResponse` |
| **Errors** | `403 FORBIDDEN` — student not enrolled with this teacher; `404 NOT_FOUND` |

---

### GET /api/v1/feedback/{feedbackId} — NEW

| | |
|---|---|
| **Auth** | TEACHER (own) or STUDENT (own received) |
| **Response** | `200 FeedbackResponse` |

---

### PUT /api/v1/feedback/{feedbackId} — NEW

| | |
|---|---|
| **Auth** | TEACHER (own only) |
| **Request** | `{ content?, isPrivate? }` |
| **Response** | `200 FeedbackResponse` |

---

### DELETE /api/v1/feedback/{feedbackId} — NEW

| | |
|---|---|
| **Auth** | TEACHER (own only) |
| **Response** | `204 No Content` |

---

### GET /api/v1/students/{studentId}/feedback — NEW

| | |
|---|---|
| **Auth** | TEACHER |
| **Request** | `?liveLessonId=&examAttemptId=` optional filters |
| **Response** | `200 Page<FeedbackResponse>` — feedback given by this teacher to this student |
| **Errors** | `403 FORBIDDEN` — student not enrolled with this teacher |

---

---

## 24. Messaging — `/api/v1/conversations`

All **NEW**. Includes both REST (history/management) and WebSocket (real-time delivery) components.

### GET /api/v1/conversations — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER |
| **Response** | `200 Page<ConversationResponse { id, teacherId, studentId, lastMessage, lastMessageAt, unreadCount }>` |

---

### GET /api/v1/conversations/{conversationId} — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER (must be participant) |
| **Response** | `200 ConversationResponse` |
| **Errors** | `403 FORBIDDEN` — not a participant |

---

### GET /api/v1/conversations/{conversationId}/messages — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER (participant) |
| **Request** | `?page=&size=&before=` (cursor-based for real-time continuity) |
| **Response** | `200 Page<MessageResponse>` ordered `created_at DESC` |

---

### POST /api/v1/conversations/{conversationId}/messages — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER (participant) |
| **Request** | `{ content, messageType?, fileUrl? }` |
| **Response** | `201 MessageResponse` |
| **Notes** | Also broadcasts message via WebSocket to the other participant's user queue. Updates `last_message_at` and `unread_count`. |

---

### POST /api/v1/conversations — NEW

| | |
|---|---|
| **Auth** | STUDENT |
| **Request** | `{ teacherId }` |
| **Response** | `201 ConversationResponse` or `200` if conversation already exists |
| **Errors** | `403 FORBIDDEN` — not enrolled with this teacher |

---

### PUT /api/v1/conversations/{conversationId}/messages/{messageId}/read — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER (participant) |
| **Response** | `200` — marks message as read; decrements `unread_count` |

---

### DELETE /api/v1/conversations/{conversationId}/messages/{messageId} — NEW

| | |
|---|---|
| **Auth** | STUDENT or TEACHER (message sender only) |
| **Response** | `204 No Content` — sets `deleted_at`; content replaced with null |

---

### WebSocket Endpoint — NEW

**Upgrade:** `GET /ws` with `Authorization: Bearer <access_token>` header or `?token=<access_token>` query param.

**Protocol:** STOMP over WebSocket.

**Client subscriptions:**

| Destination | Description |
|---|---|
| `/user/queue/messages` | Real-time incoming messages for the authenticated user |
| `/user/queue/errors` | Delivery errors and system notices |

**Client send destinations:**

| Destination | Payload | Description |
|---|---|---|
| `/app/conversations/{conversationId}/send` | `{ content, messageType?, fileUrl? }` | Send a message; server validates participation |
| `/app/conversations/{conversationId}/typing` | `{ typing: true\|false }` | Typing indicator (not persisted) |
| `/app/conversations/{conversationId}/read/{messageId}` | `{}` | Mark message as read (same as REST endpoint) |

**Inbound message frame (server → client):**

```json
{
  "type": "MESSAGE",
  "conversationId": "uuid",
  "message": {
    "id": "uuid",
    "senderId": "uuid",
    "senderName": "string",
    "content": "string",
    "messageType": "TEXT",
    "fileUrl": null,
    "createdAt": "2025-01-01T12:00:00Z"
  }
}
```

**Typing indicator frame:**

```json
{
  "type": "TYPING",
  "conversationId": "uuid",
  "senderId": "uuid",
  "typing": true
}
```

**Configuration notes:**
- Requires `spring-boot-starter-websocket` dependency (not yet added; see [00-current-state.md §7](00-current-state.md)).
- Use STOMP `SimpleBroker` for single-instance; replace with Redis-backed broker when scaling horizontally.
- WebSocket upgrade endpoint added to `SecurityConfig` permit-all with token validation in the STOMP handshake interceptor.

---

---

## 25. Admin — `/api/v1/admin`

All paths require `ADMIN` role (enforced at `HttpSecurity` level). Audit log entries (`auditLogService.log(...)`) are required for all state-change operations.

### Users

#### GET /api/v1/admin/users — EXISTING

| **Request** | `?role=&status=&search=&page=&size=` |
|---|---|
| **Response** | `200 Page<AdminUserResponse>` |

#### GET /api/v1/admin/users/{id} — EXISTING

| **Response** | `200 AdminUserResponse` |
|---|---|

#### PUT /api/v1/admin/users/{id}/role — EXISTING

| **Request** | `{ role }` |
|---|---|
| **Notes** | Audit: `USER_ROLE_CHANGED` |

#### PUT /api/v1/admin/users/{id}/status — EXISTING

| **Request** | `{ status }` |
|---|---|
| **Notes** | Audit: `USER_STATUS_CHANGED` |

#### PUT /api/v1/admin/teachers/{id}/approve — EXISTING

| **Notes** | Sets `teacher_profiles.approval_status = APPROVED`. Audit: `TEACHER_APPROVED` |
|---|---|

---

### Parents (all NEW)

#### GET /api/v1/admin/parents — NEW

| **Response** | `200 Page<AdminParentResponse>` |
|---|---|

#### GET /api/v1/admin/parents/{id} — NEW

#### PUT /api/v1/admin/parents/{id}/status — NEW

| **Notes** | Suspend or activate a parent account. Audit: `USER_STATUS_CHANGED` |
|---|---|

#### GET /api/v1/admin/parent-students — NEW

| **Request** | `?parentId=&studentId=&status=` |
|---|---|
| **Response** | `200 Page<ParentStudentLinkResponse>` |

#### DELETE /api/v1/admin/parent-students/{id} — NEW

| **Notes** | Remove a parent-student link. Audit. |
|---|---|

---

### Enrollments (all NEW)

#### GET /api/v1/admin/enrollments — NEW

| **Request** | `?teacherId=&studentId=&status=` |
|---|---|
| **Response** | `200 Page<EnrollmentResponse>` |

#### PATCH /api/v1/admin/enrollments/{id}/status — NEW

| **Request** | `{ status }` — only `SUSPENDED` or `ACTIVE` |
|---|---|
| **Notes** | Audit: `ENROLLMENT_WITHDRAWN` or state change. |

---

### Teacher Branding (all NEW)

#### GET /api/v1/admin/teachers/{teacherId}/branding — NEW

#### PUT /api/v1/admin/teachers/{teacherId}/branding — NEW

| **Request** | Same as `PUT /api/v1/branding/me` |
|---|---|
| **Notes** | Admin override of teacher branding. Audit: `BRANDING_UPDATED`. |

#### DELETE /api/v1/admin/teachers/{teacherId}/branding — NEW

---

### Subscription Plans

#### GET /api/v1/admin/subscription-plans — EXISTING · MODIFIED

| **Request** | `?teacherId=&status=` |
|---|---|
| **Response** | `200 Page<SubscriptionPlanResponse>` — now teacher-scoped |

#### POST /api/v1/admin/subscription-plans — EXISTING · MODIFIED

| **Request** | `{ teacherId, name, description?, price, currency?, durationDays, lessonCredits }` — `teacherId` now required |
|---|---|
| **Notes** | Audit: plan creation. |

#### PUT /api/v1/admin/subscription-plans/{id} — EXISTING

#### DELETE /api/v1/admin/subscription-plans/{id} — EXISTING

| **Notes** | Deactivates plan; does not cancel existing subscriptions. |
|---|---|

---

### Payment Gateways (all NEW)

#### GET /api/v1/admin/payment-gateways — NEW

| **Response** | `200 List<PaymentGatewayResponse>` — `config` field excluded |
|---|---|

#### POST /api/v1/admin/payment-gateways — NEW

| **Request** | `{ name, displayName, providerKey, config?, supportedCurrencies?, isActive, isDefault? }` |
|---|---|
| **Notes** | Audit: `PAYMENT_GATEWAY_CREATED`. `config` is stored encrypted. |

#### PUT /api/v1/admin/payment-gateways/{id} — NEW

| **Request** | `{ displayName?, config?, isActive?, isDefault?, supportedCurrencies? }` |
|---|---|
| **Notes** | Audit: `PAYMENT_GATEWAY_UPDATED`. Setting `isDefault=true` clears the flag on other rows. |

#### DELETE /api/v1/admin/payment-gateways/{id} — NEW

| **Notes** | Deactivates gateway; rejects if it has PENDING payments. Audit. |
|---|---|

---

### Courses (all NEW)

#### GET /api/v1/admin/courses — NEW

| **Request** | `?teacherId=&status=&page=&size=` |
|---|---|
| **Response** | `200 Page<CourseResponse>` |

#### GET /api/v1/admin/courses/{courseId} — NEW

#### PUT /api/v1/admin/courses/{courseId}/status — NEW

| **Request** | `{ status }` |
|---|---|
| **Notes** | Admin override for course status. Audit. |

---

### Exams (all NEW)

#### GET /api/v1/admin/exams — NEW

| **Request** | `?teacherId=&status=` |
|---|---|
| **Response** | `200 Page<ExamResponse>` |

---

### Live Lessons

#### GET /api/v1/admin/lessons — NEW

| **Request** | `?teacherId=&status=&startAfter=` |
|---|---|
| **Response** | `200 Page<LessonResponse>` |

---

### Transactions

#### GET /api/v1/admin/payments — NEW

| **Request** | `?userId=&teacherId=&status=&gatewayId=&page=&size=` |
|---|---|
| **Response** | `200 Page<AdminPaymentResponse>` |

---

### Reviews

#### GET /api/v1/admin/reviews — EXISTING

#### DELETE /api/v1/admin/reviews/{reviewId} — EXISTING

---

### Notifications

#### POST /api/v1/admin/notifications/broadcast — EXISTING

| **Request** | `{ title, body, imageUrl?, actionType?, actionValue?, roles: ["STUDENT", "TEACHER"] }` |
|---|---|
| **Response** | `200 { sentCount }` |

---

### Payouts

#### GET /api/v1/admin/payouts — EXISTING

#### POST /api/v1/admin/payouts — EXISTING

#### PUT /api/v1/admin/payouts/{id}/status — EXISTING

#### GET /api/v1/admin/payouts/teacher/{teacherProfileId}/earnings — EXISTING

#### GET /api/v1/admin/payouts/teacher/{teacherProfileId}/lessons — EXISTING

---

### Subjects

#### GET /api/v1/admin/subjects — EXISTING

#### POST /api/v1/admin/subjects — EXISTING

#### PUT /api/v1/admin/subjects/{id} — EXISTING

#### DELETE /api/v1/admin/subjects/{id} — EXISTING

---

### Materials

#### DELETE /api/v1/admin/materials/{id} — EXISTING

---

### Reports (all NEW)

#### GET /api/v1/admin/reports/overview — NEW

| **Response** | `200 { totalUsers, totalTeachers, totalStudents, totalRevenue, activeSubscriptions, activeCourses }` |
|---|---|

#### GET /api/v1/admin/reports/revenue — NEW

| **Request** | `?from=&to=&teacherId=` |
|---|---|
| **Response** | `200 { totalRevenue, byGateway: [], byTeacher: [], timeline: [] }` |

---

### Audit Logs

#### GET /api/v1/admin/audit-logs — EXISTING

| **Request** | `?actorId=&action=&entityType=&entityId=&from=&to=&page=&size=` |
|---|---|
| **Response** | `200 Page<AuditLogResponse>` |

---

---

## 26. Zoom Webhooks

### POST /api/v1/zoom/webhooks — EXISTING

| | |
|---|---|
| **Auth** | None (HMAC-SHA256 signature verified in `ZoomWebhookController`) |
| **Request** | Zoom webhook payload |
| **Response** | `200` |
| **Notes** | Handles `meeting.started`, `meeting.ended`, `meeting.participant_joined`, `meeting.participant_left`. Updates `zoom_meetings.meeting_status`. |

---

---

## 27. Summary: EXISTING vs NEW vs MODIFIED

| Group | EXISTING | NEW | MODIFIED |
|---|---|---|---|
| Auth | 9 | 0 | 0 |
| Users (device tokens) | 2 | 0 | 0 |
| Students | 5 | 5 | 0 |
| Teachers | ~30 | 7 | 1 |
| Parents | 0 | 9 | 0 |
| Enrollment | 0 | 3 | 0 |
| Courses | 0 | 7 | 0 |
| Units | 0 | 5 | 0 |
| Recorded Lessons | 0 | 7 | 0 |
| Videos | 0 | 4 | 0 |
| Lesson Files | 0 | 3 | 0 |
| Exams | 0 | 11 | 0 |
| Live Lessons | 14 | 3 | 0 |
| Bookings | 4 | 0 | 0 |
| Subscriptions | 5 | 3 | 2 |
| Payments | 4 | 1 | 0 |
| Notifications | 5 | 0 | 0 |
| AI | 7 | 0 | 0 |
| Subjects | 3 | 0 | 0 |
| Upload | 1 | 0 | 0 |
| Feedback | 0 | 5 | 0 |
| Messaging (REST) | 0 | 7 | 0 |
| Messaging (WebSocket) | 0 | 1 | 0 |
| Admin | ~20 | ~16 | 2 |
| Zoom webhooks | 1 | 0 | 0 |
| **Total** | **~110** | **~96** | **~5** |
