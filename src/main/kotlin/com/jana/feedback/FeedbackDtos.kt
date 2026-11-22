package com.jana.feedback

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.util.UUID

data class CreateFeedbackRequest(
    @field:NotNull val studentId: UUID,
    val lessonId: UUID? = null,
    @field:NotBlank val content: String,
    @field:Min(1) @field:Max(5) val rating: Short? = null
)

data class FeedbackDto(
    val id: UUID,
    val teacherId: UUID,
    val teacherName: String?,
    val studentId: UUID,
    val studentName: String?,
    val lessonId: UUID?,
    val content: String,
    val rating: Short?,
    val createdAt: Instant?
)

fun Feedback.toDto() = FeedbackDto(
    id          = id!!,
    teacherId   = teacher.id!!,
    teacherName = teacher.user.fullName,
    studentId   = student.id!!,
    studentName = student.user.fullName,
    lessonId    = lesson?.id,
    content     = content,
    rating      = rating,
    createdAt   = createdAt
)
