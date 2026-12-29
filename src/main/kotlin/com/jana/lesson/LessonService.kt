package com.jana.lesson

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.booking.PaymentStatus
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.notification.LessonCancelledEvent
import com.jana.notification.LessonCompletedEvent
import com.jana.notification.LessonStartedEvent
import com.jana.subject.SubjectRepository
import com.jana.subject.SubjectStatus
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherAvailabilityExceptionRepository
import com.jana.teacher.TeacherAvailabilityRepository
import com.jana.teacher.TeacherRepository
import com.jana.teacher.TeacherSubjectRepository
import com.jana.zoom.ZoomMeetingRepository
import com.jana.zoom.ZoomMeetingService
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.UUID

@Service
class LessonService(
    private val lessonRepository: LessonRepository,
    private val teacherRepository: TeacherRepository,
    private val subjectRepository: SubjectRepository,
    private val availabilityRepository: TeacherAvailabilityRepository,
    private val exceptionRepository: TeacherAvailabilityExceptionRepository,
    private val teacherSubjectRepository: TeacherSubjectRepository,
    private val bookingRepository: BookingRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val zoomMeetingService: ZoomMeetingService,
    private val zoomMeetingRepository: ZoomMeetingRepository,
    private val eventPublisher: ApplicationEventPublisher,
    private val auditLogService: AuditLogService
) {

    private val log = LoggerFactory.getLogger(LessonService::class.java)

    @Transactional
    fun createLesson(userId: UUID, req: CreateLessonRequest): LessonResponse {
        val teacherProfile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }

        if (teacherProfile.approvalStatus != TeacherApprovalStatus.APPROVED)
            throw ForbiddenException("Teacher account not yet approved")

        val subject = subjectRepository.findById(req.subjectId)
            .orElseThrow { NotFoundException("Subject not found") }

        if (subject.status != SubjectStatus.ACTIVE)
            throw BadRequestException("Subject is not active")

        val startAt = parseInstant(req.startAt)
        val endAt   = parseInstant(req.endAt)

        if (!endAt.isAfter(startAt))
            throw BadRequestException("End time must be after start time")

        val actualCapacity = if (req.lessonType == LessonType.ONE_TO_ONE) 1 else req.capacity

        validateAvailability(teacherProfile.id!!, startAt, endAt, req.timezone)

        val conflictStatuses = setOf(LessonStatus.SCHEDULED, LessonStatus.LIVE)
        if (lessonRepository.hasConflict(teacherProfile.id!!, conflictStatuses, startAt, endAt))
            throw ConflictException("Teacher already has a lesson at this time")

        if (!teacherSubjectRepository.existsByTeacherIdAndSubjectId(teacherProfile.id!!, req.subjectId))
            throw BadRequestException("Teacher is not assigned to this subject")

        val lesson = lessonRepository.save(
            Lesson(
                teacher    = teacherProfile,
                subject    = subject,
                title      = req.title,
                description = req.description,
                startAt    = startAt,
                endAt      = endAt,
                timezone   = req.timezone,
                price      = req.price,
                currency   = req.currency,
                capacity   = actualCapacity,
                lessonType = req.lessonType,
                status     = LessonStatus.SCHEDULED
            )
        )

        auditLogService.record(
            actorId    = userId,
            action     = AuditAction.LESSON_CREATED,
            entityType = "Lesson",
            entityId   = lesson.id!!.toString(),
            newValue   = mapOf("title" to lesson.title, "teacherId" to teacherProfile.id!!.toString())
        )

        // Non-fatal: Zoom meeting creation failure must not roll back the lesson save.
        // createMeetingForLesson is intentionally NOT @Transactional — the HTTP call
        // happens before any DB write, so a failure before the save leaves nothing to undo.
        try {
            zoomMeetingService.createMeetingForLesson(lesson)
        } catch (e: Exception) {
            log.warn("Failed to create Zoom meeting for lesson ${lesson.id}: ${e.message}")
        }

        return lesson.toResponse(zoomMeetingRepository.findByLessonId(lesson.id!!).orElse(null))
    }

    @Transactional(readOnly = true)
    fun getLesson(id: UUID): LessonResponse {
        val lesson = lessonRepository.findById(id)
            .orElseThrow { NotFoundException("Lesson not found") }
        return lesson.toResponse(zoomMeetingRepository.findByLessonId(id).orElse(null))
    }

    @Transactional(readOnly = true)
    fun browseScheduledLessons(
        subjectId: UUID?,
        teacherId: UUID?,
        pageable: Pageable
    ): Page<LessonSummaryResponse> =
        lessonRepository
            .findScheduled(subjectId, teacherId, Instant.now(), LessonStatus.SCHEDULED, pageable)
            .map { it.toSummary() }

    @Transactional(readOnly = true)
    fun getMyLessons(userId: UUID, pageable: Pageable): Page<LessonSummaryResponse> {
        val teacherProfile = teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return lessonRepository
            .findAllByTeacherIdOrderByStartAtDesc(teacherProfile.id!!, pageable)
            .map { it.toSummary() }
    }

    @Transactional
    fun updateLesson(userId: UUID, lessonId: UUID, req: UpdateLessonRequest): LessonResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        verifyOwnership(lesson, userId)

        if (lesson.status !in setOf(LessonStatus.DRAFT, LessonStatus.SCHEDULED))
            throw BadRequestException("Cannot update a lesson that is LIVE, COMPLETED, or CANCELLED")

        req.title?.let    { lesson.title       = it }
        req.description?.let { lesson.description = it }
        req.price?.let    { lesson.price       = it }
        req.currency?.let { lesson.currency    = it }
        req.capacity?.let { lesson.capacity    = it }
        req.timezone?.let { lesson.timezone    = it }

        if (req.startAt != null || req.endAt != null) {
            val newStartAt = req.startAt?.let { parseInstant(it) } ?: lesson.startAt
            val newEndAt   = req.endAt?.let   { parseInstant(it) } ?: lesson.endAt

            if (!newEndAt.isAfter(newStartAt))
                throw BadRequestException("End time must be after start time")

            val tz = req.timezone ?: lesson.timezone
            validateAvailability(lesson.teacher.id!!, newStartAt, newEndAt, tz)

            val conflictStatuses = setOf(LessonStatus.SCHEDULED, LessonStatus.LIVE)
            if (lessonRepository.hasConflictExcluding(
                    lesson.teacher.id!!, conflictStatuses, newStartAt, newEndAt, lessonId
                )
            ) throw ConflictException("Teacher already has a lesson at this time")

            lesson.startAt = newStartAt
            lesson.endAt   = newEndAt
        }

        val saved = lessonRepository.save(lesson)
        return saved.toResponse(zoomMeetingRepository.findByLessonId(lessonId).orElse(null))
    }

    @Transactional
    fun deleteLesson(userId: UUID, lessonId: UUID) {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        verifyOwnership(lesson, userId)
        if (lesson.status != LessonStatus.DRAFT)
            throw BadRequestException("Only draft lessons can be deleted")
        lessonRepository.delete(lesson)
    }

    @Transactional
    fun startLesson(userId: UUID, lessonId: UUID): LessonResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        verifyOwnership(lesson, userId)
        if (lesson.status != LessonStatus.SCHEDULED)
            throw BadRequestException("Lesson is not in SCHEDULED state")
        lesson.status = LessonStatus.LIVE
        val saved = lessonRepository.save(lesson)
        auditLogService.record(
            actorId    = userId,
            action     = AuditAction.LESSON_STARTED,
            entityType = "Lesson",
            entityId   = lessonId.toString()
        )
        eventPublisher.publishEvent(LessonStartedEvent(saved))
        return saved.toResponse(zoomMeetingRepository.findByLessonId(lessonId).orElse(null))
    }

    @Transactional
    fun completeLesson(userId: UUID, lessonId: UUID): LessonResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        verifyOwnership(lesson, userId)
        if (lesson.status != LessonStatus.LIVE)
            throw BadRequestException("Lesson is not in LIVE state")
        lesson.status = LessonStatus.COMPLETED
        val saved = lessonRepository.save(lesson)
        auditLogService.record(
            actorId    = userId,
            action     = AuditAction.LESSON_COMPLETED,
            entityType = "Lesson",
            entityId   = lessonId.toString()
        )
        eventPublisher.publishEvent(LessonCompletedEvent(saved))
        return saved.toResponse(zoomMeetingRepository.findByLessonId(lessonId).orElse(null))
    }

    @Transactional
    fun cancelLesson(userId: UUID, lessonId: UUID): LessonResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }
        verifyOwnership(lesson, userId)
        if (lesson.status !in setOf(LessonStatus.DRAFT, LessonStatus.SCHEDULED))
            throw BadRequestException("Cannot cancel a lesson that is already LIVE, COMPLETED, or CANCELLED")

        lesson.status = LessonStatus.CANCELLED
        lesson.enrolledCount = 0
        lessonRepository.save(lesson)

        auditLogService.record(
            actorId    = userId,
            action     = AuditAction.LESSON_CANCELLED,
            entityType = "Lesson",
            entityId   = lessonId.toString()
        )

        // Query once: collect the confirmed list, derive student IDs, then cascade-cancel & refund credits.
        // Session is still open in this @Transactional method, so LAZY booking.student is accessible.
        val confirmedBookings = bookingRepository.findAllByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
        val affectedStudentIds = confirmedBookings.map { it.student.id!! }
        val now = Instant.now()
        confirmedBookings.forEach { booking ->
            booking.status      = BookingStatus.CANCELLED
            booking.cancelledAt = now

            // Return credits to student if lesson was paid via subscription credits
            if (booking.paymentStatus == PaymentStatus.PAID) {
                val activeSubs = studentSubscriptionRepository.findActiveByStudentId(
                    booking.student.id!!, now
                )
                val currentSub = activeSubs.firstOrNull()
                if (currentSub != null) {
                    currentSub.remainingCredits = minOf(
                        currentSub.remainingCredits + 1,
                        currentSub.plan.lessonCredits
                    )
                    studentSubscriptionRepository.save(currentSub)
                }
            }
        }
        bookingRepository.saveAll(confirmedBookings)

        eventPublisher.publishEvent(LessonCancelledEvent(lesson, affectedStudentIds))

        // Non-fatal: Zoom meeting deletion failure must not affect the lesson cancellation
        try {
            zoomMeetingService.deleteMeetingForLesson(lessonId)
        } catch (e: Exception) {
            log.warn("Failed to delete Zoom meeting for lesson $lessonId: ${e.message}")
        }

        return lesson.toResponse(zoomMeetingRepository.findByLessonId(lessonId).orElse(null))
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Verifies the authenticated user owns the lesson's teacher profile.
     * Uses [com.jana.teacher.TeacherProfile.userId] (read-only FK mirror)
     * to avoid loading the User entity through the lazy OneToOne.
     */
    private fun verifyOwnership(lesson: Lesson, userId: UUID) {
        if (lesson.teacher.userId != userId)
            throw ForbiddenException("You can only manage your own lessons")
    }

    private fun validateAvailability(
        teacherId: UUID,
        startAt: Instant,
        endAt: Instant,
        timezone: String
    ) {
        val zone      = ZoneId.of(timezone)
        val startZdt  = startAt.atZone(zone)
        val dayOfWeek = startZdt.dayOfWeek.value          // ISO: 1=Mon … 7=Sun
        val startTime = startZdt.toLocalTime()
        val endTime   = endAt.atZone(zone).toLocalTime()
        val lessonDate = startZdt.toLocalDate()

        if (exceptionRepository.existsByTeacherIdAndExceptionDate(teacherId, lessonDate))
            throw BadRequestException("Teacher has marked $lessonDate as unavailable")

        val slots = availabilityRepository.findAllByTeacherIdAndDayOfWeek(teacherId, dayOfWeek)
        val hasSlot = slots.any { slot ->
            slot.isAvailable &&
            !slot.startTime.isAfter(startTime) &&
            !slot.endTime.isBefore(endTime)
        }
        if (!hasSlot)
            throw BadRequestException("Lesson time is outside teacher's configured availability for that day")
    }

    private fun parseInstant(value: String): Instant =
        try {
            Instant.parse(value)
        } catch (e: DateTimeParseException) {
            throw BadRequestException("Invalid date format, use ISO-8601 UTC")
        }
}
