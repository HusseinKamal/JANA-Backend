package com.jana.notification

import com.jana.auth.UserRepository
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.user.DeviceTokenRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class NotificationService(
    private val notificationRepository: NotificationRepository,
    private val userRepository: UserRepository,
    private val deviceTokenRepository: DeviceTokenRepository,
    private val fcmService: FcmService
) {

    fun getAll(userId: UUID, pageable: Pageable): Page<NotificationResponse> =
        notificationRepository.findAllByUserIdOrderByCreatedAtDesc(userId, pageable)
            .map { it.toResponse() }

    fun unreadCount(userId: UUID): UnreadCountResponse =
        UnreadCountResponse(notificationRepository.countByUserIdAndIsReadFalse(userId))

    @Transactional
    fun markRead(id: UUID, userId: UUID) {
        val notification = notificationRepository.findById(id)
            .orElseThrow { NotFoundException("Notification not found") }
        if (notification.user.id != userId)
            throw ForbiddenException("You do not have permission to modify this notification")
        notification.isRead = true
        notificationRepository.save(notification)
    }

    @Transactional
    fun markAllRead(userId: UUID) = notificationRepository.markAllReadForUser(userId)

    @Transactional
    fun delete(id: UUID, userId: UUID) {
        val notification = notificationRepository.findById(id)
            .orElseThrow { NotFoundException("Notification not found") }
        if (notification.user.id != userId)
            throw ForbiddenException("You do not have permission to delete this notification")
        notificationRepository.delete(notification)
    }

    /**
     * Persists one in-app notification row and best-effort fans out to FCM tokens.
     *
     * REQUIRES_NEW: each call runs in its own independent transaction so that:
     * - A notification failure never rolls back a business transaction (booking, payment, etc.)
     * - Scheduler per-user failures are isolated from each other.
     *
     * Returns silently if the user no longer exists (e.g. deleted account).
     * FCM failures are caught internally by FcmService and logged at WARN.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun createInternal(
        userId: UUID,
        type: String,
        title: String,
        body: String? = null,
        actionType: String? = null,
        actionValue: String? = null,
        imageUrl: String? = null,
        meta: Map<String, Any> = emptyMap()
    ) {
        val user = userRepository.findById(userId).orElse(null) ?: return

        notificationRepository.save(
            Notification(
                user        = user,
                type        = type,
                title       = title,
                body        = body,
                imageUrl    = imageUrl,
                actionType  = actionType,
                actionValue = actionValue,
                sentAt      = Instant.now(),
                meta        = meta
            )
        )

        val tokens = deviceTokenRepository.findAllByUserIdAndIsActiveTrue(userId)
            .map { it.token }

        if (tokens.isNotEmpty()) {
            val data = buildMap<String, String> {
                put("type", type)
                actionType?.let  { put("actionType", it) }
                actionValue?.let { put("actionValue", it) }
            }
            fcmService.sendToTokens(tokens, title, body, data)
        }
    }
}
