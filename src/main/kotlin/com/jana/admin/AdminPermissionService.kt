package com.jana.admin

import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

// ── DTOs ─────────────────────────────────────────────────────────────────────

data class AdminPermissionDto(
    val id: UUID,
    val code: String,
    val description: String?,
    val createdAt: Instant?
)

data class AdminRoleAssignmentDto(
    val id: UUID,
    val adminUserId: UUID,
    val adminUserEmail: String,
    val permissionCode: String,
    val grantedAt: Instant?,
    val grantedByUserId: UUID?
)

data class GrantPermissionRequest(
    @field:NotBlank val permissionCode: String
)

// ── Service ──────────────────────────────────────────────────────────────────

/**
 * Provides fine-grained admin permission checks and management.
 * ADMIN users with ALL permissions are treated as SUPER_ADMIN.
 */
@Service
class AdminPermissionService(
    private val adminPermissionRepository: AdminPermissionRepository,
    private val adminRoleAssignmentRepository: AdminRoleAssignmentRepository,
    private val userRepository: UserRepository
) {

    fun hasPermission(adminUserId: UUID, permissionCode: String): Boolean =
        adminRoleAssignmentRepository.existsByAdminUserIdAndPermissionCode(adminUserId, permissionCode)

    /** Returns true if the given user has every defined permission (SUPER_ADMIN). */
    fun isSuperAdmin(adminUserId: UUID): Boolean {
        val allCodes = adminPermissionRepository.findAll().map { it.code }.toSet()
        val granted  = adminRoleAssignmentRepository.findAllByAdminUserId(adminUserId).map { it.permission.code }.toSet()
        return allCodes.isNotEmpty() && granted.containsAll(allCodes)
    }

    fun listAllPermissions(): List<AdminPermissionDto> =
        adminPermissionRepository.findAll().map { it.toDto() }

    fun listPermissionsForAdmin(adminUserId: UUID): List<AdminRoleAssignmentDto> {
        requireAdminExists(adminUserId)
        return adminRoleAssignmentRepository.findAllByAdminUserId(adminUserId).map { it.toDto() }
    }

    fun grantPermission(adminUserId: UUID, permissionCode: String, grantedByUserId: UUID) {
        requireAdminExists(adminUserId)
        val permission = adminPermissionRepository.findByCode(permissionCode)
            ?: throw NotFoundException("Permission code not found: $permissionCode")
        val adminUser  = userRepository.findById(adminUserId).orElseThrow()
        val grantedBy  = userRepository.findById(grantedByUserId).orElse(null)
        if (!adminRoleAssignmentRepository.existsByAdminUserIdAndPermissionCode(adminUserId, permissionCode)) {
            adminRoleAssignmentRepository.save(
                AdminRoleAssignment(adminUser = adminUser, permission = permission, grantedBy = grantedBy)
            )
        }
    }

    fun revokePermission(adminUserId: UUID, permissionCode: String) {
        requireAdminExists(adminUserId)
        val assignment = adminRoleAssignmentRepository.findByAdminUserIdAndPermissionCode(adminUserId, permissionCode)
        if (assignment != null) {
            adminRoleAssignmentRepository.delete(assignment)
        }
    }

    private fun requireAdminExists(adminUserId: UUID) {
        val user = userRepository.findById(adminUserId).orElseThrow { NotFoundException("User not found") }
        if (user.role != UserRole.ADMIN) throw ForbiddenException("User is not an ADMIN")
    }

    private fun AdminPermission.toDto() = AdminPermissionDto(id!!, code, description, createdAt)
    private fun AdminRoleAssignment.toDto() = AdminRoleAssignmentDto(
        id          = id!!,
        adminUserId = adminUser.id!!,
        adminUserEmail = adminUser.email,
        permissionCode = permission.code,
        grantedAt   = grantedAt,
        grantedByUserId = grantedBy?.id
    )
}

// ── Controller ───────────────────────────────────────────────────────────────

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin Permissions")
class AdminPermissionController(
    private val adminPermissionService: AdminPermissionService
) {

    @Operation(summary = "List all available permission codes")
    @GetMapping("/permissions")
    fun listPermissions(): ResponseEntity<List<AdminPermissionDto>> =
        ResponseEntity.ok(adminPermissionService.listAllPermissions())

    @Operation(summary = "List permissions granted to a specific admin user")
    @GetMapping("/users/{adminId}/permissions")
    fun getUserPermissions(@PathVariable adminId: UUID): ResponseEntity<List<AdminRoleAssignmentDto>> =
        ResponseEntity.ok(adminPermissionService.listPermissionsForAdmin(adminId))

    @Operation(summary = "Grant a permission to an admin user (requires SUPER_ADMIN)")
    @PostMapping("/users/{adminId}/permissions")
    fun grantPermission(
        auth: Authentication,
        @PathVariable adminId: UUID,
        @Valid @RequestBody request: GrantPermissionRequest
    ): ResponseEntity<Void> {
        // Only a super-admin (holds all permissions) can grant permissions
        if (!adminPermissionService.isSuperAdmin(auth.userId())) {
            throw ForbiddenException("Only a super-admin can grant permissions")
        }
        adminPermissionService.grantPermission(adminId, request.permissionCode, auth.userId())
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }

    @Operation(summary = "Revoke a permission from an admin user (requires SUPER_ADMIN)")
    @DeleteMapping("/users/{adminId}/permissions/{code}")
    fun revokePermission(
        auth: Authentication,
        @PathVariable adminId: UUID,
        @PathVariable code: String
    ): ResponseEntity<Void> {
        if (!adminPermissionService.isSuperAdmin(auth.userId())) {
            throw ForbiddenException("Only a super-admin can revoke permissions")
        }
        adminPermissionService.revokePermission(adminId, code)
        return ResponseEntity.noContent().build()
    }
}
