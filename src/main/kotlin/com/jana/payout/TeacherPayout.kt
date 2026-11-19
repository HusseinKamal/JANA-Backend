package com.jana.payout

import com.jana.common.BaseEntity
import com.jana.payout.PayoutChannel.BANK_TRANSFER
import com.jana.payout.PayoutStatus.PENDING
import com.jana.teacher.TeacherProfile
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.math.BigDecimal
import java.time.Instant

enum class PayoutStatus { PENDING, PROCESSING, PAID, FAILED }

enum class PayoutChannel { BANK_TRANSFER, INSTAPAY, VODAFONE_CASH, OTHER }

@Entity
@Table(name = "teacher_payouts")
class TeacherPayout(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(nullable = false, precision = 10, scale = 2)
    var amount: BigDecimal,

    @Column(nullable = false)
    var currency: String = "EGP",

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var channel: PayoutChannel = BANK_TRANSFER,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PayoutStatus = PENDING,

    @Column(name = "period_start")
    var periodStart: Instant? = null,

    @Column(name = "period_end")
    var periodEnd: Instant? = null,

    var notes: String? = null

) : BaseEntity()
