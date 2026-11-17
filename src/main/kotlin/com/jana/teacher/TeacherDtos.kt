package com.jana.teacher

import java.math.BigDecimal
import java.util.UUID

// Full profile — for the authenticated teacher
data class TeacherProfileResponse(
    val userId: UUID,
    val email: String,
    val fullName: String?,          // from User.fullName
    val avatarUrl: String?,
    val bio: String?,
    val profileImage: String?,
    val qualifications: String?,
    val experienceYears: Int?,
    val timezone: String,
    val approvalStatus: TeacherApprovalStatus,
    val averageRating: BigDecimal?,
    val emailVerified: Boolean
)

data class UpdateTeacherProfileRequest(
    val fullName: String? = null,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val profileImage: String? = null,
    val qualifications: String? = null,
    val experienceYears: Int? = null,
    val timezone: String? = null
    // approvalStatus and averageRating are not user-editable
)

// Public truncated view for student-facing catalogue
data class TeacherSummaryResponse(
    val userId: UUID,
    val fullName: String?,
    val avatarUrl: String?,
    val bio: String?,
    val profileImage: String?,
    val experienceYears: Int?,
    val averageRating: BigDecimal?,
    val timezone: String
)
