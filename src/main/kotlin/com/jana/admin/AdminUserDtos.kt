package com.jana.admin

import com.jana.auth.AuthProvider
import com.jana.auth.UserRole
import com.jana.auth.UserStatus
import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.util.UUID

data class AdminUserResponse(
    val id: UUID,
    val email: String,
    val fullName: String?,
    val avatarUrl: String?,
    val role: UserRole,
    val status: UserStatus,
    val emailVerified: Boolean,
    val provider: AuthProvider,
    val createdAt: Instant?
    // passwordHash NEVER included
)

data class ChangeRoleRequest(
    @field:NotNull val role: UserRole
)

data class ChangeStatusRequest(
    @field:NotNull val status: UserStatus
)
