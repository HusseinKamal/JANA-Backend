package com.jana.payment

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.context.annotation.Profile
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/payments")
@Profile("dev")
class MockPaymentController(
    private val paymentService: PaymentService,
    private val paymentProvider: PaymentProvider
) {

    private val mapper = ObjectMapper()

    @GetMapping("/mock-callback")
    fun mockCallback(@RequestParam paymentId: UUID): ResponseEntity<Map<String, String>> {
        val txnId = "MOCK-TXN-$paymentId"
        // Build a synthetic payment.success webhook payload
        val payload = mapper.writeValueAsString(
            mapOf(
                "eventId"               to "MOCK-EVT-$paymentId",
                "eventType"             to "payment.success",
                "providerTransactionId" to txnId,
                "amountCents"           to 0L,
                "currency"              to "EGP"
            )
        )
        paymentService.handleWebhook(paymentProvider.providerName, payload, emptyMap())
        return ResponseEntity.ok(mapOf("message" to "Mock payment confirmed for paymentId=$paymentId"))
    }
}
