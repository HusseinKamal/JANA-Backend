package com.jana.payment

import org.springframework.stereotype.Component

/**
 * Paymob payment gateway stub.
 * TODO: implement full Paymob integration.
 */
@Component
class PaymobPaymentProvider : PaymentProvider {
    override val providerName: String = "PAYMOB"

    override fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult =
        throw UnsupportedOperationException("Paymob integration is not yet implemented")

    override fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult? =
        throw UnsupportedOperationException("Paymob webhook parsing is not yet implemented")
}
