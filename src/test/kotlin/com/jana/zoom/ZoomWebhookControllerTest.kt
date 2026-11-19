package com.jana.zoom

import com.fasterxml.jackson.databind.ObjectMapper
import com.jana.config.ZoomProperties
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Standalone MockMvc tests for [ZoomWebhookController].
 * No Spring context is loaded — all dependencies are MockK mocks.
 */
class ZoomWebhookControllerTest {

    private lateinit var mockMvc: MockMvc
    private lateinit var zoomMeetingService: ZoomMeetingService

    private val webhookSecret = "test-webhook-secret"
    private val timestamp     = "1700000000"
    private val objectMapper  = ObjectMapper()

    @BeforeEach
    fun setUp() {
        zoomMeetingService = mockk()
        val props = ZoomProperties(webhookSecretToken = webhookSecret)
        val controller = ZoomWebhookController(zoomMeetingService, props)
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build()
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun hmacSha256Hex(secret: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun buildSignature(body: String): String {
        val message = "v0:$timestamp:$body"
        return "v0=${hmacSha256Hex(webhookSecret, message)}"
    }

    // ── 1. Invalid signature → 401 ────────────────────────────────────────────

    @Test
    fun `webhook — invalid signature returns 401`() {
        val body = """{"event":"meeting.started","payload":{"object":{"id":"123"}}}"""

        mockMvc.perform(
            post("/api/v1/zoom/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                .header("x-zm-request-timestamp", timestamp)
                .header("x-zm-signature", "v0=invalidsignature")
                .content(body)
        )
            .andExpect(status().isUnauthorized)
    }

    // ── 2. URL-validation challenge returns plainToken + encryptedToken ────────

    @Test
    fun `webhook — url_validation challenge returns plainToken and encryptedToken`() {
        val plainToken = "abc123challenge"
        val body = """{"event":"endpoint.url_validation","payload":{"plainToken":"$plainToken"}}"""
        val signature = buildSignature(body)

        mockMvc.perform(
            post("/api/v1/zoom/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                .header("x-zm-request-timestamp", timestamp)
                .header("x-zm-signature", signature)
                .content(body)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.plainToken").value(plainToken))
            .andExpect(jsonPath("$.encryptedToken").isNotEmpty)

        // handleWebhook must NOT be called for url_validation
        verify(exactly = 0) { zoomMeetingService.handleWebhook(any(), any()) }
    }

    // ── 3. Valid signature + meeting.started → delegates to service ───────────

    @Test
    fun `webhook — valid signature and meeting started event delegates to handleWebhook`() {
        val body = """{"event":"meeting.started","payload":{"object":{"id":"987654321"}}}"""
        val signature = buildSignature(body)

        every { zoomMeetingService.handleWebhook(any(), any()) } just runs

        mockMvc.perform(
            post("/api/v1/zoom/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                .header("x-zm-request-timestamp", timestamp)
                .header("x-zm-signature", signature)
                .content(body)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.received").value(true))

        verify(exactly = 1) { zoomMeetingService.handleWebhook("meeting.started", any()) }
    }

    // ── 4. Missing signature header when secret configured → 401 ─────────────

    @Test
    fun `webhook — missing signature header returns 401 when secret is configured`() {
        val body = """{"event":"meeting.started","payload":{"object":{"id":"123"}}}"""

        mockMvc.perform(
            post("/api/v1/zoom/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                // No x-zm-request-timestamp and no x-zm-signature headers
                .content(body)
        )
            .andExpect(status().isUnauthorized)
    }
}
