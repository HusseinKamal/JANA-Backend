package com.jana.student

import java.util.UUID

data class StudentProfileResponse(
    val userId: UUID,
    val email: String,
    val fullName: String?,         // from User.fullName
    val avatarUrl: String?,        // from User.avatarUrl
    val profileImage: String?,
    val timezone: String,
    val preferredLanguage: String,
    val bio: String?,
    val emailVerified: Boolean
)

data class UpdateStudentProfileRequest(
    val fullName: String? = null,
    val avatarUrl: String? = null,
    val profileImage: String? = null,
    val timezone: String? = null,
    val preferredLanguage: String? = null,
    val bio: String? = null
)
