package com.jana.payment

import com.jana.auth.User
import com.jana.common.BaseEntity
import com.jana.common.JsonbMapType
import com.jana.subscription.StudentSubscription
import jakarta.persistence.*
import org.hibernate.annotations.Type
import java.math.BigDecimal

// NOTE: com.jana.booking.PaymentStatus is a DIFFERENT enum.
// In any file that imports both, use an import alias to disambiguate.
enum class PaymentStatus { PENDING, PAID, FAILED, REFUNDED }

@Entity
@Table(name = "payments")
class Payment(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subscription_id")
    var subscription: StudentSubscription? = null,

    @Column(nullable = false, precision = 10, scale = 2)
    var amount: BigDecimal,

    @Column(nullable = false, length = 10)
    var currency: String = "EGP",

    @Column(name = "payment_provider", nullable = false, length = 50)
    var paymentProvider: String,

    @Column(name = "provider_transaction_id", unique = true, length = 255)
    var providerTransactionId: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PaymentStatus = PaymentStatus.PENDING,

    @Type(JsonbMapType::class)
    @Column(columnDefinition = "jsonb")
    var metadata: Map<String, Any> = emptyMap()

) : BaseEntity()
