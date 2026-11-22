package com.jana.messaging

import java.time.Instant
import java.util.UUID

data class StartConversationRequest(
    val otherUserId: UUID
)

data class SendMessageRequest(
    val content: String
)

data class ConversationDto(
    val id: UUID,
    val teacherId: UUID,
    val teacherName: String?,
    val studentId: UUID,
    val studentName: String?,
    val lastMessageAt: Instant?,
    val unreadCount: Long,
    val createdAt: Instant?
)

data class MessageDto(
    val id: UUID,
    val conversationId: UUID,
    val senderId: UUID,
    val senderName: String?,
    val content: String,
    val isRead: Boolean,
    val createdAt: Instant?
)

// ── Extension helpers ─────────────────────────────────────────────────────────

fun Message.toDto() = MessageDto(
    id             = id!!,
    conversationId = conversation.id!!,
    senderId       = sender.id!!,
    senderName     = sender.fullName,
    content        = content,
    isRead         = isRead,
    createdAt      = createdAt
)
