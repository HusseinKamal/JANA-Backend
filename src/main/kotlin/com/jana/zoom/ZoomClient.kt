package com.jana.zoom

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.jana.common.ServiceUnavailableException
import com.jana.config.ZoomProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64

/**
 * HTTP client for the Zoom REST API.
 *
 * Uses JDK [HttpClient]. Access tokens are cached with a 60-second safety margin.
 * The token cache is guarded with [@Synchronized] for thread safety.
 *
 * IMPORTANT: Never log the access token, clientSecret, or accountId.
 */
@Component
class ZoomClient(private val props: ZoomProperties) {

    private val log = LoggerFactory.getLogger(ZoomClient::class.java)

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    /** Dedicated SNAKE_CASE ObjectMapper — only used for Zoom API communication. */
    private val mapper: ObjectMapper = ObjectMapper()
        .registerKotlinModule()
        .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    private data class CachedToken(val accessToken: String, val expiresAt: Instant)

    @Volatile
    private var cachedToken: CachedToken? = null

    // ── Token management ──────────────────────────────────────────────────────

    @Synchronized
    fun getAccessToken(): String {
        val now = Instant.now()
        val cached = cachedToken
        if (cached != null && cached.expiresAt.isAfter(now.plusSeconds(60))) {
            return cached.accessToken
        }
        return fetchNewToken(now)
    }

    private fun fetchNewToken(now: Instant): String {
        val credentials = Base64.getEncoder()
            .encodeToString("${props.clientId}:${props.clientSecret}".toByteArray())

        val request = HttpRequest.newBuilder()
            .uri(URI.create("https://zoom.us/oauth/token?grant_type=account_credentials&account_id=${props.accountId}"))
            .header("Authorization", "Basic $credentials")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.noBody())
            .timeout(Duration.ofSeconds(15))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) {
            throw ServiceUnavailableException("Zoom OAuth failed: HTTP ${response.statusCode()}")
        }

        val tokenResponse = mapper.readValue(response.body(), ZoomTokenResponse::class.java)
        val expiresAt = now.plusSeconds(tokenResponse.expiresIn.toLong())
        cachedToken = CachedToken(tokenResponse.accessToken, expiresAt)
        return tokenResponse.accessToken
    }

    // ── Meeting operations ────────────────────────────────────────────────────

    fun createMeeting(req: ZoomCreateMeetingRequest): ZoomMeetingApiResponse {
        val token = getAccessToken()
        val body = mapper.writeValueAsString(req)

        val request = HttpRequest.newBuilder()
            .uri(URI.create("https://api.zoom.us/v2/users/me/meetings"))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .timeout(Duration.ofSeconds(20))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 201) {
            throw ServiceUnavailableException("Zoom createMeeting failed: HTTP ${response.statusCode()}")
        }

        return mapper.readValue(response.body(), ZoomMeetingApiResponse::class.java)
    }

    /**
     * Deletes a Zoom meeting. Never throws — logs a warning on non-2xx or any exception.
     */
    fun deleteMeeting(zoomMeetingId: String) {
        try {
            val token = getAccessToken()
            val request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.zoom.us/v2/meetings/$zoomMeetingId"))
                .header("Authorization", "Bearer $token")
                .DELETE()
                .timeout(Duration.ofSeconds(15))
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.discarding())
            if (response.statusCode() !in 200..204) {
                log.warn("Zoom deleteMeeting returned unexpected status: HTTP ${response.statusCode()} for meeting $zoomMeetingId")
            }
        } catch (e: Exception) {
            log.warn("Failed to delete Zoom meeting $zoomMeetingId: ${e.message}")
        }
    }
}
