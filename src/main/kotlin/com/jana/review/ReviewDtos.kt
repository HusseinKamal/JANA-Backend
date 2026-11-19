package com.jana.review

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.util.UUID

data class ReviewResponse(
    val id: UUID,
    val lessonId: UUID,
    val teacherProfileId: UUID,
    val studentId: UUID,
    val studentFullName: String?,
    val studentAvatarUrl: String?,
    val rating: Short,
    val comment: String?,
    val createdAt: Instant?
)

data class SubmitReviewRequest(
    @field:NotNull val lessonId: UUID,
    @field:Min(1) @field:Max(5) val rating: Short,
    val comment: String? = null
)

data class ReviewSummaryResponse(
    val averageRating: Double,
    val totalReviews: Long
)

fun Review.toResponse() = ReviewResponse(
    id               = id!!,
    lessonId         = lesson.id!!,
    teacherProfileId = teacher.id!!,
    studentId        = student.id!!,
    studentFullName  = student.fullName,
    studentAvatarUrl = student.avatarUrl,
    rating           = rating,
    comment          = comment,
    createdAt        = createdAt
)
