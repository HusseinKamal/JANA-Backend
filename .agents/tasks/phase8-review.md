# Phase 8: Notifications, FCM Push, Event Listeners, Scheduled Reminders

This phase wires in-app notifications and FCM push delivery across the booking, lesson, and payment workflows. The approach uses Spring's `@TransactionalEventListener(AFTER_COMMIT)` to decouple notification dispatch from business transactions, `Propagation.REQUIRES_NEW` to isolate individual notification failures, and a scheduled component for time-based reminders. A new `notifications` table (V9 migration) stores the notification records; FCM push is best-effort and silently degraded when Firebase is unavailable.

Watch for: (1) **confirmed** — `LessonService.cancelLesson` executes `findAllByLessonIdAndStatus(CONFIRMED)` twice (once for student ID collection, once for the cascade loop), doubling the query count on every lesson cancellation; (2) **confirmed** — the lesson reminder scheduler carries no deduplication guard, so a lesson receives duplicate notifications if two fixed-delay runs overlap within the same 10-minute window.

**Verdict**: APPROVED

---

## High-level view

The V9 migration and `Notification` entity are spec-exact. The JSONB `meta` column reuses the existing `JsonbMapType` rather than introducing new infrastructure, and there is no `@Inheritance` mapping that would clash with the `type` column name.

The event listener strategy splits on lazy-load need: handlers that must navigate associations (`onBookingConfirmed`, `onBookingCancelled`, `onLessonStarted`, `onLessonCompleted`) carry both `@TransactionalEventListener(AFTER_COMMIT)` and `@Transactional`, opening a fresh session. Handlers that work only on plain UUIDs or basic columns (`onLessonCancelled`, `onPaymentSuccessful`, `onPaymentFailed`) omit `@Transactional` — `createInternal(REQUIRES_NEW)` creates its own transaction regardless. This distinction is correct and intentional.

`createInternal(REQUIRES_NEW)` is the central isolation mechanism: each notification runs in its own independent transaction, and a failure throws an exception that propagates to the caller — either an AFTER_COMMIT handler's outer try/catch (logged at WARN) or the admin broadcast loop (counted as a failure). Business transactions are unaffected because they have already committed before any AFTER_COMMIT handler fires.

In `cancelLesson`, the student ID collection via `findAllByLessonIdAndStatus(CONFIRMED).map { it.student.id!! }` is placed before the booking cascade, which is the correct ordering. The booking statuses are still CONFIRMED at that point. The double query — the same call is made again immediately below for the cascade objects — is an inefficiency, not a correctness issue.

The scheduler uses a 10-minute lesson window centred on T+30 min (`fixedDelay`) and a daily 09:00 UTC cron for subscription expiry. Both repository queries use `JOIN FETCH` to avoid lazy loading outside a Hibernate session. The scheduler does not deduplicate, which is acceptable for Phase 8 but should be guarded before launch.

The admin broadcast endpoint is ADMIN-only via `@PreAuthorize`, validates the `targetRole` string against the enum before issuing any queries, and isolates per-user failures in a try/catch loop returning success/failure counts in the response.

---

<details>
<summary>Issues (2)</summary>

1. **Double query in `cancelLesson`** — `findAllByLessonIdAndStatus(lessonId, CONFIRMED)` is called twice in a single method: once to build `affectedStudentIds`, once for the cascade loop. These return the same rows. Merge into one call: collect both the IDs and the booking objects from the first query, then reuse them in the cascade. Not blocking for Phase 8 but should be fixed before the cancellation path is under load.

2. **Scheduler lesson reminder deduplication gap** — `sendLessonStartingReminders` runs with `fixedDelay`. If two consecutive runs both see the same lesson within their overlapping 10-minute windows (possible when execution time causes drift), enrolled students and the teacher receive duplicate LESSON_STARTING_SOON notifications. The plan notes this is acceptable for Phase 8 and suggests a unique index on `(user_id, type, action_value, DATE(sent_at))` as a future mitigation. Confirm this is acceptable before launch.

</details>

<details>
<summary>Details</summary>

## `cancelLesson` double query

`LessonService.cancelLesson` calls `bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)` twice in sequence:

```kotlin
val affectedStudentIds = bookingRepository
    .findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
    .map { it.student.id!! }

val confirmed = bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
```

The booking statuses are still CONFIRMED at both points (the cascade hasn't run yet), so both queries return the same result set. The student objects from the first query are thrown away; the booking objects from the second are used for the cascade update. One query whose results are reused for both purposes would be the correct fix.

## Lazy-load strategy across AFTER_COMMIT handlers

Three distinct patterns appear in `NotificationEventListener`:

**Reload from DB** (`onBookingConfirmed`, `onBookingCancelled`): The booking entity in the event is detached by the time AFTER_COMMIT fires, so the handler reloads via `bookingRepository.findById` within its own `@Transactional` session, then navigates `booking.lesson.teacher.userId` and `booking.student.fullName`.

**Proxy identifier access** (`onLessonStarted`, `onLessonCompleted`): These handlers call `bookingRepository.findAllByLessonIdAndStatus` and then access `booking.student.id!!`. Hibernate returns the proxy's identifier without initializing it — no additional SELECT per booking. The `@Transactional` session is open if initialization were needed, so there is no LazyInitializationException risk either way. `event.lesson.id!!` and `event.lesson.title` come from the detached Lesson entity whose basic columns are populated without a session.

**Plain UUIDs only** (`onLessonCancelled`, `onPaymentSuccessful`, `onPaymentFailed`): No `@Transactional` annotation. `onLessonCancelled` iterates over `event.affectedStudentIds` (a `List<UUID>` populated inside the still-open `cancelLesson` transaction before the event publish). The payment handlers use `event.userId` and basic Payment columns. `createInternal(REQUIRES_NEW)` starts its own transaction in all three cases.

## Notification failure isolation and FCM behaviour

A `notificationRepository.save` failure inside `createInternal(REQUIRES_NEW)` rolls back only that one notification's transaction. The exception propagates to the call site — an event listener's outer try/catch or the admin broadcast loop — where it is logged or counted. The `userRepository.findById(userId).orElse(null) ?: return` guard silently skips deleted users before touching the notification table. `FcmService` catches all Firebase exceptions internally, so FCM failures never surface to `createInternal`.

## Admin broadcast: invalid role and per-user isolation

`UserRole.valueOf(request.targetRole.uppercase())` is wrapped in a try/catch that throws `BadRequestException` on `IllegalArgumentException`, producing a 400 rather than a 500 for unknown role strings. Fan-out is scoped to `UserStatus.ACTIVE` users. The per-user try/catch in the fan-out loop means one user's failure (e.g. a transient DB error on the REQUIRES_NEW transaction) does not abort the broadcast; it increments `failureCount` in the response body.

## Scheduler deduplication gap

`sendLessonStartingReminders` runs with `fixedDelay`. After the method returns, the next run is scheduled for `now + intervalMs`. If a lesson's `startAt` falls at, say, T+28 min when the scheduler fires at T+0, that lesson appears in the [T+25, T+35) window. If the scheduler takes more than 2 seconds to run, the next invocation at roughly T+300s also covers the window [T+325, T+335). A lesson starting at T+330 min (a different lesson) would be found then. However, if the scheduler is slow and drift accumulates, the same lesson could appear in two consecutive windows. There is no unique constraint or seen-set to prevent this. The plan acknowledges the gap and defers the fix to a later migration.

## Scheduler query design

Both `findScheduledLessonsStartingBetween` and `findExpiringBetween` use `JOIN FETCH` to load association data (`teacher.userId`, `student.id`, `plan.name`) within the query itself. The scheduler methods are not `@Transactional`, so the fetched data must be available on the returned entities outside the query's implicit session. The `JOIN FETCH` approach is the correct solution here. `findStudentIdsByLessonIdAndStatus` returns `List<UUID>` via a JPQL projection, entirely avoiding proxy objects in the scheduler context.

## Test coverage

All 15 required tests are present. `NotificationServiceTest` covers persistence, FCM fan-out key contents, silent return on missing user, `ForbiddenException` on wrong-owner `markRead`, bulk mark-read delegation, and delete. `NotificationEventListenerTest` covers all six event types, asserting type strings and target user IDs, including the two-recipient (student + teacher) cases for booking events. `NotificationSchedulerTest` asserts the 2-student + 1-teacher notification count with a body-content assertion on the teacher notification, the subscription expiry body, and the no-op on empty results.

No controller-level tests for `NotificationController` or `AdminNotificationController` are added. This is consistent with the project's pattern of covering HTTP surfaces through the Testcontainers integration suite, which is non-runnable in this environment due to missing Docker — a pre-existing issue, not introduced here.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `db/migration/V9__notifications.sql` | New table, two indexes |
| `notification/Notification.kt` | New JPA entity |
| `notification/NotificationRepository.kt` | New repository with paged query, unread count, bulk mark-read |
| `notification/NotificationDtos.kt` | Response DTO and mapping extension |
| `notification/FcmService.kt` | FCM send helpers, graceful no-op when Firebase unavailable |
| `notification/NotificationEvents.kt` | Six event data classes |
| `notification/NotificationService.kt` | CRUD + `createInternal(REQUIRES_NEW)` |
| `notification/NotificationEventListener.kt` | Six AFTER_COMMIT event handlers |
| `notification/NotificationController.kt` | List, unread count, mark-read, delete endpoints |
| `notification/NotificationScheduler.kt` | Lesson reminder + subscription expiry scheduled tasks |
| `admin/AdminNotificationController.kt` | ADMIN-only broadcast endpoint |
| `auth/AuthRepositories.kt` | `findAllByStatus`, `findAllByRoleAndStatus` added to `UserRepository` |
| `lesson/LessonRepository.kt` | `findScheduledLessonsStartingBetween` with JOIN FETCH |
| `booking/BookingRepository.kt` | `findStudentIdsByLessonIdAndStatus` UUID projection |
| `subscription/SubscriptionRepository.kt` | `findExpiringBetween` with JOIN FETCH |
| `booking/BookingService.kt` | `ApplicationEventPublisher` injected; `BookingConfirmedEvent`/`BookingCancelledEvent` published |
| `lesson/LessonService.kt` | `ApplicationEventPublisher` injected; three lesson events published |
| `payment/PaymentService.kt` | `ApplicationEventPublisher` injected; payment events published |
| `JanaApplication.kt` | `@EnableScheduling` added |
| `application.yml` | `jana.scheduler.lesson-reminder-interval-ms` added |
| `README.md` | Phase 9 ✅, Phase 10 ⏳ |
| `notification/NotificationServiceTest.kt` | 6 unit tests |
| `notification/NotificationEventListenerTest.kt` | 6 unit tests |
| `notification/NotificationSchedulerTest.kt` | 3 unit tests |
| `booking/BookingServiceTest.kt` | Publisher mock added |
| `booking/BookingServiceEntitlementTest.kt` | Publisher mock added |
| `lesson/LessonServiceTest.kt` | Publisher mock added |
| `payment/PaymentServiceTest.kt` | Publisher mock added |

Full diff: `git diff HEAD~1 HEAD`
</details>
