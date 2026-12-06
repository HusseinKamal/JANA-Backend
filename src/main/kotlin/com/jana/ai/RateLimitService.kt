package com.jana.ai

import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

interface RateLimitService {
    /** Returns true and counts the request if the student is under [limit] for today (UTC); false otherwise. */
    fun checkAndIncrement(studentId: UUID, limit: Int): Boolean
}

@Service
class InMemoryRateLimitService : RateLimitService {

    private data class Usage(val day: LocalDate, val count: Int)

    private val usage = ConcurrentHashMap<UUID, Usage>()

    override fun checkAndIncrement(studentId: UUID, limit: Int): Boolean {
        val today = LocalDate.now(ZoneOffset.UTC)
        var allowed = false

        usage.compute(studentId) { _, current ->
            val u = if (current == null || current.day != today) Usage(today, 0) else current
            if (u.count < limit) {
                allowed = true
                u.copy(count = u.count + 1)
            } else {
                u
            }
        }
        return allowed
    }
}