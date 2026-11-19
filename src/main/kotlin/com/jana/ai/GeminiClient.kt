package com.jana.ai

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Gemini generateContent API client.
 * Text-only (no image methods). Uses JDK HttpClient — no extra dependencies needed.
 */
@Component
class GeminiClient(
    @Value("\${jana.gemini.api-key:}") private val apiKey: String,
    @Value("\${jana.gemini.model:gemini-2.0-flash}") private val model: String,
    internal val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .build()
) {
    private val log = LoggerFactory.getLogger(GeminiClient::class.java)
    private val mapper = ObjectMapper()
        .apply { registerKotlinModule() }
        .setSerializationInclusion(JsonInclude.Include.NON_NULL)

    // ─── Request model ────────────────────────────────────────────────────────

    /** A single text part. */
    data class GeminiPart(val text: String? = null)

    data class GeminiContent(
        val role: String,
        val parts: List<GeminiPart>
    )

    data class GeminiRequest(val contents: List<GeminiContent>)

    // ─── Response model ───────────────────────────────────────────────────────

    data class GeminiResponse(val text: String?, val tokenUsage: Int?)

    // ─── Public API ───────────────────────────────────────────────────────────

    /**
     * Text-only chat — send a conversation and get a reply.
     * Returns null if the key is blank or the call fails.
     */
    fun chat(messages: List<GeminiContent>, systemPrompt: String? = null): String? =
        callForResponse(buildRequest(messages, systemPrompt)).text

    /**
     * Text-only chat returning both the reply text and token usage.
     * Returns GeminiResponse(null, null) if the key is blank or the call fails.
     */
    fun chatWithUsage(messages: List<GeminiContent>, systemPrompt: String? = null): GeminiResponse =
        callForResponse(buildRequest(messages, systemPrompt))

    // ─── Private helpers ──────────────────────────────────────────────────────

    private fun buildRequest(messages: List<GeminiContent>, systemPrompt: String?): GeminiRequest {
        val contents = buildList {
            systemPrompt?.let {
                add(GeminiContent("user", listOf(GeminiPart(text = "SYSTEM: $it"))))
            }
            addAll(messages)
        }
        return GeminiRequest(contents)
    }

    private fun callForResponse(req: GeminiRequest): GeminiResponse {
        if (apiKey.isBlank()) {
            log.warn("Gemini API key not configured — AI disabled")
            return GeminiResponse(null, null)
        }
        val url  = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val body = mapper.writeValueAsString(req)

        repeat(3) { attempt ->
            try {
                val httpReq = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type",   "application/json")
                    .header("X-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .timeout(Duration.ofSeconds(30))
                    .build()

                val response = http.send(httpReq, HttpResponse.BodyHandlers.ofString())

                when (response.statusCode()) {
                    200 -> {
                        val root = mapper.readTree(response.body())
                        val text = root
                            ?.get("candidates")?.firstOrNull()
                            ?.get("content")?.get("parts")?.firstOrNull()
                            ?.get("text")?.asText()?.trim()
                        val tokenUsage = root
                            ?.get("usageMetadata")?.get("totalTokenCount")?.asInt()
                        return GeminiResponse(text, tokenUsage)
                    }

                    429 -> {
                        log.warn(
                            "Gemini quota exhausted (429). AI request skipped. " +
                            "Quota resets every 24h. See https://ai.google.dev/gemini-api/docs/rate-limits"
                        )
                        return GeminiResponse(null, null)
                    }

                    503 -> {
                        log.warn("Gemini 503 overloaded (attempt ${attempt + 1}/3) — retrying")
                        // fall through to next iteration
                    }

                    else -> {
                        log.error("Gemini HTTP ${response.statusCode()}: ${response.body()}")
                        return GeminiResponse(null, null)
                    }
                }
            } catch (ex: Exception) {
                log.error("Gemini call failed: ${ex.message}", ex)
                return GeminiResponse(null, null)
            }
        }
        log.error("Gemini still unavailable after 3 retries")
        return GeminiResponse(null, null)
    }
}
