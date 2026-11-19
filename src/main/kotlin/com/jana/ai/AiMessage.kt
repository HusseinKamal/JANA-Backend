package com.jana.ai

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import java.time.Instant
import java.util.UUID

enum class MessageRole { USER, ASSISTANT, SYSTEM }

@Entity
@Table(name = "ai_messages")
class AiMessage(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conversation_id", nullable = false)
    var conversation: AiConversation,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var role: MessageRole,

    @Column(columnDefinition = "TEXT", nullable = false)
    var content: String,

    @Column(name = "token_usage")
    var tokenUsage: Int? = null

) {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
}
