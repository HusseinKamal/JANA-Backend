package com.jana.subscription

import com.jana.payment.PaymentCheckoutResponse
import com.jana.payment.PaymentService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@Tag(name = "Subscriptions")
class SubscriptionController(
    private val subscriptionService: SubscriptionService,
    private val paymentService: PaymentService
) {

    // ── Public plan catalogue ─────────────────────────────────────────────────

    @Operation(summary = "List all active subscription plans (optionally filter by teacherId)")
    @GetMapping("/api/v1/subscription-plans")
    fun getActivePlans(
        @RequestParam(required = false) teacherId: UUID?
    ): ResponseEntity<List<PlanResponse>> =
        ResponseEntity.ok(subscriptionService.getAllActivePlans(teacherId))

    @Operation(summary = "Get a subscription plan by ID")
    @GetMapping("/api/v1/subscription-plans/{id}")
    fun getPlanById(@PathVariable id: UUID): ResponseEntity<PlanResponse> =
        ResponseEntity.ok(subscriptionService.getPlanById(id))

    // ── Student subscription management ───────────────────────────────────────

    @Operation(summary = "Get the authenticated student's active subscription")
    @GetMapping("/api/v1/subscriptions/me")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMySubscription(auth: Authentication): ResponseEntity<SubscriptionResponse?> =
        ResponseEntity.ok(subscriptionService.getMySubscription(auth.userId()))

    @Operation(summary = "Get the authenticated student's subscription history")
    @GetMapping("/api/v1/subscriptions/me/history")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMySubscriptionHistory(auth: Authentication): ResponseEntity<List<SubscriptionResponse>> =
        ResponseEntity.ok(subscriptionService.getMySubscriptionHistory(auth.userId()))

    @Operation(summary = "Initiate a subscription purchase (returns a checkout URL)")
    @PostMapping("/api/v1/subscriptions")
    @PreAuthorize("hasRole('STUDENT')")
    fun purchaseSubscription(
        auth: Authentication,
        @Valid @RequestBody request: PurchaseSubscriptionRequest
    ): ResponseEntity<PaymentCheckoutResponse> =
        ResponseEntity.ok(paymentService.initiateSubscriptionPayment(auth.userId(), request.planId))
}
