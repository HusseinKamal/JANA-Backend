package com.jana.booking

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.notification.BookingCancelledEvent
import com.jana.notification.BookingConfirmedEvent
import com.jana.student.StudentRepository
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.teacher.TeacherRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Service
class BookingService(
    private val bookingRepository: BookingRepository,
    private val lessonRepository: LessonRepository,
    private val userRepository: UserRepository,
    private val teacherRepository: TeacherRepository,
    private val studentRepository: StudentRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val auditLogService: AuditLogService
) {

    @Transactional
    fun bookLesson(studentUserId: UUID, req: CreateBookingRequest): BookingResponse {
        val user = userRepository.findById(studentUserId)
            .orElseThrow { NotFoundException("User not found") }

        // PESSIMISTIC_WRITE lock prevents concurrent overbooking
        val lesson = lessonRepository.findByIdForUpdate(req.lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        if (lesson.status != LessonStatus.SCHEDULED)
            throw BadRequestException("Lesson is not available for booking (status: ${lesson.status})")

        // lesson.teacher.userId is the read-only FK mirror — avoids loading the full User entity
        if (lesson.teacher.userId == studentUserId)
            throw BadRequestException("Teachers cannot book their own lessons")

        if (bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
                req.lessonId, studentUserId, BookingStatus.CANCELLED
            )
        ) throw ConflictException("You have already booked this lesson")

        if (lesson.enrolledCount >= lesson.capacity)
            throw ConflictException("Lesson is fully booked")

        // ── Subscription / credit entitlement ─────────────────────────────────
        val paymentStatus: PaymentStatus
        var lockedSub: StudentSubscription? = null

        if (lesson.price > BigDecimal.ZERO) {
            val activeSubs = studentSubscriptionRepository.findActiveByStudentId(
                studentUserId, Instant.now()
            )
            val activeSub = activeSubs.firstOrNull()
                ?: throw BadRequestException(
                    "No active subscription with available credits. Please subscribe to a plan."
                )
            lockedSub = studentSubscriptionRepository.findByIdForUpdate(activeSub.id!!)
                .orElseThrow { NotFoundException("Subscription not found") }
            if (lockedSub.remainingCredits <= 0)
                throw BadRequestException("Your subscription has no remaining lesson credits.")
            paymentStatus = PaymentStatus.PAID
        } else {
            paymentStatus = PaymentStatus.WAIVED
        }

        lesson.enrolledCount += 1
        lessonRepository.save(lesson)

        val booking = Booking(
            lesson        = lesson,
            student       = user,
            status        = BookingStatus.CONFIRMED,
            paymentStatus = paymentStatus,
            bookedAt      = Instant.now()
        )
        val saved = bookingRepository.save(booking)

        auditLogService.record(
            actorId    = studentUserId,
            action     = AuditAction.BOOKING_CONFIRMED,
            entityType = "Booking",
            entityId   = saved.id!!.toString(),
            newValue   = mapOf("lessonId" to req.lessonId.toString())
        )

        // Decrement credit after booking is committed (under pessimistic lock)
        if (lockedSub != null) {
            lockedSub.remainingCredits -= 1
            studentSubscriptionRepository.save(lockedSub)
        }

        eventPublisher.publishEvent(BookingConfirmedEvent(saved))
        return saved.toResponse()
    }

    @Transactional(readOnly = true)
    fun getBooking(bookingId: UUID, requestingUserId: UUID): BookingResponse {
        val booking = bookingRepository.findById(bookingId)
            .orElseThrow { NotFoundException("Booking not found") }

        if (booking.student.id != requestingUserId && booking.lesson.teacher.userId != requestingUserId)
            throw ForbiddenException("You do not have permission to access this booking")

        return booking.toResponse()
    }

    @Transactional(readOnly = true)
    fun getMyBookings(studentUserId: UUID, pageable: Pageable): Page<BookingResponse> =
        bookingRepository.findAllByStudentIdOrderByBookedAtDesc(studentUserId, pageable)
            .map { it.toResponse() }

    @Transactional(readOnly = true)
    fun getUpcomingLessons(studentUserId: UUID, pageable: Pageable): Page<BookingResponse> =
        bookingRepository.findUpcomingForStudent(
            studentUserId, Instant.now(), BookingStatus.CONFIRMED, pageable
        ).map { it.toResponse() }

    @Transactional
    fun cancelBooking(studentUserId: UUID, bookingId: UUID): BookingResponse {
        val booking = bookingRepository.findById(bookingId)
            .orElseThrow { NotFoundException("Booking not found") }

        if (booking.student.id != studentUserId)
            throw ForbiddenException("You can only cancel your own bookings")

        if (booking.status != BookingStatus.CONFIRMED)
            throw BadRequestException("Booking is already cancelled")

        if (booking.lesson.status != LessonStatus.SCHEDULED)
            throw BadRequestException("Cannot cancel booking for a lesson that is no longer scheduled")

        booking.status      = BookingStatus.CANCELLED
        booking.cancelledAt = Instant.now()
        bookingRepository.save(booking)

        auditLogService.record(
            actorId    = studentUserId,
            action     = AuditAction.BOOKING_CANCELLED,
            entityType = "Booking",
            entityId   = bookingId.toString()
        )

        eventPublisher.publishEvent(BookingCancelledEvent(booking))

        // PESSIMISTIC_WRITE lock for safe decrement
        val lesson = lessonRepository.findByIdForUpdate(booking.lesson.id!!)
            .orElseThrow { NotFoundException("Lesson not found") }
        lesson.enrolledCount = maxOf(0, lesson.enrolledCount - 1)
        lessonRepository.save(lesson)

        // ── Credit refund on cancellation ─────────────────────────────────────
        if (booking.paymentStatus == PaymentStatus.PAID) {
            val activeSubs = studentSubscriptionRepository.findActiveByStudentId(
                booking.student.id!!, Instant.now()
            )
            val currentSub = activeSubs.firstOrNull()
            if (currentSub != null) {
                val lockedSub = studentSubscriptionRepository.findByIdForUpdate(currentSub.id!!)
                    .orElse(null)
                if (lockedSub != null) {
                    lockedSub.remainingCredits = minOf(
                        lockedSub.remainingCredits + 1,
                        lockedSub.plan.lessonCredits
                    )
                    studentSubscriptionRepository.save(lockedSub)
                }
            }
            // If no active subscription exists at cancellation time, credit is not refunded
            // (subscription may have expired; this is by design).
        }

        return booking.toResponse()
    }

    @Transactional(readOnly = true)
    fun getStudentsByTeacher(teacherUserId: UUID, pageable: Pageable): Page<StudentSummaryResponse> {
        val teacherProfile = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }

        val users = bookingRepository.findStudentsByTeacher(
            teacherProfile.id!!, BookingStatus.CONFIRMED, pageable
        )
        return users.map { user ->
            @Suppress("UNUSED_VARIABLE")
            val profile = studentRepository.findByUserId(user.id!!).orElse(null)
            StudentSummaryResponse(id = user.id!!, email = user.email, fullName = user.fullName)
        }
    }
}
