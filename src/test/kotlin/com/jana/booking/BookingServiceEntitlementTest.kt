package com.jana.booking

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.lesson.LessonType
import com.jana.student.StudentRepository
import com.jana.subscription.PlanStatus
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionPlan
import com.jana.subscription.SubscriptionStatus
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationEventPublisher
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class BookingServiceEntitlementTest {

    private lateinit var bookingRepository: BookingRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var userRepository: UserRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var studentRepository: StudentRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var eventPublisher: ApplicationEventPublisher
    private lateinit var auditLogService: AuditLogService

    private lateinit var bookingService: BookingService

    private val studentUserId = UUID.randomUUID()
    private val teacherUserId = UUID.randomUUID()
    private val lessonId      = UUID.randomUUID()
    private val bookingId     = UUID.randomUUID()
    private val subjectId     = UUID.randomUUID()

    private val futureStart = Instant.now().plusSeconds(3_600)
    private val futureEnd   = Instant.now().plusSeconds(7_200)

    @BeforeEach
    fun setUp() {
        bookingRepository             = mockk()
        lessonRepository              = mockk()
        userRepository                = mockk()
        teacherRepository             = mockk()
        studentRepository             = mockk()
        studentSubscriptionRepository = mockk()
        eventPublisher                = mockk()
        auditLogService               = mockk(relaxed = true)
        every { eventPublisher.publishEvent(any<Any>()) } just runs

        bookingService = BookingService(
            bookingRepository             = bookingRepository,
            lessonRepository              = lessonRepository,
            userRepository                = userRepository,
            teacherRepository             = teacherRepository,
            studentRepository             = studentRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            eventPublisher                = eventPublisher,
            auditLogService               = auditLogService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildLessonMock(price: BigDecimal = BigDecimal.ZERO): Lesson {
        val statusHolder   = arrayOf(LessonStatus.SCHEDULED)
        val enrolledHolder = arrayOf(0)
        val teacherMock    = mockk<TeacherProfile>().also { tp ->
            every { tp.userId } returns teacherUserId
        }
        val teacherUserMock = mockk<User>().also { every { it.fullName } returns "Test Teacher" }
        every { teacherMock.user } returns teacherUserMock

        val subjectMock = mockk<com.jana.subject.Subject>().also { s ->
            every { s.id }   returns subjectId
            every { s.name } returns "Math"
        }

        return mockk<Lesson>().also { lesson ->
            every { lesson.id }            returns lessonId
            every { lesson.teacher }       returns teacherMock
            every { lesson.subject }       returns subjectMock
            every { lesson.title }         returns "Test Lesson"
            every { lesson.startAt }       returns futureStart
            every { lesson.endAt }         returns futureEnd
            every { lesson.timezone }      returns "UTC"
            every { lesson.price }         returns price
            every { lesson.currency }      returns "EGP"
            every { lesson.capacity }      returns 10
            every { lesson.lessonType }    returns LessonType.ONE_TO_ONE
            every { lesson.description }   returns null
            every { lesson.createdAt }     returns Instant.now()
            every { lesson.status }            answers { statusHolder[0] }
            every { lesson.status = any() }    answers { statusHolder[0] = firstArg() }
            every { lesson.enrolledCount }         answers { enrolledHolder[0] }
            every { lesson.enrolledCount = any() } answers { enrolledHolder[0] = firstArg() }
        }
    }

    private fun buildPlan(credits: Int = 5): SubscriptionPlan =
        SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = credits,
            status        = PlanStatus.ACTIVE
        ).apply { id = UUID.randomUUID() }

    private fun buildSubscriptionMock(remainingCredits: Int, plan: SubscriptionPlan): StudentSubscription {
        val creditsHolder = arrayOf(remainingCredits)
        return mockk<StudentSubscription>().also { sub ->
            every { sub.id }                       returns UUID.randomUUID()
            every { sub.plan }                     returns plan
            every { sub.status }                   returns SubscriptionStatus.ACTIVE
            every { sub.remainingCredits }             answers { creditsHolder[0] }
            every { sub.remainingCredits = any() }     answers { creditsHolder[0] = firstArg() }
        }
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun bookLesson_freeLesson_noSubscriptionRequired() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(price = BigDecimal.ZERO)

        val savedBooking = mockk<Booking>().also { bk ->
            every { bk.id }            returns bookingId
            every { bk.lesson }        returns lesson
            every { bk.student }       returns student
            every { bk.status }        returns BookingStatus.CONFIRMED
            every { bk.paymentStatus } returns PaymentStatus.WAIVED
            every { bk.bookedAt }      returns Instant.now()
            every { bk.cancelledAt }   returns null
        }

        every { userRepository.findById(studentUserId) }       returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false
        every { lessonRepository.save(lesson) }                returns lesson
        every { bookingRepository.save(any()) }                returns savedBooking

        val result = bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))

        verify(exactly = 0) { studentSubscriptionRepository.findActiveByStudentId(any(), any()) }
        assertEquals(PaymentStatus.WAIVED, result.paymentStatus)
    }

    @Test
    fun bookLesson_paidLesson_noActiveSubscription_throwsBadRequest() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(price = BigDecimal("100"))

        every { userRepository.findById(studentUserId) }       returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns emptyList()

        val ex = assertThrows<BadRequestException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assert(ex.message!!.contains("No active subscription")) {
            "Expected 'No active subscription' in message: ${ex.message}"
        }
    }

    @Test
    fun bookLesson_paidLesson_noCreditsLeft_throwsBadRequest() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(price = BigDecimal("100"))
        val plan    = buildPlan(credits = 5)
        val subMock = buildSubscriptionMock(remainingCredits = 0, plan = plan)

        every { userRepository.findById(studentUserId) }       returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns listOf(subMock)
        every { studentSubscriptionRepository.findByIdForUpdate(subMock.id!!) }             returns Optional.of(subMock)

        val ex = assertThrows<BadRequestException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assert(ex.message!!.contains("no remaining lesson credits")) {
            "Expected 'no remaining lesson credits' in message: ${ex.message}"
        }
    }

    @Test
    fun bookLesson_paidLesson_deductsOneCredit() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(price = BigDecimal("100"))
        val plan    = buildPlan(credits = 5)
        val subMock = buildSubscriptionMock(remainingCredits = 3, plan = plan)

        val savedBooking = mockk<Booking>().also { bk ->
            every { bk.id }            returns bookingId
            every { bk.lesson }        returns lesson
            every { bk.student }       returns student
            every { bk.status }        returns BookingStatus.CONFIRMED
            every { bk.paymentStatus } returns PaymentStatus.PAID
            every { bk.bookedAt }      returns Instant.now()
            every { bk.cancelledAt }   returns null
        }

        every { userRepository.findById(studentUserId) }       returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns listOf(subMock)
        every { studentSubscriptionRepository.findByIdForUpdate(subMock.id!!) }             returns Optional.of(subMock)
        every { lessonRepository.save(lesson) }                returns lesson
        every { bookingRepository.save(any()) }                returns savedBooking
        every { studentSubscriptionRepository.save(subMock) }  returns subMock

        val result = bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))

        assertEquals(2, subMock.remainingCredits)
        verify(exactly = 1) { studentSubscriptionRepository.save(subMock) }
        assertEquals(PaymentStatus.PAID, result.paymentStatus)
    }

    @Test
    fun cancelBooking_paidLesson_refundsOneCredit() {
        val plan    = buildPlan(credits = 5)
        val subMock = buildSubscriptionMock(remainingCredits = 2, plan = plan)

        val studentMock = mockk<User>().also { every { it.id } returns studentUserId }

        val bookingLessonMock = mockk<Lesson>().also { l ->
            every { l.id }     returns lessonId
            every { l.status } returns LessonStatus.SCHEDULED
        }

        // Real Booking with PAID status
        val booking = Booking(
            lesson        = bookingLessonMock,
            student       = studentMock,
            status        = BookingStatus.CONFIRMED,
            paymentStatus = PaymentStatus.PAID,
            bookedAt      = Instant.now()
        ).also { it.id = bookingId }

        // Locked lesson for enrolledCount decrement
        val enrolledHolder = arrayOf(1)
        val lockedLesson   = buildLessonMock(price = BigDecimal("100")).also { l ->
            every { l.enrolledCount }         answers { enrolledHolder[0] }
            every { l.enrolledCount = any() } answers { enrolledHolder[0] = firstArg() }
        }

        // Also stub toResponse() fields on bookingLessonMock
        val teacherMock     = mockk<com.jana.teacher.TeacherProfile>()
        val teacherUserMock = mockk<User>().also { every { it.fullName } returns "Teacher" }
        every { teacherMock.user }   returns teacherUserMock
        every { teacherMock.userId } returns teacherUserId
        val subjectMock = mockk<com.jana.subject.Subject>().also {
            every { it.name } returns "Math"
        }
        every { bookingLessonMock.teacher } returns teacherMock
        every { bookingLessonMock.subject } returns subjectMock
        every { bookingLessonMock.title }   returns "Test Lesson"
        every { bookingLessonMock.startAt } returns futureStart
        every { bookingLessonMock.endAt }   returns futureEnd

        every { bookingRepository.findById(bookingId) }         returns Optional.of(booking)
        every { bookingRepository.save(booking) }               returns booking
        every { lessonRepository.findByIdForUpdate(lessonId) }  returns Optional.of(lockedLesson)
        every { lessonRepository.save(lockedLesson) }           returns lockedLesson
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns listOf(subMock)
        every { studentSubscriptionRepository.findByIdForUpdate(subMock.id!!) }             returns Optional.of(subMock)
        every { studentSubscriptionRepository.save(subMock) }                               returns subMock

        bookingService.cancelBooking(studentUserId, bookingId)

        assertEquals(3, subMock.remainingCredits)
        verify(exactly = 1) { studentSubscriptionRepository.save(subMock) }
    }

    @Test
    fun cancelBooking_freeLesson_noRefund() {
        val studentMock = mockk<User>().also { every { it.id } returns studentUserId }

        val bookingLessonMock = mockk<Lesson>().also { l ->
            every { l.id }     returns lessonId
            every { l.status } returns LessonStatus.SCHEDULED
        }

        // Real Booking with WAIVED status
        val booking = Booking(
            lesson        = bookingLessonMock,
            student       = studentMock,
            status        = BookingStatus.CONFIRMED,
            paymentStatus = PaymentStatus.WAIVED,
            bookedAt      = Instant.now()
        ).also { it.id = bookingId }

        // Locked lesson for enrolledCount decrement
        val enrolledHolder = arrayOf(1)
        val lockedLesson   = buildLessonMock(price = BigDecimal.ZERO).also { l ->
            every { l.enrolledCount }         answers { enrolledHolder[0] }
            every { l.enrolledCount = any() } answers { enrolledHolder[0] = firstArg() }
        }

        // Also stub toResponse() fields on bookingLessonMock
        val teacherMock     = mockk<com.jana.teacher.TeacherProfile>()
        val teacherUserMock = mockk<User>().also { every { it.fullName } returns "Teacher" }
        every { teacherMock.user }   returns teacherUserMock
        every { teacherMock.userId } returns teacherUserId
        val subjectMock = mockk<com.jana.subject.Subject>().also {
            every { it.name } returns "Math"
        }
        every { bookingLessonMock.teacher } returns teacherMock
        every { bookingLessonMock.subject } returns subjectMock
        every { bookingLessonMock.title }   returns "Test Lesson"
        every { bookingLessonMock.startAt } returns futureStart
        every { bookingLessonMock.endAt }   returns futureEnd

        every { bookingRepository.findById(bookingId) }         returns Optional.of(booking)
        every { bookingRepository.save(booking) }               returns booking
        every { lessonRepository.findByIdForUpdate(lessonId) }  returns Optional.of(lockedLesson)
        every { lessonRepository.save(lockedLesson) }           returns lockedLesson

        bookingService.cancelBooking(studentUserId, bookingId)

        verify(exactly = 0) { studentSubscriptionRepository.findActiveByStudentId(any(), any()) }
    }
}
