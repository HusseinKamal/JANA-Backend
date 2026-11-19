package com.jana.notification

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
class NotificationController(private val notificationService: NotificationService) {

    @Operation(summary = "List notifications for the authenticated user (newest first)")
    @GetMapping
    fun getAll(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<NotificationResponse>> =
        ResponseEntity.ok(notificationService.getAll(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Get unread notification count")
    @GetMapping("/unread-count")
    fun unreadCount(auth: Authentication): ResponseEntity<UnreadCountResponse> =
        ResponseEntity.ok(notificationService.unreadCount(auth.userId()))

    @Operation(summary = "Mark a single notification as read")
    @PutMapping("/{id}/read")
    fun markRead(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<Void> {
        notificationService.markRead(id, auth.userId())
        return ResponseEntity.ok<Void>(null)
    }

    @Operation(summary = "Mark all notifications as read")
    @PutMapping("/read-all")
    fun markAllRead(auth: Authentication): ResponseEntity<Void> {
        notificationService.markAllRead(auth.userId())
        return ResponseEntity.ok<Void>(null)
    }

    @Operation(summary = "Delete a notification by ID")
    @DeleteMapping("/{id}")
    fun delete(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<Void> {
        notificationService.delete(id, auth.userId())
        return ResponseEntity.noContent().build()
    }
}
