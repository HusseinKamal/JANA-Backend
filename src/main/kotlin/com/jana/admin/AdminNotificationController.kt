package com.jana.admin

import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.auth.UserStatus
import com.jana.common.BadRequestException
import com.jana.notification.NotificationService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.*

data class BroadcastNotificationRequest(
    @field:NotBlank val title: String,
    val body: String? = null,
    val type: String = "ADMIN_BROADCAST",
    val targetRole: String? = null
)

@RestController
@RequestMapping("/api/v1/admin/notifications")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminNotificationController(
    private val userRepository: UserRepository,
    private val notificationService: NotificationService
) {
    private val log = LoggerFactory.getLogger(AdminNotificationController::class.java)

    @Operation(summary = "Broadcast a notification to all ACTIVE users (optionally filtered by role)")
    @PostMapping("/broadcast")
    fun broadcast(
        @Valid @RequestBody request: BroadcastNotificationRequest
    ): ResponseEntity<Map<String, String>> {
        val users = if (request.targetRole != null) {
            val role = try {
                UserRole.valueOf(request.targetRole.uppercase())
            } catch (ex: IllegalArgumentException) {
                throw BadRequestException("Invalid role: ${request.targetRole}. Valid values: ${UserRole.entries.joinToString()}")
            }
            userRepository.findAllByRoleAndStatus(role, UserStatus.ACTIVE)
        } else {
            userRepository.findAllByStatus(UserStatus.ACTIVE)
        }

        var successCount = 0
        var failureCount = 0
        for (user in users) {
            try {
                notificationService.createInternal(
                    userId = user.id!!,
                    type   = request.type,
                    title  = request.title,
                    body   = request.body
                )
                successCount++
            } catch (ex: Exception) {
                failureCount++
                log.warn("Broadcast notification failed for user ${user.id}: ${ex.message}")
            }
        }

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
            mapOf(
                "message"  to "Broadcast sent",
                "total"    to users.size.toString(),
                "success"  to successCount.toString(),
                "failures" to failureCount.toString()
            )
        )
    }
}
