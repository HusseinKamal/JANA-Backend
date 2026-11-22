package com.jana.subscription

import com.jana.auth.User
import com.jana.common.BaseEntity
import jakarta.persistence.*
import java.time.Instant

enum class SubscriptionStatus { ACTIVE, EXPIRED, CANCELLED }

@Entity
@Table(name = "student_subscriptions")
class StudentSubscription(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id", nullable = false)
    var plan: SubscriptionPlan,

    @Column(name = "start_at", nullable = false)
    var startAt: Instant = Instant.now(),

    @Column(name = "end_at", nullable = false)
    var endAt: Instant,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: SubscriptionStatus = SubscriptionStatus.ACTIVE,

    @Column(name = "remaining_credits", nullable = false)
    var remainingCredits: Int

) : BaseEntity()
