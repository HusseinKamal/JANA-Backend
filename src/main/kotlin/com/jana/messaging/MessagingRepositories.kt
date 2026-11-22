package com.jana.messaging

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.Optional
import java.util.UUID

interface ConversationRepository : JpaRepository<Conversation, UUID> {
    fun findByTeacherIdAndStudentId(teacherId: UUID, studentId: UUID): Optional<Conversation>

    @Query("""
        SELECT c FROM Conversation c
        WHERE c.teacher.id = :teacherProfileId OR c.student.id = :studentProfileId
        ORDER BY c.lastMessageAt DESC NULLS LAST
    """)
    fun findByParticipant(
        @Param("teacherProfileId") teacherProfileId: UUID?,
        @Param("studentProfileId") studentProfileId: UUID?
    ): List<Conversation>
}

interface MessageRepository : JpaRepository<Message, UUID> {
    fun findAllByConversationIdOrderByCreatedAtDesc(conversationId: UUID, pageable: Pageable): Page<Message>
    fun countByConversationIdAndIsReadFalseAndSenderIdNot(conversationId: UUID, senderId: UUID): Long

    @Modifying
    @Query("UPDATE Message m SET m.isRead = true WHERE m.conversation.id = :conversationId AND m.sender.id <> :readerId")
    fun markAllReadInConversation(@Param("conversationId") conversationId: UUID, @Param("readerId") readerId: UUID)
}
