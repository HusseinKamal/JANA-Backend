package com.jana.config

import com.jana.common.ApiException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Simple in-memory login rate limiter. Tracks failed attempts per IP within a rolling window.
 *
 * NOT suitable for multi-instance deployments without Redis — use only until a Redis-backed
 * distributed rate limiter replaces this component.  In a multi-instance setup, each node
 * tracks its own window independently, so the effective limit is MAX_ATTEMPTS × instanceCount.
 */
@Component
class LoginRateLimiter {

    companion object {
        const val MAX_ATTEMPTS = 10
        const val WINDOW_MS    = 15 * 60 * 1000L
    }

    /**
     * Injectable clock for testing window expiry without Thread.sleep.
     * Defaults to [System.currentTimeMillis]. Tests may replace this with a lambda that
     * returns a controlled timestamp.
     */
    internal var clock: () -> Long = { System.currentTimeMillis() }

    private data class Window(
        val count:   AtomicInteger = AtomicInteger(0),
        val startMs: Long
    )

    private val windows = ConcurrentHashMap<String, Window>()

    /**
     * Records a failed login attempt for [identifier] (typically the client IP).
     * Throws [ApiException] with [HttpStatus.TOO_MANY_REQUESTS] when the number of failures
     * in the current window exceeds [MAX_ATTEMPTS].
     */
    fun recordFailedAttempt(identifier: String) {
        val window = windows.compute(identifier) { _, existing ->
            if (existing == null || clock() - existing.startMs > WINDOW_MS) {
                Window(startMs = clock())
            } else {
                existing
            }
        }!!
        if (window.count.incrementAndGet() > MAX_ATTEMPTS) {
            throw ApiException(
                status  = HttpStatus.TOO_MANY_REQUESTS,
                message = "Too many failed login attempts. Please try again in 15 minutes.",
                code    = "TOO_MANY_REQUESTS"
            )
        }
    }

    /** Clears the failed-attempt counter for [identifier] on a successful login. */
    fun reset(identifier: String) {
        windows.remove(identifier)
    }
}
