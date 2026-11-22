package com.jana.messaging

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.util.UUID

interface MessagingService {
    /** Get or create a conversation between the caller and another user. */
    fun getOrCreateConversation(callerUserId: UUID, otherUserId: UUID): ConversationDto

    /** List all conversations for the authenticated user (teacher or student), most recent first. */
    fun listConversations(callerUserId: UUID): List<ConversationDto>

    /** Paginated message history for a conversation. Caller must be a participant. */
    fun getMessages(callerUserId: UUID, conversationId: UUID, pageable: Pageable): Page<MessageDto>

    /** Send a message in a conversation (REST fallback). Caller must be a participant. */
    fun sendMessage(callerUserId: UUID, conversationId: UUID, content: String): MessageDto

    /** Mark all messages in a conversation as read for the calling user. */
    fun markRead(callerUserId: UUID, conversationId: UUID)
}
