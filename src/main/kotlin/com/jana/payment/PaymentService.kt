package com.jana.payment

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.auth.UserRepository
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.config.PaymentProperties
import com.jana.notification.PaymentFailedEvent
import com.jana.notification.PaymentSuccessfulEvent
import com.jana.subscription.SubscriptionPlanRepository
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionService
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class PaymentService(
    private val paymentProvider: PaymentProvider,
    private val paymentRepository: PaymentRepository,
    private val webhookEventRepository: WebhookEventRepository,
    private val webhookEventRecorder: WebhookEventRecorder,
    private val subscriptionPlanRepository: SubscriptionPlanRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val subscriptionService: SubscriptionService,
    private val userRepository: UserRepository,
    private val paymentProperties: PaymentProperties,
    private val eventPublisher: ApplicationEventPublisher,
    private val auditLogService: AuditLogService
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

        // Idempotency check — only skip events that were SUCCESSFULLY processed (processed=true).
        // A row with processed=false means the outer transaction rolled back after the REQUIRES_NEW
        // commit; treating that row as "already done" would permanently block retries.
        if (webhookEventRepository.existsByProviderAndEventIdAndProcessed(providerName, parsed.eventId, true)) {
            log.info("Duplicate webhook event (already processed): provider=$providerName eventId=${parsed.eventId}")
            return
        }

        // Insert the event record in an isolated REQUIRES_NEW transaction so that the
        // unique-constraint violation on (provider, event_id) is caught immediately
        // rather than being deferred to commit time (where it would escape the try-catch).
        val webhookEvent = webhookEventRecorder.record(providerName, parsed.eventId, parsed.eventType)
            ?: return  // null means a duplicate race; return quietly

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
                    auditLogService.record(
                        actorId    = null,
                        action     = AuditAction.PAYMENT_PAID,
                        entityType = "Payment",
                        entityId   = payment.id!!.toString(),
                        newValue   = mapOf("amount" to payment.amount.toString(), "currency" to payment.currency)
                    )
                    // payment.user.id!! is lazy but accessible here (session still open within @Transactional handleWebhook)
                    eventPublisher.publishEvent(PaymentSuccessfulEvent(payment, payment.user.id!!))
                }
            }
            "payment.failed"  -> {
                payment.status = PaymentStatus.FAILED
                paymentRepository.save(payment)
                auditLogService.record(
                    actorId    = null,
                    action     = AuditAction.PAYMENT_FAILED,
                    entityType = "Payment",
                    entityId   = payment.id!!.toString()
                )
                eventPublisher.publishEvent(PaymentFailedEvent(payment, payment.user.id!!))
            }
            // payment.refunded: provider-initiated refund received.
            // The subscription is NOT automatically cancelled here because the student
            // may have already consumed credits; a manual admin review is required.
            // Deferred to a future billing phase — only the payment record is updated.
            "payment.refunded" -> {
                payment.status = PaymentStatus.REFUNDED
                paymentRepository.save(payment)
                auditLogService.record(
                    actorId    = null,
                    action     = AuditAction.PAYMENT_REFUNDED,
                    entityType = "Payment",
                    entityId   = payment.id!!.toString()
                )
                log.info("Webhook: payment ${payment.id} marked REFUNDED — manual admin review required for subscription credits")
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
