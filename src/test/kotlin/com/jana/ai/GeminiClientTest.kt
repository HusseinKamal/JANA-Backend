package com.jana.ai

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class GeminiClientTest {

    private lateinit var mockHttp: HttpClient
    private lateinit var client: GeminiClient

    @BeforeEach
    fun setUp() {
        mockHttp = mockk()
        client   = GeminiClient(apiKey = "test-key", model = "gemini-2.0-flash", http = mockHttp)
    }

    private fun makeHttpResponse(statusCode: Int, body: String): HttpResponse<String> =
        mockk<HttpResponse<String>>().also { response ->
            every { response.statusCode() } returns statusCode
            every { response.body() }       returns body
        }

    @Test
    fun `chat_success_returnsText`() {
        every {
            mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>())
        } returns makeHttpResponse(
            200,
            """{"candidates":[{"content":{"parts":[{"text":"Hello"}]}}]}"""
        )

        val result = client.chat(listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart("Hi")))))

        assertEquals("Hello", result)
    }

    @Test
    fun `chat_quota429_returnsNull`() {
        every {
            mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>())
        } returns makeHttpResponse(429, "")

        val result = client.chat(listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart("Hi")))))

        assertNull(result)
        verify(exactly = 1) { mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>()) }
    }

    @Test
    fun `chat_serviceUnavailable503_retriesAndSucceeds`() {
        val make503 = makeHttpResponse(503, "")
        val makeOk  = makeHttpResponse(
            200,
            """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
        )

        every {
            mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>())
        } returnsMany listOf(make503, make503, makeOk)

        val result = client.chat(listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart("Hi")))))

        assertEquals("OK", result)
        verify(exactly = 3) { mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>()) }
    }

    @Test
    fun `chatWithUsage_extractsTokenCount`() {
        every {
            mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>())
        } returns makeHttpResponse(
            200,
            """{"candidates":[{"content":{"parts":[{"text":"Reply"}]}}],"usageMetadata":{"totalTokenCount":123}}"""
        )

        val result = client.chatWithUsage(
            listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart("Hi"))))
        )

        assertEquals("Reply", result.text)
        assertEquals(123, result.tokenUsage)
    }

    @Test
    fun `chat_blankApiKey_returnsNull`() {
        client = GeminiClient(apiKey = "", model = "gemini-2.0-flash", http = mockHttp)

        val result = client.chat(listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart("Hi")))))

        assertNull(result)
        verify(exactly = 0) { mockHttp.send(any<HttpRequest>(), any<HttpResponse.BodyHandler<String>>()) }
    }
}
