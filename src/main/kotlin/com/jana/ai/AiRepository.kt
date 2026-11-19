package com.jana.ai

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.Optional
import java.util.UUID

interface AiConversationRepository : JpaRepository<AiConversation, UUID> {
    fun findAllByStudentIdOrderByUpdatedAtDesc(studentId: UUID): List<AiConversation>
    fun findByIdAndStudentId(id: UUID, studentId: UUID): Optional<AiConversation>
}

interface AiMessageRepository : JpaRepository<AiMessage, UUID> {
    fun findAllByConversationIdOrderByCreatedAtAsc(conversationId: UUID): List<AiMessage>

    /**
     * Counts USER-role messages sent by a student today (UTC).
     * Joins through the conversation's student association.
     * Uses string literal 'USER' for the enum comparison — valid for
     * @Enumerated(STRING) fields (consistent with SubscriptionRepository pattern).
     */
    @Query("""
        SELECT COUNT(m) FROM AiMessage m
        WHERE m.conversation.student.id = :studentId
          AND m.role = 'USER'
          AND m.createdAt >= :startOfDay
          AND m.createdAt < :endOfDay
    """)
    fun countTodayUserMessages(
        @Param("studentId") studentId: UUID,
        @Param("startOfDay") startOfDay: Instant,
        @Param("endOfDay") endOfDay: Instant
    ): Long
}
