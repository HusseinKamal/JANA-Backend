package com.jana.lesson

import com.jana.auth.User
import com.jana.booking.Booking
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.ServiceUnavailableException
import com.jana.subject.Subject
import com.jana.subject.SubjectRepository
import com.jana.subject.SubjectStatus
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherAvailability
import com.jana.teacher.TeacherAvailabilityExceptionRepository
import com.jana.teacher.TeacherAvailabilityRepository
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import com.jana.teacher.TeacherSubjectRepository
import com.jana.audit.AuditLogService
import com.jana.zoom.ZoomMeetingRepository
import com.jana.zoom.ZoomMeetingService
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationEventPublisher
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalTime
import java.util.Optional
import java.util.UUID

class LessonServiceTest {

    // ── Repositories (mocked) ─────────────────────────────────────────────────
    private lateinit var lessonRepository: LessonRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var subjectRepository: SubjectRepository
    private lateinit var availabilityRepository: TeacherAvailabilityRepository
    private lateinit var exceptionRepository: TeacherAvailabilityExceptionRepository
    private lateinit var teacherSubjectRepository: TeacherSubjectRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var zoomMeetingService: ZoomMeetingService
    private lateinit var zoomMeetingRepository: ZoomMeetingRepository
    private lateinit var eventPublisher: ApplicationEventPublisher
    private lateinit var auditLogService: AuditLogService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var lessonService: LessonService

    // ── Shared IDs ────────────────────────────────────────────────────────────
    private val teacherUserId    = UUID.randomUUID()
    private val teacherProfileId = UUID.randomUUID()
    private val subjectId        = UUID.randomUUID()
    private val lessonId         = UUID.randomUUID()

    // Monday 2026-02-02, 09:00–10:00 UTC (day-of-week = 1 ISO)
    private val startAt = Instant.parse("2026-02-02T09:00:00Z")
    private val endAt   = Instant.parse("2026-02-02T10:00:00Z")

    @BeforeEach
    fun setUp() {
        lessonRepository         = mockk()
        teacherRepository        = mockk()
        subjectRepository        = mockk()
        availabilityRepository   = mockk()
        exceptionRepository      = mockk()
        teacherSubjectRepository = mockk()
        bookingRepository        = mockk()
        zoomMeetingService       = mockk()
        zoomMeetingRepository    = mockk()
        eventPublisher           = mockk()
        auditLogService          = mockk(relaxed = true)
        every { eventPublisher.publishEvent(any<Any>()) } just runs

        // Default Zoom stubs — most tests don't care about Zoom details
        every { zoomMeetingService.createMeetingForLesson(any()) } throws ServiceUnavailableException("Zoom not configured")
        every { zoomMeetingService.deleteMeetingForLesson(any()) } just runs
        every { zoomMeetingRepository.findByLessonId(any()) }      returns Optional.empty()

        lessonService = LessonService(
            lessonRepository             = lessonRepository,
            teacherRepository            = teacherRepository,
            subjectRepository            = subjectRepository,
            availabilityRepository       = availabilityRepository,
            exceptionRepository          = exceptionRepository,
            teacherSubjectRepository     = teacherSubjectRepository,
            bookingRepository            = bookingRepository,
            studentSubscriptionRepository = mockk(relaxed = true),
            zoomMeetingService           = zoomMeetingService,
            zoomMeetingRepository        = zoomMeetingRepository,
            eventPublisher               = eventPublisher,
            auditLogService              = auditLogService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildTeacherProfileMock(
        approvalStatus: TeacherApprovalStatus = TeacherApprovalStatus.APPROVED
    ): TeacherProfile = mockk<TeacherProfile>().also { tp ->
        every { tp.id }             returns teacherProfileId
        every { tp.userId }         returns teacherUserId
        every { tp.approvalStatus } returns approvalStatus
    }

    private fun buildSubjectMock(): Subject = mockk<Subject>().also { s ->
        every { s.id }     returns subjectId
        every { s.name }   returns "Math"
        every { s.status } returns SubjectStatus.ACTIVE
    }

    private fun buildAvailabilitySlot(): TeacherAvailability = mockk<TeacherAvailability>().also { av ->
        every { av.dayOfWeek }   returns 1 // Monday
        every { av.startTime }   returns LocalTime.of(8, 0)
        every { av.endTime }     returns LocalTime.of(18, 0)
        every { av.isAvailable } returns true
    }

    /**
     * Creates a fully-stubbed Lesson mock.
     * The [status] property is backed by a mutable holder so that the setter
     * is reflected in subsequent getter reads (simulates a real var field).
     */
    private fun buildLessonMock(status: LessonStatus = LessonStatus.SCHEDULED): Lesson {
        val holder = arrayOf(status)
        val teacherUserMock = mockk<User>().also { every { it.fullName } returns "Test Teacher" }
        val teacherMock = mockk<TeacherProfile>().also { tp ->
            every { tp.id }   returns teacherProfileId
            every { tp.userId } returns teacherUserId
            every { tp.user } returns teacherUserMock
        }
        val subjectMock = mockk<Subject>().also { s ->
            every { s.id }   returns subjectId
            every { s.name } returns "Math"
        }
        return mockk<Lesson>().also { lesson ->
            every { lesson.id }           returns lessonId
            every { lesson.teacher }      returns teacherMock
            every { lesson.subject }      returns subjectMock
            every { lesson.title }        returns "Test Lesson"
            every { lesson.description }  returns null
            every { lesson.startAt }      returns startAt
            every { lesson.endAt }        returns endAt
            every { lesson.timezone }     returns "UTC"
            every { lesson.price }        returns BigDecimal.ZERO
            every { lesson.currency }     returns "EGP"
            every { lesson.capacity }     returns 5
            every { lesson.enrolledCount } returns 0
            every { lesson.enrolledCount = any() } answers {}
            every { lesson.lessonType }   returns LessonType.ONE_TO_ONE
            every { lesson.createdAt }    returns Instant.now()
            // Mutable status backed by holder[]
            every { lesson.status }       answers { holder[0] }
            every { lesson.status = any() } answers { holder[0] = firstArg() }
        }
    }

    // ── Test cases ────────────────────────────────────────────────────────────

    @Test
    fun createLesson_success_returnsScheduledLesson() {
        val teacherProfile   = buildTeacherProfileMock()
        val subject          = buildSubjectMock()
        val availabilitySlot = buildAvailabilitySlot()
        val savedLesson      = buildLessonMock(LessonStatus.SCHEDULED)

        every { teacherRepository.findByUserId(teacherUserId) }                                returns Optional.of(teacherProfile)
        every { subjectRepository.findById(subjectId) }                                        returns Optional.of(subject)
        every { exceptionRepository.existsByTeacherIdAndExceptionDate(teacherProfileId, any()) } returns false
        every { availabilityRepository.findAllByTeacherIdAndDayOfWeek(teacherProfileId, 1) }   returns listOf(availabilitySlot)
        every { lessonRepository.hasConflict(teacherProfileId, any(), startAt, endAt) }        returns false
        every { teacherSubjectRepository.existsByTeacherIdAndSubjectId(teacherProfileId, subjectId) } returns true
        every { lessonRepository.save(any()) }                                                  returns savedLesson

        val request = CreateLessonRequest(
            subjectId  = subjectId,
            title      = "Test Lesson",
            startAt    = startAt.toString(),
            endAt      = endAt.toString(),
            timezone   = "UTC",
            price      = BigDecimal.ZERO,
            currency   = "EGP",
            capacity   = 5,
            lessonType = LessonType.ONE_TO_ONE
        )

        val result = lessonService.createLesson(teacherUserId, request)

        assertEquals(LessonStatus.SCHEDULED, result.status)
        verify(exactly = 1) { lessonRepository.save(any()) }
    }

    @Test
    fun createLesson_teacherNotApproved_throwsForbidden() {
        val teacherProfile = buildTeacherProfileMock(TeacherApprovalStatus.PENDING)

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacherProfile)

        val request = CreateLessonRequest(
            subjectId = subjectId,
            title     = "Test Lesson",
            startAt   = startAt.toString(),
            endAt     = endAt.toString()
        )

        val ex = assertThrows<ForbiddenException> { lessonService.createLesson(teacherUserId, request) }
        assertEquals("Teacher account not yet approved", ex.message)
    }

    @Test
    fun createLesson_outsideAvailability_throwsBadRequest() {
        val teacherProfile = buildTeacherProfileMock()
        val subject        = buildSubjectMock()

        every { teacherRepository.findByUserId(teacherUserId) }                                  returns Optional.of(teacherProfile)
        every { subjectRepository.findById(subjectId) }                                          returns Optional.of(subject)
        every { exceptionRepository.existsByTeacherIdAndExceptionDate(teacherProfileId, any()) } returns false
        every { availabilityRepository.findAllByTeacherIdAndDayOfWeek(teacherProfileId, 1) }     returns emptyList()

        val request = CreateLessonRequest(
            subjectId = subjectId,
            title     = "Test Lesson",
            startAt   = startAt.toString(),
            endAt     = endAt.toString()
        )

        val ex = assertThrows<BadRequestException> { lessonService.createLesson(teacherUserId, request) }
        assert(ex.message!!.contains("outside teacher's configured availability")) {
            "Expected message to contain 'outside teacher's configured availability' but was: ${ex.message}"
        }
    }

    @Test
    fun createLesson_conflictingLesson_throwsConflict() {
        val teacherProfile   = buildTeacherProfileMock()
        val subject          = buildSubjectMock()
        val availabilitySlot = buildAvailabilitySlot()

        every { teacherRepository.findByUserId(teacherUserId) }                                  returns Optional.of(teacherProfile)
        every { subjectRepository.findById(subjectId) }                                          returns Optional.of(subject)
        every { exceptionRepository.existsByTeacherIdAndExceptionDate(teacherProfileId, any()) } returns false
        every { availabilityRepository.findAllByTeacherIdAndDayOfWeek(teacherProfileId, 1) }     returns listOf(availabilitySlot)
        every { lessonRepository.hasConflict(teacherProfileId, any(), startAt, endAt) }          returns true

        val request = CreateLessonRequest(
            subjectId = subjectId,
            title     = "Test Lesson",
            startAt   = startAt.toString(),
            endAt     = endAt.toString()
        )

        val ex = assertThrows<ConflictException> { lessonService.createLesson(teacherUserId, request) }
        assertEquals("Teacher already has a lesson at this time", ex.message)
    }

    @Test
    fun createLesson_availabilityException_throwsBadRequest() {
        val teacherProfile = buildTeacherProfileMock()
        val subject        = buildSubjectMock()

        every { teacherRepository.findByUserId(teacherUserId) }                                  returns Optional.of(teacherProfile)
        every { subjectRepository.findById(subjectId) }                                          returns Optional.of(subject)
        every { exceptionRepository.existsByTeacherIdAndExceptionDate(teacherProfileId, any()) } returns true

        val request = CreateLessonRequest(
            subjectId = subjectId,
            title     = "Test Lesson",
            startAt   = startAt.toString(),
            endAt     = endAt.toString()
        )

        val ex = assertThrows<BadRequestException> { lessonService.createLesson(teacherUserId, request) }
        assert(ex.message!!.contains("unavailable")) {
            "Expected message to contain 'unavailable' but was: ${ex.message}"
        }
    }

    @Test
    fun updateLesson_wrongOwner_throwsForbidden() {
        val lesson          = buildLessonMock()
        val differentUserId = UUID.randomUUID()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val request = UpdateLessonRequest(title = "Updated Title")

        val ex = assertThrows<ForbiddenException> { lessonService.updateLesson(differentUserId, lessonId, request) }
        assertEquals("You can only manage your own lessons", ex.message)
    }

    @Test
    fun updateLesson_liveLesson_throwsBadRequest() {
        val lesson = buildLessonMock(LessonStatus.LIVE)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val request = UpdateLessonRequest(title = "Updated Title")

        val ex = assertThrows<BadRequestException> { lessonService.updateLesson(teacherUserId, lessonId, request) }
        assertEquals("Cannot update a lesson that is LIVE, COMPLETED, or CANCELLED", ex.message)
    }

    @Test
    fun startLesson_notScheduled_throwsBadRequest() {
        val lesson = buildLessonMock(LessonStatus.COMPLETED)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> { lessonService.startLesson(teacherUserId, lessonId) }
        assertEquals("Lesson is not in SCHEDULED state", ex.message)
    }

    @Test
    fun cancelLesson_cascadesToBookings() {
        val lesson = buildLessonMock(LessonStatus.SCHEDULED)

        // Real Booking instances so mutation (status, cancelledAt) is verifiable
        val lessonRef   = mockk<Lesson>().also { every { it.id } returns lessonId }
        val studentRef  = mockk<User>().also { every { it.id } returns UUID.randomUUID() }
        val booking1    = Booking(lesson = lessonRef, student = studentRef, status = BookingStatus.CONFIRMED)
        val booking2    = Booking(lesson = lessonRef, student = studentRef, status = BookingStatus.CONFIRMED)

        every { lessonRepository.findById(lessonId) }                                              returns Optional.of(lesson)
        every { lessonRepository.save(lesson) }                                                    returns lesson
        every { bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED) }  returns listOf(booking1, booking2)
        every { bookingRepository.saveAll(any<List<Booking>>()) }                                  returns listOf(booking1, booking2)

        val result = lessonService.cancelLesson(teacherUserId, lessonId)

        verify {
            bookingRepository.saveAll(match { bookings: Iterable<Booking> ->
                bookings.all { it.status == BookingStatus.CANCELLED && it.cancelledAt != null }
            })
        }
        assertEquals(LessonStatus.CANCELLED, result.status)
    }

    @Test
    fun deleteLesson_onlyDraftAllowed() {
        val lesson = buildLessonMock(LessonStatus.SCHEDULED)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> { lessonService.deleteLesson(teacherUserId, lessonId) }
        assertEquals("Only draft lessons can be deleted", ex.message)
    }
}
