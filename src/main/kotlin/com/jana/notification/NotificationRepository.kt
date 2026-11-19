package com.jana.notification

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface NotificationRepository : JpaRepository<Notification, UUID> {

    fun findAllByUserIdOrderByCreatedAtDesc(userId: UUID, pageable: Pageable): Page<Notification>

    fun countByUserIdAndIsReadFalse(userId: UUID): Long

    /**
     * Deduplication guard for the lesson reminder scheduler.
     * Returns true when a notification of the given type and actionValue was already created
     * for this user within the last 60 minutes, preventing duplicate reminders when the
     * scheduler fires every 5 minutes.
     */
    fun existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
        userId:      UUID,
        type:        String,
        actionValue: String,
        cutoff:      Instant
    ): Boolean

    @Modifying
    @Query("""
        UPDATE Notification n
        SET n.isRead = true
        WHERE n.user.id = :userId
          AND n.isRead = false
    """)
    fun markAllReadForUser(@Param("userId") userId: UUID)
}
