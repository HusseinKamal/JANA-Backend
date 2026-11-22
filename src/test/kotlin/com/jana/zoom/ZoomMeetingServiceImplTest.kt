package com.jana.zoom

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.common.ServiceUnavailableException
import com.jana.config.ZoomProperties
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherProfile
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.Optional
import java.util.UUID

class ZoomMeetingServiceImplTest {

    // ── Mocks ─────────────────────────────────────────────────────────────────
    private lateinit var zoomClient: ZoomClient
    private lateinit var zoomEncryptionService: ZoomEncryptionService
    private lateinit var zoomMeetingRepository: ZoomMeetingRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var attendanceRepository: LessonAttendanceRepository
    private lateinit var userRepository: UserRepository
    private lateinit var studentRepository: StudentRepository
    private lateinit var props: ZoomProperties

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var service: ZoomMeetingServiceImpl

    // ── Shared fixtures ───────────────────────────────────────────────────────
    private val lessonId      = UUID.randomUUID()
    private val teacherUserId = UUID.randomUUID()
    private val studentUserId = UUID.randomUUID()
    private val zoomMeetingId = "987654321"

    @BeforeEach
    fun setUp() {
        zoomClient            = mockk()
        zoomEncryptionService = mockk()
        zoomMeetingRepository = mockk()
        lessonRepository      = mockk()
        bookingRepository     = mockk()
        attendanceRepository  = mockk(relaxed = true)
        userRepository        = mockk(relaxed = true)
        studentRepository     = mockk(relaxed = true)
        props = ZoomProperties(
            accountId           = "acct",
            clientId            = "cid",
            clientSecret        = "csecret",
            sdkKey              = "sdk-key",
            // 32+ bytes required for HS256
            sdkSecret           = "sdk-secret-must-be-at-least-32-b",
            webhookSecretToken  = "webhook-secret"
        )

        service = ZoomMeetingServiceImpl(
            zoomClient            = zoomClient,
            zoomEncryptionService = zoomEncryptionService,
            zoomMeetingRepository = zoomMeetingRepository,
            lessonRepository      = lessonRepository,
            bookingRepository     = bookingRepository,
            attendanceRepository  = attendanceRepository,
            userRepository        = userRepository,
            studentRepository     = studentRepository,
            props                 = props
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildLessonMock(
        status: LessonStatus = LessonStatus.SCHEDULED,
        ownerUserId: UUID = teacherUserId
    ): Lesson {
        val teacherMock = mockk<TeacherProfile>()
        every { teacherMock.userId } returns ownerUserId

        return mockk<Lesson>().also { lesson ->
            every { lesson.id }       returns lessonId
            every { lesson.title }    returns "Test Lesson"
            every { lesson.startAt }  returns Instant.parse("2026-02-02T09:00:00Z")
            every { lesson.endAt }    returns Instant.parse("2026-02-02T10:00:00Z")
            every { lesson.teacher }  returns teacherMock
            every { lesson.status }   returns status
            every { lesson.status = any() } just runs
        }
    }

    private fun buildMeetingMock(
        meetingStatus: ZoomMeetingStatus = ZoomMeetingStatus.WAITING,
        lesson: Lesson? = null
    ): ZoomMeeting = mockk<ZoomMeeting>().also { meeting ->
        every { meeting.zoomMeetingId }    returns zoomMeetingId
        every { meeting.joinUrl }          returns "https://zoom.us/j/$zoomMeetingId"
        every { meeting.startUrlEncrypted } returns "encrypted-url"
        every { meeting.meetingStatus }    returns meetingStatus
        every { meeting.meetingStatus = any() } just runs
        if (lesson != null) {
            every { meeting.lesson } returns lesson
        }
    }

    // ── 1. createMeetingForLesson — success ───────────────────────────────────

    @Test
    fun `createMeetingForLesson — creates ZoomMeeting and saves with encrypted start URL`() {
        val lesson = buildLessonMock()
        val apiResponse = ZoomMeetingApiResponse(
            id        = zoomMeetingId.toLong(),
            topic     = "JANA Lesson: Test Lesson",
            startUrl  = "https://zoom.us/s/start",
            joinUrl   = "https://zoom.us/j/$zoomMeetingId",
            startTime = "2026-02-02T09:00:00Z",
            duration  = 60
        )
        val encryptedStartUrl = "ENCRYPTED_START_URL"
        val capturedMeeting   = slot<ZoomMeeting>()
        val savedMeeting      = mockk<ZoomMeeting>()

        every { zoomClient.createMeeting(any()) }                     returns apiResponse
        every { zoomEncryptionService.encrypt(apiResponse.startUrl) } returns encryptedStartUrl
        every { zoomMeetingRepository.save(capture(capturedMeeting)) } returns savedMeeting

        val result = service.createMeetingForLesson(lesson)

        assertEquals(savedMeeting, result)
        val saved = capturedMeeting.captured
        assertEquals(zoomMeetingId, saved.zoomMeetingId)
        assertEquals(apiResponse.joinUrl, saved.joinUrl)
        assertEquals(encryptedStartUrl, saved.startUrlEncrypted)
        verify(exactly = 1) { zoomMeetingRepository.save(any()) }
    }

    // ── 2. createMeetingForLesson — ZoomClient throws → propagates ────────────

    @Test
    fun `createMeetingForLesson — ZoomClient failure propagates ServiceUnavailableException`() {
        val lesson = buildLessonMock()
        every { zoomClient.createMeeting(any()) } throws ServiceUnavailableException("Zoom createMeeting failed: HTTP 500")

        assertThrows<ServiceUnavailableException> {
            service.createMeetingForLesson(lesson)
        }
        verify(exactly = 0) { zoomMeetingRepository.save(any()) }
    }

    // ── 3. getTeacherCredentials — success ────────────────────────────────────

    @Test
    fun `getTeacherCredentials — returns TeacherZoomCredentials with decrypted startUrl`() {
        val lesson      = buildLessonMock()
        val meeting     = buildMeetingMock()
        val decryptedUrl = "https://zoom.us/s/start?decrypted"

        every { lessonRepository.findById(lessonId) }              returns Optional.of(lesson)
        every { zoomMeetingRepository.findByLessonId(lessonId) }   returns Optional.of(meeting)
        every { zoomEncryptionService.decrypt("encrypted-url") }   returns decryptedUrl

        val result = service.getTeacherCredentials(lessonId, teacherUserId)

        assertEquals(zoomMeetingId, result.meetingId)
        assertEquals(decryptedUrl, result.startUrl)
        assertEquals(meeting.joinUrl, result.joinUrl)
        assertNotNull(result.sdkSignature)
        assertEquals(props.sdkKey, result.sdkKey)
    }

    // ── 4. getTeacherCredentials — wrong teacher ───────────────────────────────

    @Test
    fun `getTeacherCredentials — throws ForbiddenException when userId does not match teacher`() {
        val lesson = buildLessonMock(ownerUserId = UUID.randomUUID()) // different user

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        assertThrows<ForbiddenException> {
            service.getTeacherCredentials(lessonId, teacherUserId)
        }
    }

    // ── 5. getTeacherCredentials — no ZoomMeeting ─────────────────────────────

    @Test
    fun `getTeacherCredentials — throws NotFoundException when no ZoomMeeting for lesson`() {
        val lesson = buildLessonMock()

        every { lessonRepository.findById(lessonId) }            returns Optional.of(lesson)
        every { zoomMeetingRepository.findByLessonId(lessonId) } returns Optional.empty()

        assertThrows<NotFoundException> {
            service.getTeacherCredentials(lessonId, teacherUserId)
        }
    }

    // ── 6. getStudentCredentials — success ────────────────────────────────────

    @Test
    fun `getStudentCredentials — valid booking returns StudentZoomCredentials without startUrl`() {
        val lesson  = buildLessonMock(LessonStatus.SCHEDULED)
        val meeting = buildMeetingMock()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentUserId, BookingStatus.CONFIRMED) } returns true
        every { zoomMeetingRepository.findByLessonId(lessonId) } returns Optional.of(meeting)

        val result = service.getStudentCredentials(lessonId, studentUserId)

        assertEquals(zoomMeetingId, result.meetingId)
        assertEquals(meeting.joinUrl, result.joinUrl)
        assertNotNull(result.sdkSignature)
        // StudentZoomCredentials has no startUrl field — compile-time guarantee
    }

    // ── 7. getStudentCredentials — no confirmed booking ───────────────────────

    @Test
    fun `getStudentCredentials — throws ForbiddenException when no CONFIRMED booking`() {
        val lesson = buildLessonMock(LessonStatus.SCHEDULED)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentUserId, BookingStatus.CONFIRMED) } returns false

        assertThrows<ForbiddenException> {
            service.getStudentCredentials(lessonId, studentUserId)
        }
    }

    // ── 8. getStudentCredentials — lesson not joinable ────────────────────────

    @Test
    fun `getStudentCredentials — throws BadRequestException when lesson is COMPLETED`() {
        val lesson = buildLessonMock(LessonStatus.COMPLETED)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        assertThrows<BadRequestException> {
            service.getStudentCredentials(lessonId, studentUserId)
        }
    }

    // ── 9. handleWebhook — meeting.started ────────────────────────────────────

    @Test
    fun `handleWebhook — meeting started sets meetingStatus STARTED and lesson status LIVE`() {
        val lesson  = buildLessonMock(LessonStatus.SCHEDULED)
        val meeting = buildMeetingMock(ZoomMeetingStatus.WAITING, lesson)

        val payload = mapOf<String, Any>(
            "event"   to "meeting.started",
            "payload" to mapOf("object" to mapOf("id" to zoomMeetingId))
        )

        every { zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId) } returns Optional.of(meeting)
        every { zoomMeetingRepository.save(meeting) }                      returns meeting
        every { lessonRepository.save(lesson) }                            returns lesson

        service.handleWebhook("meeting.started", payload)

        verify { meeting.meetingStatus = ZoomMeetingStatus.STARTED }
        verify { lesson.status = LessonStatus.LIVE }
        verify { zoomMeetingRepository.save(meeting) }
        verify { lessonRepository.save(lesson) }
    }

    // ── 10. handleWebhook — meeting.ended ─────────────────────────────────────

    @Test
    fun `handleWebhook — meeting ended sets meetingStatus ENDED and lesson status COMPLETED`() {
        val lesson  = buildLessonMock(LessonStatus.LIVE)
        val meeting = buildMeetingMock(ZoomMeetingStatus.STARTED, lesson)

        val payload = mapOf<String, Any>(
            "event"   to "meeting.ended",
            "payload" to mapOf("object" to mapOf("id" to zoomMeetingId))
        )

        every { zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId) } returns Optional.of(meeting)
        every { zoomMeetingRepository.save(meeting) }                      returns meeting
        every { lessonRepository.save(lesson) }                            returns lesson

        service.handleWebhook("meeting.ended", payload)

        verify { meeting.meetingStatus = ZoomMeetingStatus.ENDED }
        verify { lesson.status = LessonStatus.COMPLETED }
        verify { zoomMeetingRepository.save(meeting) }
        verify { lessonRepository.save(lesson) }
    }

    // ── 11. handleWebhook — unknown meeting ID logs and returns ───────────────

    @Test
    fun `handleWebhook — unknown Zoom meeting ID logs warn and returns without saving`() {
        val unknownId = "000000000"
        val payload = mapOf<String, Any>(
            "event"   to "meeting.started",
            "payload" to mapOf("object" to mapOf("id" to unknownId))
        )

        every { zoomMeetingRepository.findByZoomMeetingId(unknownId) } returns Optional.empty()

        service.handleWebhook("meeting.started", payload)

        verify(exactly = 1) { zoomMeetingRepository.findByZoomMeetingId(unknownId) }
        verify(exactly = 0) { zoomMeetingRepository.save(any()) }
        verify(exactly = 0) { lessonRepository.save(any()) }
    }
}
