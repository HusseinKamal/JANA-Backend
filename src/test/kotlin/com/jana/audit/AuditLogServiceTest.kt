package com.jana.audit

import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.auth.UserStatus
import com.jana.auth.AuthProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.time.Instant
import java.util.Optional
import java.util.UUID

class AuditLogServiceTest {

    private lateinit var auditLogRepository: AuditLogRepository
    private lateinit var userRepository: UserRepository
    private lateinit var auditLogService: AuditLogService

    private val actorId   = UUID.randomUUID()
    private val targetId  = UUID.randomUUID()
    private val paymentId = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        auditLogRepository = mockk()
        userRepository     = mockk()
        auditLogService    = AuditLogService(auditLogRepository, userRepository)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildUser(email: String = "admin@test.com", role: UserRole = UserRole.ADMIN): User =
        User(
            email        = email,
            passwordHash = null,
            fullName     = "Test User",
            role         = role,
            status       = UserStatus.ACTIVE,
            provider     = AuthProvider.LOCAL
        ).apply { id = actorId }

    private fun buildAuditLog(action: String = AuditAction.LESSON_CREATED): AuditLog =
        AuditLog(action = action).apply {
            id        = UUID.randomUUID()
            createdAt = Instant.now()
        }

    // ── 1. record with valid actor saves audit log with email and role ─────────

    @Test
    fun record_withValidActor_savesAuditLogWithEmailAndRole() {
        val user     = buildUser(email = "admin@test.com", role = UserRole.ADMIN)
        val saveSlot = slot<AuditLog>()

        every { userRepository.findById(actorId) }          returns Optional.of(user)
        every { auditLogRepository.save(capture(saveSlot)) } answers { firstArg() }

        auditLogService.record(
            actorId    = actorId,
            action     = AuditAction.USER_ROLE_CHANGED,
            entityType = "User",
            entityId   = targetId.toString()
        )

        verify(exactly = 1) { auditLogRepository.save(any()) }
        assertEquals("admin@test.com", saveSlot.captured.actorEmail)
        assertEquals("ADMIN",          saveSlot.captured.actorRole)
        assertEquals(actorId,          saveSlot.captured.actorId)
        assertEquals(AuditAction.USER_ROLE_CHANGED, saveSlot.captured.action)
    }

    // ── 2. record with null actor saves with null email and role ──────────────

    @Test
    fun record_withNullActor_savesWithNullEmailAndRole() {
        val saveSlot = slot<AuditLog>()

        every { auditLogRepository.save(capture(saveSlot)) } answers { firstArg() }

        auditLogService.record(
            actorId    = null,
            action     = AuditAction.PAYMENT_PAID,
            entityType = "Payment",
            entityId   = paymentId.toString()
        )

        verify(exactly = 0) { userRepository.findById(any()) }
        verify(exactly = 1) { auditLogRepository.save(any()) }
        assertNull(saveSlot.captured.actorId)
        assertNull(saveSlot.captured.actorEmail)
        assertNull(saveSlot.captured.actorRole)
    }

    // ── 3. record when actor not found saves with null email ──────────────────

    @Test
    fun record_actorNotFound_savesWithNullEmailAndRole() {
        val unknownId = UUID.randomUUID()
        val saveSlot  = slot<AuditLog>()

        every { userRepository.findById(unknownId) }         returns Optional.empty()
        every { auditLogRepository.save(capture(saveSlot)) } answers { firstArg() }

        auditLogService.record(
            actorId    = unknownId,
            action     = AuditAction.LESSON_CREATED,
            entityType = "Lesson",
            entityId   = UUID.randomUUID().toString()
        )

        // No exception propagated; save was still called
        verify(exactly = 1) { auditLogRepository.save(any()) }
        assertNull(saveSlot.captured.actorEmail)
        assertNull(saveSlot.captured.actorRole)
    }

    // ── 4. record when repository throws does not propagate exception ─────────

    @Test
    fun record_repositoryThrows_doesNotPropagate() {
        val user = buildUser()

        every { userRepository.findById(actorId) }   returns Optional.of(user)
        every { auditLogRepository.save(any()) }      throws RuntimeException("DB error")

        // Must not throw
        auditLogService.record(
            actorId    = actorId,
            action     = AuditAction.LESSON_STARTED,
            entityType = "Lesson",
            entityId   = UUID.randomUUID().toString()
        )
        // If we reach here without exception the test passes
    }

    // ── 5. findFiltered delegates to repository and maps results ──────────────

    @Test
    fun findFiltered_delegatesToRepositoryAndMapsToResponse() {
        val auditLog = buildAuditLog(AuditAction.BOOKING_CONFIRMED)
        val pageable = PageRequest.of(0, 10)

        every {
            auditLogRepository.findFiltered(null, null, null, null, null, null, pageable)
        } returns PageImpl(listOf(auditLog), pageable, 1)

        val result = auditLogService.findFiltered(
            actorId    = null,
            action     = null,
            entityType = null,
            entityId   = null,
            from       = null,
            to         = null,
            pageable   = pageable
        )

        assertEquals(1, result.totalElements)
        assertEquals(AuditAction.BOOKING_CONFIRMED, result.content[0].action)
    }
}
