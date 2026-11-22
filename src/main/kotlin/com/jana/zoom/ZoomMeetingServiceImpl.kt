package com.jana.zoom

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.config.ZoomProperties
import com.jana.auth.UserRepository
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.student.StudentRepository
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.UUID

/**
 * Live Zoom integration. Instantiated by [ZoomConfig] when `jana.zoom.account-id` is non-blank.
 *
 * Not annotated with @Service — Spring registers it via the @Bean factory in ZoomConfig,
 * which applies transaction and AOP proxying correctly through the [ZoomMeetingService] interface.
 */
class ZoomMeetingServiceImpl(
    private val zoomClient: ZoomClient,
    private val zoomEncryptionService: ZoomEncryptionService,
    private val zoomMeetingRepository: ZoomMeetingRepository,
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val attendanceRepository: LessonAttendanceRepository,
    private val userRepository: UserRepository,
    private val studentRepository: StudentRepository,
    private val props: ZoomProperties
) : ZoomMeetingService {

    private val log = LoggerFactory.getLogger(ZoomMeetingServiceImpl::class.java)

    private val startTimeFormatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
        .withZone(ZoneOffset.UTC)

    // ── createMeetingForLesson ────────────────────────────────────────────────
    // NOT @Transactional: the HTTP call happens before any DB write, so if the
    // HTTP call throws it propagates before anything is saved. The caller (LessonService)
    // catches this exception — if this method were @Transactional(REQUIRED) the shared
    // outer transaction would be marked rollback-only before the caller could catch it.

    override fun createMeetingForLesson(lesson: Lesson): ZoomMeeting {
        val durationMinutes = java.time.Duration.between(lesson.startAt, lesson.endAt).toMinutes().toInt()
        val startTime = startTimeFormatter.format(lesson.startAt)

        val apiResponse = zoomClient.createMeeting(
            ZoomCreateMeetingRequest(
                topic     = "JANA Lesson: ${lesson.title}",
                type      = 2,
                startTime = startTime,
                duration  = durationMinutes,
                timezone  = "UTC"
            )
        )

        val encryptedStartUrl = zoomEncryptionService.encrypt(apiResponse.startUrl)

        val meeting = ZoomMeeting(
            lesson           = lesson,
            zoomMeetingId    = apiResponse.id.toString(),
            startUrlEncrypted = encryptedStartUrl,
            joinUrl          = apiResponse.joinUrl
        )
        return zoomMeetingRepository.save(meeting)
    }

    // ── deleteMeetingForLesson ────────────────────────────────────────────────

    override fun deleteMeetingForLesson(lessonId: UUID) {
        val meeting = zoomMeetingRepository.findByLessonId(lessonId).orElse(null) ?: return
        zoomClient.deleteMeeting(meeting.zoomMeetingId)
        meeting.meetingStatus = ZoomMeetingStatus.CANCELLED
        zoomMeetingRepository.save(meeting)
    }

    // ── getTeacherCredentials ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    override fun getTeacherCredentials(lessonId: UUID, teacherUserId: UUID): TeacherZoomCredentials {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        if (lesson.teacher.userId != teacherUserId)
            throw ForbiddenException("You can only access your own lesson")

        val meeting = zoomMeetingRepository.findByLessonId(lessonId)
            .orElseThrow { NotFoundException("Zoom meeting not found for this lesson") }

        val decryptedStartUrl = zoomEncryptionService.decrypt(meeting.startUrlEncrypted)
        val meetingNumber = meeting.zoomMeetingId.toLong()

        return TeacherZoomCredentials(
            meetingId     = meeting.zoomMeetingId,
            meetingNumber = meetingNumber,
            startUrl      = decryptedStartUrl,
            joinUrl       = meeting.joinUrl,
            sdkSignature  = buildSdkJwt(meetingNumber, role = 1),
            sdkKey        = props.sdkKey
        )
    }

    // ── getStudentCredentials ─────────────────────────────────────────────────

    @Transactional(readOnly = true)
    override fun getStudentCredentials(lessonId: UUID, studentUserId: UUID): StudentZoomCredentials {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        if (lesson.status !in setOf(LessonStatus.SCHEDULED, LessonStatus.LIVE))
            throw BadRequestException("Lesson is not available to join")

        if (!bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, studentUserId, BookingStatus.CONFIRMED))
            throw ForbiddenException("No active booking for this lesson")

        val meeting = zoomMeetingRepository.findByLessonId(lessonId)
            .orElseThrow { NotFoundException("Zoom meeting not found for this lesson") }

        val meetingNumber = meeting.zoomMeetingId.toLong()

        return StudentZoomCredentials(
            meetingId     = meeting.zoomMeetingId,
            meetingNumber = meetingNumber,
            joinUrl       = meeting.joinUrl,
            sdkSignature  = buildSdkJwt(meetingNumber, role = 0),
            sdkKey        = props.sdkKey
        )
    }

    // ── generateSdkSignature ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    override fun generateSdkSignature(lessonId: UUID, requestingUserId: UUID, role: Int): SdkSignatureResponse {
        if (role !in 0..1) throw BadRequestException("Role must be 0 (attendee) or 1 (host)")

        val meeting = zoomMeetingRepository.findByLessonId(lessonId)
            .orElseThrow { NotFoundException("Zoom meeting not found for this lesson") }

        when (role) {
            1 -> {
                val lesson = lessonRepository.findById(lessonId)
                    .orElseThrow { NotFoundException("Lesson not found") }
                if (lesson.teacher.userId != requestingUserId)
                    throw ForbiddenException("You can only generate a host signature for your own lesson")
            }
            0 -> {
                if (!bookingRepository.existsByLessonIdAndStudentIdAndStatus(lessonId, requestingUserId, BookingStatus.CONFIRMED))
                    throw ForbiddenException("No active booking for this lesson")
            }
        }

        val meetingNumber = meeting.zoomMeetingId.toLong()
        return SdkSignatureResponse(
            signature     = buildSdkJwt(meetingNumber, role),
            sdkKey        = props.sdkKey,
            meetingNumber = meeting.zoomMeetingId
        )
    }

    // ── handleWebhook ─────────────────────────────────────────────────────────

    @Transactional
    override fun handleWebhook(eventType: String, payload: Map<String, Any>) {
        @Suppress("UNCHECKED_CAST")
        val payloadObj = payload["payload"] as? Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val objectObj = payloadObj?.get("object") as? Map<*, *>
        val rawId = objectObj?.get("id")

        if (rawId == null) {
            log.warn("Zoom webhook '$eventType': could not extract meeting ID from payload")
            return
        }
        val zoomMeetingId = rawId.toString()

        val meeting = zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId).orElse(null)
        if (meeting == null) {
            log.warn("Zoom webhook '$eventType': no ZoomMeeting found for Zoom meeting ID $zoomMeetingId")
            return
        }

        when (eventType) {
            "meeting.started" -> {
                // Idempotent: do not regress state
                if (meeting.meetingStatus == ZoomMeetingStatus.STARTED) return
                if (meeting.meetingStatus in setOf(ZoomMeetingStatus.ENDED, ZoomMeetingStatus.CANCELLED)) {
                    log.warn("Zoom webhook 'meeting.started': ignoring — meeting $zoomMeetingId is already ${meeting.meetingStatus}")
                    return
                }
                meeting.meetingStatus = ZoomMeetingStatus.STARTED
                zoomMeetingRepository.save(meeting)

                val lesson = meeting.lesson
                if (lesson.status == LessonStatus.SCHEDULED) {
                    lesson.status = LessonStatus.LIVE
                    lessonRepository.save(lesson)
                }
            }
            "meeting.ended" -> {
                // Idempotent: do not regress state
                if (meeting.meetingStatus == ZoomMeetingStatus.ENDED) return
                if (meeting.meetingStatus == ZoomMeetingStatus.CANCELLED) {
                    log.warn("Zoom webhook 'meeting.ended': ignoring — meeting $zoomMeetingId is already CANCELLED")
                    return
                }
                meeting.meetingStatus = ZoomMeetingStatus.ENDED
                zoomMeetingRepository.save(meeting)

                val lesson = meeting.lesson
                if (lesson.status == LessonStatus.LIVE) {
                    lesson.status = LessonStatus.COMPLETED
                    lessonRepository.save(lesson)
                }
            }
            "meeting.participant_joined" -> handleParticipantJoined(zoomMeetingId, payload)
            "meeting.participant_left" -> handleParticipantLeft(zoomMeetingId, payload)
            else -> {
                log.debug("Zoom webhook: ignoring unhandled event type '$eventType'")
            }
        }
    }

    // ── Attendance tracking helpers ───────────────────────────────────────────

    private fun handleParticipantJoined(zoomMeetingId: String, payload: Map<String, Any>) {
        val meeting = zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId).orElse(null) ?: return
        val lesson = meeting.lesson

        @Suppress("UNCHECKED_CAST")
        val payloadObj = payload["payload"] as? Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val participantObj = (payloadObj?.get("object") as? Map<*, *>)?.get("participant") as? Map<*, *>
        val participantEmail = participantObj?.get("email") as? String ?: return

        val user = userRepository.findByEmail(participantEmail).orElse(null) ?: return
        val student = studentRepository.findByUserId(user.id!!).orElse(null) ?: return

        val existing = attendanceRepository.findByLessonIdAndStudentId(lesson.id!!, student.id!!)
        if (existing.isPresent) {
            // Rejoin: reset join_time
            val att = existing.get()
            att.joinTime = Instant.now()
            att.leaveTime = null
            attendanceRepository.save(att)
        } else {
            attendanceRepository.save(
                LessonAttendance(
                    lesson    = lesson,
                    student   = student,
                    joinTime  = Instant.now()
                )
            )
        }
        log.info("Attendance recorded: student ${student.id} joined lesson ${lesson.id}")
    }

    private fun handleParticipantLeft(zoomMeetingId: String, payload: Map<String, Any>) {
        val meeting = zoomMeetingRepository.findByZoomMeetingId(zoomMeetingId).orElse(null) ?: return
        val lesson = meeting.lesson

        @Suppress("UNCHECKED_CAST")
        val payloadObj = payload["payload"] as? Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val participantObj = (payloadObj?.get("object") as? Map<*, *>)?.get("participant") as? Map<*, *>
        val participantEmail = participantObj?.get("email") as? String ?: return

        val user = userRepository.findByEmail(participantEmail).orElse(null) ?: return
        val student = studentRepository.findByUserId(user.id!!).orElse(null) ?: return

        val attendance = attendanceRepository.findByLessonIdAndStudentId(lesson.id!!, student.id!!).orElse(null) ?: return
        val leaveTime = Instant.now()
        attendance.leaveTime = leaveTime
        attendance.durationSeconds = ChronoUnit.SECONDS.between(attendance.joinTime, leaveTime).toInt()
        attendanceRepository.save(attendance)
        log.info("Attendance updated: student ${student.id} left lesson ${lesson.id}, duration=${attendance.durationSeconds}s")
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Builds a Zoom Meeting SDK JWT using JJWT 0.12.x.
     *
     * NOTE: [ZoomProperties.sdkSecret] must be at least 32 characters (256 bits) for HS256.
     */
    private fun buildSdkJwt(meetingNumber: Long, role: Int): String {
        val now = Instant.now()
        val exp = now.plusSeconds(86400)
        val key = Keys.hmacShaKeyFor(props.sdkSecret.toByteArray(Charsets.UTF_8))

        return Jwts.builder()
            .claim("sdkKey",   props.sdkKey)
            .claim("mn",       meetingNumber)
            .claim("role",     role)
            .claim("appKey",   props.sdkKey)
            .claim("tokenExp", exp.epochSecond)
            .issuedAt(Date.from(now))
            .expiration(Date.from(exp))
            .signWith(key, Jwts.SIG.HS256)
            .compact()
    }
}
