package com.jana.booking

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.lesson.LessonType
import com.jana.student.StudentRepository
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationEventPublisher
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class BookingServiceTest {

    // ── Repositories (mocked) ─────────────────────────────────────────────────
    private lateinit var bookingRepository: BookingRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var userRepository: UserRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var studentRepository: StudentRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var eventPublisher: ApplicationEventPublisher
    private lateinit var auditLogService: AuditLogService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var bookingService: BookingService

    // ── Shared IDs ────────────────────────────────────────────────────────────
    private val studentUserId = UUID.randomUUID()
    private val teacherUserId = UUID.randomUUID()
    private val lessonId      = UUID.randomUUID()
    private val bookingId     = UUID.randomUUID()
    private val subjectId     = UUID.randomUUID()

    private val futureStart = Instant.now().plusSeconds(3_600)
    private val futureEnd   = Instant.now().plusSeconds(7_200)

    @BeforeEach
    fun setUp() {
        bookingRepository  = mockk()
        lessonRepository   = mockk()
        userRepository     = mockk()
        teacherRepository  = mockk()
        studentRepository  = mockk()
        studentSubscriptionRepository = mockk()
        eventPublisher     = mockk()
        auditLogService    = mockk(relaxed = true)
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

    /**
     * Builds a Lesson mock with mutable [status] and [enrolledCount].
     * Values are backed by holder arrays so setter calls are reflected in reads.
     */
    private fun buildLessonMock(
        status: LessonStatus = LessonStatus.SCHEDULED,
        enrolledCount: Int = 0,
        capacity: Int = 1,
        teacherUserId: UUID = this.teacherUserId
    ): Lesson {
        val statusHolder       = arrayOf(status)
        val enrolledHolder     = arrayOf(enrolledCount)
        val teacherMock        = mockk<TeacherProfile>().also { tp ->
            every { tp.userId } returns teacherUserId
        }
        val teacherUserMock    = mockk<User>().also { every { it.fullName } returns "Test Teacher" }
        every { teacherMock.user } returns teacherUserMock

        val subjectMock = mockk<com.jana.subject.Subject>().also { s ->
            every { s.id }   returns subjectId
            every { s.name } returns "Math"
        }

        return mockk<Lesson>().also { lesson ->
            every { lesson.id }           returns lessonId
            every { lesson.teacher }      returns teacherMock
            every { lesson.subject }      returns subjectMock
            every { lesson.title }        returns "Test Lesson"
            every { lesson.startAt }      returns futureStart
            every { lesson.endAt }        returns futureEnd
            every { lesson.timezone }     returns "UTC"
            every { lesson.price }        returns BigDecimal.ZERO
            every { lesson.currency }     returns "EGP"
            every { lesson.capacity }     returns capacity
            every { lesson.lessonType }   returns LessonType.ONE_TO_ONE
            every { lesson.description }  returns null
            every { lesson.createdAt }    returns Instant.now()
            every { lesson.status }           answers { statusHolder[0] }
            every { lesson.status = any() }   answers { statusHolder[0] = firstArg() }
            every { lesson.enrolledCount }         answers { enrolledHolder[0] }
            every { lesson.enrolledCount = any() } answers { enrolledHolder[0] = firstArg() }
        }
    }

    /** Builds a saved-booking mock with all fields needed for toResponse(). */
    private fun buildSavedBookingMock(lesson: Lesson, student: User): Booking =
        mockk<Booking>().also { bk ->
            every { bk.id }            returns bookingId
            every { bk.lesson }        returns lesson
            every { bk.student }       returns student
            every { bk.status }        returns BookingStatus.CONFIRMED
            every { bk.paymentStatus } returns PaymentStatus.PENDING
            every { bk.bookedAt }      returns Instant.now()
            every { bk.cancelledAt }   returns null
        }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun bookLesson_success_incrementsEnrolledCount() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(enrolledCount = 0, capacity = 1)
        val saved   = buildSavedBookingMock(lesson, student)

        every { userRepository.findById(studentUserId) }              returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) }        returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false
        every { lessonRepository.save(lesson) }                       returns lesson
        every { bookingRepository.save(any()) }                       returns saved

        val result = bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))

        assertNotNull(result)
        verify { lessonRepository.save(lesson) }
        verify { bookingRepository.save(any()) }
        // After incrementing, enrolledCount should be 1
        assert(lesson.enrolledCount == 1) { "Expected enrolledCount=1 but was ${lesson.enrolledCount}" }
    }

    @Test
    fun bookLesson_fullCapacity_throwsConflict() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(enrolledCount = 1, capacity = 1)

        every { userRepository.findById(studentUserId) }              returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) }        returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns false

        val ex = assertThrows<ConflictException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assert(ex.message!!.contains("fully booked")) { "Expected 'fully booked' in message: ${ex.message}" }
    }

    @Test
    fun bookLesson_lessonNotScheduled_throwsBadRequest() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(status = LessonStatus.LIVE)

        every { userRepository.findById(studentUserId) }       returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assert(ex.message!!.contains("not available for booking")) {
            "Expected 'not available for booking' in message: ${ex.message}"
        }
    }

    @Test
    fun bookLesson_teacherBooksOwnLesson_throwsBadRequest() {
        // lesson.teacher.userId == studentUserId → teacher trying to book own lesson
        val teacher = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock(teacherUserId = studentUserId)

        every { userRepository.findById(studentUserId) }       returns Optional.of(teacher)
        every { lessonRepository.findByIdForUpdate(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assertEquals("Teachers cannot book their own lessons", ex.message)
    }

    @Test
    fun bookLesson_duplicateBooking_throwsConflict() {
        val student = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson  = buildLessonMock()

        every { userRepository.findById(studentUserId) }              returns Optional.of(student)
        every { lessonRepository.findByIdForUpdate(lessonId) }        returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(lessonId, studentUserId, BookingStatus.CANCELLED) } returns true

        val ex = assertThrows<ConflictException> {
            bookingService.bookLesson(studentUserId, CreateBookingRequest(lessonId))
        }
        assertEquals("You have already booked this lesson", ex.message)
    }

    @Test
    fun cancelBooking_success_decrementsEnrolledCount() {
        // booking.lesson is a lightweight mock (status + id only)
        val bookingLessonMock = mockk<Lesson>().also { l ->
            every { l.id }     returns lessonId
            every { l.status } returns LessonStatus.SCHEDULED
        }
        val studentMock = mockk<User>().also { every { it.id } returns studentUserId }

        // Real Booking so mutation of status/cancelledAt is naturally tracked
        val booking = Booking(
            lesson        = bookingLessonMock,
            student       = studentMock,
            status        = BookingStatus.CONFIRMED,
            paymentStatus = PaymentStatus.PENDING,
            bookedAt      = Instant.now()
        ).also { it.id = bookingId }

        // Locked lesson returned by findByIdForUpdate — mutable enrolledCount
        val enrolledHolder = arrayOf(1)
        val lockedLesson   = buildLessonMock(enrolledCount = 1, capacity = 5).also { l ->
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

        assert(booking.status == BookingStatus.CANCELLED) { "Expected CANCELLED but was ${booking.status}" }
        assert(booking.cancelledAt != null)                { "Expected non-null cancelledAt" }
        assert(enrolledHolder[0] == 0)                     { "Expected enrolledCount=0 but was ${enrolledHolder[0]}" }
        verify { lessonRepository.save(lockedLesson) }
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

        assertThrows<ForbiddenException> {
            bookingService.cancelBooking(anotherUserId, bookingId)
        }
    }

    @Test
    fun cancelBooking_alreadyCancelled_throwsBadRequest() {
        val studentMock = mockk<User>().also { every { it.id } returns studentUserId }
        val lessonMock  = mockk<Lesson>()
        val booking     = Booking(
            lesson   = lessonMock,
            student  = studentMock,
            status   = BookingStatus.CANCELLED
        ).also { it.id = bookingId }

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        val ex = assertThrows<BadRequestException> {
            bookingService.cancelBooking(studentUserId, bookingId)
        }
        assertEquals("Booking is already cancelled", ex.message)
    }

    @Test
    fun getBooking_teacherCanViewOwnLessonsBooking() {
        val studentMock = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson      = buildLessonMock()          // lesson.teacher.userId == teacherUserId
        val booking     = buildSavedBookingMock(lesson, studentMock)

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        // requestingUserId is the teacher — different from student
        val result = bookingService.getBooking(bookingId, teacherUserId)

        assertNotNull(result)
    }

    @Test
    fun getBooking_unauthorizedUser_throwsForbidden() {
        val studentMock  = mockk<User>().also { every { it.id } returns studentUserId }
        val lesson       = buildLessonMock()          // lesson.teacher.userId == teacherUserId
        val booking      = buildSavedBookingMock(lesson, studentMock)
        val randomUserId = UUID.randomUUID()           // neither student nor teacher

        every { bookingRepository.findById(bookingId) } returns Optional.of(booking)

        assertThrows<ForbiddenException> {
            bookingService.getBooking(bookingId, randomUserId)
        }
    }
}
