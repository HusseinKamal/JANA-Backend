package com.jana.booking

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

/**
 * Stub repository — FEAT-002 completes the full implementation.
 * Provides the methods LessonService needs for cascading cancellations.
 */
interface BookingRepository : JpaRepository<Booking, UUID> {

    fun findAllByLessonIdAndStatus(lessonId: UUID, status: BookingStatus): List<Booking>
}
