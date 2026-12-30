package com.jana.booking

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.lesson.LessonType
import com.jana.notification.BookingConfirmedEvent
import com.jana.student.StudentRepository
import com.jana.subject.Subject
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionPlan
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationEventPublisher
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class BookingServiceTest {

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

    private val futureStart = Instant.now().plusSeconds(3600)
    private val futureEnd   = futureStart.plusSeconds(3600)

    @BeforeEach
    fun setUp() {
        bookingRepository             = mockk()
        lessonRepository              = mockk()
        userRepository                = mockk()
        teacherRepository             = mockk()
        studentRepository             = mockk()
        studentSubscriptionRepository = mockk()
        eventPublisher                = mockk(relaxed = true)
        auditLogService               = mockk(relaxed = true)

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

    private fun buildLessonMock(
        status: LessonStatus = LessonStatus.SCHEDULED,
        enrolledCount: Int = 0,
        capacity: Int = 5,
        price: BigDecimal = BigDecimal.ZERO
    ): Lesson {
        val lessonMock    = mockk<Lesson>()
        val teacherMock   = mockk<TeacherProfile>()
        val subjectMock   = mockk<Subject>()
        val teacherUser   = mockk<User>()

        every { lessonMock.id }            returns lessonId
        every { lessonMock.status }        returns status
        every { lessonMock.enrolledCount } returns enrolledCount
        every { lessonMock.capacity }      returns capacity
        every { lessonMock.price }         returns price
        every { lessonMock.title }         returns "Math 101"
        every { lessonMock.startAt }       returns futureStart
        every { lessonMock.endAt }         returns futureEnd
        every { lessonMock.teacher }       returns teacherMock
        every { lessonMock.subject }       returns subjectMock

        every { teacherMock.userId }   returns teacherUserId
        every { teacherMock.user }     returns teacherUser
        every { teacherUser.fullName } returns "Jane Teacher"
        every { subjectMock.name }     returns "Mathematics"

        return lessonMock
    }

    @Test
    fun bookLesson_success_waivedPayment_whenPriceZero() {
        val studentUser = User(email = "student@test.com").apply { id = studentUserId }
        val lessonMock  = buildLessonMock(price = BigDecimal.ZERO, enrolledCount = 2, capacity = 5)

        val enrolledCountHolder = arrayOf(2)
        every { lessonMock.enrolledCount = any() } answers { enrolledCountHolder[0] = firstArg() }

        every { userRepository.findById(studentUserId) }                              returns Optional.of(studentUser)
        every { lessonRepository.findByIdForUpdate(lessonId) }                        returns Optional.of(lessonMock)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(any(), any(), any()) } returns false
        every { lessonRepository.save(lessonMock) }                                   returns lessonMock
        every { bookingRepository.save(any()) }                                       answers { (firstArg() as Booking).apply { if (id == null) id = bookingId } }

        val request  = CreateBookingRequest(lessonId = lessonId)
        val response = bookingService.bookLesson(studentUserId, request)

        assert(response.status == BookingStatus.CONFIRMED)
        assert(response.paymentStatus == PaymentStatus.WAIVED)
        assert(enrolledCountHolder[0] == 3)

        val eventSlot = slot<BookingConfirmedEvent>()
        verify { eventPublisher.publishEvent(capture(eventSlot)) }
        assert(eventSlot.captured.booking.student.id == studentUserId)
    }

    @Test
    fun bookLesson_success_paidWithCredit_whenPriceGreaterThanZero() {
        val studentUser = User(email = "student@test.com").apply { id = studentUserId }
        val lessonMock  = buildLessonMock(price = BigDecimal.TEN, enrolledCount = 0, capacity = 5)
        val subId       = UUID.randomUUID()
        val planMock    = mockk<SubscriptionPlan>().also { every { it.lessonCredits } returns 10 }

        val remainingHolder = arrayOf(5)
        val subMock         = mockk<StudentSubscription>().also { s ->
            every { s.id }                     returns subId
            every { s.plan }                   returns planMock
            every { s.remainingCredits }       answers { remainingHolder[0] }
            every { s.remainingCredits = any() } answers { remainingHolder[0] = firstArg() }
        }

        every { userRepository.findById(studentUserId) }                               returns Optional.of(studentUser)
        every { lessonRepository.findByIdForUpdate(lessonId) }                         returns Optional.of(lessonMock)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(any(), any(), any()) }  returns false
        every { lessonMock.enrolledCount = any() }                                      returns Unit
        every { lessonRepository.save(lessonMock) }                                    returns lessonMock
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns listOf(subMock)
        every { studentSubscriptionRepository.findByIdForUpdate(subId) }               returns Optional.of(subMock)
        every { studentSubscriptionRepository.save(subMock) }                                returns subMock
        every { bookingRepository.save(any()) }                                        answers { (firstArg() as Booking).apply { if (id == null) id = bookingId } }

        val request  = CreateBookingRequest(lessonId = lessonId)
        val response = bookingService.bookLesson(studentUserId, request)

        assert(response.status == BookingStatus.CONFIRMED)
        assert(response.paymentStatus == PaymentStatus.PAID)
        assert(remainingHolder[0] == 4)
    }

    @Test
    fun bookLesson_throwsConflict_whenAlreadyBooked() {
        val studentUser = User(email = "student@test.com").apply { id = studentUserId }
        val lessonMock  = buildLessonMock()

        every { userRepository.findById(studentUserId) }                               returns Optional.of(studentUser)
        every { lessonRepository.findByIdForUpdate(lessonId) }                         returns Optional.of(lessonMock)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns true

        val request = CreateBookingRequest(lessonId = lessonId)
        assertThrows<ConflictException> { bookingService.bookLesson(studentUserId, request) }
    }

    @Test
    fun bookLesson_throwsConflict_whenLessonFull() {
        val studentUser = User(email = "student@test.com").apply { id = studentUserId }
        val lessonMock  = buildLessonMock(enrolledCount = 5, capacity = 5)

        every { userRepository.findById(studentUserId) }                               returns Optional.of(studentUser)
        every { lessonRepository.findByIdForUpdate(lessonId) }                         returns Optional.of(lessonMock)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(any(), any(), any()) }  returns false

        val request = CreateBookingRequest(lessonId = lessonId)
        assertThrows<ConflictException> { bookingService.bookLesson(studentUserId, request) }
    }

    @Test
    fun bookLesson_throwsBadRequest_whenTeacherBooksOwnLesson() {
        val teacherUser = User(email = "teacher@test.com").apply { id = teacherUserId }
        val lessonMock  = buildLessonMock()

        every { userRepository.findById(teacherUserId) }       returns Optional.of(teacherUser)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lessonMock)

        val request = CreateBookingRequest(lessonId = lessonId)
        assertThrows<BadRequestException> { bookingService.bookLesson(teacherUserId, request) }
    }

    @Test
    fun bookLesson_throwsBadRequest_whenNoActiveSubscription_forPaidLesson() {
        val studentUser = User(email = "student@test.com").apply { id = studentUserId }
        val lessonMock  = buildLessonMock(price = BigDecimal.TEN)

        every { userRepository.findById(studentUserId) }                               returns Optional.of(studentUser)
        every { lessonRepository.findByIdForUpdate(lessonId) }                         returns Optional.of(lessonMock)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(any(), any(), any()) }  returns false
        every { studentSubscriptionRepository.findActiveByStudentId(studentUserId, any()) } returns emptyList()

        val request = CreateBookingRequest(lessonId = lessonId)
        assertThrows<BadRequestException> { bookingService.bookLesson(studentUserId, request) }
    }

    @Test
    fun cancelBooking_success_decrementsEnrolledCount() {
        val studentMock       = mockk<User>().also { every { it.id } returns studentUserId }
        val enrolledHolder    = arrayOf(1)
        val statusHolder      = arrayOf(LessonStatus.SCHEDULED)
        val bookingLessonMock = mockk<Lesson>().also { l ->
            every { l.id }                     returns lessonId
            every { l.status }                 answers { statusHolder[0] }
            every { l.status = any() }         answers { statusHolder[0] = firstArg() }
            every { l.lessonType }             returns LessonType.ONE_TO_ONE
            every { l.enrolledCount }          answers { enrolledHolder[0] }
            every { l.enrolledCount = any() }  answers { enrolledHolder[0] = firstArg() }
        }

        val booking = Booking(
            lesson        = bookingLessonMock,
            student       = studentMock,
            status        = BookingStatus.CONFIRMED,
            paymentStatus = PaymentStatus.PENDING,
            bookedAt      = Instant.now()
        ).also { it.id = bookingId }

        val teacherMock     = mockk<TeacherProfile>()
        val teacherUserMock = mockk<User>().also { every { it.fullName } returns "Teacher" }
        every { teacherMock.user }   returns teacherUserMock
        every { teacherMock.userId } returns teacherUserId
        val subjectMock = mockk<Subject>().also {
            every { it.name } returns "Math"
        }
        every { bookingLessonMock.teacher } returns teacherMock
        every { bookingLessonMock.subject } returns subjectMock
        every { bookingLessonMock.title }   returns "Test Lesson"
        every { bookingLessonMock.startAt } returns futureStart
        every { bookingLessonMock.endAt }   returns futureEnd

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)
        every { bookingRepository.save(booking) }      returns booking
        every { lessonRepository.save(bookingLessonMock) } returns bookingLessonMock

        bookingService.cancelBooking(studentUserId, bookingId)

        assert(booking.status == BookingStatus.CANCELLED) { "Expected CANCELLED but was ${booking.status}" }
        assert(booking.cancelledAt != null)                { "Expected non-null cancelledAt" }
        assert(enrolledHolder[0] == 0)                     { "Expected enrolledCount=0 but was ${enrolledHolder[0]}" }
        verify { lessonRepository.save(bookingLessonMock) }
        verify { bookingRepository.save(booking) }
    }

    @Test
    fun cancelBooking_wrongStudent_throwsForbidden() {
        val anotherUserId = UUID.randomUUID()
        val ownerMock     = mockk<User>().also { every { it.id } returns studentUserId }
        val lessonMock    = mockk<Lesson>()
        val booking       = Booking(
            lesson   = lessonMock,
            student  = ownerMock,
            status   = BookingStatus.CONFIRMED
        ).also { it.id = bookingId }

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        assertThrows<ForbiddenException> { bookingService.cancelBooking(anotherUserId, bookingId) }
    }
}
