package com.jana.subscription

import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

// ── Request DTOs ──────────────────────────────────────────────────────────────

data class CreatePlanRequest(
    @field:NotBlank @field:Size(max = 100)
    val name: String,
    val description: String? = null,
    @field:DecimalMin("0.01") val price: BigDecimal,
    val currency: String = "EGP",
    @field:Min(1) val durationDays: Int,
    @field:Min(1) val lessonCredits: Int,
    val teacherId: UUID? = null  // null = legacy global plan
)

data class UpdatePlanRequest(
    val name: String? = null,
    val description: String? = null,
    val price: BigDecimal? = null,
    val currency: String? = null,
    val durationDays: Int? = null,
    val lessonCredits: Int? = null,
    val status: PlanStatus? = null
)

data class PurchaseSubscriptionRequest(
    @field:NotNull val planId: UUID
)

// ── Response DTOs ─────────────────────────────────────────────────────────────

data class PlanResponse(
    val id: UUID,
    val name: String,
    val description: String?,
    val price: BigDecimal,
    val currency: String,
    val durationDays: Int,
    val lessonCredits: Int,
    val status: PlanStatus,
    val teacherId: UUID? = null
)

data class SubscriptionResponse(
    val id: UUID,
    val planId: UUID,
    val planName: String,
    val startAt: Instant,
    val endAt: Instant,
    val status: SubscriptionStatus,
    val remainingCredits: Int,
    val totalCredits: Int,
    val daysRemaining: Long
)

// ── Mapping extensions ────────────────────────────────────────────────────────

fun SubscriptionPlan.toResponse() = PlanResponse(
    id            = id!!,
    name          = name,
    description   = description,
    price         = price,
    currency      = currency,
    durationDays  = durationDays,
    lessonCredits = lessonCredits,
    status        = status,
    teacherId     = teacherId
)

fun StudentSubscription.toResponse() = SubscriptionResponse(
    id               = id!!,
    planId           = plan.id!!,
    planName         = plan.name,
    startAt          = startAt,
    endAt            = endAt,
    status           = status,
    remainingCredits = remainingCredits,
    totalCredits     = plan.lessonCredits,
    daysRemaining    = maxOf(0L, ChronoUnit.DAYS.between(Instant.now(), endAt))
)
