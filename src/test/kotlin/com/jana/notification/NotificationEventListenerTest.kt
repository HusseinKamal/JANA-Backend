package com.jana.notification

import com.jana.auth.User
import com.jana.booking.Booking
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.lesson.Lesson
import com.jana.payment.Payment
import com.jana.teacher.TeacherProfile
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class NotificationEventListenerTest {

    private lateinit var notificationService: NotificationService
    private lateinit var bookingRepository: BookingRepository

    private lateinit var listener: NotificationEventListener

    @BeforeEach
    fun setUp() {
        notificationService = mockk()
        bookingRepository   = mockk()

        every {
            notificationService.createInternal(
                userId      = any(),
                type        = any(),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        } just runs

        listener = NotificationEventListener(notificationService, bookingRepository)
    }

    // ── 1: BookingConfirmed notifies student and teacher ──────────────────────

    @Test
    fun onBookingConfirmed_notifiesStudentAndTeacher() {
        val studentId     = UUID.randomUUID()
        val teacherUserId = UUID.randomUUID()
        val lessonId      = UUID.randomUUID()
        val bookingId     = UUID.randomUUID()

        val teacherProfile = mockk<TeacherProfile>().also { every { it.userId } returns teacherUserId }
        val lesson = mockk<Lesson>().also {
            every { it.id }      returns lessonId
            every { it.title }   returns "Math Lesson"
            every { it.startAt } returns Instant.now().plusSeconds(3600)
            every { it.teacher } returns teacherProfile
        }
        val student = mockk<User>().also {
            every { it.id }       returns studentId
            every { it.fullName } returns "Alice"
        }
        val booking = mockk<Booking>().also {
            every { it.id }      returns bookingId
            every { it.lesson }  returns lesson
            every { it.student } returns student
        }

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        listener.onBookingConfirmed(BookingConfirmedEvent(booking))

        verify { notificationService.createInternal(userId = studentId, type = "BOOKING_CONFIRMED", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
        verify { notificationService.createInternal(userId = teacherUserId, type = "NEW_BOOKING", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
    }

    // ── 2: BookingCancelled notifies student and teacher ──────────────────────

    @Test
    fun onBookingCancelled_notifiesStudentAndTeacher() {
        val studentId     = UUID.randomUUID()
        val teacherUserId = UUID.randomUUID()
        val lessonId      = UUID.randomUUID()
        val bookingId     = UUID.randomUUID()

        val teacherProfile = mockk<TeacherProfile>().also { every { it.userId } returns teacherUserId }
        val lesson = mockk<Lesson>().also {
            every { it.id }      returns lessonId
            every { it.title }   returns "Math Lesson"
            every { it.teacher } returns teacherProfile
        }
        val student = mockk<User>().also {
            every { it.id } returns studentId
        }
        val booking = mockk<Booking>().also {
            every { it.id }      returns bookingId
            every { it.lesson }  returns lesson
            every { it.student } returns student
        }

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        listener.onBookingCancelled(BookingCancelledEvent(booking))

        verify { notificationService.createInternal(userId = studentId, type = "BOOKING_CANCELLED", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
        verify { notificationService.createInternal(userId = teacherUserId, type = "BOOKING_CANCELLED", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
    }

    // ── 3: LessonStarted notifies all confirmed students ─────────────────────

    @Test
    fun onLessonStarted_notifiesAllConfirmedStudents() {
        val lessonId   = UUID.randomUUID()
        val studentId1 = UUID.randomUUID()
        val studentId2 = UUID.randomUUID()

        val lesson = mockk<Lesson>().also {
            every { it.id }    returns lessonId
            every { it.title } returns "Math Lesson"
        }

        val student1 = mockk<User>().also { every { it.id } returns studentId1 }
        val student2 = mockk<User>().also { every { it.id } returns studentId2 }

        val booking1 = mockk<Booking>().also { every { it.student } returns student1 }
        val booking2 = mockk<Booking>().also { every { it.student } returns student2 }

        every { bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED) } returns listOf(booking1, booking2)

        listener.onLessonStarted(LessonStartedEvent(lesson))

        verify(exactly = 2) { notificationService.createInternal(userId = any(), type = "LESSON_LIVE", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
    }

    // ── 4: LessonCancelled notifies affected students ─────────────────────────

    @Test
    fun onLessonCancelled_notifiesAffectedStudents() {
        val lessonId  = UUID.randomUUID()
        val studentId1 = UUID.randomUUID()
        val studentId2 = UUID.randomUUID()

        val lesson = mockk<Lesson>().also {
            every { it.id }    returns lessonId
            every { it.title } returns "Math Lesson"
        }

        listener.onLessonCancelled(LessonCancelledEvent(lesson, listOf(studentId1, studentId2)))

        verify(exactly = 2) { notificationService.createInternal(userId = any(), type = "LESSON_CANCELLED", title = any(), body = any(), actionType = any(), actionValue = any(), imageUrl = any(), meta = any()) }
    }

    // ── 5: PaymentSuccessful notifies student ─────────────────────────────────

    @Test
    fun onPaymentSuccessful_notifiesStudent() {
        val studentId = UUID.randomUUID()
        val payment   = mockk<Payment>().also {
            every { it.amount }   returns BigDecimal("100")
            every { it.currency } returns "EGP"
        }

        listener.onPaymentSuccessful(PaymentSuccessfulEvent(payment, studentId))

        verify {
            notificationService.createInternal(
                userId     = studentId,
                type       = "PAYMENT_SUCCESS",
                title      = any(),
                body       = match { it != null && it.contains("100") },
                actionType = any(),
                actionValue = any(),
                imageUrl   = any(),
                meta       = any()
            )
        }
    }

    // ── 6: PaymentFailed notifies student ─────────────────────────────────────

    @Test
    fun onPaymentFailed_notifiesStudent() {
        val studentId = UUID.randomUUID()
        val payment   = mockk<Payment>().also {
            every { it.amount }   returns BigDecimal("100")
            every { it.currency } returns "EGP"
        }

        listener.onPaymentFailed(PaymentFailedEvent(payment, studentId))

        verify {
            notificationService.createInternal(
                userId     = studentId,
                type       = "PAYMENT_FAILED",
                title      = any(),
                body       = match { it != null && it.contains("100") },
                actionType = any(),
                actionValue = any(),
                imageUrl   = any(),
                meta       = any()
            )
        }
    }
}
