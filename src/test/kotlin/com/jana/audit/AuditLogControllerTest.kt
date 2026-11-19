package com.jana.audit

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant
import java.util.UUID

/**
 * Standalone MockMvc tests for [AuditLogController].
 * Security is not enforced in standalone mode — integration / slice tests cover the
 * @PreAuthorize("hasRole('ADMIN')") constraint.
 */
class AuditLogControllerTest {

    private lateinit var mockMvc: MockMvc
    private lateinit var auditLogService: AuditLogService

    private val objectMapper = ObjectMapper()
        .registerKotlinModule()
        .registerModule(JavaTimeModule())

    @BeforeEach
    fun setUp() {
        auditLogService = mockk()
        val controller  = AuditLogController(auditLogService)
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setMessageConverters(MappingJackson2HttpMessageConverter(objectMapper))
            .build()
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildResponse(action: String = AuditAction.LESSON_CREATED) = AuditLogResponse(
        id         = UUID.randomUUID(),
        actorId    = UUID.randomUUID(),
        actorEmail = "user@test.com",
        actorRole  = "TEACHER",
        action     = action,
        entityType = "Lesson",
        entityId   = UUID.randomUUID().toString(),
        oldValue   = null,
        newValue   = null,
        ipAddress  = null,
        createdAt  = Instant.now()
    )

    // ── 1. No filters — returns 200 with empty page ───────────────────────────

    @Test
    fun listAuditLogs_noFilters_returns200WithEmptyPage() {
        every {
            auditLogService.findFiltered(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), any())
        } returns PageImpl(emptyList(), PageRequest.of(0, 20), 0)

        mockMvc.perform(get("/api/v1/admin/audit-logs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content").isArray)
            .andExpect(jsonPath("$.totalElements").value(0))
    }

    // ── 2. With action + entityType filters — delegates to service ────────────

    @Test
    fun listAuditLogs_withFilters_passesAllFiltersToService() {
        val response = buildResponse(AuditAction.LESSON_CREATED)

        every {
            auditLogService.findFiltered(isNull(), eq(AuditAction.LESSON_CREATED), eq("Lesson"), isNull(), isNull(), isNull(), any())
        } returns PageImpl(listOf(response), PageRequest.of(0, 5), 1)

        mockMvc.perform(
            get("/api/v1/admin/audit-logs")
                .param("action",     AuditAction.LESSON_CREATED)
                .param("entityType", "Lesson")
                .param("page",       "0")
                .param("size",       "5")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content.length()").value(1))

        verify(exactly = 1) {
            auditLogService.findFiltered(null, AuditAction.LESSON_CREATED, "Lesson", null, null, null, any())
        }
    }

    // ── 3. Service returns a record — response body has correct action ─────────

    @Test
    fun listAuditLogs_serviceReturnsOneRecord_returnsMappedResponse() {
        val action   = AuditAction.BOOKING_CONFIRMED
        val response = buildResponse(action)

        every {
            auditLogService.findFiltered(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), any())
        } returns PageImpl(listOf(response), PageRequest.of(0, 20), 1)

        mockMvc.perform(get("/api/v1/admin/audit-logs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].action").value(action))
    }
}
