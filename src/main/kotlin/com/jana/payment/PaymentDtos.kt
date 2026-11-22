package com.jana.payment

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── API response DTOs ─────────────────────────────────────────────────────────

data class PaymentCheckoutResponse(
    val paymentId: UUID,
    val checkoutUrl: String,
    val amount: BigDecimal,
    val currency: String,
    val provider: String
)

data class PaymentResponse(
    val id: UUID,
    val amount: BigDecimal,
    val currency: String,
    val provider: String,
    val providerTransactionId: String?,
    val status: PaymentStatus,
    val createdAt: Instant?
)

// ── Provider abstraction DTOs ─────────────────────────────────────────────────

/** Request sent to a PaymentProvider to initiate a checkout session. */
data class InitiatePaymentRequest(
    val paymentId: UUID,
    val amountCents: Long,
    val currency: String,
    val description: String,
    val customerEmail: String,
    val successUrl: String? = null,
    val failureUrl: String? = null
)

/** Result returned by a PaymentProvider after creating a checkout session. */
data class PaymentInitiationResult(
    val checkoutUrl: String,
    val providerTransactionId: String? = null
)

/**
 * Parsed representation of an inbound webhook event from a payment provider.
 * eventType is one of: "payment.success", "payment.failed", "payment.refunded".
 */
data class WebhookParseResult(
    val eventId: String,
    val eventType: String,
    val providerTransactionId: String,
    val amountCents: Long,
    val currency: String,
    val metadata: Map<String, Any> = emptyMap()
)

// ── Mapping extension ─────────────────────────────────────────────────────────

fun Payment.toResponse() = PaymentResponse(
    id                    = id!!,
    amount                = amount,
    currency              = currency,
    provider              = paymentProvider,
    providerTransactionId = providerTransactionId,
    status                = status,
    createdAt             = createdAt
)
