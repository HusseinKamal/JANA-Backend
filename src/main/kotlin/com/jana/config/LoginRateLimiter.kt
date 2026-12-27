package com.jana.config

import com.jana.common.ApiException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Rate limiter for login attempts, keyed by identifier (client IP).
 *
 * Primary store is Redis (key pattern: rate_limit:login:{identifier}) so limits are shared
 * across instances. If Redis is unreachable, the limiter falls back to a per-instance
 * in-memory counter instead of failing the login request. Login must never depend on
 * Redis being up.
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

    private val log = LoggerFactory.getLogger(LoginRateLimiter::class.java)

    private class LocalWindow(val startMs: Long, val count: AtomicLong = AtomicLong(0))
    private val localWindows = ConcurrentHashMap<String, LocalWindow>()

    /**
     * Records a failed login attempt for [identifier].
     * Throws [ApiException] with [HttpStatus.TOO_MANY_REQUESTS] when the number of failures
     * in the current window exceeds [MAX_ATTEMPTS].
     */
    fun recordFailedAttempt(identifier: String) {
        val count = try {
            incrementInRedis(identifier)
        } catch (ex: DataAccessException) {
            warnRedisDown(ex)
            incrementLocally(identifier)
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
        val count = try {
            redisTemplate.opsForValue().get("$KEY_PREFIX$identifier")?.toLongOrNull() ?: 0L
        } catch (ex: DataAccessException) {
            warnRedisDown(ex)
            currentLocalCount(identifier)
        }
        return count > MAX_ATTEMPTS
    }

    /** Clears the failed-attempt counter for [identifier] on a successful login. */
    fun reset(identifier: String) {
        localWindows.remove(identifier)
        try {
            redisTemplate.delete("$KEY_PREFIX$identifier")
        } catch (ex: DataAccessException) {
            warnRedisDown(ex)
        }
    }

    // ── Redis path ────────────────────────────────────────────────────────────

    private fun incrementInRedis(identifier: String): Long {
        val key = "$KEY_PREFIX$identifier"
        val count = redisTemplate.opsForValue().increment(key) ?: 1L
        // Set TTL only on the first increment so the window isn't extended on each attempt
        if (count == 1L) {
            redisTemplate.expire(key, WINDOW_SECONDS, TimeUnit.SECONDS)
        }
        return count
    }

    // ── In-memory fallback ────────────────────────────────────────────────────

    private fun incrementLocally(identifier: String): Long {
        val now = System.currentTimeMillis()
        val window = localWindows.compute(identifier) { _, existing ->
            if (existing == null || now - existing.startMs > WINDOW_SECONDS * 1000) LocalWindow(now) else existing
        }!!
        return window.count.incrementAndGet()
    }

    private fun currentLocalCount(identifier: String): Long {
        val window = localWindows[identifier] ?: return 0L
        return if (System.currentTimeMillis() - window.startMs > WINDOW_SECONDS * 1000) 0L else window.count.get()
    }

    private fun warnRedisDown(ex: DataAccessException) {
        log.warn("Redis unavailable for login rate limiting; using in-memory fallback: {}", ex.message)
    }
}
