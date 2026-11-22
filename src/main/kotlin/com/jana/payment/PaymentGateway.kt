package com.jana.payment

import com.jana.common.JsonbMapType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.Type
import org.hibernate.annotations.UpdateTimestamp
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "payment_gateways")
class PaymentGateway(
    @Column(name = "provider_code", nullable = false, unique = true, length = 50)
    var providerCode: String,

    @Column(name = "display_name", nullable = false)
    var displayName: String,

    @Column(name = "is_active", nullable = false)
    var isActive: Boolean = false,

    @Type(JsonbMapType::class)
    @Column(columnDefinition = "jsonb", nullable = false)
    var config: Map<String, Any> = emptyMap(),

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null,

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null
)
