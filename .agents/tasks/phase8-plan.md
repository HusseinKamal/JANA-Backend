# Implementation Plan — Phase 8: Notifications, FCM Push, Event Listeners, Scheduled Reminders

## Codebase findings and spec corrections

| # | Finding / Correction | Impact |
|---|---|---|
| 1 | Package root is `com.jana`, **not** `com.jana.backend` | All new files go under `com.jana.notification`. |
| 2 | `BaseEntity` is in `com.jana.common.BaseEntity`; supplies `id: UUID?`, `createdAt: Instant?`, `updatedAt: Instant?` | `Notification` extends `BaseEntity` exactly like `Payment` and `Booking`. |
| 3 | `TeacherProfile` has **no** `fullName` field; teacher name lives on `users.full_name` via `TeacherProfile.user.fullName` (LAZY OneToOne) | For teacher notifications: get teacher's User ID via `lesson.teacher.userId` (read-only FK mirror; **no** lazy load needed). Full name only needed for body text; load within `@Transactional`. |
| 4 | `TeacherProfile.userId` is a `@Column(insertable=false, updatable=false)` FK mirror that is always populated when the `TeacherProfile` row is loaded | Safe to read without loading the `User` association. Use `booking.lesson.teacher.userId` for the teacher notification target. |
| 5 | `Booking.student` is `@ManyToOne(LAZY) User`. Basic-column `booking.student.id` returns the proxy identifier without triggering a DB load in Hibernate, but `booking.student.fullName` **does** require a live session. | Reload booking inside `@Transactional` event handlers before accessing associations. |
| 6 | `open-in-view: false` in `application.yml` → Hibernate session closes when the outer transaction commits | `@TransactionalEventListener(AFTER_COMMIT)` handlers **must** also carry `@Transactional`; Spring opens a fresh transaction for the handler, allowing lazy-loading and DB writes. |
| 7 | `PaymentSuccessfulEvent(payment)` / `PaymentFailedEvent(payment)` as written in the spec would require lazy-loading `payment.user` after AFTER_COMMIT (the `payment.user` association is never eagerly initialized in the failed-payment path) | **Spec correction**: add `val userId: UUID` to both payment event data classes; pass `payment.user.id!!` (lazy-loaded within the still-open `handleWebhook` transaction) when publishing. The listener then needs neither `PaymentRepository` nor lazy access, keeping it to the two injected deps the spec names. |
| 8 | `UserRepository` currently has: `findByEmail`, `existsByEmail`, `findByProviderAndProviderId` only | **Add** `findAllByRoleAndStatus(role: UserRole, status: UserStatus): List<User>` and `findAllByStatus(status: UserStatus): List<User>` to `AuthRepositories.kt`. |
| 9 | `BookingRepository.findAllByLessonIdAndStatus(lessonId, status)` **already exists** and returns `List<Booking>` with LAZY `student`. It is correct to call it inside `@Transactional` handlers. For the **scheduler** (non-transactional), lazy `student` would throw `LazyInitializationException`. | **Add** `findStudentIdsByLessonIdAndStatus(@Param("lessonId") UUID, @Param("status") BookingStatus): List<UUID>` to `BookingRepository` with JPQL `SELECT b.student.id FROM Booking b WHERE b.lesson.id = :lessonId AND b.status = :status`. Scheduler uses this; listener handlers use existing `findAllByLessonIdAndStatus` within `@Transactional`. |
| 10 | `LessonRepository` has no time-window query | **Add** `findScheduledLessonsStartingBetween(@Param("windowStart") Instant, @Param("windowEnd") Instant): List<Lesson>` with JPQL using `l.status = 'SCHEDULED'` (string literal, consistent with SubscriptionRepository) and `JOIN FETCH l.teacher t` so `lesson.teacher.userId` is available outside a transaction. |
| 11 | `StudentSubscriptionRepository` has no expiry-window query | **Add** `findExpiringBetween(@Param("windowStart") Instant, @Param("windowEnd") Instant): List<StudentSubscription>` with JPQL `s.status = 'ACTIVE'`, `JOIN FETCH s.student`, `JOIN FETCH s.plan` so `student.id!!` and `plan.name` are available without a transaction in the scheduler. |
| 12 | `SubscriptionStatus` enum values are `ACTIVE`, `EXPIRED`, `CANCELLED`; existing JPQL in `SubscriptionRepository` uses string literal `s.status = 'ACTIVE'` | Use same string-literal pattern for `findExpiringBetween`. |
| 13 | `LessonStatus` is an `@Enumerated(STRING)` enum; existing `findScheduled` uses a typed `:status` parameter | New `findScheduledLessonsStartingBetween` hardcodes `'SCHEDULED'` as a string literal (simpler since the method name already implies it). |
| 14 | `StudentSubscription.student` is `User` (FK to `users.id`), **not** `StudentProfile` | `subscription.student.id!!` gives the notification target UUID. |
| 15 | `NotificationController` spec says `PUT` for mark-read; wearverse uses `PATCH` | Spec wins: use `@PutMapping("/{id}/read")` and `@PutMapping("/read-all")`. |
| 16 | Wearverse `NotificationService.markRead/delete` uses `NotFoundException` for wrong-owner (security obscurity) | Spec says "forbidden exception consistent with project": use `ForbiddenException` for wrong-owner; `NotFoundException` only for genuinely missing notifications. |
| 17 | `NotificationService.createInternal` must never roll back a business transaction | Use `@Transactional(Propagation.REQUIRES_NEW)` so each notification save is an independent transaction. Called from AFTER_COMMIT handlers (which have their own `@Transactional`) or from the scheduler (no active transaction). |
| 18 | Spec says `SubscriptionExpiringEvent(subscription)` in `NotificationEvents.kt` but no listener handler for it | Define the data class as specified; mark in a comment that the scheduler sends these notifications directly without a listener. |
| 19 | README Phase 9 is "Reviews, notifications, admin" ⏳ Pending | Replace with two rows: Phase 9 "Notifications & FCM push" ✅ Done; Phase 10 "Reviews & admin" ⏳ Pending. |
| 20 | `JanaProperties.kt` already has `AiProperties` from Phase 7 | No new `@ConfigurationProperties` class needed; scheduler interval uses `fixedDelayString = "${jana.scheduler.lesson-reminder-interval-ms:300000}"` inline. |
| 21 | `LessonService.cancelLesson` is `@Transactional`; `booking.student` is LAZY but the session is still open during cancellation | Collecting `affectedStudentIds` via `findAllByLessonIdAndStatus(..., CONFIRMED).map { it.student.id!! }` **before** the cascade-cancel loop is safe (session is open). |
| 22 | Existing tests for `BookingService`, `LessonService`, `PaymentService` construct the SUT directly in `setUp()` without `ApplicationEventPublisher` | Update all three test `setUp()` blocks: add `mockk<ApplicationEventPublisher>()` and stub `every { publishEvent(any()) } just runs`. |

---

## Ordered implementation items

- [ ] 1. **Create Flyway migration `V9__notifications.sql`**

  File: `src/main/resources/db/migration/V9__notifications.sql`

  ```sql
  -- Phase 8 (Notifications): in-app notification store.

  CREATE TABLE notifications (
      id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id      UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      type         VARCHAR(50)  NOT NULL,
      title        VARCHAR(255) NOT NULL,
      body         TEXT,
      image_url    TEXT,
      action_type  VARCHAR(50),
      action_value TEXT,
      is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
      sent_at      TIMESTAMPTZ,
      meta         JSONB        NOT NULL DEFAULT '{}',
      created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
      updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
  );

  CREATE INDEX idx_notifications_user_id ON notifications(user_id);
  CREATE INDEX idx_notifications_unread  ON notifications(user_id, is_read) WHERE is_read = FALSE;
  ```

  Notes: `meta` column is `JSONB NOT NULL DEFAULT '{}'`; partial index on unread rows.

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — compiles without errors.

---

- [ ] 2. **Create `Notification` entity**

  File: `src/main/kotlin/com/jana/notification/Notification.kt`

  ```kotlin
  package com.jana.notification

  import com.jana.auth.User
  import com.jana.common.BaseEntity
  import com.jana.common.JsonbMapType
  import jakarta.persistence.*
  import org.hibernate.annotations.Type
  import java.time.Instant

  @Entity
  @Table(name = "notifications")
  class Notification(

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "user_id", nullable = false)
      var user: User,

      @Column(nullable = false, length = 50)
      var type: String,

      @Column(nullable = false, length = 255)
      var title: String,

      @Column(columnDefinition = "TEXT")
      var body: String? = null,

      @Column(name = "image_url", columnDefinition = "TEXT")
      var imageUrl: String? = null,

      @Column(name = "action_type", length = 50)
      var actionType: String? = null,

      @Column(name = "action_value", columnDefinition = "TEXT")
      var actionValue: String? = null,

      @Column(name = "is_read", nullable = false)
      var isRead: Boolean = false,

      @Column(name = "sent_at")
      var sentAt: Instant? = null,

      @Type(JsonbMapType::class)
      @Column(columnDefinition = "jsonb")
      var meta: Map<String, Any> = emptyMap()

  ) : BaseEntity()
  ```

  Key notes:
  - `type` is NOT a JPA inheritance discriminator; `@Column(length = 50)` avoids any name clash.
  - `meta` uses `JsonbMapType` exactly as `Payment.metadata` does.
  - Extends `BaseEntity` → gets `id`, `createdAt`, `updatedAt`.

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 3. **Create `NotificationRepository`**

  File: `src/main/kotlin/com/jana/notification/NotificationRepository.kt`

  ```kotlin
  package com.jana.notification

  import org.springframework.data.domain.Page
  import org.springframework.data.domain.Pageable
  import org.springframework.data.jpa.repository.JpaRepository
  import org.springframework.data.jpa.repository.Modifying
  import org.springframework.data.jpa.repository.Query
  import org.springframework.data.repository.query.Param
  import java.util.UUID

  interface NotificationRepository : JpaRepository<Notification, UUID> {

      fun findAllByUserIdOrderByCreatedAtDesc(userId: UUID, pageable: Pageable): Page<Notification>

      fun countByUserIdAndIsReadFalse(userId: UUID): Long

      @Modifying
      @Query("""
          UPDATE Notification n
          SET n.isRead = true
          WHERE n.user.id = :userId
            AND n.isRead = false
      """)
      fun markAllReadForUser(@Param("userId") userId: UUID)
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 4. **Create `NotificationDtos`**

  File: `src/main/kotlin/com/jana/notification/NotificationDtos.kt`

  ```kotlin
  package com.jana.notification

  import java.time.Instant
  import java.util.UUID

  data class NotificationResponse(
      val id: UUID,
      val type: String,
      val title: String,
      val body: String?,
      val imageUrl: String?,
      val actionType: String?,
      val actionValue: String?,
      val isRead: Boolean,
      val sentAt: Instant?,
      val createdAt: Instant?
  )

  data class UnreadCountResponse(val count: Long)

  fun Notification.toResponse() = NotificationResponse(
      id          = id!!,
      type        = type,
      title       = title,
      body        = body,
      imageUrl    = imageUrl,
      actionType  = actionType,
      actionValue = actionValue,
      isRead      = isRead,
      sentAt      = sentAt,
      createdAt   = createdAt
  )
  ```

  Note: `meta` is intentionally excluded from the DTO (spec lists only the fields above).

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 5. **Port `FcmService` from wearverse**

  File: `src/main/kotlin/com/jana/notification/FcmService.kt`

  Copy `wearverse/notification/FcmService.kt` verbatim, changing only the package declaration to `package com.jana.notification`. No other changes needed: `FcmConfig` in JANA uses the same `FirebaseApp.getApps().isNotEmpty()` availability check.

  ```kotlin
  package com.jana.notification

  import com.google.firebase.FirebaseApp
  import com.google.firebase.messaging.FirebaseMessaging
  import com.google.firebase.messaging.Message
  import com.google.firebase.messaging.Notification
  import org.slf4j.LoggerFactory
  import org.springframework.stereotype.Service

  @Service
  class FcmService {
      private val log = LoggerFactory.getLogger(FcmService::class.java)

      private val available: Boolean
          get() = FirebaseApp.getApps().isNotEmpty()

      fun send(deviceToken: String, title: String, body: String?, data: Map<String, String> = emptyMap()) {
          if (!available) return
          try {
              val msg = Message.builder()
                  .setToken(deviceToken)
                  .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                  .putAllData(data)
                  .build()
              val response = FirebaseMessaging.getInstance().send(msg)
              log.debug("FCM sent to $deviceToken → messageId: $response")
          } catch (ex: Exception) {
              log.warn("FCM send failed for token $deviceToken: ${ex.message}")
          }
      }

      fun sendToTokens(tokens: List<String>, title: String, body: String?, data: Map<String, String> = emptyMap()) {
          if (!available || tokens.isEmpty()) return
          tokens.forEach { send(it, title, body, data) }
      }
  }
  ```

  Note: The `Notification` class here refers to `com.google.firebase.messaging.Notification`, not `com.jana.notification.Notification`. This is a name clash: add a type alias or use the fully qualified name in the import statement. The simplest approach is to import `com.google.firebase.messaging.Notification as FcmNotification` and use `FcmNotification.builder()`.

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 6. **Create `NotificationEvents`**

  File: `src/main/kotlin/com/jana/notification/NotificationEvents.kt`

  ```kotlin
  package com.jana.notification

  import com.jana.booking.Booking
  import com.jana.lesson.Lesson
  import com.jana.payment.Payment
  import com.jana.subscription.StudentSubscription
  import java.util.UUID

  data class BookingConfirmedEvent(val booking: Booking)
  data class BookingCancelledEvent(val booking: Booking)
  data class LessonStartedEvent(val lesson: Lesson)
  data class LessonCompletedEvent(val lesson: Lesson)
  data class LessonCancelledEvent(val lesson: Lesson, val affectedStudentIds: List<UUID>)

  /**
   * Spec correction: userId is passed explicitly here because payment.user is a LAZY
   * association that may not be initialized when the AFTER_COMMIT listener fires.
   * PaymentService.handleWebhook accesses payment.user.id!! within its own @Transactional
   * (session is still open at that point), so the value is safe to read and pass here.
   */
  data class PaymentSuccessfulEvent(val payment: Payment, val userId: UUID)
  data class PaymentFailedEvent(val payment: Payment, val userId: UUID)

  /**
   * Defined per spec but NOT handled by NotificationEventListener.
   * Subscription expiry notifications are sent directly by NotificationScheduler
   * (time-based, not event-triggered).
   */
  data class SubscriptionExpiringEvent(val subscription: StudentSubscription)
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 7. **Add two methods to `UserRepository` in `AuthRepositories.kt`**

  File: `src/main/kotlin/com/jana/auth/AuthRepositories.kt`

  Add to `interface UserRepository`:

  ```kotlin
  import com.jana.auth.UserRole
  import com.jana.auth.UserStatus

  fun findAllByStatus(status: UserStatus): List<User>
  fun findAllByRoleAndStatus(role: UserRole, status: UserStatus): List<User>
  ```

  Spring Data JPA derives these from the method names; no `@Query` needed. These are used by `AdminNotificationController` for broadcast fan-out.

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 8. **Add `findScheduledLessonsStartingBetween` to `LessonRepository`**

  File: `src/main/kotlin/com/jana/lesson/LessonRepository.kt`

  Add to the interface:

  ```kotlin
  /**
   * Finds SCHEDULED lessons whose startAt falls in [windowStart, windowEnd).
   * JOIN FETCH teacher so lesson.teacher.userId is accessible outside a transaction
   * (used by NotificationScheduler which is not @Transactional).
   */
  @Query("""
      SELECT l FROM Lesson l JOIN FETCH l.teacher t
      WHERE l.status = 'SCHEDULED'
        AND l.startAt >= :windowStart
        AND l.startAt < :windowEnd
  """)
  fun findScheduledLessonsStartingBetween(
      @Param("windowStart") windowStart: Instant,
      @Param("windowEnd") windowEnd: Instant
  ): List<Lesson>
  ```

  Uses string literal `'SCHEDULED'` for the status (consistent with the `s.status = 'ACTIVE'` pattern in `SubscriptionRepository.findActiveByStudentId`).

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 9. **Add `findStudentIdsByLessonIdAndStatus` to `BookingRepository`**

  File: `src/main/kotlin/com/jana/booking/BookingRepository.kt`

  Add to the interface:

  ```kotlin
  /**
   * Returns student User IDs for a given lesson and booking status.
   * Returns plain UUIDs to avoid lazy-loading the student association
   * in contexts without an active Hibernate session (e.g. NotificationScheduler).
   */
  @Query("SELECT b.student.id FROM Booking b WHERE b.lesson.id = :lessonId AND b.status = :status")
  fun findStudentIdsByLessonIdAndStatus(
      @Param("lessonId") lessonId: UUID,
      @Param("status") status: BookingStatus
  ): List<UUID>
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 10. **Add `findExpiringBetween` to `StudentSubscriptionRepository`**

  File: `src/main/kotlin/com/jana/subscription/SubscriptionRepository.kt`

  Add to `interface StudentSubscriptionRepository`:

  ```kotlin
  /**
   * Returns ACTIVE subscriptions expiring in [windowStart, windowEnd).
   * JOIN FETCH student and plan so their fields are accessible outside a transaction
   * in NotificationScheduler.
   */
  @Query("""
      SELECT s FROM StudentSubscription s
      JOIN FETCH s.student
      JOIN FETCH s.plan
      WHERE s.status = 'ACTIVE'
        AND s.endAt >= :windowStart
        AND s.endAt < :windowEnd
  """)
  fun findExpiringBetween(
      @Param("windowStart") windowStart: Instant,
      @Param("windowEnd") windowEnd: Instant
  ): List<StudentSubscription>
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 11. **Create `NotificationService`**

  File: `src/main/kotlin/com/jana/notification/NotificationService.kt`

  Constructor dependencies (in order): `NotificationRepository`, `UserRepository` (from `com.jana.auth`), `DeviceTokenRepository` (from `com.jana.user`), `FcmService`.

  ```kotlin
  package com.jana.notification

  import com.jana.auth.UserRepository
  import com.jana.common.ForbiddenException
  import com.jana.common.NotFoundException
  import com.jana.user.DeviceTokenRepository
  import org.springframework.data.domain.Page
  import org.springframework.data.domain.Pageable
  import org.springframework.stereotype.Service
  import org.springframework.transaction.annotation.Propagation
  import org.springframework.transaction.annotation.Transactional
  import java.time.Instant
  import java.util.UUID

  @Service
  class NotificationService(
      private val notificationRepository: NotificationRepository,
      private val userRepository: UserRepository,
      private val deviceTokenRepository: DeviceTokenRepository,
      private val fcmService: FcmService
  ) {

      fun getAll(userId: UUID, pageable: Pageable): Page<NotificationResponse> =
          notificationRepository.findAllByUserIdOrderByCreatedAtDesc(userId, pageable)
              .map { it.toResponse() }

      fun unreadCount(userId: UUID): UnreadCountResponse =
          UnreadCountResponse(notificationRepository.countByUserIdAndIsReadFalse(userId))

      @Transactional
      fun markRead(id: UUID, userId: UUID) {
          val notification = notificationRepository.findById(id)
              .orElseThrow { NotFoundException("Notification not found") }
          if (notification.user.id != userId)
              throw ForbiddenException("You do not have permission to modify this notification")
          notification.isRead = true
          notificationRepository.save(notification)
      }

      @Transactional
      fun markAllRead(userId: UUID) = notificationRepository.markAllReadForUser(userId)

      @Transactional
      fun delete(id: UUID, userId: UUID) {
          val notification = notificationRepository.findById(id)
              .orElseThrow { NotFoundException("Notification not found") }
          if (notification.user.id != userId)
              throw ForbiddenException("You do not have permission to delete this notification")
          notificationRepository.delete(notification)
      }

      /**
       * Persists one in-app notification row and best-effort fans out to FCM tokens.
       *
       * REQUIRES_NEW: each call runs in its own independent transaction so that:
       * - A notification failure never rolls back a business transaction (booking, payment, etc.)
       * - Scheduler per-user failures are isolated from each other.
       *
       * Returns silently if the user no longer exists (e.g. deleted account).
       * FCM failures are caught internally by FcmService and logged at WARN.
       */
      @Transactional(propagation = Propagation.REQUIRES_NEW)
      fun createInternal(
          userId: UUID,
          type: String,
          title: String,
          body: String? = null,
          actionType: String? = null,
          actionValue: String? = null,
          imageUrl: String? = null,
          meta: Map<String, Any> = emptyMap()
      ) {
          val user = userRepository.findById(userId).orElse(null) ?: return

          notificationRepository.save(
              Notification(
                  user        = user,
                  type        = type,
                  title       = title,
                  body        = body,
                  imageUrl    = imageUrl,
                  actionType  = actionType,
                  actionValue = actionValue,
                  sentAt      = Instant.now(),
                  meta        = meta
              )
          )

          val tokens = deviceTokenRepository.findAllByUserIdAndIsActiveTrue(userId)
              .map { it.token }

          if (tokens.isNotEmpty()) {
              val data = buildMap<String, String> {
                  put("type", type)
                  actionType?.let  { put("actionType", it) }
                  actionValue?.let { put("actionValue", it) }
              }
              fcmService.sendToTokens(tokens, title, body, data)
          }
      }
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 12. **Create `NotificationEventListener`**

  File: `src/main/kotlin/com/jana/notification/NotificationEventListener.kt`

  Key design decisions:
  - Every handler is `@TransactionalEventListener(phase = AFTER_COMMIT) @Transactional`. The outer business transaction is already committed when AFTER_COMMIT fires, so `@Transactional` starts a **new** independent transaction for the handler. This provides a live Hibernate session for lazy-loading reloaded entities.
  - Each handler reloads entities from the repository (IDs available from detached event entities) rather than navigating detached proxies.
  - Each handler has a top-level `try/catch`; per-student loops inside `onLessonStarted/Completed/Cancelled` have inner `try/catch` so one student failure does not stop others.
  - `createInternal` uses `REQUIRES_NEW`, so it starts its own nested-independent transaction within the handler's transaction; a notification failure never rolls back the handler's read transaction.
  - Basic columns (`Lesson.title`, `Lesson.id`, `Payment.amount`, `Payment.currency`) are available on detached entities without a live session and do NOT need a reload.

  ```kotlin
  package com.jana.notification

  import com.jana.booking.BookingRepository
  import com.jana.booking.BookingStatus
  import org.slf4j.LoggerFactory
  import org.springframework.stereotype.Component
  import org.springframework.transaction.annotation.Transactional
  import org.springframework.transaction.event.TransactionPhase
  import org.springframework.transaction.event.TransactionalEventListener
  import java.time.Instant
  import java.time.ZoneId
  import java.time.format.DateTimeFormatter

  @Component
  class NotificationEventListener(
      private val notificationService: NotificationService,
      private val bookingRepository: BookingRepository
  ) {
      private val log = LoggerFactory.getLogger(NotificationEventListener::class.java)

      private fun formatInstant(instant: Instant): String =
          DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm 'UTC'")
              .withZone(ZoneId.of("UTC"))
              .format(instant)

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      @Transactional
      fun onBookingConfirmed(event: BookingConfirmedEvent) {
          try {
              // Reload from DB inside the new transaction so lazy associations can be accessed.
              val booking = bookingRepository.findById(event.booking.id!!).orElse(null) ?: return
              val lesson        = booking.lesson           // lazy → initialised within session
              val lessonTitle   = lesson.title
              val lessonStart   = lesson.startAt
              val teacherUserId = lesson.teacher.userId!!  // read-only FK mirror on TeacherProfile
              val studentId     = booking.student.id!!
              val studentName   = booking.student.fullName ?: "A student"

              // Notify student
              notificationService.createInternal(
                  userId      = studentId,
                  type        = "BOOKING_CONFIRMED",
                  title       = "Booking Confirmed",
                  body        = "Your booking for \"$lessonTitle\" on ${formatInstant(lessonStart)} is confirmed.",
                  actionType  = "OPEN_LESSON",
                  actionValue = lesson.id!!.toString()
              )
              // Notify teacher
              notificationService.createInternal(
                  userId      = teacherUserId,
                  type        = "NEW_BOOKING",
                  title       = "New Student Booked",
                  body        = "$studentName booked your lesson \"$lessonTitle\".",
                  actionType  = "OPEN_LESSON",
                  actionValue = lesson.id!!.toString()
              )
          } catch (ex: Exception) {
              log.warn("Failed to process BookingConfirmedEvent: ${ex.message}", ex)
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      @Transactional
      fun onBookingCancelled(event: BookingCancelledEvent) {
          try {
              val booking = bookingRepository.findById(event.booking.id!!).orElse(null) ?: return
              val lesson        = booking.lesson
              val lessonTitle   = lesson.title
              val teacherUserId = lesson.teacher.userId!!
              val studentId     = booking.student.id!!

              notificationService.createInternal(
                  userId      = studentId,
                  type        = "BOOKING_CANCELLED",
                  title       = "Booking Cancelled",
                  body        = "Your booking for \"$lessonTitle\" has been cancelled.",
                  actionType  = "OPEN_LESSON",
                  actionValue = lesson.id!!.toString()
              )
              notificationService.createInternal(
                  userId      = teacherUserId,
                  type        = "BOOKING_CANCELLED",
                  title       = "Student Cancelled Booking",
                  body        = "A student cancelled their booking for \"$lessonTitle\".",
                  actionType  = "OPEN_LESSON",
                  actionValue = lesson.id!!.toString()
              )
          } catch (ex: Exception) {
              log.warn("Failed to process BookingCancelledEvent: ${ex.message}", ex)
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      @Transactional
      fun onLessonStarted(event: LessonStartedEvent) {
          try {
              // Basic columns available on detached Lesson entity; no reload needed.
              val lessonId    = event.lesson.id!!
              val lessonTitle = event.lesson.title
              val bookings    = bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
              for (booking in bookings) {
                  try {
                      notificationService.createInternal(
                          userId      = booking.student.id!!,   // lazy proxy id: no extra load in Hibernate
                          type        = "LESSON_LIVE",
                          title       = "Lesson is Live!",
                          body        = "\"$lessonTitle\" has started. Join now!",
                          actionType  = "OPEN_LESSON",
                          actionValue = lessonId.toString()
                      )
                  } catch (ex: Exception) {
                      log.warn("Failed to notify student for onLessonStarted: ${ex.message}", ex)
                  }
              }
          } catch (ex: Exception) {
              log.warn("Failed to process LessonStartedEvent: ${ex.message}", ex)
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      @Transactional
      fun onLessonCompleted(event: LessonCompletedEvent) {
          try {
              val lessonId    = event.lesson.id!!
              val lessonTitle = event.lesson.title
              val bookings    = bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
              for (booking in bookings) {
                  try {
                      notificationService.createInternal(
                          userId      = booking.student.id!!,
                          type        = "LESSON_COMPLETED",
                          title       = "Lesson Completed",
                          body        = "\"$lessonTitle\" has ended. Leave a review!",
                          actionType  = "OPEN_LESSON",
                          actionValue = lessonId.toString()
                      )
                  } catch (ex: Exception) {
                      log.warn("Failed to notify student for onLessonCompleted: ${ex.message}", ex)
                  }
              }
          } catch (ex: Exception) {
              log.warn("Failed to process LessonCompletedEvent: ${ex.message}", ex)
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      fun onLessonCancelled(event: LessonCancelledEvent) {
          // affectedStudentIds is List<UUID> — no lazy loading; no @Transactional needed.
          val lessonId    = event.lesson.id!!
          val lessonTitle = event.lesson.title
          for (studentId in event.affectedStudentIds) {
              try {
                  notificationService.createInternal(
                      userId      = studentId,
                      type        = "LESSON_CANCELLED",
                      title       = "Lesson Cancelled",
                      body        = "\"$lessonTitle\" has been cancelled by the teacher.",
                      actionType  = "OPEN_LESSON",
                      actionValue = lessonId.toString()
                  )
              } catch (ex: Exception) {
                  log.warn("Failed to notify student $studentId for onLessonCancelled: ${ex.message}", ex)
              }
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      fun onPaymentSuccessful(event: PaymentSuccessfulEvent) {
          // payment.amount and payment.currency are basic columns: safe on detached entity.
          // event.userId was set by PaymentService within its still-open transaction.
          try {
              notificationService.createInternal(
                  userId      = event.userId,
                  type        = "PAYMENT_SUCCESS",
                  title       = "Payment Successful",
                  body        = "Payment of ${event.payment.amount} ${event.payment.currency} confirmed.",
                  actionType  = "OPEN_SUBSCRIPTIONS"
              )
          } catch (ex: Exception) {
              log.warn("Failed to process PaymentSuccessfulEvent: ${ex.message}", ex)
          }
      }

      @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
      fun onPaymentFailed(event: PaymentFailedEvent) {
          try {
              notificationService.createInternal(
                  userId      = event.userId,
                  type        = "PAYMENT_FAILED",
                  title       = "Payment Failed",
                  body        = "Your payment of ${event.payment.amount} ${event.payment.currency} could not be processed.",
                  actionType  = "OPEN_SUBSCRIPTIONS"
              )
          } catch (ex: Exception) {
              log.warn("Failed to process PaymentFailedEvent: ${ex.message}", ex)
          }
      }
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 13. **Update `BookingService` to publish events**

  File: `src/main/kotlin/com/jana/booking/BookingService.kt`

  Three changes:
  1. Add `ApplicationEventPublisher` as the **last** constructor parameter (preserves existing param order for test compatibility).
  2. In `bookLesson`, after `val saved = bookingRepository.save(booking)`, add:
     ```kotlin
     eventPublisher.publishEvent(BookingConfirmedEvent(saved))
     ```
  3. In `cancelBooking`, after `bookingRepository.save(booking)` (the first save setting status to CANCELLED), add:
     ```kotlin
     eventPublisher.publishEvent(BookingCancelledEvent(booking))
     ```

  Add imports:
  ```kotlin
  import com.jana.notification.BookingConfirmedEvent
  import com.jana.notification.BookingCancelledEvent
  import org.springframework.context.ApplicationEventPublisher
  ```

  No circular dependency: `BookingService` publishes events; `NotificationEventListener` consumes them. `NotificationEventListener` injects `BookingRepository` (not `BookingService`). ✓

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 14. **Update `LessonService` to publish events**

  File: `src/main/kotlin/com/jana/lesson/LessonService.kt`

  Four changes:
  1. Add `ApplicationEventPublisher` as the **last** constructor parameter.
  2. In `startLesson`, after `val saved = lessonRepository.save(lesson)`, before the return:
     ```kotlin
     eventPublisher.publishEvent(LessonStartedEvent(saved))
     ```
  3. In `completeLesson`, after `val saved = lessonRepository.save(lesson)`, before the return:
     ```kotlin
     eventPublisher.publishEvent(LessonCompletedEvent(saved))
     ```
  4. In `cancelLesson`, **before** the cascade-cancel loop (session is still open; `booking.student` is LAZY but accessible within the `@Transactional` method):
     ```kotlin
     // Collect affected student IDs BEFORE cascade cancellation so we capture the CONFIRMED list
     val affectedStudentIds = bookingRepository
         .findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
         .map { it.student.id!! }
     ```
     Then after `bookingRepository.saveAll(confirmed)` and before the Zoom try/catch:
     ```kotlin
     eventPublisher.publishEvent(LessonCancelledEvent(lesson, affectedStudentIds))
     ```

  Add imports:
  ```kotlin
  import com.jana.notification.LessonStartedEvent
  import com.jana.notification.LessonCompletedEvent
  import com.jana.notification.LessonCancelledEvent
  import org.springframework.context.ApplicationEventPublisher
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 15. **Update `PaymentService` to publish events**

  File: `src/main/kotlin/com/jana/payment/PaymentService.kt`

  Three changes:
  1. Add `ApplicationEventPublisher` as the **last** constructor parameter.
  2. In `handleWebhook`, in the `"payment.success"` branch, after `activateSubscriptionFromPayment(payment)`:
     ```kotlin
     // payment.user.id!! is lazy but accessible here (session still open within @Transactional handleWebhook)
     eventPublisher.publishEvent(PaymentSuccessfulEvent(payment, payment.user.id!!))
     ```
  3. In `handleWebhook`, in the `"payment.failed"` branch, after `paymentRepository.save(payment)`:
     ```kotlin
     eventPublisher.publishEvent(PaymentFailedEvent(payment, payment.user.id!!))
     ```

  Add imports:
  ```kotlin
  import com.jana.notification.PaymentSuccessfulEvent
  import com.jana.notification.PaymentFailedEvent
  import org.springframework.context.ApplicationEventPublisher
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 16. **Create `NotificationController`**

  File: `src/main/kotlin/com/jana/notification/NotificationController.kt`

  ```kotlin
  package com.jana.notification

  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import org.springframework.data.domain.Page
  import org.springframework.data.domain.PageRequest
  import org.springframework.http.ResponseEntity
  import org.springframework.security.core.Authentication
  import org.springframework.web.bind.annotation.*
  import java.util.UUID

  private fun Authentication.userId() = UUID.fromString(principal as String)

  @RestController
  @RequestMapping("/api/v1/notifications")
  @Tag(name = "Notifications")
  class NotificationController(private val notificationService: NotificationService) {

      @Operation(summary = "List notifications for the authenticated user (newest first)")
      @GetMapping
      fun getAll(
          auth: Authentication,
          @RequestParam(defaultValue = "0") page: Int,
          @RequestParam(defaultValue = "20") size: Int
      ): ResponseEntity<Page<NotificationResponse>> =
          ResponseEntity.ok(notificationService.getAll(auth.userId(), PageRequest.of(page, size)))

      @Operation(summary = "Get unread notification count")
      @GetMapping("/unread-count")
      fun unreadCount(auth: Authentication): ResponseEntity<UnreadCountResponse> =
          ResponseEntity.ok(notificationService.unreadCount(auth.userId()))

      @Operation(summary = "Mark a single notification as read")
      @PutMapping("/{id}/read")
      fun markRead(
          @PathVariable id: UUID,
          auth: Authentication
      ): ResponseEntity<Void> {
          notificationService.markRead(id, auth.userId())
          return ResponseEntity.ok<Void>(null)
      }

      @Operation(summary = "Mark all notifications as read")
      @PutMapping("/read-all")
      fun markAllRead(auth: Authentication): ResponseEntity<Void> {
          notificationService.markAllRead(auth.userId())
          return ResponseEntity.ok<Void>(null)
      }

      @Operation(summary = "Delete a notification by ID")
      @DeleteMapping("/{id}")
      fun delete(
          @PathVariable id: UUID,
          auth: Authentication
      ): ResponseEntity<Void> {
          notificationService.delete(id, auth.userId())
          return ResponseEntity.noContent().build()
      }
  }
  ```

  No `@PreAuthorize` needed; `anyRequest().authenticated()` in `SecurityConfig` covers all `/api/v1/**` endpoints.

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 17. **Create `AdminNotificationController`**

  File: `src/main/kotlin/com/jana/admin/AdminNotificationController.kt`

  ```kotlin
  package com.jana.admin

  import com.jana.auth.UserRepository
  import com.jana.auth.UserRole
  import com.jana.auth.UserStatus
  import com.jana.common.BadRequestException
  import com.jana.notification.NotificationService
  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import jakarta.validation.Valid
  import jakarta.validation.constraints.NotBlank
  import org.slf4j.LoggerFactory
  import org.springframework.http.HttpStatus
  import org.springframework.http.ResponseEntity
  import org.springframework.security.access.prepost.PreAuthorize
  import org.springframework.web.bind.annotation.*

  data class BroadcastNotificationRequest(
      @field:NotBlank val title: String,
      val body: String? = null,
      val type: String = "ADMIN_BROADCAST",
      val targetRole: String? = null
  )

  @RestController
  @RequestMapping("/api/v1/admin/notifications")
  @PreAuthorize("hasRole('ADMIN')")
  @Tag(name = "Admin")
  class AdminNotificationController(
      private val userRepository: UserRepository,
      private val notificationService: NotificationService
  ) {
      private val log = LoggerFactory.getLogger(AdminNotificationController::class.java)

      @Operation(summary = "Broadcast a notification to all ACTIVE users (optionally filtered by role)")
      @PostMapping("/broadcast")
      fun broadcast(
          @Valid @RequestBody request: BroadcastNotificationRequest
      ): ResponseEntity<Map<String, String>> {
          val users = if (request.targetRole != null) {
              val role = try {
                  UserRole.valueOf(request.targetRole.uppercase())
              } catch (ex: IllegalArgumentException) {
                  throw BadRequestException("Invalid role: ${request.targetRole}. Valid values: ${UserRole.values().joinToString()}")
              }
              userRepository.findAllByRoleAndStatus(role, UserStatus.ACTIVE)
          } else {
              userRepository.findAllByStatus(UserStatus.ACTIVE)
          }

          var successCount = 0
          var failureCount = 0
          for (user in users) {
              try {
                  notificationService.createInternal(
                      userId = user.id!!,
                      type   = request.type,
                      title  = request.title,
                      body   = request.body
                  )
                  successCount++
              } catch (ex: Exception) {
                  failureCount++
                  log.warn("Broadcast notification failed for user ${user.id}: ${ex.message}")
              }
          }

          return ResponseEntity.status(HttpStatus.ACCEPTED).body(
              mapOf(
                  "message"  to "Broadcast sent",
                  "total"    to users.size.toString(),
                  "success"  to successCount.toString(),
                  "failures" to failureCount.toString()
              )
          )
      }
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 18. **Create `NotificationScheduler`**

  File: `src/main/kotlin/com/jana/notification/NotificationScheduler.kt`

  ```kotlin
  package com.jana.notification

  import com.jana.booking.BookingRepository
  import com.jana.booking.BookingStatus
  import com.jana.lesson.LessonRepository
  import com.jana.subscription.StudentSubscriptionRepository
  import org.slf4j.LoggerFactory
  import org.springframework.scheduling.annotation.Scheduled
  import org.springframework.stereotype.Component
  import java.time.Instant
  import java.time.temporal.ChronoUnit

  @Component
  class NotificationScheduler(
      private val lessonRepository: LessonRepository,
      private val bookingRepository: BookingRepository,
      private val studentSubscriptionRepository: StudentSubscriptionRepository,
      private val notificationService: NotificationService
  ) {
      private val log = LoggerFactory.getLogger(NotificationScheduler::class.java)

      /**
       * Runs every 5 minutes (default; override via LESSON_REMINDER_INTERVAL_MS env var).
       * Finds lessons starting in a 10-minute window centred on 30 minutes from now (+25 to +35 min).
       *
       * JOIN FETCH teacher in the repo query means lesson.teacher.userId is accessible here
       * without a Hibernate session. findStudentIdsByLessonIdAndStatus returns List<UUID>,
       * also avoiding lazy loading. Each createInternal starts its own REQUIRES_NEW transaction.
       */
      @Scheduled(fixedDelayString = "\${jana.scheduler.lesson-reminder-interval-ms:300000}")
      fun sendLessonStartingReminders() {
          val now       = Instant.now()
          val windowStart = now.plus(25, ChronoUnit.MINUTES)
          val windowEnd   = now.plus(35, ChronoUnit.MINUTES)

          val lessons = lessonRepository.findScheduledLessonsStartingBetween(windowStart, windowEnd)
          if (lessons.isEmpty()) return

          log.debug("Lesson reminder scheduler: found ${lessons.size} upcoming lesson(s)")

          for (lesson in lessons) {
              val lessonId     = lesson.id!!
              val lessonTitle  = lesson.title
              val teacherUserId = lesson.teacher.userId!!   // available via JOIN FETCH
              val enrolledCount = lesson.enrolledCount

              // Notify each confirmed student
              val studentIds = bookingRepository.findStudentIdsByLessonIdAndStatus(
                  lessonId, BookingStatus.CONFIRMED
              )
              for (studentId in studentIds) {
                  try {
                      notificationService.createInternal(
                          userId      = studentId,
                          type        = "LESSON_STARTING_SOON",
                          title       = "Lesson Starting Soon",
                          body        = "\"$lessonTitle\" starts in about 30 minutes.",
                          actionType  = "OPEN_LESSON",
                          actionValue = lessonId.toString()
                      )
                  } catch (ex: Exception) {
                      log.warn("Failed to send lesson reminder to student $studentId: ${ex.message}")
                  }
              }

              // Notify teacher
              try {
                  notificationService.createInternal(
                      userId     = teacherUserId,
                      type       = "LESSON_STARTING_SOON",
                      title      = "Your Lesson Starts Soon",
                      body       = "\"$lessonTitle\" starts in about 30 minutes. $enrolledCount student(s) enrolled.",
                      actionType = "OPEN_LESSON",
                      actionValue = lessonId.toString()
                  )
              } catch (ex: Exception) {
                  log.warn("Failed to send lesson reminder to teacher $teacherUserId: ${ex.message}")
              }
          }
      }

      /**
       * Runs at 09:00 UTC every day.
       * Finds subscriptions expiring in the 3-day window (3 days from now, truncated to midnight UTC).
       *
       * JOIN FETCH student and plan in the repo query means student.id!! and plan.name
       * are accessible here without a Hibernate session.
       */
      @Scheduled(cron = "0 0 9 * * *", zone = "UTC")
      fun sendSubscriptionExpiryReminders() {
          val now         = Instant.now()
          val windowStart = now.plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS)
          val windowEnd   = windowStart.plus(1, ChronoUnit.DAYS)

          val subscriptions = studentSubscriptionRepository.findExpiringBetween(windowStart, windowEnd)
          if (subscriptions.isEmpty()) return

          log.debug("Subscription expiry reminder scheduler: found ${subscriptions.size} subscription(s)")

          for (subscription in subscriptions) {
              try {
                  notificationService.createInternal(
                      userId     = subscription.student.id!!,  // JOIN FETCH: no lazy load
                      type       = "SUBSCRIPTION_EXPIRING",
                      title      = "Subscription Expiring Soon",
                      body       = "Your ${subscription.plan.name} subscription expires in 3 days. Renew to keep booking lessons.",
                      actionType = "OPEN_SUBSCRIPTIONS"
                  )
              } catch (ex: Exception) {
                  log.warn("Failed to send subscription expiry reminder for sub ${subscription.id}: ${ex.message}")
              }
          }
      }
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 19. **Update `JanaApplication` — add `@EnableScheduling`**

  File: `src/main/kotlin/com/jana/JanaApplication.kt`

  Add `@EnableScheduling` annotation:

  ```kotlin
  package com.jana

  import org.springframework.boot.autoconfigure.SpringBootApplication
  import org.springframework.boot.context.properties.ConfigurationPropertiesScan
  import org.springframework.boot.runApplication
  import org.springframework.scheduling.annotation.EnableScheduling

  @SpringBootApplication
  @ConfigurationPropertiesScan
  @EnableScheduling
  class JanaApplication

  fun main(args: Array<String>) {
      runApplication<JanaApplication>(*args)
  }
  ```

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 20. **Update `application.yml` — add scheduler configuration**

  File: `src/main/resources/application.yml`

  Under the `jana:` block, after the `payment:` section, add:

  ```yaml
  scheduler:
    lesson-reminder-interval-ms: ${LESSON_REMINDER_INTERVAL_MS:300000}
  ```

  This satisfies `fixedDelayString = "${jana.scheduler.lesson-reminder-interval-ms:300000}"` in `NotificationScheduler`. The `:300000` default makes the annotation itself a safe fallback, but the YAML property enables external override.

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 21. **Write unit tests: `NotificationServiceTest`**

  File: `src/test/kotlin/com/jana/notification/NotificationServiceTest.kt`

  Six test cases. Set up: construct `NotificationService` directly with four `mockk<>()` dependencies in `@BeforeEach`. No `@SpringBootTest`.

  ```
  Test cases:
  1. createInternal_persistsNotification
     - userRepo.findById returns a User mock
     - deviceTokenRepo.findAllByUserIdAndIsActiveTrue returns emptyList()
     - notificationRepo.save answers { firstArg() }
     - Call createInternal(userId, "TYPE", "Title")
     - verify { notificationRepo.save(match { it.type == "TYPE" && it.title == "Title" }) }
     - verify(exactly = 0) { fcmService.sendToTokens(any(), any(), any(), any()) }

  2. createInternal_fanOutFcm_toActiveTokens
     - userRepo returns User, deviceTokenRepo returns two DeviceToken mocks (tokens "tok1", "tok2")
     - fcmService.sendToTokens just runs (every { sendToTokens(any(), any(), any(), any()) } just runs)
     - Call createInternal(userId, "TYPE", "Title", actionType = "ACT", actionValue = "val")
     - verify { fcmService.sendToTokens(listOf("tok1","tok2"), "Title", null, match { it["type"] == "TYPE" && it["actionType"] == "ACT" }) }

  3. createInternal_userNotFound_silentlyReturns
     - userRepo.findById returns Optional.empty()
     - Call createInternal(UUID.randomUUID(), "T", "T")
     - verify(exactly = 0) { notificationRepo.save(any()) }

  4. markRead_wrongUser_throwsForbidden
     - notificationRepo.findById returns a Notification mock with user.id = someOtherUserId
     - assertThrows<ForbiddenException> { notificationService.markRead(notifId, requestingUserId) }

  5. markAllRead_success
     - every { notificationRepo.markAllReadForUser(userId) } just runs
     - notificationService.markAllRead(userId)
     - verify { notificationRepo.markAllReadForUser(userId) }

  6. delete_success
     - notificationRepo.findById returns Notification with matching user.id
     - notificationRepo.delete just runs
     - notificationService.delete(id, userId)
     - verify { notificationRepo.delete(any()) }
  ```

  Verify: `.\gradlew.bat test --tests "com.jana.notification.NotificationServiceTest" --no-daemon` — all 6 pass.

---

- [ ] 22. **Write unit tests: `NotificationEventListenerTest`**

  File: `src/test/kotlin/com/jana/notification/NotificationEventListenerTest.kt`

  Six test cases. Set up: `notificationService = mockk()` with `every { createInternal(any(), any(), any(), any(), any(), any(), any(), any()) } just runs`; `bookingRepository = mockk()`; construct `NotificationEventListener(notificationService, bookingRepository)`.

  ```
  Test cases:
  1. onBookingConfirmed_notifiesStudentAndTeacher
     - Build lesson mock (id, title, startAt, teacher with userId)
     - Build student mock (id, fullName)
     - Build booking mock (id, lesson, student)
     - bookingRepository.findById(bookingId) returns Optional.of(booking)
     - Call listener.onBookingConfirmed(BookingConfirmedEvent(booking))
     - verify createInternal called with userId=studentId, type="BOOKING_CONFIRMED"
     - verify createInternal called with userId=teacherUserId, type="NEW_BOOKING"

  2. onBookingCancelled_notifiesStudentAndTeacher
     - Same mock setup; call onBookingCancelled
     - verify createInternal twice with type="BOOKING_CANCELLED"

  3. onLessonStarted_notifiesAllConfirmedStudents
     - Build lesson mock (id, title)
     - Two Booking mocks with student.id set; bookingRepository.findAllByLessonIdAndStatus returns them
     - Call onLessonStarted(LessonStartedEvent(lesson))
     - verify createInternal called exactly 2 times with type="LESSON_LIVE"

  4. onLessonCancelled_notifiesAffectedStudents
     - Build lesson mock (id, title)
     - affectedStudentIds = listOf(UUID1, UUID2)
     - Call onLessonCancelled(LessonCancelledEvent(lesson, affectedStudentIds))
     - verify createInternal called exactly 2 times with type="LESSON_CANCELLED"

  5. onPaymentSuccessful_notifiesStudent
     - payment mock with amount=BigDecimal("100"), currency="EGP"
     - userId = UUID.randomUUID()
     - Call onPaymentSuccessful(PaymentSuccessfulEvent(payment, userId))
     - verify createInternal(userId=userId, type="PAYMENT_SUCCESS", body=match { it!!.contains("100") })

  6. onPaymentFailed_notifiesStudent
     - Same structure; type="PAYMENT_FAILED"
  ```

  Verify: `.\gradlew.bat test --tests "com.jana.notification.NotificationEventListenerTest" --no-daemon` — all 6 pass.

---

- [ ] 23. **Write unit tests: `NotificationSchedulerTest`**

  File: `src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt`

  Three test cases. Dependencies: `lessonRepository`, `bookingRepository`, `studentSubscriptionRepository`, `notificationService` — all `mockk()`. Construct `NotificationScheduler(...)` directly.

  ```
  Test cases:
  1. sendLessonStartingReminders_findsUpcomingLessons_sendsNotifications
     - Build Lesson mock: id, title, enrolledCount=2, teacher.userId set
     - lessonRepository.findScheduledLessonsStartingBetween(any(), any()) returns listOf(lesson)
     - bookingRepository.findStudentIdsByLessonIdAndStatus(lessonId, CONFIRMED)
         returns listOf(studentId1, studentId2)
     - notificationService.createInternal(...) just runs
     - Call scheduler.sendLessonStartingReminders()
     - verify createInternal called 3 times total (2 students + 1 teacher)
     - verify createInternal(userId=teacherUserId, type="LESSON_STARTING_SOON",
         body=match { it!!.contains("2 student(s)") })

  2. sendSubscriptionExpiryReminders_findsExpiringSubscriptions_sendsNotifications
     - Build StudentSubscription mock: student.id=studentId, plan.name="Basic"
     - studentSubscriptionRepository.findExpiringBetween(any(), any()) returns listOf(sub)
     - notificationService.createInternal(...) just runs
     - Call scheduler.sendSubscriptionExpiryReminders()
     - verify createInternal(userId=studentId, type="SUBSCRIPTION_EXPIRING",
         body=match { it!!.contains("Basic") })

  3. sendLessonStartingReminders_noUpcomingLessons_sendsNothing
     - lessonRepository.findScheduledLessonsStartingBetween(any(), any()) returns emptyList()
     - Call scheduler.sendLessonStartingReminders()
     - verify(exactly = 0) { notificationService.createInternal(any(), any(), any(), any(), any(), any(), any(), any()) }
  ```

  Verify: `.\gradlew.bat test --tests "com.jana.notification.NotificationSchedulerTest" --no-daemon` — all 3 pass.

---

- [ ] 24. **Update existing tests for the new `ApplicationEventPublisher` dependency**

  Three files to update:

  **`BookingServiceTest.kt`** — `setUp()`: add `val eventPublisher = mockk<ApplicationEventPublisher>()` and `every { eventPublisher.publishEvent(any()) } just runs`. Pass `eventPublisher = eventPublisher` as the last arg in the `BookingService(...)` constructor call. Add import `org.springframework.context.ApplicationEventPublisher`.

  **`LessonServiceTest.kt`** — same pattern: add `eventPublisher` mock, stub `publishEvent(any())`, pass as last arg to `LessonService(...)`.

  **`PaymentServiceTest.kt`** — same pattern: add `eventPublisher` mock, stub `publishEvent(any())`, pass as last arg to `PaymentService(...)`.

  Verify: `.\gradlew.bat test --no-daemon` — all existing tests pass alongside the 15 new ones (~109 total; `AuthIntegrationTest` may fail due to missing Docker — this is a pre-existing issue, not introduced by Phase 8).

---

- [ ] 25. **Update `README.md` — mark Phase 9 notifications done, add Phase 10**

  File: `README.md`

  Replace the existing Phase 9 row:
  ```
  | Phase 9 | Reviews, notifications, admin | ⏳ Pending |
  ```
  with two rows:
  ```
  | Phase 9  | Notifications & FCM push                     | ✅ Done    |
  | Phase 10 | Reviews & admin panel                        | ⏳ Pending |
  ```

  Verify: `.\gradlew.bat test --no-daemon` — build and all tests pass. Commit with:
  ```
  feat: implement Phase 8 — notifications, FCM push, event listeners, scheduled reminders
  ```

---

## Risk notes

| Risk | Mitigation |
|---|---|
| `@TransactionalEventListener(AFTER_COMMIT) + @Transactional` creates a new transaction on the event thread synchronously | This is the standard Spring pattern and is intentional. Each handler's transaction is small (reload + N `REQUIRES_NEW` saves). If performance becomes an issue, switch to `@Async` + dedicated executor — out of scope for Phase 8. |
| `Notification.type` column name might conflict with Hibernate discriminator | No `@Inheritance` on `Notification` entity so there is no discriminator column. Verified safe. |
| `JsonbMapType` uses `Types.VARCHAR` (TEXT) while the column is `JSONB` | This is by design per the existing comment in `JsonbMapType.kt`. PostgreSQL silently casts TEXT to JSONB on write. No runtime error. |
| `PaymentService` now accesses `payment.user.id!!` in the failed branch, triggering a lazy load | This load happens within `@Transactional handleWebhook` where the session is open. Safe. If `payment.user` was never accessed before (failed path), Hibernate fires one SELECT for the User. Negligible cost. |
| Broadcast fan-out for large user bases blocks the HTTP thread | The spec says synchronous fan-out for Phase 8; async fan-out can be added in a later phase. Each `createInternal(REQUIRES_NEW)` is a small transaction. |
| Duplicate lesson reminders if the scheduler runs twice within a window | No deduplication key on notifications table. Acceptable for Phase 8; can add a unique constraint on `(user_id, type, action_value, DATE(sent_at))` in a later migration if needed. |

## File creation checklist

New files:
- `src/main/resources/db/migration/V9__notifications.sql`
- `src/main/kotlin/com/jana/notification/Notification.kt`
- `src/main/kotlin/com/jana/notification/NotificationRepository.kt`
- `src/main/kotlin/com/jana/notification/NotificationDtos.kt`
- `src/main/kotlin/com/jana/notification/FcmService.kt`
- `src/main/kotlin/com/jana/notification/NotificationEvents.kt`
- `src/main/kotlin/com/jana/notification/NotificationService.kt`
- `src/main/kotlin/com/jana/notification/NotificationEventListener.kt`
- `src/main/kotlin/com/jana/notification/NotificationController.kt`
- `src/main/kotlin/com/jana/notification/NotificationScheduler.kt`
- `src/main/kotlin/com/jana/admin/AdminNotificationController.kt`
- `src/test/kotlin/com/jana/notification/NotificationServiceTest.kt`
- `src/test/kotlin/com/jana/notification/NotificationEventListenerTest.kt`
- `src/test/kotlin/com/jana/notification/NotificationSchedulerTest.kt`

Modified files:
- `src/main/kotlin/com/jana/JanaApplication.kt` — add `@EnableScheduling`
- `src/main/kotlin/com/jana/auth/AuthRepositories.kt` — add two `UserRepository` methods
- `src/main/kotlin/com/jana/lesson/LessonRepository.kt` — add `findScheduledLessonsStartingBetween`
- `src/main/kotlin/com/jana/booking/BookingRepository.kt` — add `findStudentIdsByLessonIdAndStatus`
- `src/main/kotlin/com/jana/subscription/SubscriptionRepository.kt` — add `findExpiringBetween`
- `src/main/kotlin/com/jana/booking/BookingService.kt` — add publisher, publish events
- `src/main/kotlin/com/jana/lesson/LessonService.kt` — add publisher, publish events
- `src/main/kotlin/com/jana/payment/PaymentService.kt` — add publisher, publish events
- `src/main/resources/application.yml` — add `jana.scheduler` block
- `src/test/kotlin/com/jana/booking/BookingServiceTest.kt` — add publisher mock
- `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt` — add publisher mock
- `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt` — add publisher mock
- `README.md` — split Phase 9 row
