package com.jana.payment

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface PaymentRepository : JpaRepository<Payment, UUID> {
    fun findByProviderTransactionId(txnId: String): Optional<Payment>
    fun findAllByUserIdOrderByCreatedAtDesc(userId: UUID, pageable: Pageable): Page<Payment>
}

interface WebhookEventRepository : JpaRepository<WebhookEvent, UUID> {
    /**
     * Returns true only when a row with the given (provider, eventId) pair has
     * already been successfully processed (processed = true). A row left with
     * processed = false (outer-transaction rolled back) must NOT short-circuit
     * retries — that is why we include the processed flag in the check.
     */
    fun existsByProviderAndEventIdAndProcessed(
        provider: String, eventId: String, processed: Boolean
    ): Boolean
    fun findByProviderAndEventId(provider: String, eventId: String): Optional<WebhookEvent>
}
