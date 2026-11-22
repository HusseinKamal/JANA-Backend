package com.jana.payment

/**
 * Abstraction over payment gateways.
 * Implement this interface and define a @Bean to override MockPaymentProvider.
 */
interface PaymentProvider {
    val providerName: String
    fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult
    fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult?
}
