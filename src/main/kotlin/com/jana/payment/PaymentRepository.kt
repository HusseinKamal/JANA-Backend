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
    fun existsByProviderAndEventId(provider: String, eventId: String): Boolean
    fun findByProviderAndEventId(provider: String, eventId: String): Optional<WebhookEvent>
}
