package com.jana.notification

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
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
    @Transactional(propagation = Propagation.REQUIRES_NEW)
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
    @Transactional(propagation = Propagation.REQUIRES_NEW)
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
    @Transactional(propagation = Propagation.REQUIRES_NEW)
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
    @Transactional(propagation = Propagation.REQUIRES_NEW)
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
