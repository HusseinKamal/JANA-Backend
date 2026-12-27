package com.jana.auth

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.util.UUID

// ─── Requests ─────────────────────────────────────────────────────────────────

data class RegisterRequest(
    @field:Email val email: String,
    @field:NotBlank val fullName: String,
    @field:Size(min = 8, message = "Password must be at least 8 characters") val password: String,
    val role: UserRole = UserRole.STUDENT,
    @field:Schema(description = "Teacher UUID or 4-character teacher code")
    val teacherId: String? = null
)

data class LoginRequest(
    @field:Email val email: String,
    @field:NotBlank val password: String
)

data class GoogleLoginRequest(
    @field:NotBlank val providerId: String,
    @field:Email val email: String,
    val fullName: String? = null,
    val avatarUrl: String? = null,
    val role: UserRole = UserRole.STUDENT,  // used only when creating a new user
    @field:Schema(description = "Teacher UUID or 4-character teacher code")
    val teacherId: String? = null
)

data class RefreshRequest(
    @field:NotBlank val refreshToken: String
)

data class ForgotPasswordRequest(
    @field:Email val email: String
)

data class ResetPasswordRequest(
    @field:Email val email: String,
    @field:NotBlank val otp: String,
    @field:Size(min = 8, message = "Password must be at least 8 characters") val newPassword: String
)

data class VerifyEmailRequest(
    @field:NotBlank val otp: String
)

// ─── Responses ────────────────────────────────────────────────────────────────

data class UserSummary(
    val id: UUID,
    val email: String,
    val fullName: String?,
    val avatarUrl: String?,
    val role: UserRole,
    val status: UserStatus,
    val emailVerified: Boolean,
    val profileComplete: Boolean
)

data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val user: UserSummary,
    val isNewUser: Boolean = false
)

// ─── Extension ────────────────────────────────────────────────────────────────

fun User.toSummary(profileComplete: Boolean): UserSummary = UserSummary(
    id             = id!!,
    email          = email,
    fullName       = fullName,
    avatarUrl      = avatarUrl,
    role           = role,
    status         = status,
    emailVerified  = emailVerified,
    profileComplete = profileComplete
)
