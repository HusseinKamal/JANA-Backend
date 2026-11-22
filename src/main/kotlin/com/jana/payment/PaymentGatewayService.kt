package com.jana.payment

import com.jana.common.NotFoundException
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Loads the active gateway from [PaymentGatewayRepository] and delegates to the matching [PaymentProvider] bean.
 * Implements [PaymentProvider] itself so PaymentService can use it transparently.
 * Marked @Primary so it wins over individual provider @Component beans when PaymentProvider is injected.
 * Uses @Lazy on the providers list to break the potential circular dependency.
 */
@Service
@Primary
class PaymentGatewayService(
    private val paymentGatewayRepository: PaymentGatewayRepository,
    @Lazy private val providers: List<PaymentProvider>
) : PaymentProvider {

    private val log = LoggerFactory.getLogger(PaymentGatewayService::class.java)

    override val providerName: String
        get() = resolveActive().providerName

    override fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult =
        resolveActive().initiatePayment(request)

    override fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult? =
        resolveActive().verifyAndParseWebhook(payload, headers)

    // ── Admin operations ──────────────────────────────────────────────────────

    fun listGateways(): List<PaymentGateway> = paymentGatewayRepository.findAll()

    @Transactional
    fun activateGateway(id: java.util.UUID): PaymentGateway {
        val gateway = paymentGatewayRepository.findById(id)
            .orElseThrow { NotFoundException("Payment gateway not found") }
        paymentGatewayRepository.deactivateAllExcept(id)
        gateway.isActive = true
        return paymentGatewayRepository.save(gateway)
    }

    @Transactional
    fun updateConfig(id: java.util.UUID, config: Map<String, Any>): PaymentGateway {
        val gateway = paymentGatewayRepository.findById(id)
            .orElseThrow { NotFoundException("Payment gateway not found") }
        gateway.config = config
        return paymentGatewayRepository.save(gateway)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun resolveActive(): PaymentProvider {
        val activeGateway = paymentGatewayRepository.findAllByIsActive(true).firstOrNull()
        val providerCode = activeGateway?.providerCode ?: "MOCK"
        return providers.firstOrNull { it.providerName == providerCode && it !is PaymentGatewayService }
            ?: run {
                log.warn("No PaymentProvider found for providerCode=$providerCode, falling back to MOCK")
                providers.first { it.providerName == "MOCK" }
            }
    }
}
