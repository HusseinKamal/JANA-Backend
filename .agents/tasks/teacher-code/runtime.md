# Runtime verification (port 8082)

Demo teacher code: **QSBT** (profile 22222222-2222-2222-2222-222222222222, user 11111111-1111-1111-1111-111111111111, Prof. Sarah Johnson). Flyway applied V37 "teacher code".

| Request | Status |
|---|---|
| GET /teachers/<demo UUID> (includes teacherCode QSBT) | 200 |
| GET /teachers/QSBT | 200 (same profile id) |
| GET /teachers/qsbt | 200 |
| GET /branding/QSBT | 200 |
| GET /branding/qsbt | 200 |
| GET /branding/<demo UUID> (includes teacherCode QSBT) | 200 |
| GET /teachers/ZZZZ | 404 |
| GET /branding/ZZZZ | 404 |
| POST /auth/register student with teacherId "qsbt" | 200 |
| GET /enrollment/teachers with that token | 200, one enrollment, teacherProfileId = demo UUID, teacherCode QSBT |
| POST /auth/login student.demo@jana.com / Student@12345 | 200 |

## Bugs found and fixed
Both were missing read transactions (open-in-view is false), causing LazyInitializationException (HTTP 500):
- TeacherService.getPublicProfile: added `@Transactional(readOnly = true)`.
- EnrollmentServiceImpl.listEnrolledTeachers / listEnrolledStudents: added `@Transactional(readOnly = true)`.

The 8082 instance was stopped afterwards. Port 8080 was not touched.
