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
