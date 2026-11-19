package com.jana.audit

import java.time.Instant
import java.util.UUID

data class AuditLogResponse(
    val id:          UUID,
    val actorId:     UUID?,
    val actorEmail:  String?,
    val actorRole:   String?,
    val action:      String,
    val entityType:  String?,
    val entityId:    String?,
    val oldValue:    Map<String, Any?>?,
    val newValue:    Map<String, Any?>?,
    val ipAddress:   String?,
    val createdAt:   Instant
)

fun AuditLog.toResponse() = AuditLogResponse(
    id         = id!!,
    actorId    = actorId,
    actorEmail = actorEmail,
    actorRole  = actorRole,
    action     = action,
    entityType = entityType,
    entityId   = entityId,
    oldValue   = oldValue,
    newValue   = newValue,
    ipAddress  = ipAddress,
    createdAt  = createdAt!!
)
