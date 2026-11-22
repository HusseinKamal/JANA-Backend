package com.jana.subscription

import com.jana.common.BaseEntity
import com.jana.teacher.TeacherProfile
import jakarta.persistence.*
import java.math.BigDecimal
import java.util.UUID

enum class PlanStatus { ACTIVE, INACTIVE }

@Entity
@Table(name = "subscription_plans")
class SubscriptionPlan(

    @Column(nullable = false, unique = true, length = 100)
    var name: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(nullable = false, precision = 10, scale = 2)
    var price: BigDecimal,

    @Column(nullable = false, length = 10)
    var currency: String = "EGP",

    @Column(name = "duration_days", nullable = false)
    var durationDays: Int,

    @Column(name = "lesson_credits", nullable = false)
    var lessonCredits: Int,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PlanStatus = PlanStatus.ACTIVE,

    /** Per-teacher scope — null means legacy global plan */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = true)
    var teacher: TeacherProfile? = null,

    @Column(name = "teacher_id", insertable = false, updatable = false)
    val teacherId: UUID? = null

) : BaseEntity()
