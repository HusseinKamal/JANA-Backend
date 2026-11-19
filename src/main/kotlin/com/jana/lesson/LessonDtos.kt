package com.jana.lesson

import com.jana.zoom.LessonZoomInfo
import com.jana.zoom.ZoomMeeting
import com.jana.zoom.ZoomMeetingStatus
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── Request DTOs ──────────────────────────────────────────────────────────────

data class CreateLessonRequest(
    @field:NotNull
    val subjectId: UUID,

    @field:NotBlank
    @field:Size(max = 255)
    val title: String,

    val description: String? = null,

    /** ISO-8601 UTC datetime string, e.g. "2025-09-01T10:00:00Z" */
    @field:NotBlank
    val startAt: String,

    @field:NotBlank
    val endAt: String,

    val timezone: String = "UTC",

    @field:DecimalMin("0")
    val price: BigDecimal = BigDecimal.ZERO,

    val currency: String = "EGP",

    @field:Min(1)
    @field:Max(100)
    val capacity: Int = 1,

    val lessonType: LessonType = LessonType.ONE_TO_ONE
)

data class UpdateLessonRequest(
    @field:Size(max = 255)
    val title: String? = null,

    val description: String? = null,

    val startAt: String? = null,

    val endAt: String? = null,

    val timezone: String? = null,

    @field:DecimalMin("0")
    val price: BigDecimal? = null,

    val currency: String? = null,

    @field:Min(1)
    @field:Max(100)
    val capacity: Int? = null
)

// ── Response DTOs ─────────────────────────────────────────────────────────────

data class LessonResponse(
    val id: UUID,
    val teacherId: UUID,
    val teacherName: String?,
    val subjectId: UUID,
    val subjectName: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val timezone: String,
    val price: BigDecimal,
    val currency: String,
    val capacity: Int,
    val enrolledCount: Int,
    val availableSeats: Int,
    val lessonType: LessonType,
    val status: LessonStatus,
    val createdAt: Instant?,
    /** Zoom meeting info, populated when a meeting exists for this lesson. */
    val zoomInfo: LessonZoomInfo? = null
)

data class LessonSummaryResponse(
    val id: UUID,
    val teacherId: UUID,
    val teacherName: String?,
    val subjectName: String,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val price: BigDecimal,
    val currency: String,
    val capacity: Int,
    val enrolledCount: Int,
    val lessonType: LessonType,
    val status: LessonStatus
)

// ── Mapping extensions ────────────────────────────────────────────────────────

/**
 * Maps a Lesson entity to its full response DTO.
 * Must be called within a @Transactional context — teacher.user is lazy-loaded.
 *
 * @param zoomMeeting optional [ZoomMeeting] to include Zoom info in the response.
 */
fun Lesson.toResponse(zoomMeeting: ZoomMeeting? = null) = LessonResponse(
    id             = id!!,
    teacherId      = teacher.id!!,
    teacherName    = teacher.user.fullName,
    subjectId      = subject.id!!,
    subjectName    = subject.name,
    title          = title,
    description    = description,
    startAt        = startAt,
    endAt          = endAt,
    timezone       = timezone,
    price          = price,
    currency       = currency,
    capacity       = capacity,
    enrolledCount  = enrolledCount,
    availableSeats = capacity - enrolledCount,
    lessonType     = lessonType,
    status         = status,
    createdAt      = createdAt,
    zoomInfo       = zoomMeeting?.let {
        LessonZoomInfo(
            meetingId = it.zoomMeetingId,
            joinUrl   = it.joinUrl,
            status    = it.meetingStatus
        )
    }
)

/**
 * Maps a Lesson entity to its summary DTO.
 * Must be called within a @Transactional context — teacher.user is lazy-loaded.
 */
fun Lesson.toSummary() = LessonSummaryResponse(
    id            = id!!,
    teacherId     = teacher.id!!,
    teacherName   = teacher.user.fullName,
    subjectName   = subject.name,
    title         = title,
    startAt       = startAt,
    endAt         = endAt,
    price         = price,
    currency      = currency,
    capacity      = capacity,
    enrolledCount = enrolledCount,
    lessonType    = lessonType,
    status        = status
)
