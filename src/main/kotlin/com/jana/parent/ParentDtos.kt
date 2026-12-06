package com.jana.parent

import java.time.Instant
import java.util.UUID

data class ParentProfileResponse(
    val id: UUID,
    val userId: UUID,
    val fullName: String?,
    val email: String,
    val phone: String?
)

data class UpdateParentProfileRequest(
    val fullName: String? = null,
    val phone: String? = null
)

data class LinkChildRequest(
    val email: String? = null,
    val phone: String? = null
)

data class ChildSummaryDto(
    val parentStudentId: UUID,
    val studentProfileId: UUID,
    val studentUserId: UUID,
    val fullName: String?,
    val email: String,
    val verified: Boolean,
    val linkedAt: Instant?
)

data class ChildProgressDto(
    val studentId: UUID,
    val studentName: String?,
    val enrolledTeachersCount: Long,
    val activeSubscriptionsCount: Long,
    val upcomingLessonsCount: Long,
    val completedExamAttemptsCount: Long
)

fun ParentProfile.toResponse() = ParentProfileResponse(
    id = id!!,
    userId = user.id!!,
    fullName = fullName ?: user.fullName,
    email = user.email,
    phone = phone
)

fun ParentStudent.toChildSummaryDto() = ChildSummaryDto(
    parentStudentId  = id!!,
    studentProfileId = student.id!!,
    studentUserId    = student.user.id!!,
    fullName         = student.user.fullName,
    email            = student.user.email,
    verified         = verified,
    linkedAt         = createdAt
)
