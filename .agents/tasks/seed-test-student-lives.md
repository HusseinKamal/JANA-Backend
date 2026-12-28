# Seed: live lessons for test@jana.com from teacher QSBT

Dev only. Not a Flyway migration.

## Student
- Email: `test@jana.com` (already existed; role STUDENT, id `08af1fc1-fc04-45b5-b5ba-35191539394e`).
- **Password is unknown and was left unchanged.** `Student@12345` is rejected, so log in with your own password.
- The seed makes sure an ACTIVE `teacher_students` link to QSBT exists.

## Re-run
```powershell
.\gradlew.bat seedTestStudentLives
```
Reads `DB_*` from `.env`, runs `scripts/dev-seed/test-student-lives.sql`. It deletes its own rows (lesson ids `aaaaaaaa-5eed-4000-8000-0000000000NN`, booking ids `bbbbbbbb-5eed-4000-8000-0000000000NN`, titles `[TEST] ...`) and re-inserts them relative to now. Re-run verified: 9 bookings, no duplicates.

## Seeded lessons (times relative to the moment the seed runs, stored UTC)
Lesson ids end in the number shown (`aaaaaaaa-5eed-4000-8000-00000000000N`). Booking status shown is the student's booking.

| # | Title | Lesson status | Booking | Type / seats | Start | End |
|---|-------|---------------|---------|--------------|-------|-----|
| 1 | [TEST] Algebra Review (previous) | COMPLETED | ATTENDED | ONE_TO_ONE 1/1 | now -1d +1h | start +1h |
| 2 | [TEST] Newton's Laws Workshop (previous) | COMPLETED | ATTENDED | GROUP 1/10 | now -3d +2h | start +1h |
| 3 | [TEST] Intro to Functions (previous) | COMPLETED | ATTENDED | GROUP 1/10 | now -7d +90m | start +1h |
| 4 | [TEST] Calculus Live Now | LIVE | CONFIRMED | GROUP 1/10 | now -10m | start +1h |
| 5 | [TEST] Geometry Session (next) | SCHEDULED | CONFIRMED | ONE_TO_ONE 1/1 | now +30m | start +1h |
| 6 | [TEST] Kinematics Basics (upcoming) | SCHEDULED | CONFIRMED | GROUP 1/10 | now +1d | start +1h |
| 7 | [TEST] Trigonometry Practice (upcoming) | SCHEDULED | CONFIRMED | ONE_TO_ONE 1/1 | now +2d | start +1h |
| 8 | [TEST] Energy and Work (upcoming) | SCHEDULED | CONFIRMED | GROUP 1/10 | now +4d | start +1h |
| 9 | [TEST] Exam Prep Q&A (upcoming) | SCHEDULED | CONFIRMED | GROUP 1/10 | now +6d | start +1h |

Example UTC values from the verified run (seeded 2026-12-28 11:22Z): #1 2026-12-27 12:22Z-13:22Z, #4 11:12Z-12:12Z, #5 11:52Z-12:52Z, #9 2027-01-03 11:22Z-12:22Z.
Price 0, payment status WAIVED, subjects Mathematics / Physics (assigned to QSBT). No Zoom rows (`zoomInfo` is null).
Previous lessons also have a `lesson_attendance` row.

## Which endpoint returns what
There are no dedicated previous / next / live endpoints for students. All come from the booking lists:

| What | Endpoint | How to read it |
|------|----------|----------------|
| **Next + upcoming** | `GET /api/v1/students/me/lessons` | CONFIRMED bookings with `lessonStartAt >= now`, soonest first. Item 0 is "next" (+30 min), items 1-4 are upcoming. 5 items. |
| **Previous** | `GET /api/v1/students/me/bookings` (same data at `GET /api/v1/bookings/me`) | Bookings with `status: ATTENDED` and a past `lessonEndAt`. 3 items. |
| **Live now** | same bookings list | CONFIRMED booking with `lessonStartAt` in the past and `lessonEndAt` in the future. The booking DTO has no lesson status; call `GET /api/v1/lessons/{lessonId}` to see `status: LIVE`. It is not in `/students/me/lessons` (that endpoint only shows lessons that have not started). |
| Browse scheduled | `GET /api/v1/lessons?teacherId=QSBT` (public) | SCHEDULED lessons only (5 items). |
| Lesson detail | `GET /api/v1/lessons/{id}` (public) | Includes `status`, `enrolledCount`, `availableSeats`. |

`/students/me/bookings` is ordered by `bookedAt` desc, so sort by `lessonStartAt` on the client.
Verified over HTTP against a second instance on port 8082 with an access token for the student. No 500s or wrong data found, no code changes needed.

## curl (bash)
Log in with your own password for `test@jana.com` (it is not `Student@12345`; the account's password is unknown to this task):
```bash
curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@jana.com","password":"<your-password>","teacherCode":"QSBT"}'
# copy accessToken from the response, then:
TOKEN=<token>
```
Wait at least 1 second between two logins of the same account (known bug: 500 within one second).

```bash
# next + upcoming
curl -s "http://localhost:8080/api/v1/students/me/lessons?page=0&size=20" -H "Authorization: Bearer $TOKEN"

# previous + live (all bookings)
curl -s "http://localhost:8080/api/v1/students/me/bookings?page=0&size=50" -H "Authorization: Bearer $TOKEN"
curl -s "http://localhost:8080/api/v1/bookings/me?page=0&size=50" -H "Authorization: Bearer $TOKEN"

# live status of one lesson (use the lessonId of "Calculus Live Now")
curl -s "http://localhost:8080/api/v1/lessons/aaaaaaaa-5eed-4000-8000-000000000004" -H "Authorization: Bearer $TOKEN"

# scheduled lessons from QSBT
curl -s "http://localhost:8080/api/v1/lessons?teacherId=QSBT" -H "Authorization: Bearer $TOKEN"
```

## Sample responses (trimmed)
`GET /students/me/lessons?size=1`:
```json
{"content":[{"id":"bbbbbbbb-5eed-4000-8000-000000000005","lessonId":"aaaaaaaa-5eed-4000-8000-000000000005",
 "lessonTitle":"[TEST] Geometry Session (next)","lessonStartAt":"2026-12-28T11:52:35Z","lessonEndAt":"2026-12-28T12:52:35Z",
 "teacherName":"Prof. Sarah Johnson","subjectName":"Mathematics","status":"CONFIRMED","paymentStatus":"WAIVED","cancelledAt":null}],
 "totalElements":5,"totalPages":5,"size":1,"number":0}
```
`GET /students/me/bookings` (previous item):
```json
{"lessonTitle":"[TEST] Algebra Review (previous)","lessonStartAt":"2026-12-27T12:22:35Z","lessonEndAt":"2026-12-27T13:22:35Z",
 "status":"ATTENDED","paymentStatus":"WAIVED"}
```
`GET /lessons/aaaaaaaa-5eed-4000-8000-000000000004` (live): `"status":"LIVE","enrolledCount":1,"capacity":10,"lessonType":"GROUP","title":"[TEST] Calculus Live Now"`.
`GET /lessons?teacherId=QSBT`: 5 SCHEDULED lessons, `totalElements: 5`.
