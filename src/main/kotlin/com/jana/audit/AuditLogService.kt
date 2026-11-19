package com.jana.audit

import com.jana.auth.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class AuditLogService(
    private val auditLogRepository: AuditLogRepository,
    private val userRepository: UserRepository
) {

    private val log = LoggerFactory.getLogger(AuditLogService::class.java)

    /**
     * Records an audit event in an isolated transaction so that a failure here
     * never rolls back the caller's main transaction.
     *
     * Design contracts:
     * - [action] must be one of the constants from [AuditAction] — never pass a raw string.
     * - [actorId] is null for system/webhook actions; non-null for user-initiated actions.
     * - Sensitive data (passwords, tokens, secrets) must never appear in [oldValue] or [newValue].
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun record(
        actorId:    UUID?               = null,
        action:     String,
        entityType: String?             = null,
        entityId:   String?             = null,
        oldValue:   Map<String, Any?>?  = null,
        newValue:   Map<String, Any?>?  = null,
        ipAddress:  String?             = null
    ) {
        try {
            var actorEmail: String? = null
            var actorRole:  String? = null

            if (actorId != null) {
                val user = userRepository.findById(actorId).orElse(null)
                if (user == null) {
                    log.warn("AuditLogService.record: actor $actorId not found — recording without email/role")
                } else {
                    actorEmail = user.email
                    actorRole  = user.role.name
                }
            }

            auditLogRepository.save(
                AuditLog(
                    actorId    = actorId,
                    actorEmail = actorEmail,
                    actorRole  = actorRole,
                    action     = action,
                    entityType = entityType,
                    entityId   = entityId,
                    oldValue   = oldValue,
                    newValue   = newValue,
                    ipAddress  = ipAddress
                )
            )
        } catch (e: Exception) {
            log.warn("AuditLogService.record failed for action=$action: ${e.message}")
        }
    }

    @Transactional(readOnly = true)
    fun findFiltered(
        actorId:    UUID?,
        action:     String?,
        entityType: String?,
        entityId:   String?,
        from:       Instant?,
        to:         Instant?,
        pageable:   Pageable
    ): Page<AuditLogResponse> =
        auditLogRepository.findFiltered(actorId, action, entityType, entityId, from, to, pageable)
            .map { it.toResponse() }
}
