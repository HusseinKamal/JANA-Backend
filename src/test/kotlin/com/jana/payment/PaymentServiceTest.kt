package com.jana.payment

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.config.PaymentProperties
import com.jana.subscription.PlanStatus
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionPlan
import com.jana.subscription.SubscriptionPlanRepository
import com.jana.subscription.SubscriptionService
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.context.ApplicationEventPublisher
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class PaymentServiceTest {

    private lateinit var paymentProvider: PaymentProvider
    private lateinit var paymentRepository: PaymentRepository
    private lateinit var webhookEventRepository: WebhookEventRepository
    private lateinit var webhookEventRecorder: WebhookEventRecorder
    private lateinit var subscriptionPlanRepository: SubscriptionPlanRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var subscriptionService: SubscriptionService
    private lateinit var userRepository: UserRepository
    private lateinit var paymentProperties: PaymentProperties
    private lateinit var eventPublisher: ApplicationEventPublisher
    private lateinit var auditLogService: AuditLogService

    private lateinit var paymentService: PaymentService

    private val userId  = UUID.randomUUID()
    private val planId  = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        paymentProvider               = mockk()
        paymentRepository             = mockk()
        webhookEventRepository        = mockk()
        webhookEventRecorder          = mockk()
        subscriptionPlanRepository    = mockk()
        studentSubscriptionRepository = mockk()
        subscriptionService           = mockk()
        userRepository                = mockk()
        paymentProperties             = PaymentProperties(
            successUrl = "http://localhost:8080/api/v1/payments/mock-callback",
            failureUrl = "http://localhost:8080/api/v1/payments/failed"
        )
        eventPublisher                = mockk()
        auditLogService               = mockk(relaxed = true)
        every { eventPublisher.publishEvent(any<Any>()) } just runs

        paymentService = PaymentService(
            paymentProvider               = paymentProvider,
            paymentRepository             = paymentRepository,
            webhookEventRepository        = webhookEventRepository,
            webhookEventRecorder          = webhookEventRecorder,
            subscriptionPlanRepository    = subscriptionPlanRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            subscriptionService           = subscriptionService,
            userRepository                = userRepository,
            paymentProperties             = paymentProperties,
            eventPublisher                = eventPublisher,
            auditLogService               = auditLogService
        )
    }

    // ─── Test 1: initiate subscription payment success ────────────────────────

    @Test
    fun initiateSubscriptionPayment_success_returnCheckoutUrl() {
        val user = mockk<User>().also {
            every { it.id }    returns userId
            every { it.email } returns "student@test.com"
        }
        val plan = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10,
            status        = PlanStatus.ACTIVE
        ).apply { id = planId }

        val paymentId = UUID.randomUUID()
        val savedPayment = mockk<Payment>().also {
            every { it.id }                    returns paymentId
            every { it.status }                returns PaymentStatus.PENDING
            every { it.status = any() }        returns Unit
            every { it.providerTransactionId = any() } returns Unit
        }

        every { userRepository.findById(userId) }              returns Optional.of(user)
        every { subscriptionPlanRepository.findById(planId) }  returns Optional.of(plan)
        every { studentSubscriptionRepository.findActiveByStudentId(userId, any()) } returns emptyList()
        every { paymentRepository.save(any()) }                returns savedPayment
        every { paymentProvider.providerName }                 returns "MOCK"
        every { paymentProvider.initiatePayment(any()) }       returns PaymentInitiationResult(
            checkoutUrl           = "http://checkout",
            providerTransactionId = "TXN-123"
        )

        val result = paymentService.initiateSubscriptionPayment(userId, planId)

        assertEquals("http://checkout", result.checkoutUrl)
        assertEquals("MOCK", result.provider)
    }

    // ─── Test 2: initiate with inactive plan throws BadRequest ────────────────

    @Test
    fun initiateSubscriptionPayment_inactivePlan_throwsBadRequest() {
        val user = mockk<User>().also {
            every { it.id }    returns userId
            every { it.email } returns "student@test.com"
        }
        val plan = SubscriptionPlan(
            name          = "Basic",
            price         = BigDecimal("100"),
            durationDays  = 30,
            lessonCredits = 10,
            status        = PlanStatus.INACTIVE
        ).apply { id = planId }

        every { userRepository.findById(userId) }             returns Optional.of(user)
        every { subscriptionPlanRepository.findById(planId) } returns Optional.of(plan)

        assertThrows<BadRequestException> {
            paymentService.initiateSubscriptionPayment(userId, planId)
        }
    }

    // ─── Test 3: handleWebhook payment.success activates subscription ─────────

    @Test
    fun handleWebhook_paymentSuccess_activatesSubscription() {
        val txnId   = "TXN-SUCCESS"
        val eventId = "EVT-001"
        val parsed  = WebhookParseResult(
            eventId               = eventId,
            eventType             = "payment.success",
            providerTransactionId = txnId,
            amountCents           = 10000L,
            currency              = "EGP",
            metadata              = mapOf("planId" to planId.toString())
        )

        val payment = mockk<Payment>(relaxed = true).also {
            every { it.id }       returns UUID.randomUUID()
            every { it.status }   returns PaymentStatus.PENDING
            every { it.metadata } returns mapOf("planId" to planId.toString())
            every { it.user }     returns mockk<User>().also { u -> every { u.id } returns userId }
        }

        every { paymentProvider.verifyAndParseWebhook(any(), any()) }         returns parsed
        every { webhookEventRepository.existsByProviderAndEventIdAndProcessed("MOCK", eventId, true) } returns false
        every { webhookEventRecorder.record("MOCK", eventId, "payment.success") } returns
            WebhookEvent(provider = "MOCK", eventId = eventId, eventType = "payment.success")
        every { webhookEventRepository.save(any()) }                           answers { firstArg() }
        every { paymentRepository.findByProviderTransactionId(txnId) }        returns Optional.of(payment)
        every { paymentRepository.save(any()) }                               answers { firstArg() }
        every { subscriptionService.activateSubscription(any(), any()) }      returns mockk<StudentSubscription>()

        paymentService.handleWebhook("MOCK", "{}", emptyMap())

        verify { payment.status = PaymentStatus.PAID }
        verify(exactly = 1) { webhookEventRecorder.record("MOCK", eventId, "payment.success") }
        // webhookEventRepository.save called once: to mark the event processed
        verify(exactly = 1) { webhookEventRepository.save(any()) }
    }

    // ─── Test 4: handleWebhook duplicate eventId is idempotent ───────────────

    @Test
    fun handleWebhook_duplicateEventId_isIdempotent() {
        val parsed = WebhookParseResult(
            eventId               = "EVT-DUP",
            eventType             = "payment.success",
            providerTransactionId = "TXN-DUP",
            amountCents           = 0L,
            currency              = "EGP"
        )

        every { paymentProvider.verifyAndParseWebhook(any(), any()) }              returns parsed
        every { webhookEventRepository.existsByProviderAndEventIdAndProcessed("MOCK", "EVT-DUP", true) } returns true

        paymentService.handleWebhook("MOCK", "{}", emptyMap())

        verify(exactly = 0) { paymentRepository.findByProviderTransactionId(any()) }
    }

    // ─── Test 5: handleWebhook invalid signature returns quietly ─────────────

    @Test
    fun handleWebhook_invalidSignature_returnsQuietly() {
        every { paymentProvider.verifyAndParseWebhook(any(), any()) } returns null

        paymentService.handleWebhook("MOCK", "{}", emptyMap())

        verify(exactly = 0) { webhookEventRepository.existsByProviderAndEventIdAndProcessed(any(), any(), any()) }
        verify(exactly = 0) { paymentRepository.findByProviderTransactionId(any()) }
    }

    // ─── Test 6: handleWebhook unknown transaction logs and continues ─────────

    @Test
    fun handleWebhook_unknownTransaction_logsAndContinues() {
        val eventId = "EVT-UNKNOWN"
        val parsed  = WebhookParseResult(
            eventId               = eventId,
            eventType             = "payment.success",
            providerTransactionId = "TXN-UNKNOWN",
            amountCents           = 0L,
            currency              = "EGP"
        )

        every { paymentProvider.verifyAndParseWebhook(any(), any()) }             returns parsed
        every { webhookEventRepository.existsByProviderAndEventIdAndProcessed("MOCK", eventId, true) } returns false
        every { webhookEventRecorder.record("MOCK", eventId, "payment.success") } returns
            WebhookEvent(provider = "MOCK", eventId = eventId, eventType = "payment.success")
        every { webhookEventRepository.save(any()) }                              answers { firstArg() }
        every { paymentRepository.findByProviderTransactionId("TXN-UNKNOWN") }   returns Optional.empty()

        paymentService.handleWebhook("MOCK", "{}", emptyMap())

        // No exception; recorder called once, webhookEventRepository.save called once (processed update)
        verify(exactly = 1) { webhookEventRecorder.record(any(), any(), any()) }
        verify(exactly = 1) { webhookEventRepository.save(any()) }
    }

    // ─── Test 7: getPayment wrong user throws ForbiddenException ─────────────

    @Test
    fun getPayment_wrongUser_throwsForbidden() {
        val paymentId   = UUID.randomUUID()
        val ownerUserId = UUID.randomUUID()
        val ownerUser   = mockk<User>().also { every { it.id } returns ownerUserId }
        val payment     = mockk<Payment>().also {
            every { it.id }   returns paymentId
            every { it.user } returns ownerUser
        }

        every { paymentRepository.findById(paymentId) } returns Optional.of(payment)

        // Requesting with a different userId
        val requestingUserId = UUID.randomUUID()
        assertThrows<ForbiddenException> {
            paymentService.getPayment(paymentId, requestingUserId)
        }
    }
}
