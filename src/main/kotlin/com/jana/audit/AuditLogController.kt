package com.jana.audit

import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AuditLogController(
    private val auditLogService: AuditLogService
) {

    @GetMapping
    fun listAuditLogs(
        @RequestParam(required = false) actorId:    UUID?   = null,
        @RequestParam(required = false) action:     String? = null,
        @RequestParam(required = false) entityType: String? = null,
        @RequestParam(required = false) entityId:   String? = null,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant? = null,
        @RequestParam(required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to:   Instant? = null,
        @RequestParam(defaultValue = "0")  page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<AuditLogResponse>> =
        ResponseEntity.ok(
            auditLogService.findFiltered(
                actorId, action, entityType, entityId, from, to,
                PageRequest.of(page, size)
            )
        )
}
