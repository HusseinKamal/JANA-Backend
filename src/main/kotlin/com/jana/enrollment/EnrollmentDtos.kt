package com.jana.enrollment

import com.jana.branding.TeacherBranding
import com.jana.student.StudentProfile
import com.jana.teacher.TeacherProfile
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── Requests ─────────────────────────────────────────────────────────────────

data class EnrollRequest(
    @field:NotBlank
    @field:Schema(description = "Teacher UUID or 4-character teacher code")
    val teacherId: String
)

// ── Responses ─────────────────────────────────────────────────────────────────

data class EnrolledTeacherDto(
    val enrollmentId: UUID,
    val teacherProfileId: UUID,
    val teacherCode: String,
    val teacherUserId: UUID,
    val fullName: String?,
    val profileImage: String?,
    val averageRating: BigDecimal?,
    val enrolledAt: Instant?,
    val branding: TeacherBrandingSummaryDto?
)

data class TeacherBrandingSummaryDto(
    val displayName: String?,
    val tagline: String?,
    val logoUrl: String?,
    val primaryColor: String?
)

data class EnrolledStudentDto(
    val enrollmentId: UUID,
    val studentProfileId: UUID,
    val studentUserId: UUID,
    val fullName: String?,
    val profileImage: String?,
    val enrolledAt: Instant?
)

// ── Extension helpers ─────────────────────────────────────────────────────────

fun TeacherBranding.toSummaryDto() = TeacherBrandingSummaryDto(
    displayName  = displayName,
    tagline      = tagline,
    logoUrl      = logoUrl,
    primaryColor = primaryColor
)

fun TeacherStudent.toEnrolledTeacherDto(branding: TeacherBranding?) = EnrolledTeacherDto(
    enrollmentId     = id!!,
    teacherProfileId = teacher.id!!,
    teacherCode      = teacher.teacherCode,
    teacherUserId    = teacher.user.id!!,
    fullName         = teacher.user.fullName,
    profileImage     = teacher.profileImage,
    averageRating    = teacher.averageRating,
    enrolledAt       = enrolledAt,
    branding         = branding?.toSummaryDto()
)

fun TeacherStudent.toEnrolledStudentDto() = EnrolledStudentDto(
    enrollmentId     = id!!,
    studentProfileId = student.id!!,
    studentUserId    = student.user.id!!,
    fullName         = student.user.fullName,
    profileImage     = student.profileImage,
    enrolledAt       = enrolledAt
)
