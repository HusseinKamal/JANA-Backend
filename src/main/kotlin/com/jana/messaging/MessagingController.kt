package com.jana.messaging

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.messaging.handler.annotation.DestinationVariable
import org.springframework.messaging.handler.annotation.MessageMapping
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/conversations")
@Tag(name = "Messaging")
class MessagingController(
    private val messagingService: MessagingService
) {

    @Operation(summary = "Get or create a conversation with another user")
    @PostMapping
    fun getOrCreateConversation(
        auth: Authentication,
        @RequestBody request: StartConversationRequest
    ): ResponseEntity<ConversationDto> =
        ResponseEntity.status(HttpStatus.OK)
            .body(messagingService.getOrCreateConversation(auth.userId(), request.otherUserId))

    @Operation(summary = "List all conversations for the authenticated user")
    @GetMapping
    fun listConversations(auth: Authentication): ResponseEntity<List<ConversationDto>> =
        ResponseEntity.ok(messagingService.listConversations(auth.userId()))

    @Operation(summary = "Get paginated message history for a conversation")
    @GetMapping("/{id}/messages")
    fun getMessages(
        auth: Authentication,
        @PathVariable id: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "50") size: Int
    ): ResponseEntity<Page<MessageDto>> =
        ResponseEntity.ok(
            messagingService.getMessages(
                auth.userId(), id,
                PageRequest.of(page, size, Sort.by("createdAt").descending())
            )
        )

    @Operation(summary = "Send a message via REST (fallback if WebSocket unavailable)")
    @PostMapping("/{id}/messages")
    fun sendMessage(
        auth: Authentication,
        @PathVariable id: UUID,
        @RequestBody request: SendMessageRequest
    ): ResponseEntity<MessageDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(messagingService.sendMessage(auth.userId(), id, request.content))

    @Operation(summary = "Mark all messages in a conversation as read")
    @PutMapping("/{id}/read")
    fun markRead(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        messagingService.markRead(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    // ── WebSocket message handler ─────────────────────────────────────────────

    /**
     * WebSocket endpoint: /app/chat/{conversationId}
     * Authenticated sender sends a message; it is saved and broadcast to
     * /topic/conversations/{conversationId}
     */
    @MessageMapping("/chat/{conversationId}")
    fun handleWebSocketMessage(
        @DestinationVariable conversationId: UUID,
        @Payload request: SendMessageRequest,
        auth: Authentication
    ) {
        messagingService.sendMessage(auth.userId(), conversationId, request.content)
    }
}
