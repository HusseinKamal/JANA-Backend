package com.jana.payment

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments")
class PaymentController(
    private val paymentService: PaymentService,
    private val paymentProvider: PaymentProvider
) {

    @Operation(summary = "Get a payment by ID (owner only)")
    @GetMapping("/{id}")
    fun getPayment(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<PaymentResponse> =
        ResponseEntity.ok(paymentService.getPayment(id, auth.userId()))

    @Operation(summary = "Receive a payment webhook from a provider")
    @PostMapping("/webhooks/{provider}")
    fun handleWebhook(
        @PathVariable provider: String,
        @RequestHeader headers: Map<String, String>,
        @RequestBody payload: String
    ): ResponseEntity<Void> {
        // Only route to the configured provider; ignore unknown provider paths
        if (!provider.equals(paymentProvider.providerName, ignoreCase = true)) {
            return ResponseEntity.ok().build()
        }
        paymentService.handleWebhook(provider, payload, headers)
        return ResponseEntity.ok().build()
    }
}
