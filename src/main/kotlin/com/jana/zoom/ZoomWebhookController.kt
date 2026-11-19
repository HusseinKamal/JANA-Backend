package com.jana.zoom

import com.fasterxml.jackson.databind.ObjectMapper
import com.jana.config.ZoomProperties
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Receives Zoom webhook events.
 *
 * Signature verification is enforced when `jana.zoom.webhook-secret-token` is non-blank.
 * When the secret is blank a warning is logged and all requests are allowed through
 * (useful for local development). Missing signature headers when the secret IS configured
 * return HTTP 401.
 */
@RestController
@RequestMapping("/api/v1/zoom")
@Tag(name = "Zoom Webhooks")
@EnableConfigurationProperties(ZoomProperties::class)
class ZoomWebhookController(
    private val zoomMeetingService: ZoomMeetingService,
    private val zoomProperties: ZoomProperties
) {

    private val log = LoggerFactory.getLogger(ZoomWebhookController::class.java)
    private val objectMapper = ObjectMapper()

    @Operation(summary = "Receive Zoom webhook events (Zoom → server)")
    @PostMapping("/webhooks")
    fun handleWebhook(
        @RequestHeader(value = "x-zm-request-timestamp", required = false) timestamp: String?,
        @RequestHeader(value = "x-zm-signature",         required = false) signature: String?,
        @RequestBody rawBody: String
    ): ResponseEntity<*> {

        // ── Signature verification ────────────────────────────────────────────
        if (zoomProperties.webhookSecretToken.isNotBlank()) {
            if (timestamp == null || signature == null) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(mapOf("error" to "Missing signature headers"))
            }
            val message      = "v0:$timestamp:$rawBody"
            val computedHex  = hmacSha256Hex(zoomProperties.webhookSecretToken, message)
            val expected     = "v0=$computedHex"
            if (!MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), signature.toByteArray(Charsets.UTF_8))) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(mapOf("error" to "Invalid signature"))
            }
        } else {
            log.warn("Zoom webhook secret token is not configured; skipping signature verification")
        }

        // ── Parse body ────────────────────────────────────────────────────────
        @Suppress("UNCHECKED_CAST")
        val parsed = try {
            objectMapper.readValue(rawBody, Map::class.java) as Map<String, Any>
        } catch (e: Exception) {
            log.error("Failed to parse Zoom webhook body: ${e.message}")
            return ResponseEntity.ok(mapOf("received" to true))
        }

        val event = parsed["event"] as? String
            ?: return ResponseEntity.ok(mapOf("received" to true))

        // ── URL-validation challenge ──────────────────────────────────────────
        if (event == "endpoint.url_validation") {
            @Suppress("UNCHECKED_CAST")
            val payloadObj  = parsed["payload"] as? Map<*, *>
            val plainToken  = payloadObj?.get("plainToken") as? String ?: ""
            val encryptedToken = hmacSha256Hex(zoomProperties.webhookSecretToken, plainToken)
            return ResponseEntity.ok(
                mapOf("plainToken" to plainToken, "encryptedToken" to encryptedToken)
            )
        }

        // ── Regular event ─────────────────────────────────────────────────────
        try {
            zoomMeetingService.handleWebhook(event, parsed)
        } catch (e: Exception) {
            // Return 200 regardless — Zoom would flood-retry on non-2xx responses
            log.error("Error handling Zoom webhook event '$event': ${e.message}", e)
        }

        return ResponseEntity.ok(mapOf("received" to true))
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun hmacSha256Hex(secret: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
