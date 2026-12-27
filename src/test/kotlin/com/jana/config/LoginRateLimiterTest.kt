package com.jana.config

import com.jana.common.ApiException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.http.HttpStatus
import java.util.concurrent.TimeUnit

class LoginRateLimiterTest {

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildMockTemplate(incrementReturns: Long = 1L, getReturns: String? = null): StringRedisTemplate {
        val template = mockk<StringRedisTemplate>(relaxed = true)
        val ops      = mockk<ValueOperations<String, String>>(relaxed = true)
        every { template.opsForValue() } returns ops
        every { ops.increment(any<String>()) } returns incrementReturns
        every { ops.get(any<String>()) } returns getReturns
        return template
    }

    // ── Test 1: Under limit — no exception ────────────────────────────────────

    @Test
    fun recordFailedAttempt_underLimit_allows() {
        // Each increment returns a value <= MAX_ATTEMPTS → no exception
        val template = buildMockTemplate(incrementReturns = LoginRateLimiter.MAX_ATTEMPTS.toLong())
        val rateLimiter = LoginRateLimiter(template)

        assertDoesNotThrow { rateLimiter.recordFailedAttempt("192.168.1.1") }
    }

    // ── Test 2: Over limit — throws 429 ──────────────────────────────────────

    @Test
    fun recordFailedAttempt_overLimit_throws429() {
        // Increment returns MAX_ATTEMPTS + 1 → over limit
        val template    = buildMockTemplate(incrementReturns = (LoginRateLimiter.MAX_ATTEMPTS + 1).toLong())
        val rateLimiter = LoginRateLimiter(template)

        val ex = assertThrows<ApiException> { rateLimiter.recordFailedAttempt("192.168.1.2") }

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.status)
        assertEquals("TOO_MANY_REQUESTS", ex.code)
    }

    // ── Test 3: First increment sets TTL ─────────────────────────────────────

    @Test
    fun recordFailedAttempt_firstIncrement_setsTtl() {
        val template    = buildMockTemplate(incrementReturns = 1L)
        val rateLimiter = LoginRateLimiter(template)

        rateLimiter.recordFailedAttempt("192.168.1.3")

        // On first increment (count == 1) the TTL must be set
        verify { template.expire(any(), LoginRateLimiter.WINDOW_SECONDS, TimeUnit.SECONDS) }
    }

    // ── Test 4: Subsequent increments do NOT reset TTL ───────────────────────

    @Test
    fun recordFailedAttempt_subsequentIncrement_doesNotResetTtl() {
        val template    = buildMockTemplate(incrementReturns = 2L)
        val rateLimiter = LoginRateLimiter(template)

        rateLimiter.recordFailedAttempt("192.168.1.4")

        // count == 2 → TTL must NOT be re-set
        verify(exactly = 0) { template.expire(any(), any(), any()) }
    }

    // ── Test 5: reset deletes the key ─────────────────────────────────────────

    @Test
    fun reset_deletesKey() {
        val template    = buildMockTemplate()
        val rateLimiter = LoginRateLimiter(template)

        rateLimiter.reset("192.168.1.5")

        verify { template.delete("rate_limit:login:192.168.1.5") }
    }

    // ── Test 6: isBlocked returns true when count exceeds MAX_ATTEMPTS ────────

    @Test
    fun isBlocked_exceedsLimit_returnsTrue() {
        val template    = buildMockTemplate(getReturns = (LoginRateLimiter.MAX_ATTEMPTS + 1).toString())
        val rateLimiter = LoginRateLimiter(template)

        assertTrue(rateLimiter.isBlocked("192.168.1.6"))
    }

    // ── Test 7: isBlocked returns false when count is within limit ────────────

    @Test
    fun isBlocked_withinLimit_returnsFalse() {
        val template    = buildMockTemplate(getReturns = "5")
        val rateLimiter = LoginRateLimiter(template)

        assertFalse(rateLimiter.isBlocked("192.168.1.7"))
    }

    // ── Redis down: fallback must not break login ─────────────────────────────

    private fun buildRedisDownTemplate(): StringRedisTemplate {
        val template = mockk<StringRedisTemplate>(relaxed = true)
        val down = org.springframework.data.redis.RedisConnectionFailureException("Unable to connect to Redis")
        every { template.opsForValue() } throws down
        every { template.delete(any<String>()) } throws down
        return template
    }

    @Test
    fun redisDown_recordFailedAttemptAndReset_doNotThrow() {
        val rateLimiter = LoginRateLimiter(buildRedisDownTemplate())

        assertDoesNotThrow { rateLimiter.recordFailedAttempt("10.0.0.1") }
        assertDoesNotThrow { rateLimiter.reset("10.0.0.1") }
    }

    @Test
    fun redisDown_inMemoryFallback_stillEnforcesLimit() {
        val rateLimiter = LoginRateLimiter(buildRedisDownTemplate())

        repeat(LoginRateLimiter.MAX_ATTEMPTS) { rateLimiter.recordFailedAttempt("10.0.0.2") }
        val ex = assertThrows<ApiException> { rateLimiter.recordFailedAttempt("10.0.0.2") }
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.status)
    }
}
