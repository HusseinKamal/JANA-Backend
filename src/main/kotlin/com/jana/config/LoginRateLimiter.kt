package com.jana.config

import com.jana.common.ApiException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

/**
 * Redis-backed distributed rate limiter for login attempts.
 * Tracks failed attempts per identifier (IP address) across all instances.
 *
 * Key pattern: rate_limit:login:{identifier}
 * On first failed attempt the key is created and the TTL is set to WINDOW_SECONDS.
 * On subsequent attempts within the window the counter is incremented.
 * On successful login the key is deleted.
 */
@Component
class LoginRateLimiter(
    private val redisTemplate: StringRedisTemplate
) {

    companion object {
        const val MAX_ATTEMPTS    = 10
        const val WINDOW_SECONDS  = 15 * 60L  // 15 minutes
        private const val KEY_PREFIX = "rate_limit:login:"
    }

    /**
     * Records a failed login attempt for [identifier] (typically the client IP).
     * Throws [ApiException] with [HttpStatus.TOO_MANY_REQUESTS] when the number of failures
     * in the current window exceeds [MAX_ATTEMPTS].
     */
    fun recordFailedAttempt(identifier: String) {
        val key = "$KEY_PREFIX$identifier"
        val ops = redisTemplate.opsForValue()
        val count = ops.increment(key) ?: 1L
        // Set TTL only on the first increment to avoid resetting the window on each attempt
        if (count == 1L) {
            redisTemplate.expire(key, WINDOW_SECONDS, TimeUnit.SECONDS)
        }
        if (count > MAX_ATTEMPTS) {
            throw ApiException(
                status  = HttpStatus.TOO_MANY_REQUESTS,
                message = "Too many failed login attempts. Please try again in 15 minutes.",
                code    = "TOO_MANY_REQUESTS"
            )
        }
    }

    /** Returns true if [identifier] has exceeded [MAX_ATTEMPTS] in the current window. */
    fun isBlocked(identifier: String): Boolean {
        val key = "$KEY_PREFIX$identifier"
        val count = redisTemplate.opsForValue().get(key)?.toLongOrNull() ?: 0L
        return count > MAX_ATTEMPTS
    }

    /** Clears the failed-attempt counter for [identifier] on a successful login. */
    fun reset(identifier: String) {
        redisTemplate.delete("$KEY_PREFIX$identifier")
    }
}
