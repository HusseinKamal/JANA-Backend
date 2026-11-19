package com.jana.config

import com.jana.common.ApiException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus

class LoginRateLimiterTest {

    // ── Test 1: Under limit — no exception ────────────────────────────────────

    @Test
    fun recordFailedAttempt_underLimit_allows() {
        val rateLimiter = LoginRateLimiter()
        val ip = "192.168.1.1"

        // MAX_ATTEMPTS = 10; calling exactly 10 times must NOT throw
        repeat(LoginRateLimiter.MAX_ATTEMPTS) {
            assertDoesNotThrow { rateLimiter.recordFailedAttempt(ip) }
        }
    }

    // ── Test 2: Over limit — 11th call throws 429 ─────────────────────────────

    @Test
    fun recordFailedAttempt_overLimit_throws429() {
        val rateLimiter = LoginRateLimiter()
        val ip = "192.168.1.2"

        // Fill up to the limit (no throw)
        repeat(LoginRateLimiter.MAX_ATTEMPTS) { rateLimiter.recordFailedAttempt(ip) }

        // One more push over the limit
        val ex = assertThrows<ApiException> { rateLimiter.recordFailedAttempt(ip) }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.status)
        assertEquals("TOO_MANY_REQUESTS", ex.code)
    }

    // ── Test 3: Expired window resets counter ─────────────────────────────────

    @Test
    fun recordFailedAttempt_windowExpired_resetsCounter() {
        val rateLimiter = LoginRateLimiter()
        val ip = "192.168.1.3"
        val startTime = System.currentTimeMillis()

        // Freeze clock at startTime
        rateLimiter.clock = { startTime }

        // Fill window and trigger 429 on the 11th call
        repeat(LoginRateLimiter.MAX_ATTEMPTS) { rateLimiter.recordFailedAttempt(ip) }
        assertThrows<ApiException> { rateLimiter.recordFailedAttempt(ip) }

        // Advance clock past WINDOW_MS — the window has expired
        rateLimiter.clock = { startTime + LoginRateLimiter.WINDOW_MS + 1 }

        // First call in the new window should NOT throw
        assertDoesNotThrow { rateLimiter.recordFailedAttempt(ip) }
    }

    // ── Test 4: reset clears the counter ─────────────────────────────────────

    @Test
    fun reset_clearsAttempts() {
        val rateLimiter = LoginRateLimiter()
        val ip = "192.168.1.4"

        // Fill up to the limit
        repeat(LoginRateLimiter.MAX_ATTEMPTS) { rateLimiter.recordFailedAttempt(ip) }

        // Reset the counter (simulates a successful login from another device)
        rateLimiter.reset(ip)

        // Counter is gone — this call starts a fresh window and must NOT throw
        assertDoesNotThrow { rateLimiter.recordFailedAttempt(ip) }
    }
}
