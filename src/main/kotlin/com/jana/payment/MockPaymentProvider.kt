package com.jana.payment

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class MockPaymentProvider : PaymentProvider {

    private val log = LoggerFactory.getLogger(MockPaymentProvider::class.java)
    private val mapper = ObjectMapper().apply { registerKotlinModule() }

    override val providerName: String = "MOCK"

    override fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult {
        log.info("MockPaymentProvider: initiating payment for paymentId=${request.paymentId}")
        return PaymentInitiationResult(
            checkoutUrl           = "http://localhost:8080/api/v1/payments/mock-callback?paymentId=${request.paymentId}",
            providerTransactionId = "MOCK-TXN-${request.paymentId}"
        )
    }

    override fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult? {
        return try {
            @Suppress("UNCHECKED_CAST")
            val map = mapper.readValue(payload, Map::class.java) as Map<String, Any>
            WebhookParseResult(
                eventId               = map["eventId"] as? String ?: return null,
                eventType             = map["eventType"] as? String ?: return null,
                providerTransactionId = map["providerTransactionId"] as? String ?: return null,
                amountCents           = (map["amountCents"] as? Number)?.toLong() ?: 0L,
                currency              = map["currency"] as? String ?: "EGP",
                metadata              = @Suppress("UNCHECKED_CAST") (map["metadata"] as? Map<String, Any>) ?: emptyMap()
            )
        } catch (e: Exception) {
            log.warn("MockPaymentProvider: failed to parse webhook payload: ${e.message}")
            null
        }
    }
}
