package com.jana.payment

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class PaymentGatewayDto(
    val id: UUID,
    val providerCode: String,
    val displayName: String,
    val isActive: Boolean,
    val createdAt: Instant?,
    val updatedAt: Instant?
)

data class UpdateGatewayConfigRequest(
    val config: Map<String, Any>
)

fun PaymentGateway.toDto() = PaymentGatewayDto(
    id           = id!!,
    providerCode = providerCode,
    displayName  = displayName,
    isActive     = isActive,
    createdAt    = createdAt,
    updatedAt    = updatedAt
    // config is intentionally excluded from the DTO to avoid leaking credentials
)

@RestController
@RequestMapping("/api/v1/admin/payment-gateways")
@Tag(name = "Admin – Payment Gateways")
class PaymentGatewayController(
    private val paymentGatewayService: PaymentGatewayService
) {

    @Operation(summary = "List all payment gateways")
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    fun listGateways(): ResponseEntity<List<PaymentGatewayDto>> =
        ResponseEntity.ok(paymentGatewayService.listGateways().map { it.toDto() })

    @Operation(summary = "Activate a payment gateway (deactivates all others)")
    @PutMapping("/{id}/activate")
    @PreAuthorize("hasRole('ADMIN')")
    fun activateGateway(@PathVariable id: UUID): ResponseEntity<PaymentGatewayDto> =
        ResponseEntity.ok(paymentGatewayService.activateGateway(id).toDto())

    @Operation(summary = "Update gateway configuration JSON")
    @PutMapping("/{id}/config")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateConfig(
        @PathVariable id: UUID,
        @RequestBody request: UpdateGatewayConfigRequest
    ): ResponseEntity<PaymentGatewayDto> =
        ResponseEntity.ok(paymentGatewayService.updateConfig(id, request.config).toDto())
}
