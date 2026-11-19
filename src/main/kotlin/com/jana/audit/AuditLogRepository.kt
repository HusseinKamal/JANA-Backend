package com.jana.audit

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface AuditLogRepository : JpaRepository<AuditLog, UUID> {

    @Query(
        """
        SELECT a FROM AuditLog a
        WHERE (:actorId IS NULL OR a.actorId = :actorId)
          AND (:action IS NULL OR a.action = :action)
          AND (:entityType IS NULL OR a.entityType = :entityType)
          AND (:entityId IS NULL OR a.entityId = :entityId)
          AND (:from IS NULL OR a.createdAt >= :from)
          AND (:to IS NULL OR a.createdAt <= :to)
        ORDER BY a.createdAt DESC
        """
    )
    fun findFiltered(
        @Param("actorId")    actorId:    UUID?,
        @Param("action")     action:     String?,
        @Param("entityType") entityType: String?,
        @Param("entityId")   entityId:   String?,
        @Param("from")       from:       Instant?,
        @Param("to")         to:         Instant?,
        pageable: Pageable
    ): Page<AuditLog>
}
