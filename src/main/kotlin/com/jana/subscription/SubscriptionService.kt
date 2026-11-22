package com.jana.subscription

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.teacher.TeacherRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class SubscriptionService(
    private val subscriptionPlanRepository: SubscriptionPlanRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val userRepository: UserRepository,
    private val teacherRepository: TeacherRepository,
    private val auditLogService: AuditLogService
) {

    private val log = LoggerFactory.getLogger(SubscriptionService::class.java)

    fun getAllActivePlans(teacherId: UUID? = null): List<PlanResponse> =
        if (teacherId != null) {
            subscriptionPlanRepository.findAllByTeacherIdAndStatus(teacherId, PlanStatus.ACTIVE)
                .sortedBy { it.price }
                .map { it.toResponse() }
        } else {
            subscriptionPlanRepository.findAllByStatus(PlanStatus.ACTIVE)
                .sortedBy { it.price }
                .map { it.toResponse() }
        }

    fun getAllPlans(): List<PlanResponse> =
        subscriptionPlanRepository.findAllByOrderByPriceAsc().map { it.toResponse() }

    fun getPlanById(id: UUID): PlanResponse =
        subscriptionPlanRepository.findById(id)
            .orElseThrow { NotFoundException("Subscription plan not found") }
            .toResponse()

    @Transactional
    fun createPlan(req: CreatePlanRequest): PlanResponse {
        if (subscriptionPlanRepository.existsByNameIgnoreCase(req.name))
            throw ConflictException("A plan with this name already exists")

        val teacher = req.teacherId?.let {
            teacherRepository.findById(it).orElseThrow { NotFoundException("Teacher not found") }
        }

        val plan = subscriptionPlanRepository.save(
            SubscriptionPlan(
                name          = req.name.trim(),
                description   = req.description,
                price         = req.price,
                currency      = req.currency,
                durationDays  = req.durationDays,
                lessonCredits = req.lessonCredits,
                teacher       = teacher
            )
        )
        return plan.toResponse()
    }

    @Transactional
    fun updatePlan(id: UUID, req: UpdatePlanRequest): PlanResponse {
        val plan = subscriptionPlanRepository.findById(id)
            .orElseThrow { NotFoundException("Subscription plan not found") }

        if (req.name != null && !req.name.equals(plan.name, ignoreCase = true)
            && subscriptionPlanRepository.existsByNameIgnoreCase(req.name)) {
            throw ConflictException("A plan with this name already exists")
        }

        req.name?.let          { plan.name         = it.trim() }
        req.description?.let   { plan.description  = it }
        req.price?.let         { plan.price        = it }
        req.currency?.let      { plan.currency     = it }
        req.durationDays?.let  { plan.durationDays = it }
        req.lessonCredits?.let { plan.lessonCredits = it }
        req.status?.let        { plan.status       = it }

        return subscriptionPlanRepository.save(plan).toResponse()
    }

    @Transactional
    fun deactivatePlan(id: UUID) {
        val plan = subscriptionPlanRepository.findById(id)
            .orElseThrow { NotFoundException("Subscription plan not found") }
        plan.status = PlanStatus.INACTIVE
        subscriptionPlanRepository.save(plan)
    }

    @Transactional(readOnly = true)
    fun getMySubscription(studentId: UUID): SubscriptionResponse? =
        studentSubscriptionRepository.findActiveByStudentId(studentId, Instant.now())
            .firstOrNull()
            ?.toResponse()

    @Transactional(readOnly = true)
    fun getMySubscriptionHistory(studentId: UUID): List<SubscriptionResponse> =
        studentSubscriptionRepository.findAllByStudentIdOrderByCreatedAtDesc(studentId)
            .map { it.toResponse() }

    /**
     * Called by PaymentService after successful payment confirmation.
     * Creates a new ACTIVE subscription for the student.
     * Business rule: endAt = now + plan.durationDays days.
     */
    @Transactional
    fun activateSubscription(studentId: UUID, planId: UUID): StudentSubscription {
        val student = userRepository.findById(studentId)
            .orElseThrow { NotFoundException("User not found") }
        val plan = subscriptionPlanRepository.findById(planId)
            .orElseThrow { NotFoundException("Subscription plan not found") }

        // Guard against double-activation if the webhook idempotency layer is bypassed
        val existing = studentSubscriptionRepository
            .findActiveByStudentId(studentId, Instant.now())
            .firstOrNull { it.plan.id == planId }
        if (existing != null) {
            log.warn("activateSubscription: student $studentId already has active sub for plan $planId — skipping")
            return existing
        }

        val now = Instant.now()
        val sub = StudentSubscription(
            student          = student,
            plan             = plan,
            startAt          = now,
            endAt            = now.plus(plan.durationDays.toLong(), ChronoUnit.DAYS),
            status           = SubscriptionStatus.ACTIVE,
            remainingCredits = plan.lessonCredits
        )
        return studentSubscriptionRepository.save(sub).also { saved ->
            auditLogService.record(
                actorId    = studentId,
                action     = AuditAction.SUBSCRIPTION_ACTIVATED,
                entityType = "StudentSubscription",
                entityId   = saved.id?.toString(),
                newValue   = mapOf(
                    "planId"   to planId.toString(),
                    "planName" to plan.name,
                    "credits"  to plan.lessonCredits
                )
            )
        }
    }
}
