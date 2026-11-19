package com.jana.admin

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.NotFoundException
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherProfileResponse
import com.jana.teacher.TeacherRepository
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminUserController(
    private val userRepository: UserRepository,
    private val teacherRepository: TeacherRepository,
    private val auditLogService: AuditLogService
) {

    @Operation(summary = "List all users (paginated)")
    @GetMapping("/users")
    fun listUsers(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<AdminUserResponse>> {
        val users = userRepository.findAll(
            PageRequest.of(page, size, Sort.by("createdAt").descending())
        ).map { it.toAdminResponse() }
        return ResponseEntity.ok(users)
    }

    @Operation(summary = "Get a user by ID")
    @GetMapping("/users/{id}")
    fun getUser(@PathVariable id: UUID): ResponseEntity<AdminUserResponse> {
        val user = userRepository.findById(id)
            .orElseThrow { NotFoundException("User not found") }
        return ResponseEntity.ok(user.toAdminResponse())
    }

    @Operation(summary = "Change a user's role")
    @PutMapping("/users/{id}/role")
    fun changeRole(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody request: ChangeRoleRequest
    ): ResponseEntity<AdminUserResponse> {
        val user = userRepository.findById(id)
            .orElseThrow { NotFoundException("User not found") }
        val oldRole = user.role
        user.role = request.role
        userRepository.save(user)
        auditLogService.record(
            actorId    = auth.userId(),
            action     = AuditAction.USER_ROLE_CHANGED,
            entityType = "User",
            entityId   = id.toString(),
            oldValue   = mapOf("role" to oldRole.name),
            newValue   = mapOf("role" to request.role.name)
        )
        return ResponseEntity.ok(user.toAdminResponse())
    }

    @Operation(summary = "Change a user's status (active, suspended, deleted)")
    @PutMapping("/users/{id}/status")
    fun changeStatus(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody request: ChangeStatusRequest
    ): ResponseEntity<AdminUserResponse> {
        val user = userRepository.findById(id)
            .orElseThrow { NotFoundException("User not found") }
        val oldStatus = user.status
        user.status = request.status
        userRepository.save(user)
        auditLogService.record(
            actorId    = auth.userId(),
            action     = AuditAction.USER_STATUS_CHANGED,
            entityType = "User",
            entityId   = id.toString(),
            oldValue   = mapOf("status" to oldStatus.name),
            newValue   = mapOf("status" to request.status.name)
        )
        return ResponseEntity.ok(user.toAdminResponse())
    }

    @Operation(summary = "Approve a teacher by their user ID")
    @PutMapping("/teachers/{id}/approve")
    fun approveTeacher(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Map<String, String>> {
        val profile = teacherRepository.findByUserId(id)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        profile.approvalStatus = TeacherApprovalStatus.APPROVED
        teacherRepository.save(profile)
        auditLogService.record(
            actorId    = auth.userId(),
            action     = AuditAction.TEACHER_APPROVED,
            entityType = "TeacherProfile",
            entityId   = profile.id!!.toString()
        )
        return ResponseEntity.ok(mapOf("message" to "Teacher approved"))
    }

    private fun User.toAdminResponse() = AdminUserResponse(
        id            = id!!,
        email         = email,
        fullName      = fullName,
        avatarUrl     = avatarUrl,
        role          = role,
        status        = status,
        emailVerified = emailVerified,
        provider      = provider,
        createdAt     = createdAt
    )
}
