package com.jana.notification

import java.time.Instant
import java.util.UUID

data class NotificationResponse(
    val id: UUID,
    val type: String,
    val title: String,
    val body: String?,
    val imageUrl: String?,
    val actionType: String?,
    val actionValue: String?,
    val isRead: Boolean,
    val sentAt: Instant?,
    val createdAt: Instant?
)

data class UnreadCountResponse(val count: Long)

fun Notification.toResponse() = NotificationResponse(
    id          = id!!,
    type        = type,
    title       = title,
    body        = body,
    imageUrl    = imageUrl,
    actionType  = actionType,
    actionValue = actionValue,
    isRead      = isRead,
    sentAt      = sentAt,
    createdAt   = createdAt
)
