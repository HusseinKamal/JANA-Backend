package com.jana.payment

import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.config.PaymentProperties
import com.jana.subscription.SubscriptionPlanRepository
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionService
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class PaymentService(
    private val paymentProvider: PaymentProvider,
    private val paymentRepository: PaymentRepository,
    private val webhookEventRepository: WebhookEventRepository,
    private val subscriptionPlanRepository: SubscriptionPlanRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val subscriptionService: SubscriptionService,
    private val userRepository: UserRepository,
    private val paymentProperties: PaymentProperties
) {

    private val log = LoggerFactory.getLogger(PaymentService::class.java)

    @Transactional
    fun initiateSubscriptionPayment(userId: UUID, planId: UUID): PaymentCheckoutResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }
        val plan = subscriptionPlanRepository.findById(planId)
            .orElseThrow { NotFoundException("Subscription plan not found") }

        if (plan.status.name != "ACTIVE")
            throw BadRequestException("This subscription plan is not currently available")

        // Business rule: cannot repurchase the same plan while active
        val activeSubs = studentSubscriptionRepository.findActiveByStudentId(userId, Instant.now())
        if (activeSubs.any { it.plan.id == planId })
            throw BadRequestException("You already have an active subscription for this plan")

        val payment = paymentRepository.save(
            Payment(
                user            = user,
                amount          = plan.price,
                currency        = plan.currency,
                paymentProvider = paymentProvider.providerName,
                status          = PaymentStatus.PENDING,
                metadata        = mapOf("planId" to plan.id!!.toString(), "purpose" to "SUBSCRIPTION")
            )
        )

        val request = InitiatePaymentRequest(
            paymentId     = payment.id!!,
            amountCents   = (plan.price * java.math.BigDecimal(100)).toLong(),
            currency      = plan.currency,
            description   = "Subscription: ${plan.name}",
            customerEmail = user.email,
            successUrl    = paymentProperties.successUrl,
            failureUrl    = paymentProperties.failureUrl
        )

        val result = try {
            paymentProvider.initiatePayment(request)
        } catch (e: Exception) {
            log.error("Payment provider error for paymentId=${payment.id}: ${e.message}", e)
            payment.status = PaymentStatus.FAILED
            paymentRepository.save(payment)
            throw BadRequestException("Payment initiation failed: ${e.message}")
        }

        payment.providerTransactionId = result.providerTransactionId
        paymentRepository.save(payment)

        return PaymentCheckoutResponse(
            paymentId   = payment.id!!,
            checkoutUrl = result.checkoutUrl,
            amount      = plan.price,
            currency    = plan.currency,
            provider    = paymentProvider.providerName
        )
    }

    @Transactional(readOnly = true)
    fun getPayment(id: UUID, userId: UUID): PaymentResponse {
        val payment = paymentRepository.findById(id)
            .orElseThrow { NotFoundException("Payment not found") }
        if (payment.user.id != userId)
            throw ForbiddenException("You do not have permission to access this payment")
        return payment.toResponse()
    }

    @Transactional
    fun handleWebhook(providerName: String, payload: String, headers: Map<String, String>) {
        val parsed = paymentProvider.verifyAndParseWebhook(payload, headers)
        if (parsed == null) {
            log.warn("Webhook from provider '$providerName': failed to parse or invalid signature")
            return
        }

        // Idempotency check
        if (webhookEventRepository.existsByProviderAndEventId(providerName, parsed.eventId)) {
            log.info("Duplicate webhook event: provider=$providerName eventId=${parsed.eventId}")
            return
        }

        // Save event record BEFORE processing (the unique constraint prevents duplicate processing)
        val webhookEvent = try {
            webhookEventRepository.save(
                WebhookEvent(
                    provider  = providerName,
                    eventId   = parsed.eventId,
                    eventType = parsed.eventType,
                    processed = false
                )
            )
        } catch (e: DataIntegrityViolationException) {
            log.info("Race condition: duplicate webhook event: provider=$providerName eventId=${parsed.eventId}")
            return
        }

        // Find payment by providerTransactionId
        val payment = paymentRepository.findByProviderTransactionId(parsed.providerTransactionId)
            .orElse(null)

        if (payment == null) {
            log.warn("Webhook: no payment found for providerTransactionId=${parsed.providerTransactionId}")
            webhookEvent.processed   = true
            webhookEvent.processedAt = Instant.now()
            webhookEventRepository.save(webhookEvent)
            return
        }

        when (parsed.eventType) {
            "payment.success" -> {
                if (payment.status != PaymentStatus.PENDING) {
                    log.info("Webhook: payment ${payment.id} already processed (status=${payment.status}), skipping")
                } else {
                    payment.status = PaymentStatus.PAID
                    paymentRepository.save(payment)
                    activateSubscriptionFromPayment(payment)
                }
            }
            "payment.failed"  -> {
                payment.status = PaymentStatus.FAILED
                paymentRepository.save(payment)
            }
            else -> log.info("Webhook: unhandled event type '${parsed.eventType}' for provider=$providerName")
        }

        webhookEvent.processed   = true
        webhookEvent.processedAt = Instant.now()
        webhookEventRepository.save(webhookEvent)
    }

    private fun activateSubscriptionFromPayment(payment: Payment) {
        val planIdStr = payment.metadata["planId"] as? String
            ?: run {
                log.error("Payment ${payment.id} metadata missing planId")
                return
            }
        val planId = try {
            UUID.fromString(planIdStr)
        } catch (e: IllegalArgumentException) {
            log.error("Payment ${payment.id} metadata planId is not a valid UUID: $planIdStr")
            return
        }

        val sub = subscriptionService.activateSubscription(payment.user.id!!, planId)
        payment.subscription = sub
        paymentRepository.save(payment)
    }
}
