package com.jana.subscription

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Optional
import java.util.UUID

class SubscriptionServiceTest {

    private lateinit var subscriptionPlanRepository: SubscriptionPlanRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var userRepository: UserRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var auditLogService: AuditLogService
    private lateinit var subscriptionService: SubscriptionService

    @BeforeEach
    fun setUp() {
        subscriptionPlanRepository    = mockk()
        studentSubscriptionRepository = mockk()
        userRepository                = mockk()
        teacherRepository             = mockk()
        auditLogService               = mockk(relaxed = true)
        subscriptionService = SubscriptionService(
            subscriptionPlanRepository    = subscriptionPlanRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            userRepository                = userRepository,
            teacherRepository             = teacherRepository,
            auditLogService               = auditLogService
        )
    }

    // ─── Test 1: getAllActivePlans returns only active plans ───────────────────

    @Test
    fun getAllActivePlans_returnsOnlyActivePlans() {
        val plan = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10,
            status        = PlanStatus.ACTIVE
        ).apply { id = UUID.randomUUID() }

        every { subscriptionPlanRepository.findAllByStatus(PlanStatus.ACTIVE) } returns listOf(plan)

        val result = subscriptionService.getAllActivePlans()

        assertEquals(1, result.size)
        assertEquals(PlanStatus.ACTIVE, result[0].status)
    }

    // ─── Test 2: createPlan success ───────────────────────────────────────────

    @Test
    fun createPlan_success() {
        val req = CreatePlanRequest(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10
        )
        val saved = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10
        ).apply { id = UUID.randomUUID() }

        every { subscriptionPlanRepository.existsByNameIgnoreCase("Basic") } returns false
        every { subscriptionPlanRepository.save(any()) } returns saved

        val result = subscriptionService.createPlan(req)

        assertEquals("Basic", result.name)
        assertEquals(PlanStatus.ACTIVE, result.status)
    }

    // ─── Test 3: createPlan duplicate name throws ConflictException ───────────

    @Test
    fun createPlan_duplicateName_throwsConflict() {
        val req = CreatePlanRequest(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10
        )

        every { subscriptionPlanRepository.existsByNameIgnoreCase("Basic") } returns true

        assertThrows<ConflictException> { subscriptionService.createPlan(req) }
    }

    // ─── Test 4: activateSubscription sets correct endAt ─────────────────────

    @Test
    fun activateSubscription_setsCorrectEndAt() {
        val studentId = UUID.randomUUID()
        val planId    = UUID.randomUUID()
        val student   = mockk<User>().also { every { it.id } returns studentId }
        val plan = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10
        ).apply { id = planId }

        val subSlot = slot<StudentSubscription>()

        every { userRepository.findById(studentId) } returns Optional.of(student)
        every { subscriptionPlanRepository.findById(planId) } returns Optional.of(plan)
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) } returns emptyList()
        every { studentSubscriptionRepository.save(capture(subSlot)) } answers { firstArg() }

        val before = Instant.now()
        subscriptionService.activateSubscription(studentId, planId)
        val after = Instant.now()

        val savedSub = subSlot.captured
        val daysBetween = ChronoUnit.DAYS.between(before, savedSub.endAt)
        assertEquals(30L, daysBetween)
        assertEquals(SubscriptionStatus.ACTIVE, savedSub.status)
        assertEquals(10, savedSub.remainingCredits)
    }

    // ─── Test 5: deactivatePlan sets status to INACTIVE ──────────────────────

    @Test
    fun deactivatePlan_setsInactive() {
        val planId = UUID.randomUUID()
        val plan = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10,
            status        = PlanStatus.ACTIVE
        ).apply { id = planId }

        val savedSlot = slot<SubscriptionPlan>()

        every { subscriptionPlanRepository.findById(planId) } returns Optional.of(plan)
        every { subscriptionPlanRepository.save(capture(savedSlot)) } answers { firstArg() }

        subscriptionService.deactivatePlan(planId)

        verify(exactly = 1) { subscriptionPlanRepository.save(any()) }
        assertEquals(PlanStatus.INACTIVE, savedSlot.captured.status)
    }
}
