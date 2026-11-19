package com.jana.ai

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

// ── Request DTOs ──────────────────────────────────────────────────────────────

data class StartConversationRequest(
    val title: String? = null,
    val lessonId: UUID? = null
)

data class SendMessageRequest(
    @field:NotBlank @field:Size(max = 4000)
    val content: String
)

data class SummarizeLessonRequest(
    val additionalContext: String? = null
)

data class PracticeQuestionsRequest(
    @field:Min(1) @field:Max(10)
    val count: Int = 5,
    val difficulty: String? = null
)

// ── Response DTOs ─────────────────────────────────────────────────────────────

data class AiConversationSummaryResponse(
    val id: UUID,
    val title: String,
    val lessonId: UUID?,
    val lessonTitle: String?,
    val createdAt: Instant?,
    val updatedAt: Instant?,
    val messageCount: Int
)

data class AiMessageResponse(
    val id: UUID?,
    val role: MessageRole,
    val content: String,
    val tokenUsage: Int?,
    val createdAt: Instant?
)

data class AiConversationDetailResponse(
    val id: UUID,
    val title: String,
    val lessonId: UUID?,
    val lessonTitle: String?,
    val messages: List<AiMessageResponse>
)

// ── Mapping extensions ────────────────────────────────────────────────────────

fun AiConversation.toSummary(messageCount: Int) = AiConversationSummaryResponse(
    id           = id!!,
    title        = title,
    lessonId     = lesson?.id,
    lessonTitle  = lesson?.title,
    createdAt    = createdAt,
    updatedAt    = updatedAt,
    messageCount = messageCount
)

fun AiMessage.toResponse() = AiMessageResponse(
    id         = id,
    role       = role,
    content    = content,
    tokenUsage = tokenUsage,
    createdAt  = createdAt
)
