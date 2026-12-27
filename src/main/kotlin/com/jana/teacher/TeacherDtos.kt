package com.jana.teacher

import com.fasterxml.jackson.annotation.JsonFormat
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

// ── Existing authenticated teacher view ──────────────────────────────────────

// Full profile — for the authenticated teacher
data class TeacherProfileResponse(
    val userId: UUID,
    val teacherCode: String,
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
    val emailVerified: Boolean,
    val revenueSharePct: Int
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

// ── Subject summary (embedded in teacher responses) ───────────────────────────

data class SubjectSummary(
    val id: UUID,
    val name: String,
    val imageUrl: String?
)

fun com.jana.subject.Subject.toSubjectSummary() = SubjectSummary(
    id       = id!!,
    name     = name,
    imageUrl = imageUrl
)

// ── Public teacher responses ───────────────────────────────────────────────────

/** Slim card used in paginated teacher listings. */
data class TeacherSummaryResponse(
    val id: UUID,            // TeacherProfile.id
    val userId: UUID,        // User.id
    val teacherCode: String,
    val fullName: String?,
    val profileImage: String?,
    val averageRating: BigDecimal?,
    val subjects: List<SubjectSummary>
)

/** Full public detail shown on a teacher profile page. */
data class TeacherPublicResponse(
    val id: UUID,
    val userId: UUID,
    val teacherCode: String,
    val fullName: String?,
    val bio: String?,
    val profileImage: String?,
    val qualifications: String?,
    val experienceYears: Int?,
    val timezone: String,
    val averageRating: BigDecimal?,
    val reviewCount: Int?,
    val approvalStatus: TeacherApprovalStatus,
    val subjects: List<SubjectSummary>
)

// ── Availability DTOs ──────────────────────────────────────────────────────────

data class AvailabilityResponse(
    val id: UUID,
    val dayOfWeek: Int,
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm")
    val startTime: LocalTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm")
    val endTime: LocalTime,
    val timezone: String,
    val isAvailable: Boolean
)

data class CreateAvailabilityRequest(
    @field:Min(1) @field:Max(7)
    val dayOfWeek: Int,
    @field:NotBlank
    @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
    val startTime: String,
    @field:NotBlank
    @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
    val endTime: String,
    val timezone: String = "UTC",
    val isAvailable: Boolean = true
)

data class UpdateAvailabilityRequest(
    @field:Min(1) @field:Max(7)
    val dayOfWeek: Int? = null,
    @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
    val startTime: String? = null,
    @field:Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d\$")
    val endTime: String? = null,
    val timezone: String? = null,
    val isAvailable: Boolean? = null
)

data class AvailabilityExceptionResponse(
    val id: UUID,
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val exceptionDate: LocalDate,
    val reason: String?
)

data class CreateAvailabilityExceptionRequest(
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    val exceptionDate: LocalDate,
    val reason: String? = null
)

// ── Availability mapping extensions ───────────────────────────────────────────

fun TeacherAvailability.toResponse() = AvailabilityResponse(
    id          = id!!,
    dayOfWeek   = dayOfWeek,
    startTime   = startTime,
    endTime     = endTime,
    timezone    = timezone,
    isAvailable = isAvailable
)

fun TeacherAvailabilityException.toResponse() = AvailabilityExceptionResponse(
    id            = id!!,
    exceptionDate = exceptionDate,
    reason        = reason
)
