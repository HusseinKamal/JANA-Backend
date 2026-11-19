package com.jana.notification

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.lesson.LessonRepository
import com.jana.subscription.StudentSubscriptionRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.temporal.ChronoUnit

@Component
class NotificationScheduler(
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val notificationService: NotificationService,
    private val notificationRepository: NotificationRepository
) {
    private val log = LoggerFactory.getLogger(NotificationScheduler::class.java)

    /**
     * Runs every 5 minutes (default; override via LESSON_REMINDER_INTERVAL_MS env var).
     * Finds lessons starting in a 10-minute window centred on 30 minutes from now (+25 to +35 min).
     *
     * JOIN FETCH teacher in the repo query means lesson.teacher.userId is accessible here
     * without a Hibernate session. findStudentIdsByLessonIdAndStatus returns List<UUID>,
     * also avoiding lazy loading. Each createInternal starts its own REQUIRES_NEW transaction.
     *
     * The 60-minute deduplication check prevents duplicate notifications when the scheduler
     * fires every 5 minutes and a lesson falls in the reminder window on multiple ticks.
     */
    @Transactional(readOnly = true)
    @Scheduled(fixedDelayString = "\${jana.scheduler.lesson-reminder-interval-ms:300000}")
    fun sendLessonStartingReminders() {
        val now         = Instant.now()
        val windowStart = now.plus(25, ChronoUnit.MINUTES)
        val windowEnd   = now.plus(35, ChronoUnit.MINUTES)

        val lessons = lessonRepository.findScheduledLessonsStartingBetween(windowStart, windowEnd)
        if (lessons.isEmpty()) return

        log.debug("Lesson reminder scheduler: found ${lessons.size} upcoming lesson(s)")

        for (lesson in lessons) {
            val lessonId      = lesson.id!!
            val lessonTitle   = lesson.title
            val teacherUserId = lesson.teacher.userId!!   // available via JOIN FETCH
            val enrolledCount = lesson.enrolledCount

            // Notify each confirmed student, skipping those already notified in the last 60 min
            val studentIds = bookingRepository.findStudentIdsByLessonIdAndStatus(
                lessonId, BookingStatus.CONFIRMED
            )
            for (studentId in studentIds) {
                val cutoff = Instant.now().minus(60, ChronoUnit.MINUTES)
                if (notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
                        studentId, "LESSON_STARTING_SOON", lessonId.toString(), cutoff
                    )
                ) continue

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

            // Notify teacher (no deduplication — teacher always gets one reminder per scheduler run)
            try {
                notificationService.createInternal(
                    userId      = teacherUserId,
                    type        = "LESSON_STARTING_SOON",
                    title       = "Your Lesson Starts Soon",
                    body        = "\"$lessonTitle\" starts in about 30 minutes. $enrolledCount student(s) enrolled.",
                    actionType  = "OPEN_LESSON",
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
