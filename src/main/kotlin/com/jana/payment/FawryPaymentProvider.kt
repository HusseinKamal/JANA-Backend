package com.jana.payment

import org.springframework.stereotype.Component

/**
 * Fawry payment gateway stub.
 * TODO: implement full Fawry integration.
 */
@Component
class FawryPaymentProvider : PaymentProvider {
    override val providerName: String = "FAWRY"

    override fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult =
        throw UnsupportedOperationException("Fawry integration is not yet implemented")

    override fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult? =
        throw UnsupportedOperationException("Fawry webhook parsing is not yet implemented")
}
