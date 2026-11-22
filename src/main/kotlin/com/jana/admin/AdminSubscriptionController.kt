package com.jana.admin

import com.jana.subscription.*
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/admin/subscription-plans")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminSubscriptionController(
    private val subscriptionService: SubscriptionService
) {

    @Operation(summary = "List all subscription plans (including inactive)")
    @GetMapping
    fun getAllPlans(): ResponseEntity<List<PlanResponse>> =
        ResponseEntity.ok(subscriptionService.getAllPlans())

    @Operation(summary = "Create a new subscription plan")
    @PostMapping
    fun createPlan(
        @Valid @RequestBody request: CreatePlanRequest
    ): ResponseEntity<PlanResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(subscriptionService.createPlan(request))

    @Operation(summary = "Update a subscription plan")
    @PutMapping("/{id}")
    fun updatePlan(
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdatePlanRequest
    ): ResponseEntity<PlanResponse> =
        ResponseEntity.ok(subscriptionService.updatePlan(id, request))

    @Operation(summary = "Deactivate a subscription plan (soft delete)")
    @DeleteMapping("/{id}")
    fun deactivatePlan(@PathVariable id: UUID): ResponseEntity<Void> {
        subscriptionService.deactivatePlan(id)
        return ResponseEntity.noContent().build()
    }
}
