# Login / register with teacher code

## What changed

- `RegisterRequest` and `GoogleLoginRequest` have a new `teacherCode` field (e.g. `"QSBT"`, case-insensitive). This is the documented way to link a student to a teacher.
- The old `teacherId` field still works (UUID or code) and is marked deprecated in OpenAPI. If both are sent and they point to different teachers, the API returns 400 `teacherCode and teacherId refer to different teachers`.
- `LoginRequest` has a new optional `teacherCode` field.
  - Without it, login works exactly as before.
  - With it, for a STUDENT, after the password check: unknown code returns 404 `Teacher not found`, a non-APPROVED teacher returns 400, otherwise the student is linked to the teacher. A withdrawn link is reactivated, and an existing ACTIVE link is left as is.
  - For TEACHER/PARENT/ADMIN the field is ignored.
  - A wrong password returns 401 before any teacher lookup and still counts toward `LoginRateLimiter`.
- `AuthResponse` has a new `teacherCode` field: the code of the teacher linked by this request (`null` when no code was sent). The change only adds a field, so existing clients keep working.
- Linking logic is shared. `EnrollmentService.ensureEnrolled(studentUserId, teacherProfileId)` (`@Transactional`) creates or reactivates the link, or does nothing if it is already ACTIVE. `enroll()` and `ensureEnrolled()` use the same private `activateLink` helper. `login()` is still not `@Transactional`; only the link write runs in a transaction, through the Spring proxy.
- README "Teacher Codes" section and OpenAPI field descriptions updated.

Files: `auth/AuthDtos.kt`, `auth/AuthService.kt`, `enrollment/EnrollmentService.kt`, `enrollment/EnrollmentServiceImpl.kt`, `test/.../auth/AuthServiceTest.kt`, `README.md`.

## Tests

`.\gradlew.bat test --no-daemon`: 189 tests run, 2 skipped, 1 failed. The failure is the existing `AuthIntegrationTest` (Testcontainers, Docker not available). `AuthServiceTest` has 26 tests, all passing. The new tests cover:
- register with `teacherCode` links the student;
- register with legacy `teacherId` still works;
- `teacherCode` and `teacherId` sent together: a mismatch gives 400, the same teacher works;
- login with code links an unlinked student;
- login with code for an already-linked student (delegates to the idempotent `ensureEnrolled`, no direct save);
- login with an unknown code gives 404;
- login with an unapproved teacher gives 400;
- wrong password plus code gives 401, records a failed attempt, and does no teacher lookup;
- login without a code does no teacher lookup;
- a teacher logging in with a code has the code ignored.

## HTTP results (second instance on port 8082, Redis down)

| Request | Body | Status | Result |
|---|---|---|---|
| POST /auth/register | new student + `"teacherCode":"QSBT"` | 200 | `teacherCode: "QSBT"` |
| POST /auth/login | same student + `"teacherCode":"QSBT"` | 200 | `teacherCode: "QSBT"` |
| POST /auth/register | second student, no code | 200 | `teacherCode: null` |
| POST /auth/login | second student + `"teacherCode":"qsbt"` | 200 | `teacherCode: "QSBT"` |
| GET /enrollment/teachers | second student's token | 200 | `QSBT / 22222222-2222-2222-2222-222222222222 / Prof. Sarah Johnson` |
| POST /auth/login | `student.demo@jana.com`, no code | 200 | `teacherCode: null` |
| POST /auth/login | `student.demo@jana.com` + `"teacherCode":"QSBT"` | 200 | `teacherCode: "QSBT"` |
| POST /auth/login | `"teacherCode":"ZZZZ"` | 404 | `Teacher not found` |
| POST /auth/login | wrong password + `"teacherCode":"QSBT"` | 401 | `Invalid email or password` |
| POST /auth/register | legacy `"teacherId":"QSBT"` | 200 | `teacherCode: "QSBT"` |
| POST /auth/register | `teacherCode` QSBT + `teacherId` of another teacher | 400 | `teacherCode and teacherId refer to different teachers` |

Also checked: withdrawing `student.demo` from QSBT and then logging in with `"teacherCode":"QSBT"` reactivated the link. The teacher showed up again in `/enrollment/teachers`.

### Existing issues found (not changed)

- **Logging in twice within one second as the same user returns 500.** JWT `iat` has 1-second resolution, so both logins produce the same refresh token. The second one then breaks the UNIQUE constraint on `refresh_tokens.token_hash`. This also happens without `teacherCode`. When testing by hand, wait a second between logins for the same account.
- **Malformed JSON bodies return 500 instead of 400.** This is why the quoting of the PowerShell curl commands below matters.

## curl commands

Base URL: `http://localhost:8080` on the PC. From the Android emulator use `http://10.0.2.2:8080`.
Change the email to a new one for each register (`student.new1@jana.com`, `student.new2@jana.com`, ...).

### Windows PowerShell (`curl.exe`)

Tested on Windows PowerShell 5.1 and PowerShell 7.6. The JSON is piped through stdin (`-d '@-'`), so PowerShell never quotes it as an argument. Escaped `\"` inline JSON breaks on 7.3+, and on 5.1 it breaks when a value contains a space.

Register:

```powershell
'{"email":"student.new1@jana.com","fullName":"New Student","password":"Student@12345","role":"STUDENT","teacherCode":"QSBT"}' | curl.exe -s -X POST http://localhost:8080/api/v1/auth/register -H "Content-Type: application/json" -d '@-'
```

Login:

```powershell
'{"email":"student.new1@jana.com","password":"Student@12345","teacherCode":"QSBT"}' | curl.exe -s -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" -d '@-'
```

On PowerShell 7.3+ only, plain single-quoted JSON also works (verified):

```powershell
curl.exe -s -X POST http://localhost:8080/api/v1/auth/login -H "Content-Type: application/json" -d '{"email":"student.new1@jana.com","password":"Student@12345","teacherCode":"QSBT"}'
```

### bash / macOS / Linux (`curl`)

Verified with Git Bash.

Register:

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"student.new1@jana.com","fullName":"New Student","password":"Student@12345","role":"STUDENT","teacherCode":"QSBT"}'
```

Login:

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"student.new1@jana.com","password":"Student@12345","teacherCode":"QSBT"}'
```

Existing demo account: `student.demo@jana.com` / `Student@12345` (login only, with or without `teacherCode`).

### Response shape (register and login)

```json
{
  "accessToken": "eyJhbGciOiJIUzM4NCJ9...",
  "refreshToken": "eyJhbGciOiJIUzM4NCJ9...",
  "user": {
    "id": "a4f68a44-f939-448d-9abc-983aeb7b451b",
    "email": "student.new1@jana.com",
    "fullName": "New Student",
    "avatarUrl": null,
    "role": "STUDENT",
    "status": "ACTIVE",
    "emailVerified": false,
    "profileComplete": true
  },
  "isNewUser": true,
  "teacherCode": "QSBT"
}
```

`isNewUser` is `true` on register and `false` on login. `teacherCode` is `null` when the request had no code.

Errors look like `{"code":"...","message":"Teacher not found","timestamp":...}` with status 404 (unknown code), 400 (teacher not approved or codes mismatch), 401 (wrong email/password) or 409 (email already registered).
