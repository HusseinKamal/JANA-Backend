package com.jana.payment

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.util.Optional
import java.util.UUID

interface PaymentGatewayRepository : JpaRepository<PaymentGateway, UUID> {
    fun findByProviderCode(providerCode: String): Optional<PaymentGateway>
    fun findAllByIsActive(isActive: Boolean): List<PaymentGateway>

    @Modifying
    @Query("UPDATE PaymentGateway g SET g.isActive = false WHERE g.id <> :excludeId")
    fun deactivateAllExcept(excludeId: UUID)
}
