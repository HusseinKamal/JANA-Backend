package com.jana.booking

import jakarta.validation.constraints.NotNull
import java.time.Instant
import java.util.UUID

// ── Request DTOs ──────────────────────────────────────────────────────────────

data class CreateBookingRequest(
    @field:NotNull
    val lessonId: UUID
)

// ── Response DTOs ─────────────────────────────────────────────────────────────

data class BookingResponse(
    val id: UUID,
    val lessonId: UUID,
    val lessonTitle: String,
    val lessonStartAt: Instant,
    val lessonEndAt: Instant,
    val teacherName: String?,
    val subjectName: String,
    val studentId: UUID,
    val status: BookingStatus,
    val paymentStatus: PaymentStatus,
    val bookedAt: Instant,
    val cancelledAt: Instant?
)

data class BookingSummaryResponse(
    val id: UUID,
    val lessonId: UUID,
    val lessonTitle: String,
    val startAt: Instant,
    val endAt: Instant,
    val subjectName: String,
    val status: BookingStatus,
    val paymentStatus: PaymentStatus
)

data class StudentSummaryResponse(
    val id: UUID,
    val email: String,
    val fullName: String?
)

// ── Mapping extensions ────────────────────────────────────────────────────────

/**
 * Maps a Booking entity to its full response DTO.
 * Must be called within a @Transactional context — lazy associations are accessed.
 */
fun Booking.toResponse() = BookingResponse(
    id            = id!!,
    lessonId      = lesson.id!!,
    lessonTitle   = lesson.title,
    lessonStartAt = lesson.startAt,
    lessonEndAt   = lesson.endAt,
    teacherName   = lesson.teacher.user?.fullName ?: "Teacher",
    subjectName   = lesson.subject?.name ?: "Subject",
    studentId     = student.id!!,
    status        = status,
    paymentStatus = paymentStatus,
    bookedAt      = bookedAt,
    cancelledAt   = cancelledAt
)

/**
 * Maps a Booking entity to its summary DTO.
 * Must be called within a @Transactional context — lazy associations are accessed.
 */
fun Booking.toSummary() = BookingSummaryResponse(
    id          = id!!,
    lessonId    = lesson.id!!,
    lessonTitle = lesson.title,
    startAt     = lesson.startAt,
    endAt       = lesson.endAt,
    subjectName = lesson.subject?.name ?: "Subject",
    status      = status,
    paymentStatus = paymentStatus
)
