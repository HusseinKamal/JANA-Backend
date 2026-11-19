package com.jana.payout

import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── Teacher-facing responses ──────────────────────────────────────────────────

data class EarningsSummaryResponse(
    val teacherId: UUID,
    val revenueSharePct: Int,
    val totalGrossEarnings: BigDecimal,
    val totalNetEarnings: BigDecimal,
    val totalPaidOut: BigDecimal,
    val pendingPayout: BigDecimal,
    val completedLessonsCount: Long,
    val paidBookingsCount: Long,
    val currency: String
)

data class LessonEarningsResponse(
    val lessonId: UUID,
    val lessonTitle: String,
    val completedAt: Instant?,
    val lessonPrice: BigDecimal,
    val currency: String,
    val paidBookingsCount: Long,
    val grossEarnings: BigDecimal,
    val netEarnings: BigDecimal
)

// ── Payout response ───────────────────────────────────────────────────────────

data class PayoutResponse(
    val id: UUID,
    val teacherId: UUID,
    val teacherName: String?,
    val amount: BigDecimal,
    val currency: String,
    val channel: PayoutChannel,
    val status: PayoutStatus,
    val periodStart: Instant?,
    val periodEnd: Instant?,
    val notes: String?,
    val createdAt: Instant?
)

// ── Admin request DTOs ────────────────────────────────────────────────────────

data class CreatePayoutRequest(
    @field:NotNull
    val teacherProfileId: UUID,

    @field:DecimalMin("0.01")
    val amount: BigDecimal,

    val currency: String = "EGP",

    val channel: PayoutChannel = PayoutChannel.BANK_TRANSFER,

    /** ISO-8601 instant string, e.g. "2024-01-01T00:00:00Z" */
    val periodStart: String? = null,

    /** ISO-8601 instant string */
    val periodEnd: String? = null,

    val notes: String? = null
)

data class UpdatePayoutStatusRequest(
    @field:NotNull
    val status: PayoutStatus,

    val notes: String? = null
)

// ── Mapping extension ─────────────────────────────────────────────────────────

fun TeacherPayout.toResponse() = PayoutResponse(
    id          = id!!,
    teacherId   = teacher.id!!,
    teacherName = teacher.user.fullName,
    amount      = amount,
    currency    = currency,
    channel     = channel,
    status      = status,
    periodStart = periodStart,
    periodEnd   = periodEnd,
    notes       = notes,
    createdAt   = createdAt
)
