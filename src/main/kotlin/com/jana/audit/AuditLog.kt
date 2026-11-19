package com.jana.audit

import com.jana.common.JsonbMapType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.Type
import java.time.Instant
import java.util.UUID

/**
 * Immutable audit event record. Does NOT extend BaseEntity — no updatedAt,
 * and no delete endpoint is exposed. Once written, the row is permanent.
 */
@Entity
@Table(name = "audit_logs")
class AuditLog(

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(name = "actor_id")
    var actorId: UUID? = null,

    @Column(name = "actor_email")
    var actorEmail: String? = null,

    @Column(name = "actor_role")
    var actorRole: String? = null,

    @Column(name = "action", nullable = false)
    var action: String,

    @Column(name = "entity_type")
    var entityType: String? = null,

    @Column(name = "entity_id")
    var entityId: String? = null,

    @Type(JsonbMapType::class)
    @Column(name = "old_value", columnDefinition = "jsonb")
    var oldValue: Map<String, Any?>? = null,

    @Type(JsonbMapType::class)
    @Column(name = "new_value", columnDefinition = "jsonb")
    var newValue: Map<String, Any?>? = null,

    @Column(name = "ip_address")
    var ipAddress: String? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)
