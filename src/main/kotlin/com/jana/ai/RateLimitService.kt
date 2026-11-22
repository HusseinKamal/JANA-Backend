package com.jana.ai

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Checks whether a user has exceeded their daily AI message quota.
 *
 * Returns `true` if the request is allowed (within limit),
 * `false` if the daily limit has been exceeded.
 */
interface RateLimitService {
    fun checkAndIncrement(userId: UUID, limitPerDay: Int): Boolean
}

// ── Redis-backed implementation ───────────────────────────────────────────────

/**
 * Redis-backed distributed rate limiter for AI requests.
 * Key pattern: rate_limit:ai:{userId}:{yyyy-MM-dd} (UTC date).
 * On first request the key is created and its TTL is set to seconds until UTC midnight.
 * Subsequent requests increment the counter and check against [limitPerDay].
 */
@Service
@ConditionalOnBean(StringRedisTemplate::class)
class RedisRateLimitService(
    private val redisTemplate: StringRedisTemplate
) : RateLimitService {

    private val log = LoggerFactory.getLogger(RedisRateLimitService::class.java)

    override fun checkAndIncrement(userId: UUID, limitPerDay: Int): Boolean {
        val today = LocalDate.now(ZoneOffset.UTC)
        val key   = "rate_limit:ai:$userId:$today"
        val ops   = redisTemplate.opsForValue()

        val count = ops.increment(key) ?: 1L
        if (count == 1L) {
            // Set TTL to expire at UTC midnight so the key auto-resets daily
            val secondsUntilMidnight = secondsUntilUtcMidnight()
            redisTemplate.expire(key, secondsUntilMidnight, TimeUnit.SECONDS)
            log.debug("AI rate limit key created for user $userId (TTL ${secondsUntilMidnight}s)")
        }
        return count <= limitPerDay
    }

    private fun secondsUntilUtcMidnight(): Long {
        val now         = Instant.now()
        val tomorrowUtc = LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)
        return (tomorrowUtc.epochSecond - now.epochSecond).coerceAtLeast(1L)
    }
}

// ── In-memory fallback ────────────────────────────────────────────────────────

/**
 * In-memory rate limiter used when no [StringRedisTemplate] bean is available.
 * Not suitable for multi-instance deployments.
 */
@Service
@ConditionalOnMissingBean(RateLimitService::class)
class InMemoryRateLimitService : RateLimitService {

    private data class Entry(val date: LocalDate, val count: Int)

    private val counts = ConcurrentHashMap<UUID, Entry>()

    override fun checkAndIncrement(userId: UUID, limitPerDay: Int): Boolean {
        val today = LocalDate.now(ZoneOffset.UTC)
        val entry = counts.compute(userId) { _, existing ->
            when {
                existing == null || existing.date != today -> Entry(today, 1)
                else                                       -> existing.copy(count = existing.count + 1)
            }
        }!!
        return entry.count <= limitPerDay
    }
}
